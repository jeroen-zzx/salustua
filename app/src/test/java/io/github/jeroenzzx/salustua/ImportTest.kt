package io.github.jeroenzzx.salustua

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ImportTest {
    private val gpx = """<?xml version="1.0"?>
<gpx xmlns="http://www.topografix.com/GPX/1/1" xmlns:gpxtpx="http://www.garmin.com/xmlschemas/TrackPointExtension/v2">
<metadata><time>2026-05-01T08:00:00Z</time></metadata>
<trk><name>Morning</name><type>running</type><trkseg>
<trkpt lat="52.0" lon="5.0"><ele>3.5</ele><time>2026-05-01T10:00:00+02:00</time>
<extensions><gpxtpx:TrackPointExtension><gpxtpx:hr>120</gpxtpx:hr></gpxtpx:TrackPointExtension></extensions></trkpt>
<trkpt lat="52.001" lon="5.0"><time>2026-05-01T08:00:40.500Z</time></trkpt></trkseg>
<trkseg><trkpt lat="52.001" lon="5.0"><time>2026-05-01T08:05:00Z</time></trkpt>
<trkpt lat="52.002" lon="5.0"><time>2026-05-01T08:05:40Z</time></trkpt></trkseg></trk></gpx>"""

    private fun zip(vararg files: Pair<String, ByteArray>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
            }
        }
    }.toByteArray()

    private fun gz(bytes: ByteArray) =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

    /** Three records a second apart with place, height, heart rate and cadence, then a session. */
    private fun fit(sport: Int, subSport: Int = 0): ByteArray {
        val clock = (Instant.parse("2026-05-02T08:00:00Z").epochSecond - 631_065_600).toInt()
        val body = ByteBuffer.allocate(400).order(ByteOrder.LITTLE_ENDIAN)
        fun define(local: Int, message: Int, vararg fields: Int) {
            body.put((0x40 or local).toByte()).put(0).put(0).putShort(message.toShort()).put((fields.size / 3).toByte())
            fields.forEach { body.put(it.toByte()) }
        }
        define(0, 20, 253, 4, 0x86, 0, 4, 0x85, 1, 4, 0x85, 2, 2, 0x84, 3, 1, 2, 4, 1, 2)
        repeat(3) {
            val lat = ((52.0 + it * 0.0001) / 180 * (1L shl 31)).toInt()
            body.put(0).putInt(clock + it).putInt(lat).putInt((5.0 / 180 * (1L shl 31)).toInt())
                .putShort(((12 + 500) * 5).toShort()).put((100 + it).toByte()).put(if (it == 2) 0xff.toByte() else 80)
        }
        define(1, 18, 253, 4, 0x86, 5, 1, 0, 6, 1, 0, 11, 2, 0x84)
        body.put(1).putInt(clock + 3).put(sport.toByte()).put(subSport.toByte()).putShort(77)
        val size = body.position()
        val file = ByteBuffer.allocate(size + 16).order(ByteOrder.LITTLE_ENDIAN)
        file.put(14).put(0x20).putShort(0).putInt(size).put(".FIT".toByteArray()).putShort(0)
        return file.put(body.array(), 0, size).array()
    }

    @Test
    fun `places that cannot exist are left out`() {
        val odd = gpx.replaceFirst("lat=\"52.002\"", "lat=\"NaN\"")
        val usual = readXml(gpx.byteInputStream()).single()
        val run = readXml(odd.byteInputStream()).single()
        assertEquals(usual.track.size - 1, run.track.size)
        assertEquals(run, workoutFromJson(run.toJson()))
    }

    @Test
    fun `gpx with a pause between two parts`() {
        val run = readImport("run.gpx", gpx.byteInputStream()).workouts.single()
        assertEquals(Sport.RUNNING, run.sport)
        assertEquals(Instant.parse("2026-05-01T08:00:00Z").toEpochMilli(), run.start)
        assertEquals(80, run.seconds)
        assertEquals(222.0, run.metres!!.toDouble(), 1.0)
        assertEquals(3.5, run.track[0].alt!!, 0.0)
        assertEquals(listOf(Reading(run.start, 120)), run.heartRate)
        assertTrue(run.imported)
    }

    @Test
    fun `our own tcx comes back`() {
        val run = readImport("run.gpx", gpx.byteInputStream()).workouts.single().copy(kcal = 50)
        val back = readXml(run.toTcx(guesses = false).byteInputStream()).single()
        assertEquals(run.sport, back.sport)
        assertEquals(run.start, back.start)
        assertEquals(50, back.kcal)
        assertEquals(run.heartRate, back.heartRate)
        assertEquals(run.track.size, back.track.size)
    }

    @Test
    fun `fit`() {
        val ride = readFit(fit(2))
        assertEquals(Sport.CYCLING, ride.sport)
        assertEquals(Instant.parse("2026-05-02T08:00:00Z").toEpochMilli(), ride.start)
        assertEquals(2, ride.seconds) // From the first record to the last.
        assertEquals(listOf(100, 101, 102), ride.heartRate.map { it.value })
        assertEquals(2, ride.cadence.size)
        assertEquals(52.0, ride.track[0].lat, 1e-6)
        assertEquals(12.0, ride.track[0].alt!!, 0.0)
        assertEquals(77, ride.kcal)
        assertEquals(Sport.ROWING, readFit(fit(4, 14)).sport)
        assertEquals(Sport.BIKE, readFit(fit(2, 6)).sport)
    }

    @Test
    fun `a strava export, with the sport from its list`() {
        val csv = "Activity ID,Date,Name,Type,Text,File\n1,\"May 1, 2026\",\"A \"\"b\"\"\nc\",Roeien,,activities/1.gpx\n" +
            "2,x,y,Virtual Ride,,activities/2.fit.gz\n3,x,y,Run,,\n"
        val found = readImport(
            "export.zip",
            zip(
                "activities.csv" to csv.toByteArray(), "activities/1.gpx" to gpx.toByteArray(),
                "activities/2.fit.gz" to gz(fit(2)), "activities/4.fit" to byteArrayOf(1, 2), "media/a.jpg" to byteArrayOf(1),
            ).inputStream(),
        )
        assertEquals(listOf(Sport.ROWING, Sport.BIKE), found.workouts.sortedBy { it.start }.map { it.sport })
        assertEquals(1, found.unreadable)
    }

    @Test
    fun `a backup brings everything back`() {
        val run = readImport("run.gpx", gpx.byteInputStream()).workouts.single()
            .copy(imported = false, inHealth = true, barometer = true, weather = Weather(12.5, 80, 14.0))
        val row = Workout(Sport.ROWING, 1_000, 61_000, rowing = row(3, 24, 60, Profile()))
        val profile = Profile(80.5, 180, 1986, Sex.MALE, 1.3, mapOf(2 to 12.5))
        val file = ByteArrayOutputStream().also { writeBackup(it, listOf(run, row), profile) }.toByteArray()
        val back = readImport("salustua.zip", file.inputStream())
        assertEquals(listOf(run, row), back.workouts)
        assertEquals(profile, back.profile)
    }

    @Test
    fun `the same workout from two apps comes in once, the fullest one`() {
        val run = readImport("run.gpx", gpx.byteInputStream()).workouts.single()
        val bare = run.copy(start = run.start + 5_000, track = emptyList(), heartRate = emptyList())
        assertEquals(listOf(run), newOnes(emptyList(), listOf(bare, run)))
        assertEquals(emptyList<Workout>(), newOnes(listOf(bare), listOf(run)))
        val later = run.copy(start = run.end + 1, end = run.end + 100_000)
        assertEquals(listOf(later), newOnes(listOf(run), listOf(later)))
    }
}
