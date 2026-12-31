package io.github.jeroenzzx.salustua

import java.time.LocalDate
import java.time.ZoneId
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Counting, challenges and progress. All values are made up. */
class MovesTest {
    private val today = LocalDate.of(2026, 12, 30)

    private fun at(day: LocalDate, hour: Int = 9) = day.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Heights of the body every 20 ms, as accelerations with noise and a sensor that is a little off. */
    private fun count(heights: List<Double>, noise: Double = 0.4, off: Double = 0.06): Int {
        val random = Random(4)
        val counter = PullUps()
        return (1 until heights.size - 1).count {
            val up = (heights[it + 1] - 2 * heights[it] + heights[it - 1]) / (0.02 * 0.02)
            counter.feed(1_000L + it * 20L, up + noise * random.nextGaussian() + off)
        }
    }

    private fun move(from: Double, to: Double, seconds: Double) =
        List((seconds * 50).toInt()) { from + (to - from) * (1 - cos(PI * it / (seconds * 50))) / 2 }

    private fun still(height: Double, seconds: Double) = List((seconds * 50).toInt()) { height }

    @Test
    fun `pull-ups are counted at any pace, and walking is not`() {
        for ((up, hold, down, rest) in listOf(listOf(0.8, 0.1, 0.9, 0.2), listOf(1.2, 0.3, 1.5, 0.8), listOf(1.8, 0.5, 2.0, 2.5), listOf(0.6, 0.0, 0.6, 0.0))) {
            val one = move(0.0, 0.45, up) + still(0.45, hold) + move(0.45, 0.0, down) + still(0.0, rest)
            assertEquals("up in $up s", 8, count(still(0.0, 3.0) + List(8) { one }.flatten() + still(0.0, 3.0)))
        }
        assertEquals(0, count(List(3_000) { 0.035 * sin(2 * PI * 1.9 * it / 50) }))
        assertEquals(0, count(still(0.0, 60.0)))
    }

    @Test
    fun `sit-ups are counted whichever way the phone is held`() {
        for (side in listOf(1f, -1f)) for (across in listOf(false, true)) {
            val counter = SitUps()
            val angles = List(5) { move(12.0, 80.0, 1.0) + move(80.0, 12.0, 1.0) }.flatten() + move(12.0, 38.0, 1.0) + move(38.0, 12.0, 1.0)
            assertEquals(5, angles.count { angle ->
                val along = (9.81 * sin(Math.toRadians(angle))).toFloat()
                val out = (9.81 * cos(Math.toRadians(angle))).toFloat() * side
                if (across) counter.feed(along, 0f, out) else counter.feed(0f, along, out)
            })
        }
    }

    @Test
    fun `names of the same exercise are recognised`() {
        for (name in listOf("Push-ups", "push up", "Opdrukken", "PUSHUPS", "Press-up")) assertEquals(Move.PUSHUP, Move.of(name))
        assertEquals(Move.PULLUP, Move.of("Optrekken"))
        assertEquals(Move.SITUP, Move.of("Sit ups"))
        assertNull(Move.of("Bankdrukken"))
        assertNull(Move.of(""))
    }

    @Test
    fun `a challenge has rest between the days and a test every month`() {
        for (length in Challenge.LENGTHS) {
            val days = Challenge.days(length)
            assertEquals(length, days.size)
            assertEquals(DayKind.TEST, days.first())
            assertEquals(DayKind.TEST, days.last())
            assertEquals(length / 30 + 1, days.count { it == DayKind.TEST })
            assertTrue(days.zipWithNext().all { (a, b) -> a == DayKind.REST || b == DayKind.REST })
        }
    }

    private fun session(challenge: Challenge, day: LocalDate, index: Int, kind: DayKind, asked: List<Int>, done: List<Int>, hour: Int = 9): Workout {
        val start = at(day, hour)
        return Workout(
            Sport.STRENGTH, start, start + 900_000, drills = listOf(Drill(start, challenge.move, asked, kind, challenge.id, index)),
            sets = done.mapIndexed { set, reps -> LiftSet(start + (set + 1) * 60_000L, "Push-ups", reps, 0.0) },
        )
    }

