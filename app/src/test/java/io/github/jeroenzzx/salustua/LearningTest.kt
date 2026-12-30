package io.github.jeroenzzx.salustua

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningTest {
    private val now = 1_798_000_000_000
    private val minute = 60_000L

    /** A run of [minutes], some [days] ago, with a steady heart rate. */
    private fun run(beats: Int, felt: Int? = null, days: Int = 1, minutes: Int = 40, sport: Sport = Sport.RUNNING): Workout {
        val start = now - days * DAY
        return Workout(sport, start, start + minutes * minute, heartRate = List(minutes * 12) { Reading(start + it * 5_000L, beats) }, felt = felt)
    }

    private fun learned(workouts: List<Workout>, heart: Heart = Heart()) = limits(Sport.RUNNING, workouts, 180, heart, now)

    @Test
    fun `someone who runs easily at a high heart rate gets higher limits`() {
        assertEquals(Limits(135, 158, 180), learned(emptyList()))
        val once = learned(listOf(run(152, felt = 1)))
        assertTrue(once.low in 139..146)
        val often = learned(List(6) { run(152, felt = 1, days = it * 3 + 1) })
        assertTrue("$often", often.low in 147..153 && often.high in 158..170)
        assertEquals(Effort.EASY, often.effort(130))
        assertEquals(6, often.lessons)
    }

    @Test
    fun `hard at a lower heart rate brings them down`() {
        val limits = learned(List(6) { run(142, felt = 4, days = it + 1) })
        assertTrue("$limits", limits.high in 142..146 && limits.low < limits.high)
    }

    @Test
    fun `intervals are hard because of the hard parts`() {
        val run = run(140, felt = 3)
        val intervals = run.copy(heartRate = run.heartRate.mapIndexed { index, it -> if (index % 60 < 20) it.copy(value = 168) else it })
        assertEquals(168, intervals.lessons.single().beats)
        assertTrue(learned(List(6) { intervals }).high in 155..168)
    }

    @Test
    fun `other sports, old workouts and switching it off change nothing`() {
        val usual = learned(emptyList())
        assertEquals(usual, learned(listOf(run(152, felt = 1, sport = Sport.BIKE), run(152, felt = 1, days = 200))))
        assertEquals(usual, learned(listOf(run(152, felt = 1)), Heart(learn = false)))
        assertEquals(Limits(140, 165, 180), learned(listOf(run(120, felt = 4)), Heart(140, 165, since = now)))
    }

    @Test
    fun `phases chosen by hand teach and guessed ones do not`() {
        val run = run(170)
        val byHand = run.copy(marks = listOf(Mark(run.start, Effort.EASY)))
        assertEquals(listOf(Lesson(Effort.EASY, 170, 40.0)), byHand.lessons)
        assertEquals(emptyList<Lesson>(), run.copy(marks = listOf(Mark(run.start, Effort.EASY, guessed = true))).lessons)
    }

    @Test
    fun `an even run without a rising heart rate was not hard`() {
        fun outside(second: Int) = run(172).let { run ->
            run.copy(
                track = List(480) { Point(run.start + it * 5_000L, 52.0 + it * 0.00013, 5.0) },
                heartRate = run.heartRate.mapIndexed { index, reading -> if (index < 270) reading else reading.copy(value = second) },
            )
        }
        assertTrue(outside(173).lessons.single().heldSteady)
        assertEquals(emptyList<Lesson>(), outside(190).lessons)
        val limits = learned(List(5) { outside(173) })
        assertTrue("$limits", limits.high in 168..175)
        assertEquals(135, limits.low)
    }

    @Test
    fun `the highest heart rate rises with two workouts and not with one`() {
        val profile = Profile(maxHeartRate = 185)
        assertEquals(185, highest(profile, listOf(run(191)), now))
        assertEquals(190, highest(profile, listOf(run(191), run(190, days = 3)), now))
        assertNull(highest(Profile(), listOf(run(191), run(190)), now))
        // One jump to 220 is not half a minute.
        assertEquals(150, heldFor(List(60) { Reading(it * 1_000L, if (it == 30) 220 else 150) }, 30_000))
        assertEquals(160, heldFor(List(60) { Reading(it * 1_000L, if (it < 20) 140 else 160) }, 30_000))
        assertNull(heldFor(List(10) { Reading(it * 1_000L, 150) }, 30_000))
    }

    @Test
    fun `a phase is suggested when the heart rate is clear`() {
        val limits = Limits(143, 167, 190)
        val run = run(172)
        val at = run.start + 10 * minute
        val soFar = run.copy(heartRate = run.heartRate.filter { it.at <= at })
        assertEquals(Effort.FAST, soFar.suggestion(at, limits))
        assertNull(soFar.copy(marks = listOf(Mark(run.start, Effort.FAST))).suggestion(at, limits))
        assertNull(soFar.suggestion(at + 60_000, limits))
        val easy = run(120).let { it.copy(heartRate = it.heartRate.filter { reading -> reading.at <= at }) }
        assertNull(easy.copy(marks = listOf(Mark(run.start, Effort.WARMUP))).suggestion(at, limits))
    }

    @Test
    fun `phases from the heart rate afterwards`() {
        val run = run(120)
        val beats = run.heartRate.map { it.copy(value = when ((it.at - run.start) / minute) { in 0..4 -> 120; in 5..14 -> 175; in 15..24 -> 155; else -> 118 }) }
        // A quarter of a minute too high in between is no phase.
        val marks = run.copy(heartRate = beats.mapIndexed { i, it -> if (i in 24..26) it.copy(value = 180) else it }).suggestedMarks(Limits(143, 167, 190))
        assertEquals(listOf(Effort.WARMUP, Effort.FAST, Effort.STEADY, Effort.COOLDOWN), marks.map { it.effort })
        assertEquals(listOf(0L, 5, 15, 25), marks.map { (it.at - run.start) / minute })
        assertTrue(marks.all { it.guessed })
        val changed = run.copy(marks = marks).withEffort(marks[2].at, Effort.EASY)
        assertEquals(Mark(marks[2].at, Effort.EASY), changed.marks[2])
        assertEquals(4, changed.marks.size)
    }

    @Test
    fun `settings survive being stored`() {
        assertEquals(Heart(150, 172, false, 12), Heart.from(Heart(150, 172, false, 12).asText()))
        assertEquals(Heart(), Heart.from(Heart().asText()))
        assertEquals(Heart(), Heart.from("9999;x"))
        val plans = listOf(
            Plan.intervals("A \"b\"", Sport.RUNNING),
            Plan("C", Sport.BIKE, listOf(Block(listOf(Step(Effort.FAST, metres = 400), Step(Effort.EASY)), 3))),
        )
        assertEquals(plans, plansFrom(plans.asText()))
        assertEquals(emptyList<Plan>(), plansFrom("{"))
        assertEquals(Plan.intervals("X", Sport.BIKE, 0, 30, 15, 10, 3), Plan.fromOldTimer("X", Sport.BIKE, "0;30;15;10;3"))
        assertNull(Plan.fromOldTimer("X", Sport.BIKE, "a;b"))
        val routines = listOf(Routine("Benen", listOf(Goal("Squat", 3, 8, 62.5, 120, true), Goal("Row", 3, 8, 40.0)), "PPL"))
        assertEquals(routines, routinesFrom(routines.asText()))
        assertEquals(emptyList<Routine>(), routinesFrom("{"))
    }

    /** A ride that goes on at 36 km/h, so ten metres a second. */
    private fun live(plan: Plan, seconds: Int, pauses: List<Pause> = emptyList(), from: Live? = null): Live {
        val speed = List(seconds + 1) { Reading(now + it * 1_000L, 360) }
        val begun = from ?: Live(Workout(Sport.BIKE, now, now)).begun(plan, now)
        return begun.copy(workout = begun.workout.copy(speed = speed, pauses = pauses))
    }

    @Test
    fun `a plan goes by time, distance or the key`() {
        val plan = Plan(
            "A", Sport.BIKE,
            listOf(Block(listOf(Step(Effort.WARMUP, 60))), Block(listOf(Step(Effort.FAST, metres = 400), Step(Effort.EASY)), 2)),
        )
        assertEquals(5, plan.turns.size)
        fun at(live: Live, second: Int) = live(plan, second, from = live).keptUp(now + second * 1_000L)
        var live = at(live(plan, 0), 59)
        assertEquals(Effort.WARMUP, live.plan!!.turn!!.step.effort)
        assertEquals(1, live.plan!!.secondsLeft(59_000))
        live = at(live, 61)
        assertEquals(Effort.FAST, live.plan!!.turn!!.step.effort)
        live = at(live, 80)
        assertEquals(Effort.FAST, live.plan!!.turn!!.step.effort)
        live = at(live, 102)
        assertEquals(Effort.EASY, live.plan!!.turn!!.step.effort)
        live = at(live, 500)
        assertEquals(Effort.EASY, live.plan!!.turn!!.step.effort)
        live = live.nextSegment(now + 500_000)
        assertEquals(Effort.FAST to 2, live.plan!!.turn!!.let { it.step.effort to it.round })
        live = live.nextSegment(now + 510_000).nextSegment(now + 520_000)
        assertNull(live.plan!!.turn)
        assertEquals(
            listOf(Effort.WARMUP, Effort.FAST, Effort.EASY, Effort.FAST, Effort.EASY, null), live.workout.marks.map { it.effort },
        )
        assertEquals("A", live.workout.plan)
        assertEquals(8, live.nextSegment(now + 530_000).copy(plan = null).nextSegment(now + 540_000).workout.marks.size)
    }

    @Test
    fun `a plan waits during a pause and being late does not add up`() {
        val plan = Plan("A", Sport.BIKE, listOf(Block(listOf(Step(Effort.FAST, 30), Step(Effort.EASY, 30)), 3)))
        val paused = live(plan, 0, listOf(Pause(now + 10_000, now + 60_000)))
        assertEquals(Effort.FAST, paused.keptUp(now + 79_000).plan!!.turn!!.step.effort)
        val late = paused.keptUp(now + 82_000)
        assertEquals(Effort.EASY, late.plan!!.turn!!.step.effort)
        assertEquals(30_000L, late.plan!!.from)
        assertEquals(3, live(plan, 0).keptUp(now + 95_000).plan!!.at)
        assertNull(live(plan, 0).keptUp(now + 200_000).plan!!.turn)
    }

    @Test
    fun `the next set of a routine`() {
        val routine = Routine("A", listOf(Goal("Squat", 2, 5, 80.0), Goal("Row", 1, 8, 50.0), Goal("Squat", 1, 10, 60.0)))
        fun done(vararg names: String) = names.map { LiftSet(0, it, 5, 1.0) }
        assertEquals(80.0, routine.next(done("Squat"))!!.goal.kg, 0.0)
        assertEquals("Row", routine.next(done("Squat", "Squat"))!!.goal.exercise)
        assertEquals(60.0, routine.next(done("Squat", "Squat", "Row"))!!.goal.kg, 0.0)
        assertNull(routine.next(done("Squat", "Squat", "Row", "Squat")))
        assertEquals(100.0, LiftSet(0, "Squat", 6, 83.3333).oneTime()!!, 0.01)
        assertNull(LiftSet(0, "Pull-up", 6, 0.0).oneTime())
    }

    @Test
    fun `a superset goes back and forth and rests at the end`() {
        val day = Routine("A", listOf(Goal("Bench", 3, 8, 60.0, 90, true), Goal("Row", 2, 8, 50.0, 60), Goal("Curl", 1, 12, 10.0)))
        assertEquals(listOf("Bench", "Row", "Bench", "Row", "Bench", "Curl"), day.turns.map { it.goal.exercise })
        fun done(count: Int) = day.turns.take(count).map { LiftSet(0, it.goal.exercise, 8, 1.0) }
        // The last bench stands alone, so there is rest after it. After the very last set there is nothing to wait for.
        assertEquals(listOf(0, 0, 60, 0, 60, 90, 0), (0..6).map { day.restAfter(done(it), 120) })
        assertEquals("Curl", day.next(done(5))!!.goal.exercise)
        assertEquals(120, day.restAfter(done(2) + LiftSet(0, "Plank", 1, 0.0), 120))
    }

    @Test
    fun `the next day of a schedule`() {
        fun day(name: String, program: String) = Routine(name, listOf(Goal("Squat", 1, 1, 0.0)), program)
        val days = listOf(day("Push", "PPL"), day("Los", ""), day("Pull", "PPL"))
        assertEquals("Pull", days.after("Push")!!.name)
        assertEquals("Push", days.after("Pull")!!.name)
        assertEquals("Los", days.after("Los")!!.name)
        assertEquals("Push", days.after(null)!!.name)
        assertNull(emptyList<Routine>().after("Push"))
    }

    @Test
    fun `records`() {
        // Eleven metres every four seconds, and twice as fast in the middle.
        val start = now - DAY
        var lat = 52.0
        val track = List(600) { Point(start + it * 4_000L, (lat + if (it in 200..299) 0.0002 else 0.0001).also { new -> lat = new }, 5.0) }
        val run = Workout(Sport.RUNNING, start, start + 2_400_000, track = track)
        assertEquals(180_000.0, run.fastest(1_000)!!.toDouble(), 4_000.0)
        assertNull(run.fastest(10_000))
        val bests = bests(listOf(run, run(150)), Sport.RUNNING)
        assertEquals(listOf(1_000, 5_000), bests.filter { it.feat == Feat.TIME_OVER }.map { it.metres })
        val lift = Workout(Sport.STRENGTH, start, now, sets = listOf(LiftSet(start, "Squat", 1, 90.0), LiftSet(start, "Squat", 10, 75.0)))
        assertEquals(100.0, bests(listOf(lift), Sport.STRENGTH).single { it.feat == Feat.LIFTED }.value, 0.0)
    }

    @Test
    fun `advice after a night`() {
        val today = LocalDate.of(2026, 12, 29)
        fun days(last: Int?, resting: Int = 50) = (27 downTo 0).map {
            Day(today.minusDays(it.toLong()), sleepMinutes = if (it == 0) last else 440, restingHeartRate = if (it == 0) resting else 50)
        }
        fun go(days: List<Day>, workouts: List<Workout> = emptyList()) = advice(days, workouts, emptyMap(), today)?.go
        assertEquals(Go.FULL, go(days(430)))
        assertEquals(Go.MIDDLE, go(days(340)))
        assertEquals(Go.EASY, go(days(280)))
        assertEquals(Go.EASY, go(days(430, resting = 59)))
        assertNull(go(days(null)))
        val yesterday = today.minusDays(1).atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(Go.MIDDLE, go(days(430), listOf(Workout(Sport.RUNNING, yesterday, yesterday + 1_800_000, felt = 4))))
    }

    @Test
    fun `a night that two apps saw counts once`() {
        val day = LocalDate.of(2026, 12, 29)
        val nights = listOf(Slept("a", day, 400), Slept("b", day, 390), Slept("a", day, 30), Slept("b", day.minusDays(1), 420))
        assertEquals(mapOf(day to 430, day.minusDays(1) to 420), sleepPerDay(nights))
    }
}
