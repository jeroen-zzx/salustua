package io.github.jeroenzzx.salustua

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProtocolsTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun `band packets are 16 bytes and end with their sum`() {
        assertArrayEquals(bytes(0x1e, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x1f), Band.START)
        assertEquals(0x01.toByte(), Band.packet(0xff, 0x02)[15])
    }

    @Test
    fun `band heart rate comes only from the live message`() {
        assertEquals(172, Band.heartRate(Band.packet(0x1e, 172)))
        assertNull(Band.heartRate(Band.packet(0x1e, 0)))
        assertNull(Band.heartRate(Band.packet(0x03, 80)))
        assertNull(Band.heartRate(ByteArray(0)))
    }

    @Test
    fun `standard heart rate in one or two bytes`() {
        assertEquals(150, StandardHeartRate.heartRate(bytes(0x00, 150)))
        assertEquals(260, StandardHeartRate.heartRate(bytes(0x01, 4, 1)))
        assertNull(StandardHeartRate.heartRate(bytes(0x01, 4)))
    }

    @Test
    fun `cranks are found with and without a wheel in front`() {
        assertEquals(CyclingSensor.Crank(5, 1024), CyclingSensor.crank(bytes(2, 5, 0, 0, 4)))
        assertEquals(CyclingSensor.Crank(5, 1024), CyclingSensor.crank(bytes(3, 9, 9, 9, 9, 9, 9, 5, 0, 0, 4)))
        assertNull(CyclingSensor.crank(bytes(1, 9, 9, 9, 9, 9, 9)))
        assertNull(CyclingSensor.crank(bytes(2, 5, 0)))
    }

    @Test
    fun `exercise bike with speed, cadence and power`() {
        assertEquals(
            ExerciseBike.Data(speed = 25.0, cadence = 80, power = 120),
            ExerciseBike.data(bytes(0x44, 0, 0xc4, 0x09, 160, 0, 120, 0)),
        )
    }

    @Test
    fun `exercise bike fields shift with the flags`() {
        // No speed, but average speed, cadence, average cadence, distance, resistance, power and heart rate.
        val packet = bytes(0x7f, 0x02, 1, 1, 121, 0, 2, 2, 0x10, 0x27, 0, 5, 0, 0xff, 0xff, 99)
        assertEquals(
            ExerciseBike.Data(cadence = 60, distance = 10_000, resistance = 5, power = -1),
            ExerciseBike.data(packet),
        )
    }

    @Test
    fun `a cut off exercise bike packet is ignored`() {
        assertNull(ExerciseBike.data(bytes(0x44, 0, 0xc4, 0x09, 160)))
        assertNull(ExerciseBike.data(bytes(0x44)))
    }

    @Test
    fun `cadence, also when both counters start over`() {
        val meter = CadenceMeter()
        assertNull(meter.update(CyclingSensor.Crank(65535, 65000), 0))
        // Two turns in 1536/1024 second.
        assertEquals(80, meter.update(CyclingSensor.Crank(1, (65000 + 1536) and 0xffff), 1_500))
    }

    @Test
    fun `standing still becomes zero after three seconds`() {
        val meter = CadenceMeter()
        meter.update(CyclingSensor.Crank(10, 0), 0)
        assertEquals(60, meter.update(CyclingSensor.Crank(11, 1024), 1_000))
        assertNull(meter.update(CyclingSensor.Crank(11, 1024), 2_000))
        assertEquals(0, meter.update(CyclingSensor.Crank(11, 1024), 4_500))
    }

    @Test
    fun `the longest gap includes the start and the end`() {
        val readings = listOf(Reading(5_000, 100), Reading(6_000, 110))
        assertEquals(Stats(2, 105, 14), stats(readings, 0, 20_000))
        assertNull(stats(emptyList(), 0, 20_000))
    }
}