    @Test
    fun `the days go by the last test and grow from week to week`() {
        val challenge = Challenge(1, Move.PUSHUP, 60)
        val first = Standing(challenge, emptyList())
        assertEquals(0, first.next)
        assertEquals(today, first.due(today))
        assertEquals(emptyList<Int>(), first.sets(2))

        val test = session(challenge, today, 0, DayKind.TEST, listOf(0), listOf(20))
        val begun = Standing(challenge, listOf(test))
        assertEquals(mapOf(0 to 20), begun.tests)
        assertEquals(2, begun.next)
        assertEquals(today.plusDays(2), begun.due(today))
        assertEquals(listOf(12, 14, 10, 10, 10), begun.sets(2))
        assertEquals(listOf(8, 8, 8, 8, 8), begun.sets(4))
        assertEquals(listOf(14, 16, 12, 12, 12), begun.sets(6))
        val totals = listOf(2, 9, 16).map { begun.sets(it).sum() }
        assertEquals(totals.sorted().distinct(), totals)
        // The fourth week is lighter than the first.
        assertTrue(begun.sets(23).sum() < totals.first())
        // A day that was skipped waits.
        assertEquals(today.plusDays(9), begun.due(today.plusDays(9)))

        val again = Standing(challenge, listOf(test, session(challenge, today.plusDays(29), 29, DayKind.TEST, listOf(0), listOf(30))))
        assertEquals(listOf(18, 21, 15, 15, 15), again.sets(32))
    }

    @Test
    fun `whoever can do few still grows`() {
        assertEquals(listOf(1, 1, 1), Standing.share(DayKind.NORMAL, 1.0))
        assertEquals(8, Standing.share(DayKind.NORMAL, 3.0).sum())
        assertEquals(9, Standing.share(DayKind.NORMAL, 3.0 * 1.12).sum())
        assertTrue(Standing.share(DayKind.FULL, 3.0).all { it in 1..3 })
    }

    @Test
    fun `stopping early, correcting, deleting and repeating a week count at once`() {
        val challenge = Challenge(1, Move.PUSHUP, 30)
        val test = session(challenge, today, 0, DayKind.TEST, listOf(0), listOf(20))
        val asked = listOf(12, 14, 10, 10, 10)
        val day = session(challenge, today.plusDays(2), 2, DayKind.NORMAL, asked, listOf(12, 14))
        assertEquals(2, Standing(challenge, listOf(test, day)).next)
        val whole = session(challenge, today.plusDays(2), 2, DayKind.NORMAL, asked, listOf(12, 14, 10))
        val standing = Standing(challenge, listOf(whole, test))
        assertEquals(4, standing.next)
        assertEquals(today.plusDays(4), standing.due(today.plusDays(2)))
        assertEquals(2, standing.weekStart(4))
        assertEquals(9, standing.weekStart(13))
        assertNull(standing.weekStart(0))
        // Corrected to more in the test.
        assertEquals(25, Standing(challenge, listOf(test.copy(sets = test.sets.map { it.copy(reps = 25) }))).tests[0])
        assertEquals(0, Standing(challenge, listOf(whole)).next)
        val repeated = challenge.copy(repeats = listOf(Repeat(2, at(today.plusDays(3)))))
        assertEquals(2, Standing(repeated, listOf(test, whole)).next)
        assertEquals(listOf(repeated), challengesFrom(listOf(repeated).asText()))
        assertEquals(emptyList<Challenge>(), challengesFrom("nonsense"))
        assertEquals(whole, workoutFromJson(whole.toJson()))
    }

