package es.jcprieto.ftmsinitializer.ble

import kotlinx.coroutines.channels.ReceiveChannel
import java.util.UUID

enum class GattOperation { Connect, Discover, Read, Descriptor, Write }

data class GattCompletion(val operation: GattOperation, val uuid: UUID? = null)

sealed interface GattEvent {
    data class Completed(val key: GattCompletion, val status: Int) : GattEvent
    data class Notification(val uuid: UUID, val value: ByteArray, val receivedAt: Long) : GattEvent
    data class Disconnected(val status: Int) : GattEvent
}

data class FtmsCharacteristics(val requiredPresent: Boolean, val readableFeature: Boolean)

interface GattTransport {
    val events: ReceiveChannel<GattEvent>
    fun connect(): Boolean
    fun discover(): Boolean
    fun characteristics(): FtmsCharacteristics
    fun readFeature(): Boolean
    fun subscribe(characteristic: UUID, value: ByteArray): Boolean
    fun writeControl(value: ByteArray): Boolean
    suspend fun disconnect(): Boolean
    fun close()
}

enum class GattFailure { Initiation, Callback, Disconnected, Timeout, EventOverflow }

class GattException(val failure: GattFailure, val status: Int? = null) : Exception()
