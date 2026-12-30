package io.github.jeroenzzx.salustua

import java.time.LocalDate
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What came in to make the app complete. All places and values are made up. */
class CompleteTest {
    private val day = 86_400_000L

    /** A round of about 3.1 km at sea, one point a second at [speed] metres per second, up to [noise] metres off. */
    private fun round(start: Long, speed: Double, noise: Double = 0.0, back: Boolean = false, skip: Double = 0.0, sport: Sport = Sport.RUNNING): Workout {
        val length = 2 * Math.PI * 500
        val track = (0..((length - skip) / speed).toInt()).map { second ->
            val angle = (skip + second * speed) / 500 * if (back) -1 else 1
            val radius = 500 + noise * sin(second / 7.0)
            Point(start + second * 1000L, 54.4 + radius * sin(angle) / 111_195, -3.2 + radius * cos(angle) / (111_195 * cos(Math.toRadians(54.4))))
        }
        return Workout(sport, start, track.last().at, track = track)
    }

    @Test
    fun `the same route is found, and how much faster it went`() {
        val now = round(100 * day, 3.0, noise = 6.0)
        val slower = round(90 * day, 2.8, noise = -9.0, skip = 60.0)
        val others = listOf(
            slower, round(80 * day, 3.0, back = true), round(70 * day, 6.0, sport = Sport.CYCLING),
            round(60 * day, 3.0).let { it.copy(track = it.track.map { p -> p.copy(lat = p.lat + 0.002) }) },
            round(50 * day, 3.0).let { it.cut(it.start, it.start + 600_000) },
        )
        val found = now.again(others + now)
        assertEquals(listOf(now.id, slower.id), found.map { it.workout.id })
        // The shared stretch is 2.84 km: 947 against 1015 seconds.
        assertEquals(947.0, found[0].seconds.toDouble(), 12.0)
        assertEquals(1015.0, found[1].seconds.toDouble(), 12.0)
        assertEquals(emptyList<Again>(), now.again(listOf(now)))
        assertEquals(emptyList<Again>(), now.copy(track = emptyList()).again(others))
    }

    @Test
    fun `cutting keeps what is inside and nothing else`() {
        val run = round(0, 3.0).copy(
            pauses = listOf(Pause(50_000, 120_000), Pause(890_000, 950_000)), steps = 3_000, note = "Wind",
            heartRate = List(1000) { Reading(it * 1000L, 140) },
            marks = listOf(Mark(20_000, Effort.WARMUP), Mark(300_000, Effort.FAST), Mark(1_000_000, Effort.COOLDOWN)),
        )
        val cut = run.cut(100_000, 900_000)
        assertEquals(100_000L to 900_000L, cut.start to cut.end)
        assertEquals(listOf(Pause(100_000, 120_000), Pause(890_000, 900_000)), cut.pauses)
        assertEquals(770, cut.seconds)
        assertEquals(listOf(Mark(100_000, Effort.WARMUP), Mark(300_000, Effort.FAST)), cut.marks)
        assertTrue(cut.heartRate.all { it.at in 100_000..900_000 } && cut.track.all { it.at in 100_000..900_000 })
        assertEquals("Wind", cut.note)
        assertEquals(3_000.0 * 770 / run.seconds, cut.steps!!.toDouble(), 1.0)
        assertEquals(2310.0, cut.metres!!.toDouble(), 20.0)
        assertEquals(cut, workoutFromJson(cut.toJson()))
        assertEquals(run, run.cut(run.start, run.end))
        // An old backup does not bring the whole one back next to it.
        assertEquals(emptyList<Workout>(), newOnes(listOf(cut), listOf(run)))
    }

    @Test
    fun `plates for a side`() {
        val bar = Barbell()
        assertEquals(Barbell.Load(listOf(20.0, 1.25), 62.5), bar.load(62.5))
        assertEquals(Barbell.Load(emptyList(), 20.0), bar.load(20.0))
        assertNull(bar.load(15.0))
        // What cannot be made is rounded down.
        assertEquals(Barbell.Load(listOf(20.0), 60.0), bar.load(61.0))
        // Taking the heaviest first would get stuck at 50 here.
        assertEquals(Barbell.Load(listOf(15.0, 15.0), 80.0), Barbell(20.0, listOf(20.0, 15.0)).load(80.0))
        assertEquals(Barbell.Load(emptyList(), 20.0), Barbell(20.0, emptyList()).load(100.0))
        assertEquals(bar, Barbell.from(bar.asText()))
        assertEquals(Barbell(), Barbell.from("x;y"))
        assertEquals(Barbell(10.0, emptyList()), Barbell.from("10.0;"))
        assertEquals(990.0, bar.load(990.0)!!.kg, 0.0)
    }