    @Test
    fun `an open goal is ready when the number is reached`() {
        val drill = Drill(100, Move.PUSHUP, listOf(50))
        val sets = listOf(LiftSet(50, "Push-ups", 40, 0.0), LiftSet(200, "Opdrukken", 30, 0.0), LiftSet(300, "Squat", 30, 0.0), LiftSet(400, "Push-ups", 20, 0.0))
        val workout = Workout(Sport.STRENGTH, 0, 1_000, sets = sets, drills = listOf(drill))
        assertEquals(listOf(30, 20), workout.setsOf(drill).map { it.reps })
        assertTrue(drill.ready(workout.setsOf(drill)))
        assertTrue(!drill.ready(workout.setsOf(drill).take(1)))
    }

    @Test
    fun `progress over every span`() {
        fun pushups(ago: Long, vararg reps: Int) = at(today.minusDays(ago)).let { start ->
            Workout(Sport.STRENGTH, start, start + 600_000, sets = reps.mapIndexed { i, count -> LiftSet(start + i, if (ago > 20) "Opdrukken" else "Push-ups", count, 0.0) })
        }
        fun run(ago: Long, metres: Int, minutes: Int) = at(today.minusDays(ago)).let { Workout(Sport.RUNNING, it, it + minutes * 60_000L, givenMetres = metres) }
        val all = listOf(pushups(0, 20, 15), pushups(3, 18), pushups(9, 16), pushups(100, 10, 10), pushups(1000, 5), run(1, 5_000, 25), run(40, 10_000, 60))
        val subject = Subject(Sport.STRENGTH, "Push-ups")
        fun trend(measure: Measure, span: Span, of: Subject = subject) = of.trend(measure, span, all, emptyMap(), today)
        val week = trend(Measure.REPS, Span.WEEK)
        assertEquals(listOf(0, 0, 0, 18, 0, 0, 35), week.parts)
        assertEquals(53 to 16, week.all to week.before)
        assertEquals(20, trend(Measure.BEST_SET, Span.MONTH).all)
        assertEquals(94, trend(Measure.REPS, Span.THREE_YEARS).all)
        assertEquals(89, trend(Measure.REPS, Span.YEAR).all)
        for (span in Span.entries) {
            val some = trend(Measure.REPS, span)
            assertEquals(span.parts, some.parts.size)
            assertEquals(some.all, some.parts.sumOf { it ?: 0 })
        }
        val running = Subject(Sport.RUNNING)
        assertEquals(300, trend(Measure.PACE, Span.WEEK, running).all)
        assertNull(trend(Measure.PACE, Span.WEEK, running).before)
        assertEquals(340, trend(Measure.PACE, Span.QUARTER, running).all)
        assertEquals(15_000, trend(Measure.DISTANCE, Span.HALF, running).all)
        assertEquals(7, trend(Measure.WORKOUTS, Span.THREE_YEARS, Subject()).all)
        assertEquals(listOf("Push-ups"), exercises(all))
    }

    @Test
    fun `every kilometre has its time, also when it is reached by rounding`() {
        val random = Random(9)
        var silent = 0
        var said = 0
        repeat(40) { nth ->
            val pace = 2.6 + nth * 0.02
            val turns = Turns()
            var lat = 54.0
            val track = mutableListOf(Point(0, lat, -3.0))
            for (second in 1..2_600) {
                lat += pace / 111_195
                val point = Point(second * 1000L, lat + random.nextGaussian() * 0.3 / 111_195, -3.0)
                if (acceptable(track.last(), point, 5f)) track += point
                val run = Workout(Sport.RUNNING, 0, second * 1000L, track = track.toList())
                val metres = run.metres ?: 0
                if (metres % 1000 > 20) continue
                val count = turns.due(Every(1000), metres, second.toLong()) ?: continue
                said++
                if (run.covered().last() < count * 1000) silent++
                assertNotNull("kilometre $count at $pace m/s", run.lastStretch(count * 1000, 1000))
            }
        }
        println("Reached by rounding: $silent of $said")
        assertTrue(silent > 0)
    }
}
