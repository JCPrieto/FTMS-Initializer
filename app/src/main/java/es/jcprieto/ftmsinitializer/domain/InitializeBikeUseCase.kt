package es.jcprieto.ftmsinitializer.domain

import es.jcprieto.ftmsinitializer.ble.GattCompletion
import es.jcprieto.ftmsinitializer.ble.GattEvent
import es.jcprieto.ftmsinitializer.ble.GattException
import es.jcprieto.ftmsinitializer.ble.GattFailure
import es.jcprieto.ftmsinitializer.ble.GattOperation
import es.jcprieto.ftmsinitializer.ble.GattOperationQueue
import es.jcprieto.ftmsinitializer.ble.GattTransport
import es.jcprieto.ftmsinitializer.data.DiagnosticLog
import es.jcprieto.ftmsinitializer.ftms.BikeTelemetry
import es.jcprieto.ftmsinitializer.ftms.ControlCommand
import es.jcprieto.ftmsinitializer.ftms.ControlPointCodec
import es.jcprieto.ftmsinitializer.ftms.FtmsUuids
import es.jcprieto.ftmsinitializer.ftms.IndoorBikeDataParser
import es.jcprieto.ftmsinitializer.ftms.RecordAssembler
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

enum class Stage {
    Idle, FindingBike, Connecting, Discovering, Subscribing, RequestingControl, Starting,
    Validating, Disconnecting, ReadyToLaunch, Completed, Cancelled, Error,
}

enum class ValidationProfile { CyclingPower, Generic }
enum class ValidationAction { Wait, Continue }
enum class Failure {
    NotFound, MissingFtms, StartOperation, GattStatus, ConnectionLost, Timeout, EventOverflow,
    FtmsRejected, Permission, NoTelemetry, BluetoothUnavailable,
}

data class InitializationState(
    val stage: Stage = Stage.Idle,
    val startConfirmed: Boolean = false,
    val telemetry: BikeTelemetry? = null,
    val pedalingVerified: Boolean = false,
    val awaitingDecision: Boolean = false,
    val canExtend: Boolean = true,
    val disconnectionConfirmed: Boolean = false,
    val failure: Failure? = null,
    val failedStage: Stage? = null,
    val status: Int? = null,
) {
    val canAutoLaunch: Boolean
        get() = stage == Stage.ReadyToLaunch && pedalingVerified && disconnectionConfirmed
}

data class SessionTimeouts(
    val connect: Long = 15_000,
    val discover: Long = 10_000,
    val operation: Long = 5_000,
    val subscriptionSettle: Long = 500,
    val controlResponse: Long = 10_000,
    val response: Long = 5_000,
    val validation: Long = 15_000,
    val disconnect: Long = 3_000,
)

