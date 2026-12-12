package es.jcprieto.ftmsinitializer.domain

import es.jcprieto.ftmsinitializer.ble.FtmsCharacteristics
import es.jcprieto.ftmsinitializer.ble.GattCompletion
import es.jcprieto.ftmsinitializer.ble.GattEvent
import es.jcprieto.ftmsinitializer.ble.GattOperation
import es.jcprieto.ftmsinitializer.ble.GattTransport
import es.jcprieto.ftmsinitializer.data.DiagnosticLog
import es.jcprieto.ftmsinitializer.ftms.FtmsUuids
import es.jcprieto.ftmsinitializer.ftms.hex
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class InitializeBikeUseCaseTest {
    @Test
    fun waitsForBothCccdsAndForWritesEvenWhenIndicationsArriveFirst() = runTest {
        val gatt = FakeGatt { currentTime }
        gatt.manualCallbacks = true
        var state = InitializationState()
        launch { state = run(gatt) }
        runCurrent()
        assertEquals(listOf("connect", "discover", "control cccd 2 0"), gatt.calls)
        gatt.complete(GattOperation.Descriptor, FtmsUuids.indoorBikeData)
        runCurrent()
        assertEquals("control cccd 2 0", gatt.calls.last())
        gatt.complete(GattOperation.Descriptor, FtmsUuids.controlPoint)
        runCurrent()
        assertEquals("data cccd 1 0", gatt.calls.last())
        gatt.complete(GattOperation.Descriptor, FtmsUuids.indoorBikeData)
        advanceTimeBy(500)
        assertEquals("data cccd 1 0", gatt.calls.last())
        runCurrent()
        assertEquals("write 0", gatt.calls.last())
        gatt.indicate("80 00 01")
        gatt.indicate("80 07 01")
        runCurrent()
        assertEquals("write 0", gatt.calls.last())
        gatt.complete(GattOperation.Write, FtmsUuids.controlPoint)
        runCurrent()
        assertEquals("write 7", gatt.calls.last())
        gatt.complete(GattOperation.Write, FtmsUuids.controlPoint)
        runCurrent()
        assertEquals(Stage.Idle, state.stage)
        gatt.indicate("80 07 01")
        gatt.pedal()
        runCurrent()
        assertTrue(state.canAutoLaunch)
        assertEquals(listOf("connect", "discover", "control cccd 2 0", "data cccd 1 0",
            "write 0", "write 7", "disconnect", "close"), gatt.calls)
    }

    @Test
    fun acceptsDelayedControlWithoutRepeatingTheWrite() = runTest {
        val gatt = FakeGatt { currentTime }.apply { controlResponse = null }
        launch {
            kotlinx.coroutines.delay(6_500)
            assertEquals("write 0", gatt.calls.last())
            gatt.indicate("80 00 01")
        }
        assertTrue(run(gatt).canAutoLaunch)
        assertEquals(listOf("write 0", "write 7"), gatt.calls.filter { it.startsWith("write") })
    }

    @Test
    fun successfulWriteWithoutControlIndicationTimesOutAndNeverStarts() = runTest {
        val gatt = FakeGatt { currentTime }.apply { controlResponse = null }
        val state = run(gatt)
        assertEquals(10_500L, currentTime)
        assertEquals(Stage.RequestingControl, state.failedStage)
        assertEquals(Failure.Timeout, state.failure)
        assertEquals(listOf("write 0"), gatt.calls.filter { it.startsWith("write") })
        assertClosedWithNoLaunch(gatt, state)
    }

    @Test
    fun cancellationDuringSubscriptionPauseNeverWrites() = runTest {
        val gatt = FakeGatt { currentTime }
        val job = launch { run(gatt) }
        advanceTimeBy(250)
        job.cancelAndJoin()
        assertFalse(gatt.calls.any { it.startsWith("write") })
        assertEquals(1, gatt.closed)
    }

    @Test
    fun deniedControlNeverStartsAndClosesOnce() = runTest {
        val gatt = FakeGatt { currentTime }.apply { controlResponse = "80 00 05" }
        val state = run(gatt)
        assertEquals(Failure.FtmsRejected, state.failure)
        assertEquals(5, state.status)
        assertEquals(Stage.RequestingControl, state.failedStage)
        assertFalse(gatt.calls.contains("write 7"))
        assertClosedWithNoLaunch(gatt, state)
    }

    @Test
    fun controlResponseTimeoutIgnoresTruncatedAndUnrelatedIndications() = runTest {
        val gatt = FakeGatt { currentTime }.apply { controlResponse = "80 00" }
        val state = run(gatt)
        assertEquals(Failure.Timeout, state.failure)
        assertFalse(gatt.calls.contains("write 7"))
        assertClosedWithNoLaunch(gatt, state)
    }

    @Test
    fun descriptorCallbackTimeoutClosesAndNeverWrites() = runTest {
        val gatt = FakeGatt { currentTime }.apply { manualCallbacks = true }
        val state = run(gatt)
        assertEquals(Failure.Timeout, state.failure)
        assertEquals(Stage.Subscribing, state.failedStage)
        assertFalse(gatt.calls.any { it.startsWith("write") })
        assertClosedWithNoLaunch(gatt, state)
    }

    @Test
    fun startRejectedOrWriteFailureCannotLaunch() = runTest {
        val rejected = FakeGatt { currentTime }.apply { startResponse = "80 07 04" }
        val rejectedState = run(rejected)
        assertEquals(Failure.FtmsRejected, rejectedState.failure)
        assertClosedWithNoLaunch(rejected, rejectedState)

        val failedWrite = FakeGatt { currentTime }.apply { startWriteStatus = 133 }
        val failedState = run(failedWrite)
        assertEquals(Failure.GattStatus, failedState.failure)
        assertFalse(failedState.startConfirmed)
        assertClosedWithNoLaunch(failedWrite, failedState)
    }

    @Test
    fun immediateWriteInitiationFailureDoesNotWaitForAnAttCallback() = runTest {
        val gatt = FakeGatt { currentTime }.apply { acceptWrite = false }
        val state = run(gatt)
        assertEquals(500L, currentTime)
        assertEquals(Failure.StartOperation, state.failure)
        assertClosedWithNoLaunch(gatt, state)
    }

    @Test
    fun disconnectAndLateCallbackCannotCompleteAnotherSession() = runTest {
        val first = FakeGatt { currentTime }.apply { disconnectOnStart = true }
        val state = run(first)
        first.indicate("80 07 01")
        assertEquals(Failure.ConnectionLost, state.failure)
        assertClosedWithNoLaunch(first, state)

        val second = FakeGatt { currentTime }.apply { startResponse = null }
        val next = run(second)
        assertEquals(Failure.Timeout, next.failure)
        assertClosedWithNoLaunch(second, next)
    }

    @Test
    fun unsuccessfulReleaseRequiresManualHandoff() = runTest {
        val gatt = FakeGatt { currentTime }.apply { awaitDisconnect = true }
        val state = run(gatt)
        assertEquals(Stage.ReadyToLaunch, state.stage)
        assertTrue(state.pedalingVerified)
        assertFalse(state.disconnectionConfirmed)
        assertClosedWithNoLaunch(gatt, state)
    }

    @Test
    fun cancellationClosesBeforeNextSessionAndDoesNotPublishLaunch() = runTest {
        val gatt = FakeGatt { currentTime }.apply { manualCallbacks = true }
        val states = mutableListOf<InitializationState>()
        val job = launch { useCase().run(gatt, ValidationProfile.CyclingPower, Channel(), states::add) }
        runCurrent()
        job.cancelAndJoin()
        gatt.complete(GattOperation.Descriptor, FtmsUuids.controlPoint)
        assertEquals(Stage.Disconnecting, states.last().stage)
        assertTrue(states.none(InitializationState::canAutoLaunch))
        assertEquals(1, gatt.closed)
        assertTrue(run(FakeGatt { currentTime }).canAutoLaunch)
    }

    @Test
    fun ignoresPreStartPedalingAndRequiresExplicitDecisionForZeroData() = runTest {
        val gatt = FakeGatt { currentTime }.apply {
            preStartPedaling = true
            startTelemetry = "44 00 00 00 00 00 00 00"
        }
        var state = InitializationState()
        val actions = Channel<ValidationAction>(1)
        launch { useCase().run(gatt, ValidationProfile.CyclingPower, actions) { state = it } }
        advanceTimeBy(16_000)
        assertTrue(state.startConfirmed)
        assertTrue(state.awaitingDecision)
        assertEquals(0, state.telemetry?.power)
        assertFalse(state.pedalingVerified)
        actions.send(ValidationAction.Wait)
        advanceTimeBy(16_000)
        assertTrue(state.awaitingDecision)
        assertFalse(state.canExtend)
        actions.send(ValidationAction.Continue)
        runCurrent()
        assertEquals(Stage.ReadyToLaunch, state.stage)
        assertClosedWithNoLaunch(gatt, state)
    }

    @Test
    fun genericProfileAcceptsSpeedWithoutPowerOrCadence() = runTest {
        val gatt = FakeGatt { currentTime }.apply { startTelemetry = "00 00 64 00" }
        val state = useCase().run(gatt, ValidationProfile.Generic, Channel()) {}
        assertTrue(state.pedalingVerified)
        assertEquals(1.0, state.telemetry?.speed)
    }

    @Test
    fun extensionWithoutAnyTelemetryEndsAsError() = runTest {
        val gatt = FakeGatt { currentTime }.apply { startTelemetry = null }
        var state = InitializationState()
        val actions = Channel<ValidationAction>(1)
        launch { useCase().run(gatt, ValidationProfile.CyclingPower, actions) { state = it } }
        advanceTimeBy(16_000)
        assertTrue(state.awaitingDecision)
        actions.send(ValidationAction.Continue)
        runCurrent()
        assertTrue(state.awaitingDecision)
        actions.send(ValidationAction.Wait)
        advanceTimeBy(16_000)
        assertEquals(Failure.NoTelemetry, state.failure)
        assertClosedWithNoLaunch(gatt, state)
    }

    private fun assertClosedWithNoLaunch(gatt: FakeGatt, state: InitializationState) {
        assertFalse(state.canAutoLaunch)
        assertEquals(1, gatt.closed)
        assertEquals(listOf("disconnect", "close"), gatt.calls.takeLast(2))
    }

    private fun TestScope.useCase() = InitializeBikeUseCase({ currentTime }, DiagnosticLog())

    private suspend fun TestScope.run(gatt: FakeGatt) =
        useCase().run(gatt, ValidationProfile.CyclingPower, Channel()) {}

    private class FakeGatt(private val clock: () -> Long) : GattTransport {
        override val events = Channel<GattEvent>(Channel.UNLIMITED)
        val calls = mutableListOf<String>()
        var closed = 0
        var manualCallbacks = false
        var controlResponse: String? = "80 00 01"
        var startResponse: String? = "80 07 01"
        var startWriteStatus = 0
        var acceptWrite = true
        var disconnectOnStart = false
        var awaitDisconnect = false
        var preStartPedaling = false
        var startTelemetry: String? = "44 00 64 00 90 00 C6 00"

        override fun connect(): Boolean {
            calls.add("connect")
            complete(GattOperation.Connect)
            return true
        }

        override fun discover(): Boolean {
            calls.add("discover")
            complete(GattOperation.Discover)
            return true
        }

        override fun characteristics() = FtmsCharacteristics(requiredPresent = true, readableFeature = false)
        override fun readFeature(): Boolean = error("No feature characteristic")

        override fun subscribe(characteristic: UUID, value: ByteArray): Boolean {
            val name = if (characteristic == FtmsUuids.controlPoint) "control" else "data"
            calls.add("$name cccd ${value.joinToString(" ")}")
            if (!manualCallbacks) complete(GattOperation.Descriptor, characteristic)
            return true
        }

        override fun writeControl(value: ByteArray): Boolean {
            val opcode = value.single().toInt()
            calls.add("write $opcode")
            if (!acceptWrite) return false
            if (manualCallbacks) return true
            if (opcode == 0) {
                controlResponse?.let(::indicate)
                complete(GattOperation.Write, FtmsUuids.controlPoint)
            } else {
                if (disconnectOnStart) events.trySend(GattEvent.Disconnected(8))
                if (preStartPedaling) pedal()
                startResponse?.let(::indicate)
                startTelemetry?.let(::telemetry)
                complete(GattOperation.Write, FtmsUuids.controlPoint, startWriteStatus)
            }
            return true
        }

        override suspend fun disconnect(): Boolean {
            calls.add("disconnect")
            if (awaitDisconnect) awaitCancellation()
            return true
        }

        override fun close() {
            calls.add("close")
            closed++
            events.cancel()
        }

        fun complete(operation: GattOperation, uuid: UUID? = null, status: Int = 0) {
            events.trySend(GattEvent.Completed(GattCompletion(operation, uuid), status))
        }

        fun indicate(value: String) = notification(FtmsUuids.controlPoint, value)
        fun pedal() = telemetry("44 00 64 00 90 00 C6 00")
        private fun telemetry(value: String) = notification(FtmsUuids.indoorBikeData, value)
        private fun notification(uuid: UUID, value: String) {
            events.trySend(GattEvent.Notification(uuid, hex(value), clock()))
        }
    }
}
