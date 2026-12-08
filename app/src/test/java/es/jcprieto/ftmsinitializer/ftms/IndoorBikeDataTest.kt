package es.jcprieto.ftmsinitializer.ftms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndoorBikeDataTest {
    @Test
    fun firstDocumentFixtureCombinesWithExactValues() {
        val record = combine("75 00 90 00 2B 2C 00 00 00 C6 00", "00 0B 7A 0A AA 00 00 00 00 9A 27 06")
        assertEquals(BikeTelemetry(speed = 26.82, cadence = 72.0, distanceMeters = 11307, resistance = 0.0,
            power = 198, energy = ExpendedEnergy(170, 0, 0), heartRate = 154, elapsedSeconds = 1575), record)
    }

    @Test
    fun secondDocumentFixtureCombinesWithExactValues() {
        val record = combine("75 00 C4 00 76 2C 00 00 00 37 01", "00 0B 54 0E AB 00 00 00 00 BA 2F 06")
        assertEquals(BikeTelemetry(speed = 36.68, cadence = 98.0, distanceMeters = 11382, resistance = 0.0,
            power = 311, energy = ExpendedEnergy(171, 0, 0), heartRate = 186, elapsedSeconds = 1583), record)
    }

    @Test
    fun singlePacketDecodesEveryFieldInOrder() {
        val frame = hex("FE 1F 00 00 64 00 03 00 04 00 34 12 01 FF FF 85 FF 9C FF 01 00 02 00 03 04 05 06 00 07 00")
        assertEquals(
            BikeTelemetry(speed = 0.0, averageSpeed = 1.0, cadence = 1.5, averageCadence = 2.0,
                distanceMeters = 0x11234, resistance = -0.1, power = -123, averagePower = -100,
                energy = ExpendedEnergy(1, 2, 3), heartRate = 4, metabolicEquivalent = 0.5,
                elapsedSeconds = 6, remainingSeconds = 7),
            RecordAssembler().append(checkNotNull(IndoorBikeDataParser.parse(frame)), 0),
        )
    }

    @Test
    fun absentIsDistinctFromZeroAndReservedOrTruncatedRecordsAreRejected() {
        val frame = hex("44 00 00 00 00 00 00 00")
        assertEquals(BikeTelemetry(speed = 0.0, cadence = 0.0, power = 0),
            IndoorBikeDataParser.parse(frame)?.telemetry)
        frame.indices.forEach { assertNull(IndoorBikeDataParser.parse(frame.copyOf(it))) }
        assertNull(IndoorBikeDataParser.parse(hex("00 20 00 00")))
        assertNull(IndoorBikeDataParser.parse(hex("00 00 00 00 FF")))
    }

    @Test
    fun duplicatesUseLastPresentValueWithoutExtendingWindow() {
        val assembler = RecordAssembler()
        assertNull(assembler.append(parse("05 00 02 00"), 0))
        assertNull(assembler.append(parse("05 00 04 00"), 500))
        assertNull(assembler.append(parse("41 00 2A 00"), 900))
        assertEquals(BikeTelemetry(speed = 1.0, cadence = 2.0, power = 42),
            assembler.append(parse("00 00 64 00"), 1900))
        assertEquals(BikeTelemetry(speed = 1.0), assembler.append(parse("00 00 64 00"), 1950))
    }

    @Test
    fun expiredReversedOrClearedFragmentsAreNotMixed() {
        val assembler = RecordAssembler()
        val open = parse("05 00 02 00")
        val end = parse("00 00 64 00")
        assertNull(assembler.append(open, 100))
        assertNull(assembler.append(open, 2000))
        assertEquals(BikeTelemetry(speed = 1.0), assembler.append(end, 2101))
        assertNull(assembler.append(open, 3000))
        assertEquals(BikeTelemetry(speed = 1.0), assembler.append(end, 2900))
        assertNull(assembler.append(open, 3100))
        assembler.clear()
        assertEquals(BikeTelemetry(speed = 1.0), assembler.append(end, 3200))
    }

    @Test
    fun controlPointRejectsTruncationUnrelatedOpcodesAndUnknownFormat() {
        assertTrue(ControlCommand.RequestControl.encode().contentEquals(hex("00")))
        assertTrue(ControlCommand.Start.encode().contentEquals(hex("07")))
        listOf("80 07", "80 00 01", "08 07 01", "80 07 01 00").forEach {
            assertNull(ControlPointCodec.resultFor(hex(it), ControlCommand.Start))
        }
        assertEquals(1, ControlPointCodec.resultFor(hex("80 07 01"), ControlCommand.Start))
    }

    private fun combine(first: String, second: String): BikeTelemetry? {
        val assembler = RecordAssembler()
        assertNull(assembler.append(parse(first), 0))
        return assembler.append(parse(second), 800)
    }

    private fun parse(value: String) = checkNotNull(IndoorBikeDataParser.parse(hex(value)))
}

internal fun hex(value: String) = value.split(" ").map { it.toInt(16).toByte() }.toByteArray()
