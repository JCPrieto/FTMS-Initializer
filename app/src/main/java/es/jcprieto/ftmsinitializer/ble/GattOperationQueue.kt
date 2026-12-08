package es.jcprieto.ftmsinitializer.ble

import kotlinx.coroutines.withTimeoutOrNull

/** A session has one consumer. A failed operation ends it before another can start. */
internal class GattOperationQueue(private val transport: GattTransport) {
    private var inFlight = false

    suspend fun execute(
        key: GattCompletion,
        timeoutMillis: Long,
        start: () -> Boolean,
        onNotification: (GattEvent.Notification) -> Unit = {},
    ): Int {
        check(!inFlight)
        inFlight = true
        try {
            if (!start()) throw GattException(GattFailure.Initiation)
            return timed(timeoutMillis) {
                var status: Int? = null
                while (status == null) {
                    when (val event = next()) {
                        is GattEvent.Completed -> if (event.key == key) status = event.status
                        is GattEvent.Notification -> onNotification(event)
                        is GattEvent.Disconnected -> error("Disconnect handled by next()")
                    }
                }
                status
            }
        } finally {
            inFlight = false
        }
    }

    fun discardPending() {
        // Bound the drain to the maximum transport buffer. Check any queued disconnect.
        repeat(128) {
            val result = transport.events.tryReceive()
            result.exceptionOrNull()?.let { throw it }
            val event = result.getOrNull() ?: return
            checkConnection(event)
        }
    }

    suspend fun next(): GattEvent = checkConnection(transport.events.receive())

    fun checkConnection(event: GattEvent): GattEvent {
        if (event is GattEvent.Disconnected) throw GattException(GattFailure.Disconnected, event.status)
        return event
    }

    suspend fun <T : Any> timed(timeoutMillis: Long, block: suspend () -> T): T =
        withTimeoutOrNull(timeoutMillis) { block() } ?: throw GattException(GattFailure.Timeout)
}
