package es.jcprieto.ftmsinitializer.ftms

import java.util.UUID

object FtmsUuids {
    private fun uuid(short: String): UUID = UUID.fromString("0000$short-0000-1000-8000-00805f9b34fb")
    val service = uuid("1826")
    val feature = uuid("2acc")
    val indoorBikeData = uuid("2ad2")
    val controlPoint = uuid("2ad9")
    val cccd = uuid("2902")
}

enum class ControlCommand(val opcode: Int) {
    RequestControl(0x00),
    Start(0x07);

    fun encode(): ByteArray = byteArrayOf(opcode.toByte())
}

object ControlPointCodec {
    fun resultFor(value: ByteArray, command: ControlCommand): Int? {
        if (value.size != 3 || value[0] != 0x80.toByte() || value[1].toInt() != command.opcode) {
            return null
        }
        return value[2].toInt() and 0xff
    }
}