class InitializeBikeUseCase(
    private val clockMillis: () -> Long,
    private val log: DiagnosticLog,
    private val timeouts: SessionTimeouts = SessionTimeouts(),
) {
    suspend fun run(
        transport: GattTransport,
        profile: ValidationProfile,
        actions: ReceiveChannel<ValidationAction>,
        onState: (InitializationState) -> Unit,
    ): InitializationState = Session(transport, profile, actions, onState).run()

    private inner class Session(
        private val transport: GattTransport,
        private val profile: ValidationProfile,
        private val actions: ReceiveChannel<ValidationAction>,
        private val onState: (InitializationState) -> Unit,
    ) {
        private val queue = GattOperationQueue(transport)
        private val assembler = RecordAssembler()
        private var state = InitializationState()
        private var startAt: Long? = null
        private var windowStart = 0L
        private var windowEnd = 0L
        private var record: BikeTelemetry? = null
        private var pedaling = false

        private fun update(next: InitializationState) {
            if (state.stage != next.stage) log.add(next.stage.name)
            state = next
            onState(next)
        }

        suspend fun run(): InitializationState {
            var failure: SessionException? = null
            val failedStage: Stage
            var released = false
            try {
                initialize()
                validate()
            } catch (error: SessionException) {
                failure = error
            } catch (error: GattException) {
                val reason = when (error.failure) {
                    GattFailure.Initiation -> Failure.StartOperation
                    GattFailure.Callback -> Failure.GattStatus
                    GattFailure.Disconnected -> Failure.ConnectionLost
                    GattFailure.Timeout -> Failure.Timeout
                    GattFailure.EventOverflow -> Failure.EventOverflow
                }
                failure = SessionException(reason, error.status)
            } catch (_: SecurityException) {
                failure = SessionException(Failure.Permission)
            } catch (_: IllegalStateException) {
                failure = SessionException(Failure.BluetoothUnavailable)
            } finally {
                failedStage = state.stage
                update(state.copy(stage = Stage.Disconnecting, awaitingDecision = false))
                withContext(NonCancellable) {
                    try {
                        released = withTimeoutOrNull(timeouts.disconnect) { transport.disconnect() } == true
                    } catch (_: SecurityException) {
                        log.add("Disconnect permission lost")
                    } catch (_: IllegalStateException) {
                        log.add("Disconnect unavailable")
                    } finally {
                        try {
                            transport.close()
                            log.add("GATT closed, normal disconnect=$released")
                        } catch (_: SecurityException) {
                            failure = failure ?: SessionException(Failure.Permission)
                            log.add("GATT close failed: permission lost")
                        } finally {
                            assembler.clear()
                        }
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            if (failure == null) {
                update(state.copy(stage = Stage.ReadyToLaunch, disconnectionConfirmed = released))
            } else {
                val error = checkNotNull(failure)
                log.add("Error ${error.reason} at $failedStage status=${error.status}")
                update(state.copy(stage = Stage.Error, failure = error.reason,
                    failedStage = failedStage, status = error.status, disconnectionConfirmed = released))
            }
            return state
        }

        private suspend fun initialize() {
            update(state.copy(stage = Stage.Connecting))
            requireSuccess(queue.execute(GattCompletion(GattOperation.Connect), timeouts.connect, transport::connect))
            update(state.copy(stage = Stage.Discovering))
            log.add("Discover ${FtmsUuids.service}")
            requireSuccess(queue.execute(GattCompletion(GattOperation.Discover), timeouts.discover, transport::discover))
            val characteristics = transport.characteristics()
            if (!characteristics.requiredPresent) throw SessionException(Failure.MissingFtms)
            if (characteristics.readableFeature) {
                log.add("Read ${FtmsUuids.feature}")
                // A failed callback or rejected initiation leaves no outstanding ATT operation.
                val status = try {
                    queue.execute(GattCompletion(GattOperation.Read, FtmsUuids.feature),
                        timeouts.operation, transport::readFeature)
                } catch (error: GattException) {
                    if (error.failure != GattFailure.Initiation) throw error
                    null
                }
                log.add("Feature read status=$status")
            }

            update(state.copy(stage = Stage.Subscribing))
            subscribe(FtmsUuids.controlPoint, 2)
            subscribe(FtmsUuids.indoorBikeData, 1)
            // Give the console time to activate indications after both CCCD acknowledgements.
            log.add("Waiting ${timeouts.subscriptionSettle} ms after subscriptions")
            delay(timeouts.subscriptionSettle)
            update(state.copy(stage = Stage.RequestingControl))
            command(ControlCommand.RequestControl)
            update(state.copy(stage = Stage.Starting))
            command(ControlCommand.Start)
        }

        private suspend fun subscribe(uuid: UUID, mode: Int) {
            log.add("Write CCCD ${FtmsUuids.cccd} for $uuid: 0$mode 00")
            val status = queue.execute(GattCompletion(GattOperation.Descriptor, uuid), timeouts.operation, {
                transport.subscribe(uuid, byteArrayOf(mode.toByte(), 0))
            })
            log.add("CCCD status=$status")
            requireSuccess(status)
        }

        private suspend fun command(command: ControlCommand) {
            var result: Int? = null
            fun notification(event: GattEvent.Notification) {
                if (event.uuid == FtmsUuids.controlPoint && result == null) {
                    result = ControlPointCodec.resultFor(event.value, command)
                    if (result == null) {
                        log.add("Ignored control indication for ${command.opcode.hex()}, length=${event.value.size}")
                        return
                    }
                    result?.let {
                        log.add("FTMS ${FtmsUuids.controlPoint}: 80 ${command.opcode.hex()} ${it.hex()}")
                        if (command == ControlCommand.Start && it == 1) {
                            startAt = event.receivedAt
                            beginWindow(event.receivedAt)
                        }
                    }
                } else if (command == ControlCommand.Start) {
                    telemetry(event)
                }
            }

            queue.discardPending()
            log.add("Write ${FtmsUuids.controlPoint}: ${command.opcode.hex()}")
            val status = queue.execute(GattCompletion(GattOperation.Write, FtmsUuids.controlPoint),
                timeouts.operation, { transport.writeControl(command.encode()) }, ::notification)
            log.add("Write status=$status")
            requireSuccess(status)
            val timeout = if (command == ControlCommand.RequestControl) timeouts.controlResponse else timeouts.response
            if (result == null) log.add("Waiting for FTMS 80 ${command.opcode.hex()} up to $timeout ms")
            val confirmed = queue.timed(timeout) {
                while (result == null) {
                    (queue.next() as? GattEvent.Notification)?.let(::notification)
                }
                checkNotNull(result)
            }
            if (confirmed != 1) throw SessionException(Failure.FtmsRejected, confirmed)
        }

        private fun telemetry(event: GattEvent.Notification) {
            if (startAt == null || event.uuid != FtmsUuids.indoorBikeData ||
                event.receivedAt !in windowStart..windowEnd || pedaling) return
            val fragment = IndoorBikeDataParser.parse(event.value)
            if (fragment == null) {
                log.add("Invalid Indoor Bike Data ${event.uuid}, length=${event.value.size}")
                assembler.clear()
                return
            }
            val assembled = assembler.append(fragment, event.receivedAt) ?: return
            if (record == null) log.add("Indoor Bike Data received ${event.uuid}")
            record = assembled.copy(heartRate = null)
            val positivePower = (assembled.power ?: 0) > 0
            val positiveCadence = (assembled.cadence ?: 0.0) > 0.0
            pedaling = when (profile) {
                ValidationProfile.CyclingPower -> positivePower && positiveCadence
                ValidationProfile.Generic -> positivePower || positiveCadence || (assembled.speed ?: 0.0) > 0.0
            }
            if (state.startConfirmed) update(state.copy(telemetry = record, pedalingVerified = pedaling))
        }

        private fun beginWindow(start: Long) {
            assembler.clear()
            windowStart = start
            windowEnd = start + timeouts.validation
        }

        private suspend fun validate() {
            update(state.copy(stage = Stage.Validating, startConfirmed = true,
                telemetry = record, pedalingVerified = pedaling))
            waitForPedaling(windowEnd - clockMillis())
            if (state.pedalingVerified) return

            var extended = false
            while (true) {
                if (extended && state.telemetry == null) throw SessionException(Failure.NoTelemetry)
                update(state.copy(awaitingDecision = true, canExtend = !extended))
                // No data after the first window can be retried once, without resending Start.
                val action = select {
                    actions.onReceive { it }
                    // Observe disconnects while the user is deciding. Telemetry counts again
                    // only once the user extends the verification window.
                    transport.events.onReceive {
                        queue.checkConnection(it)
                        null
                    }
                }
                when (action) {
                    ValidationAction.Continue -> if (state.telemetry != null) return
                    ValidationAction.Wait -> if (!extended) {
                        extended = true
                        beginWindow(clockMillis())
                        update(state.copy(awaitingDecision = false, canExtend = false))
                        waitForPedaling(windowEnd - clockMillis())
                        if (state.pedalingVerified) return
                    }
                    null -> Unit
                }
            }
        }

        private suspend fun waitForPedaling(millis: Long) {
            withTimeoutOrNull(millis) {
                while (!state.pedalingVerified) {
                    (queue.next() as? GattEvent.Notification)?.let(::telemetry)
                }
            }
        }

        private fun requireSuccess(status: Int) {
            if (status != 0) throw GattException(GattFailure.Callback, status)
        }
    }

    private class SessionException(val reason: Failure, val status: Int? = null) : Exception()

    private fun Int.hex() = toString(16).padStart(2, '0')
}
