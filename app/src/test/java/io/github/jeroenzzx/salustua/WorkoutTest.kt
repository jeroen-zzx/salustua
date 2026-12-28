package io.github.jeroenzzx.salustua

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutTest {
    private val start = 1_798_000_000_000
    private val profile = Profile(weightKg = 80.0, birthYear = 1986, sex = Sex.MALE, forceKg = mapOf(5 to 20.387))
    private val row = Workout(Sport.ROWING, start, start + 1_200_000)

    @Test
    fun `rowing power and distance`() {
        // 200 N over 1.2 m, 480 times in 20 minutes.
        val rowing = row(5, 480, 1_200, profile)
        assertEquals(96, rowing.watts)
        assertEquals(3898.0, rowing.metres.toDouble(), 2.0)
        assertEquals(0, row(5, 0, 1_200, profile).metres)
        assertEquals(0, row(5, 10, 0, profile).watts)
    }

    @Test
    fun `an unmeasured level uses the guess`() {
        assertEquals(20.387, profile.force(5), 0.0)
        assertEquals(Profile.guessedForce(6), profile.force(6), 0.0)
    }

    @Test
    fun `calories by heart rate`() {
        val workout = Workout(Sport.BIKE, start, start + 3_600_000, heartRate = listOf(Reading(start, 140)))
        // (-55.0969 + 88.326 + 15.904 + 8.068) / 4.184 * 60 with an age of 40.
        assertEquals(820.0, calories(workout, profile)!!.toDouble(), 2.0)
        assertNull(calories(workout, Profile()))
        // A heart rate this low would give less than lying still.
        assertEquals(80, calories(workout.copy(heartRate = listOf(Reading(start, 40))), profile))
    }

    @Test
    fun `calories by rowing power without heart rate`() {
        val workout = row.calculated(profile, 5 to 480)
        assertEquals(137.0, workout.kcal!!.toDouble(), 1.0) // 110 for the work and 27 for being alive.
        assertNull(Workout(Sport.BIKE, start, start + 1_000).calculated(profile).kcal)
    }

    @Test
    fun `pauses do not count`() {
        assertEquals(900, row.copy(pauses = listOf(Pause(start + 1_000, start + 301_000))).seconds)
        val live = Live(row.copy(end = start), pausedAt = start + 10_000)
        assertEquals(10, live.until(start + 60_000).seconds)
    }

    @Test
    fun `a workout survives being stored`() {
        val workout = row.copy(
            pauses = listOf(Pause(start + 1, start + 2)),
            heartRate = listOf(Reading(start + 1_000, 90), Reading(start + 2_000, 91)),
            cadence = listOf(Reading(start + 1_500, 60)),
            inHealth = true,
        ).calculated(profile, 5 to 480)
        assertEquals(workout, workoutFromJson(workout.toJson()))
        assertEquals(row, workoutFromJson(row.toJson()))
    }

    @Test
    fun `the export has every reading, in order`() {
        val tcx = row.copy(heartRate = listOf(Reading(start + 5_000, 90)), cadence = listOf(Reading(start + 5_400, 60)))
            .calculated(profile, 5 to 480).toTcx(withDistance = false)
        assertTrue("<HeartRateBpm><Value>90</Value></HeartRateBpm><Cadence>60</Cadence>" in tcx)
        assertTrue("<DistanceMeters>0</DistanceMeters>" in tcx)
        assertEquals(3, Regex("<Trackpoint>").findAll(tcx).count())
    }
}
