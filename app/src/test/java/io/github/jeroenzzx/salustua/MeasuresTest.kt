package io.github.jeroenzzx.salustua

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class MeasuresTest {
    private val start = 1_798_000_000_000

    private fun ride(seconds: Int, tenths: (Int) -> Int) = Workout(
        Sport.BIKE, start, start + seconds * 1_000L, speed = List(seconds + 1) { Reading(start + it * 1_000L, tenths(it)) },
    )

    @Test
    fun `distance of an exercise bike comes from its speed`() {
        assertEquals(10_000, ride(1_200) { 300 }.metres) // 20 minutes at 30 km/h.
        assertNull(Workout(Sport.BIKE, start, start + 1_000).metres)
        assertTrue(ride(10) { 300 }.distanceIsGuess)
    }

    @Test
    fun `silence and pauses add no distance`() {
        val gap = Workout(Sport.BIKE, start, start + 60_000, speed = listOf(Reading(start, 360), Reading(start + 60_000, 360)))
        assertEquals(50, gap.metres)
        val paused = ride(100) { 360 }.copy(pauses = listOf(Pause(start + 20_000, start + 60_000)))
        assertEquals(600, paused.metres!!)
    }

    @Test
    fun `phases add up to the whole workout`() {
        val workout = ride(300) { if (it < 100) 180 else 360 }.copy(
            heartRate = listOf(Reading(start + 50_000, 100), Reading(start + 150_000, 160)),
            marks = listOf(Mark(start + 100_000, Effort.SPRINT), Mark(start + 200_000, Effort.EASY)),
        )
        val parts = workout.parts()
        assertEquals(listOf(null, Effort.SPRINT, Effort.EASY), parts.map { it.effort })
        assertEquals(listOf(100L, 100L, 100L), parts.map { it.seconds })
        assertEquals(listOf(500, 1_000, 1_000), parts.map { it.metres })
        assertEquals(listOf(100, 160, null), parts.map { it.heartRate })
        assertEquals(emptyList<Part>(), ride(10) { 0 }.parts())
    }

    @Test
    fun `a phase tapped by mistake is replaced`() {
        val workout = ride(100) { 0 }.marked(start + 10_000, Effort.EASY)
        assertEquals(workout, workout.marked(start + 20_000, Effort.EASY))
        assertEquals(
            listOf(Mark(start + 10_000, Effort.EASY), Mark(start + 32_000, Effort.FAST)),
            workout.marked(start + 30_000, Effort.SPRINT).marked(start + 32_000, Effort.FAST).marks,
        )
        assertEquals(1, workout.marked(start + 30_000, Effort.SPRINT).marked(start + 31_000, Effort.EASY).marks.size)
    }

    @Test
    fun `segments by hand`() {
        val once = ride(300) { 360 }.segmented(start + 120_000)
        assertEquals(once.marks.size, once.segmented(start + 120_300).marks.size)
        val twice = once.segmented(start + 240_000)
        assertEquals(listOf(120L, 120L, 60L), twice.parts().map { it.seconds })
        assertEquals(listOf(1_200, 1_200, 600), twice.parts().map { it.metres })
        // Right after it began a segment gets a name, and later on that begins a new one.
        assertEquals(listOf(Mark(start + 120_000, Effort.FAST)), once.marked(start + 130_000, Effort.FAST).marks)
        assertEquals(2, once.marked(start + 200_000, Effort.FAST).marks.size)
    }

    @Test
    fun `new measurements survive being stored`() {
        val workout = ride(10) { 200 + it }.copy(
            power = listOf(Reading(start + 1_000, 150)), oxygen = listOf(Reading(start + 2_000, 97)), steps = 12,
            marks = listOf(Mark(start + 3_000, Effort.FAST), Mark(start + 7_000, Effort.EASY, true), Mark(start + 8_000, null)), plan = "Tempo", rallies = "1121", felt = 3,
            sets = listOf(LiftSet(start + 4_000, "Squat, \"diep\"", 8, 62.5)),
        )
        assertEquals(workout, workoutFromJson(workout.toJson()))
    }

    @Test
    fun `phases become laps in a file`() {
        val workout = ride(100) { 360 }.copy(marks = listOf(Mark(start + 50_000, Effort.SPRINT)))
        assertEquals(2, Regex("<Lap ").findAll(workout.toTcx(guesses = true)).count())
        assertTrue("<DistanceMeters>500</DistanceMeters>" in workout.toTcx(guesses = true))
        assertFalse("<DistanceMeters>500</DistanceMeters>" in workout.toTcx(guesses = false))
    }

    @Test
    fun `turns of the pedals`() {
        val workout = Workout(Sport.BIKE, start, start + 60_000, cadence = List(61) { Reading(start + it * 1_000L, 80) })
        assertEquals(80, workout.turns())
    }

    @Test
    fun `tiles fill the gaps without overlapping`() {
        val tiles = usualTiles(Sport.BIKE, true) + Tile(Meter.CLIMB, TileSize.FULL) + Tile(Meter.PACE, TileSize.WIDE)
        for (columns in listOf(2, 4)) {
            val taken = pack(tiles, columns).flatMap { cell ->
                (0 until cell.columns).flatMap { x -> (0 until cell.rows).map { y -> cell.column + x to cell.row + y } }
            }
            assertEquals(taken.size, taken.toSet().size)
            assertTrue(taken.all { it.first in 0 until columns })
        }
        val small = listOf(TileSize.SMALL, TileSize.WIDE, TileSize.SMALL).mapIndexed { i, size -> Tile(Meter.entries[i], size) }
        assertEquals(listOf(Cell(0, 0, 1, 1), Cell(0, 1, 2, 1), Cell(1, 0, 1, 1)), pack(small, 2))
    }

    @Test
    fun `a layout survives being stored`() {
        for (sport in Sport.entries) for (wide in listOf(false, true)) {
            val tiles = usualTiles(sport, wide)
            assertEquals(tiles, tilesFrom(tiles.asText()))
            assertTrue(sport == Sport.OTHER || metersFor(sport).containsAll(tiles.map { it.meter }))
        }
        assertEquals(listOf(Tile(Meter.TIME, TileSize.WIDE)), tilesFrom("LATER:SMALL,TIME:WIDE,TIME:SMALL,,x"))
        assertEquals(listOf(2, 3, 1), listOf(1, 2, 3).moved(0, 9))
        assertEquals(listOf(1, 2), listOf(1, 2).moved(0, -1))
    }

    @Test
    fun `counting tennis and padel`() {
        assertEquals("40" to "40", score("111222", false).points)
        assertEquals("AD" to "40", score("1112221", false).points)
        assertEquals("40" to "40", score("11122212", false).points)
        assertEquals(1 to 0, score("1112221", true).games)
        assertEquals(1 to 0, score("1111", false).games)
        assertEquals(listOf(6 to 0), score("1111".repeat(6), false).sets)
        val sixAll = ("1111" + "2222").repeat(6)
        assertEquals(6 to 6, score(sixAll, true).games)
        assertEquals("6" to "6", score(sixAll + "12".repeat(6), true).points)
        assertEquals(emptyList<Pair<Int, Int>>(), score(sixAll + "12".repeat(6) + "1", true).sets)
        assertEquals(listOf(7 to 6), score(sixAll + "12".repeat(6) + "11", true).sets)
    }

    @Test
    fun `heart rate zones and load`() {
        val limits = limits(Sport.BIKE, emptyList(), 180, Heart(), start)
        assertEquals(Limits(135, 158, 180), limits)
        assertEquals(listOf(1, 2, 3, 4, 5), listOf(100, 114, 140, 150, 180).map(limits::zone))
        assertEquals(180, Profile(birthYear = 1986).highestHeartRate(2026))
        assertEquals(175, Profile(birthYear = 1986, maxHeartRate = 175).highestHeartRate(2026))
        val workout = Workout(Sport.BIKE, start, start + 600_000, heartRate = List(300) { Reading(start + it * 1_000L, 150) })
        // The last reading counts for ten seconds.
        assertArrayEquals(longArrayOf(0, 0, 0, 309, 0), workout.zones(limits))
        assertEquals(30, workout.load(limits)) // 309 s in zone 4 and 291 s without heart rate.
        assertEquals(20, workout.load(null))
    }

    @Test
    fun `weeks and what is usual`() {
        val today = LocalDate.of(2026, 12, 29) // A Tuesday.
        fun on(date: LocalDate) = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            .let { Workout(Sport.ROWING, it, it + 1_800_000) }
        val workouts = listOf(on(today), on(today.minusDays(1)), on(today.minusDays(2)), on(today.minusDays(10)))
        val weeks = weeks(workouts, today, 3, emptyMap())
        assertEquals(LocalDate.of(2026, 12, 28), weeks.last().monday)
        assertEquals(listOf(1, 1, 2), weeks.map { it.workouts })
        assertEquals(60, weeks.last().minutes)
        assertEquals(Balance(180, 15), balance(workouts, today, emptyMap()))
        assertNull(balance(workouts.take(3), today, emptyMap()))
    }

    @Test
    fun `what else the band says`() {
        fun packet(vararg bytes: Int) = ByteArray(16) { bytes.getOrElse(it) { 0 }.toByte() }
        assertEquals(83, Band.battery(packet(3, 83, 0)))
        assertNull(Band.battery(packet(0x69, 83)))
        assertEquals(0x012345, Band.steps(packet(0x73, 0x12, 1, 0x23, 0x45)))
        assertNull(Band.steps(packet(0x73, 0x0c, 80)))
        assertEquals(97, Band.oxygen(packet(0x69, 3, 0, 97)))
        assertEquals(0, Band.oxygen(packet(0x69, 3, 0, 0)))
        assertNull(Band.oxygen(packet(0x69, 3, 1, 97)))
        assertNull(Band.oxygen(packet(0x69, 1, 0, 97)))
        assertNull(Band.heartRate(packet(0x69, 3, 0, 97)))
        assertEquals("690301", Band.MEASURE_OXYGEN.toHexString().take(6))
    }

    @Test
    fun `oxygen from the history of the band`() {
        val answer = ByteArray(6 + 2 * 49)
        intArrayOf(0xbc, 0x2a, 98, 0).forEachIndexed { index, value -> answer[index] = value.toByte() }
        fun put(day: Int, ago: Int, hour: Int, low: Int, high: Int) {
            answer[6 + day * 49] = ago.toByte()
            answer[7 + day * 49 + hour * 2] = low.toByte()
            answer[8 + day * 49 + hour * 2] = high.toByte()
        }
        val now = ZonedDateTime.of(2026, 12, 29, 9, 30, 0, 0, ZoneOffset.UTC)
        put(0, 1, 23, 95, 97)
        put(1, 0, 3, 94, 97)
        assertEquals(answer.size, Band.longSize(answer))
        assertEquals(Reading(now.withHour(3).withMinute(0).toInstant().toEpochMilli(), 96), Band.oxygenHistory(answer, now))
        assertNull(Band.oxygenHistory(ByteArray(6).also { it[0] = 0xbc.toByte(); it[1] = 0x2a }, now))
        assertNull(Band.oxygenHistory(ByteArray(20), now))
    }

    @Test
    fun `a file that unpacks to too much is refused`() {
        assertEquals(10, ByteArray(10).inputStream().readAtMost(10).size)
        assertThrows(IllegalArgumentException::class.java) { ByteArray(11).inputStream().readAtMost(10) }
    }
}
