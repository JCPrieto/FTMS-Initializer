package es.jcprieto.ftmsinitializer.ftms

data class ExpendedEnergy(val kcal: Int, val kcalPerHour: Int, val kcalPerMinute: Int)

data class BikeTelemetry(
    val speed: Double? = null,
    val averageSpeed: Double? = null,
    val cadence: Double? = null,
    val averageCadence: Double? = null,
    val distanceMeters: Int? = null,
    val resistance: Double? = null,
    val power: Int? = null,
    val averagePower: Int? = null,
    val energy: ExpendedEnergy? = null,
    val heartRate: Int? = null,
    val metabolicEquivalent: Double? = null,
    val elapsedSeconds: Int? = null,
    val remainingSeconds: Int? = null,
) {
    internal fun merge(next: BikeTelemetry) = BikeTelemetry(
        speed = next.speed ?: speed,
        averageSpeed = next.averageSpeed ?: averageSpeed,
        cadence = next.cadence ?: cadence,
        averageCadence = next.averageCadence ?: averageCadence,
        distanceMeters = next.distanceMeters ?: distanceMeters,
        resistance = next.resistance ?: resistance,
        power = next.power ?: power,
        averagePower = next.averagePower ?: averagePower,
        energy = next.energy ?: energy,
        heartRate = next.heartRate ?: heartRate,
        metabolicEquivalent = next.metabolicEquivalent ?: metabolicEquivalent,
        elapsedSeconds = next.elapsedSeconds ?: elapsedSeconds,
        remainingSeconds = next.remainingSeconds ?: remainingSeconds,
    )
}

data class BikeFragment(val moreData: Boolean, val telemetry: BikeTelemetry)

object IndoorBikeDataParser {
    fun parse(value: ByteArray): BikeFragment? = try {
        val reader = Reader(value)
        val flags = reader.unsigned(2)
        // Bits 13–15 are reserved. A future record layout must be supported explicitly.
        if (flags and 0xe000 != 0) throw InvalidFrame()
        fun has(bit: Int) = flags and (1 shl bit) != 0
        val moreData = has(0)
        val telemetry = BikeTelemetry(
            speed = if (!moreData) reader.unsigned(2) / 100.0 else null,
            averageSpeed = if (has(1)) reader.unsigned(2) / 100.0 else null,
            cadence = if (has(2)) reader.unsigned(2) / 2.0 else null,
            averageCadence = if (has(3)) reader.unsigned(2) / 2.0 else null,
            distanceMeters = if (has(4)) reader.unsigned(3) else null,
            resistance = if (has(5)) reader.signed16() / 10.0 else null,
            power = if (has(6)) reader.signed16() else null,
            averagePower = if (has(7)) reader.signed16() else null,
            energy = if (has(8)) {
                ExpendedEnergy(reader.unsigned(2), reader.unsigned(2), reader.unsigned(1))
            } else null,
            heartRate = if (has(9)) reader.unsigned(1) else null,
            metabolicEquivalent = if (has(10)) reader.unsigned(1) / 10.0 else null,
            elapsedSeconds = if (has(11)) reader.unsigned(2) else null,
            remainingSeconds = if (has(12)) reader.unsigned(2) else null,
        )
        if (reader.finished) BikeFragment(moreData, telemetry) else null
    } catch (_: InvalidFrame) {
        null
    }

    private class InvalidFrame : Exception()

    private class Reader(private val bytes: ByteArray) {
        private var position = 0
        val finished get() = position == bytes.size

        fun unsigned(count: Int): Int {
            if (bytes.size - position < count) throw InvalidFrame()
            var result = 0
            repeat(count) { index ->
                result = result or ((bytes[position++].toInt() and 0xff) shl (8 * index))
            }
            return result
        }

        fun signed16(): Int = unsigned(2).toShort().toInt()
    }
}

class RecordAssembler(private val windowMillis: Long = 2_000) {
    private var pending: BikeTelemetry? = null
    private var firstAt = 0L

    fun append(fragment: BikeFragment, receivedAt: Long): BikeTelemetry? {
        if (receivedAt - firstAt !in 0..windowMillis) clear()
        val previous = pending
        val merged = previous?.merge(fragment.telemetry) ?: fragment.telemetry
        if (!fragment.moreData) {
            clear()
            return merged
        }
        if (previous == null) firstAt = receivedAt
        pending = merged
        return null
    }

    fun clear() {
        pending = null
    }
}