    @Test
    fun `warming up goes from light to nearly as heavy`() {
        assertEquals(listOf(10 to 20.0, 8 to 40.0, 5 to 60.0, 3 to 80.0), warmups(100.0, Barbell()))
        assertEquals(listOf(8 to 20.0), warmups(25.0, Barbell()))
        assertEquals(emptyList<Any>(), warmups(20.0, Barbell()))
        assertEquals(listOf(8 to 4.0, 5 to 7.0, 3 to 9.0), warmups(12.0, null))
        assertEquals(emptyList<Any>(), warmups(0.0, null))
        for (kg in 1..300) for (bar in listOf(null, Barbell())) {
            val sets = warmups(kg.toDouble(), bar).map { it.second }
            assertEquals(sets.sorted(), sets)
            assertTrue(sets.all { it < kg })
        }
    }

    @Test
    fun `a warming up counts for nothing else`() {
        val warm = LiftSet(1_000, "Squat", 8, 100.0, warmup = true)
        val real = LiftSet(2_000, "Squat", 8, 80.0)
        val workout = Workout(Sport.STRENGTH, 0, 10_000, sets = listOf(warm, real))
        val routine = Routine("A", listOf(Goal("Squat", 2, 8, 80.0, rest = 60)))
        assertEquals(2, routine.left(listOf(warm)).size)
        assertEquals(1, routine.left(workout.sets).size)
        assertEquals(0, routine.restAfter(listOf(warm), 90))
        assertEquals(60, routine.restAfter(workout.sets, 90))
        assertEquals(640.0, workout.lifted(), 0.0)
        assertEquals(listOf(real), listOf(workout).lastSets("Squat"))
        assertEquals(80 * (1 + 8 / 30.0), bests(listOf(workout), Sport.STRENGTH).single { it.feat == Feat.LIFTED }.value, 0.01)
        assertEquals(workout, workoutFromJson(workout.toJson()))
    }

    @Test
    fun `too fast and too slow, on foot and on wheels`() {
        val run = PaceGuard(true, 360, 20)
        assertEquals(listOf(1, 0, 0, 0, -1), listOf(339, 340, 360, 380, 381).map { run.side(Sport.RUNNING, it) })
        val ride = PaceGuard(true, 25, 3)
        assertEquals(listOf(-1, 0, 0, 1), listOf(219, 220, 280, 281).map { ride.side(Sport.CYCLING, it) })
        assertEquals(run, PaceGuard.from(run.asText(), Sport.RUNNING))
        assertEquals(PaceGuard(), PaceGuard.from("true;25;3", Sport.RUNNING))
        assertEquals(PaceGuard(), PaceGuard.from(null, Sport.BIKE))
        assertEquals(PaceGuard(true, 335, 20), PaceGuard.usual(listOf(round(0, 3.0)), Sport.RUNNING))
        assertEquals(PaceGuard(true, 25, 3), PaceGuard.usual(emptyList(), Sport.BIKE))
        assertEquals(333.0, round(0, 3.0).speedNow(round(0, 3.0).end)!!.toDouble(), 3.0)
        assertNull(round(0, 3.0).speedNow(day))
    }

    @Test
    fun `fitness builds up slowly and goes slowly, fatigue does both fast`() {
        val today = LocalDate.of(2026, 6, 30)
        // An hour every other day, without heart rate: a load of 120.
        val noon = today.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val workouts = (28..128 step 2).map { Workout(Sport.RUNNING, noon - it * day, noon - it * day + 3_600_000) }
        val forms = forms(workouts, today, emptyMap())
        assertEquals(129, forms.size)
        assertEquals(today, forms.last().day)
        val top = forms[100]
        assertEquals(55.0, top.fitness, 3.0)
        assertEquals(64.0, top.fatigue, 6.0)
        // Four weeks later.
        assertEquals(top.fitness * 0.51, forms.last().fitness, 1.0)
        assertTrue(forms.last().fatigue < 2)
        assertEquals(emptyList<Form>(), forms(emptyList(), today, emptyMap()))
    }
}
