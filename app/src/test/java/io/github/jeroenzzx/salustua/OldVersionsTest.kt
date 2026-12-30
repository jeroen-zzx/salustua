package io.github.jeroenzzx.salustua

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What released versions wrote has to stay readable for good. So these texts never change: a version that stores
 * something new gets a text of its own. All values are made up.
 */
class OldVersionsTest {
    private val start = 1_700_000_000_000

    private val v01 = """{"version":1,"sport":"ROWING","start":$start,"end":1700000600000,"pauses":[60000,90000],
        "heartRate":[1000,100,2000,101],"cadence":[],"rowing":{"level":4,"strokes":250,"forceKg":16,"strokeMetres":1.2,
        "watts":83,"metres":1766},"kcal":95,"weightKg":70,"inHealth":true}"""

    private val v02 = """{"version":1,"sport":"RUNNING","start":$start,"end":1700000060000,"pauses":[],"heartRate":[],
        "cadence":[],"inHealth":false,"barometer":true,"track":[0,54.4,-3.2,12.5,4000,54.4001,-3.2,null],
        "weather":[9.5,70,12],"givenMetres":11,"imported":true}"""

    private val v03 = """{"version":1,"sport":"BIKE","start":$start,"end":1700000100000,"pauses":[],"heartRate":[1000,120],
        "cadence":[1000,80],"inHealth":false,"speed":[1000,250],"power":[1000,120],"oxygen":[5000,97],"steps":12,
        "marks":[10000,"WARMUP",30000,"SPRINT",60000,"RECOVERY"],"rallies":"1121"}"""

    private val v06 = """{"version":1,"sport":"STRENGTH","start":$start,"end":1700000100000,"pauses":[],"heartRate":[],
        "cadence":[],"inHealth":false,"marks":[10000,"STEADY",30000,"COOLDOWN"],"guessed":[30000],"felt":2,
        "sets":[5000,"Squat",8,62.5]}"""

    private val v08 = """{"version":1,"sport":"RUNNING","start":$start,"end":1700000100000,"pauses":[],"heartRate":[],
        "cadence":[],"inHealth":false,"marks":[10000,"",30000,"FAST"],"guessed":[30000],"plan":"Tempo"}"""

    private val v10 = """{"version":1,"sport":"STRENGTH","start":$start,"end":1700000100000,"pauses":[],"heartRate":[],
        "cadence":[],"inHealth":false,"note":"Good day","sets":[5000,"Squat",8,40,9000,"Squat",8,80],"warmups":[0]}"""

    private val expected = listOf(
        Workout(
            Sport.ROWING, start, start + 600_000, listOf(Pause(start + 60_000, start + 90_000)),
            listOf(Reading(start + 1_000, 100), Reading(start + 2_000, 101)),
            rowing = Rowing(4, 250, 16.0, 1.2, 83, 1766), kcal = 95, weightKg = 70.0, inHealth = true,
        ),
        Workout(
            Sport.RUNNING, start, start + 60_000, track = listOf(Point(start, 54.4, -3.2, 12.5), Point(start + 4_000, 54.4001, -3.2, null)),
            barometer = true, weather = Weather(9.5, 70, 12.0), givenMetres = 11, imported = true,
        ),
        Workout(
            Sport.BIKE, start, start + 100_000, heartRate = listOf(Reading(start + 1_000, 120)), cadence = listOf(Reading(start + 1_000, 80)),
            speed = listOf(Reading(start + 1_000, 250)), power = listOf(Reading(start + 1_000, 120)),
            oxygen = listOf(Reading(start + 5_000, 97)), steps = 12, rallies = "1121",
            marks = listOf(Mark(start + 10_000, Effort.WARMUP), Mark(start + 30_000, Effort.SPRINT), Mark(start + 60_000, Effort.RECOVERY)),
        ),
        Workout(
            Sport.STRENGTH, start, start + 100_000, felt = 2, sets = listOf(LiftSet(start + 5_000, "Squat", 8, 62.5)),
            marks = listOf(Mark(start + 10_000, Effort.STEADY), Mark(start + 30_000, Effort.COOLDOWN, true)),
        ),
        Workout(
            Sport.RUNNING, start, start + 100_000, plan = "Tempo",
            marks = listOf(Mark(start + 10_000, null), Mark(start + 30_000, Effort.FAST, true)),
        ),
        Workout(
            Sport.STRENGTH, start, start + 100_000, note = "Good day",
            sets = listOf(LiftSet(start + 5_000, "Squat", 8, 40.0, true), LiftSet(start + 9_000, "Squat", 8, 80.0)),
        ),
    )

    @Test
    fun `workouts of every version`() {
        listOf(v01, v02, v03, v06, v08, v10).zip(expected).forEach { (text, workout) ->
            assertEquals(workout, workoutFromJson(text))
            // And once more after this version has saved it.
            assertEquals(workout, workoutFromJson(workoutFromJson(text).toJson()))
        }
    }

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { output ->
        ZipOutputStream(output).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray().inputStream()

    @Test
    fun `backups of every version`() {
        val first = readImport(
            "salustua.zip",
            zip(
                "profile.json" to """{"weightKg":70,"heightCm":175,"birthYear":1990,"sex":"UNSAID","strokeMetres":1.2,"forceKg":{"3":14.5}}""",
                "workouts/$start.json" to v02,
            ),
        )
        assertEquals(Profile(70.0, 175, 1990, Sex.UNSAID, 1.2, mapOf(3 to 14.5)), first.profile)
        assertEquals(listOf(expected[1]), first.workouts)
        assertNull(first.settings)
        // From 0.6 on the settings came along.
        val settings = """{"restSeconds":120,"plan-RUNNING":"5;60;90;6;5"}"""
        val later = readImport(
            "salustua.zip",
            zip(
                "profile.json" to """{"metresPerTurn":4.3,"maxHeartRate":185,"sex":"MALE","strokeMetres":1.3,"forceKg":{}}""",
                "settings.json" to settings, "workouts/$start.json" to v06,
            ),
        )
        assertEquals(Profile(sex = Sex.MALE, strokeMetres = 1.3, metresPerTurn = 4.3, maxHeartRate = 185), later.profile)
        assertEquals(settings, later.settings)
        assertEquals(listOf(expected[3]), later.workouts)
        assertEquals(0, first.unreadable + later.unreadable)
    }

    @Test
    fun `settings of every version`() {
        // 0.3
        assertEquals(
            listOf(Tile(Meter.TIME, TileSize.WIDE), Tile(Meter.HEART, TileSize.SMALL), Tile(Meter.PHASE, TileSize.LARGE)),
            tilesFrom("TIME:WIDE,HEART:SMALL,PHASE:LARGE"),
        )
        // 0.6
        assertEquals(Plan.intervals("X", Sport.RUNNING), Plan.fromOldTimer("X", Sport.RUNNING, "5;60;90;6;5"))
        assertEquals(
            listOf(Routine("Legs", listOf(Goal("Squat", 3, 8, 62.5)))),
            routinesFrom("""[{"name":"Legs","goals":[{"exercise":"Squat","sets":3,"reps":8,"kg":62.5}]}]"""),
        )
        // 0.8
        assertEquals(
            listOf(Routine("Push", listOf(Goal("Bench", 3, 8, 50.0, 60, true), Goal("Row", 3, 8, 45.0)), "PPL")),
            routinesFrom(
                """[{"name":"Push","program":"PPL","goals":[{"exercise":"Bench","sets":3,"reps":8,"kg":50,"rest":60,"linked":true},
                {"exercise":"Row","sets":3,"reps":8,"kg":45,"linked":false}]}]""",
            ),
        )
        assertEquals(
            listOf(Plan("A", Sport.BIKE, listOf(Block(listOf(Step(Effort.FAST, 60), Step(Effort.EASY, metres = 400), Step(Effort.COOLDOWN)), 3)))),
            plansFrom(
                """[{"name":"A","sport":"BIKE","blocks":[{"times":3,"steps":[{"effort":"FAST","seconds":60},
                {"effort":"EASY","metres":400},{"effort":"COOLDOWN"}]}]}]""",
            ),
        )
    }
}
