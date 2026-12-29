package io.github.jeroenzzx.salustua

import org.json.JSONObject
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.OffsetDateTime
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.SAXParserFactory
import kotlin.math.roundToInt

/** What was found in a file. [unreadable] counts files that look like workouts but could not be read. */
class Imported(val workouts: List<Workout>, val profile: Profile?, val unreadable: Int, val settings: String? = null)

/** Far more than any workout takes. A small file can unpack to gigabytes, by accident or on purpose. */
private const val MAX_FILE = 64 * 1024 * 1024
private val WORKOUT_FILE = Regex("""\.(gpx|tcx|fit)(\.gz)?$""", RegexOption.IGNORE_CASE)

internal fun InputStream.readAtMost(limit: Int): ByteArray {
    val bytes = readNBytes(limit + 1)
    require(bytes.size <= limit) { "File too large" }
    return bytes
}

/** Makes sense of the names other apps give to sports, in English and Dutch. */
fun sportNamed(name: String): Sport {
    val text = name.lowercase()
    fun has(vararg parts: String) = parts.any { it in text }
    return when {
        has("row", "roei") -> Sport.ROWING
        has("padel") -> Sport.PADEL
        has("tennis") && !has("table", "tafel") -> Sport.TENNIS
        has("weight", "strength", "kracht") -> Sport.STRENGTH
        has("run", "hardlo", "jog") -> Sport.RUNNING
        has("walk", "hik", "wandel") -> Sport.WALKING
        has("virtual", "virtue", "indoor", "stationary", "spinning") -> Sport.BIKE
        has("cycl", "bik", "ride", "fiets") -> Sport.CYCLING
        else -> Sport.OTHER
    }
}

/** Reads a GPX, TCX or FIT file, packed or not, a Strava export, or a backup of this app. */
fun readImport(name: String, stream: InputStream): Imported {
    val workouts = mutableListOf<Workout>()
    val files = mutableMapOf<String, List<Workout>>()
    var names = emptyMap<String, String>()
    var profile: Profile? = null
    var settings: String? = null
    var unreadable = 0

    fun read(file: String, input: InputStream) {
        val plain = file.lowercase().removeSuffix(".gz")
        val kind = plain.substringAfterLast('.')
        if (kind !in setOf("gpx", "tcx", "fit")) return
        try {
            val open = if (file.lowercase().endsWith(".gz")) GZIPInputStream(input) else input
            val bytes = open.readAtMost(MAX_FILE)
            files[file] = if (kind == "fit") listOf(readFit(bytes)) else readXml(bytes.inputStream())
        } catch (_: Exception) {
            unreadable++
        }
    }

    val input = BufferedInputStream(stream)
    input.mark(4)
    val zipped = input.read() == 'P'.code && input.read() == 'K'.code
    input.reset()
    if (!zipped) {
        read(name, input)
    } else {
        ZipInputStream(input).use { zip ->
            generateSequence { zip.nextEntry }.filter { !it.isDirectory }.forEach { entry ->
                // Closing the entry's stream would close the whole file.
                val bytes = { zip.readAtMost(MAX_FILE) }
                when {
                    entry.name == "activities.csv" -> names = stravaNames(bytes().decodeToString())
                    entry.name == "profile.json" -> profile = profileFromJson(bytes().decodeToString())
                    entry.name == "settings.json" -> settings = bytes().decodeToString()
                    entry.name.startsWith("workouts/") && entry.name.endsWith(".json") -> try {
                        workouts += workoutFromJson(bytes().decodeToString())
                    } catch (_: Exception) {
                        unreadable++
                    }
                    // Photos and videos in an export are skipped without reading them.
                    WORKOUT_FILE.containsMatchIn(entry.name) -> read(entry.name, ByteArrayInputStream(bytes()))
                }
            }
        }
    }
    files.forEach { (file, found) ->
        val sport = names[file]?.let(::sportNamed)
        workouts += found.map { if (sport == null) it else it.copy(sport = sport) }
    }
    return Imported(workouts, profile, unreadable, settings)
}

/** File name to sport, from the list in a Strava export. The headings differ per language, the order does not. */
fun stravaNames(csv: String): Map<String, String> = csvRows(csv).drop(1).mapNotNull { row ->
    val file = row.find { it.startsWith("activities/") } ?: return@mapNotNull null
    row.getOrNull(3)?.let { file to it }
}.toMap()

private fun csvRows(text: String): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val cell = StringBuilder()
    var quoted = false
    fun endRow() {
        row += cell.toString()
        cell.clear()
        rows += row
        row = mutableListOf()
    }
    text.forEach {
        when {
            it == '"' -> quoted = !quoted // A doubled quote loses its quotes, which does no harm here.
            quoted -> cell.append(it)
            it == ',' -> {
                row += cell.toString()
                cell.clear()
            }
            it == '\n' -> endRow()
            it != '\r' -> cell.append(it)
        }
    }
    if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
    return rows
}

/** Collects what a file says, and makes a workout of it. */
private class Collector(var sport: Sport = Sport.OTHER) {
    val track = mutableListOf<Point>()
    val heartRate = mutableListOf<Reading>()
    val cadence = mutableListOf<Reading>()
    val pauses = mutableListOf<Pause>()
    var first = Long.MAX_VALUE
    var last = 0L
    var metres = 0.0
    var kcal = 0

    fun seen(at: Long) {
        first = minOf(first, at)
        last = maxOf(last, at)
    }

    /** Skips what is not a place on earth. */
    fun place(at: Long, lat: Double, lon: Double, alt: Double?) {
        if (lat in -90.0..90.0 && lon in -180.0..180.0) track += Point(at, lat, lon, alt?.takeIf(Double::isFinite))
    }

    fun workout(): Workout? = if (last <= first) null else Workout(
        sport, first, last, pauses.filter { it.to > it.from }, heartRate, cadence,
        kcal = kcal.takeIf { it > 0 }, track = track,
        givenMetres = metres.roundToInt().takeIf { it > 0 && track.size < 2 }, imported = true,
    )
}

/** GPX and TCX share so much that one reader does both. */
fun readXml(stream: InputStream): List<Workout> {
    val found = mutableListOf<Workout>()
    val handler = object : DefaultHandler() {
        var now = Collector()
        val text = StringBuilder()
        var inPoint = false
        var newPart = false
        var at: Long? = null
        var lat: Double? = null
        var lon: Double? = null
        var alt: Double? = null
        var beats: Int? = null
        var turns: Int? = null
        var lapMetres = 0.0

        // Never look outside the file.
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

        override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
            text.clear()
            when (qName.substringAfter(':')) {
                "trk", "Activity" -> {
                    now = Collector()
                    attributes.getValue("Sport")?.let { now.sport = sportNamed(it) }
                }
                "trkseg", "Track" -> newPart = true
                "trkpt", "Trackpoint" -> {
                    inPoint = true
                    at = null
                    lat = attributes.getValue("lat")?.toDoubleOrNull()
                    lon = attributes.getValue("lon")?.toDoubleOrNull()
                    alt = null
                    beats = null
                    turns = null
                }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.appendRange(ch, start, start + length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            val value = text.toString().trim()
            when (qName.substringAfter(':')) {
                "type" -> if (!inPoint) now.sport = if (value == "9") Sport.RUNNING else sportNamed(value)
                "time", "Time" -> if (inPoint) at = OffsetDateTime.parse(value).toInstant().toEpochMilli()
                "ele", "AltitudeMeters" -> alt = value.toDoubleOrNull()
                "LatitudeDegrees" -> lat = value.toDoubleOrNull()
                "LongitudeDegrees" -> lon = value.toDoubleOrNull()
                "hr" -> beats = value.toDoubleOrNull()?.toInt()
                "Value" -> if (inPoint) beats = value.toDoubleOrNull()?.toInt()
                "cad", "Cadence" -> if (inPoint) turns = value.toDoubleOrNull()?.toInt()
                "Calories" -> now.kcal += value.toDoubleOrNull()?.toInt() ?: 0
                "DistanceMeters" -> if (!inPoint) lapMetres = value.toDoubleOrNull() ?: 0.0
                "Lap" -> {
                    now.metres += lapMetres
                    lapMetres = 0.0
                }
                "trkpt", "Trackpoint" -> point()
                "trk", "Activity" -> now.workout()?.let { found += it }
            }
            text.clear()
        }

        fun point() {
            inPoint = false
            val time = at ?: return
            if (newPart && now.last > 0 && time - now.last > 10_000) now.pauses += Pause(now.last, time)
            newPart = false
            now.seen(time)
            val north = lat
            val east = lon
            if (north != null && east != null) now.place(time, north, east, alt)
            beats?.takeIf { it in 20..250 }?.let { now.heartRate += Reading(time, it) }
            turns?.takeIf { it > 0 }?.let { now.cadence += Reading(time, it) }
        }
    }
    // Some files start with blanks, which a strict reader refuses.
    val input = BufferedInputStream(stream)
    do input.mark(1) while (input.read().let { it == ' '.code || it == '\n'.code || it == '\r'.code })
    input.reset()
    SAXParserFactory.newInstance().newSAXParser().parse(input, handler)
    check(found.isNotEmpty()) { "Nothing with times in it" }
    return found
}

/** The binary format of Garmin, which most watches and Strava use. Reads only the messages that matter here. */
fun readFit(bytes: ByteArray): Workout {
    class Field(val number: Int, val size: Int, val type: Int)
    class Layout(val message: Int, val order: ByteOrder, val fields: List<Field>, val extra: Int)

    val buffer = ByteBuffer.wrap(bytes)
    fun byte() = buffer.get().toInt() and 0xff
    val header = byte()
    require(String(bytes, 8, 4) == ".FIT") { "Not a FIT file" }
    val end = minOf(header + buffer.order(ByteOrder.LITTLE_ENDIAN).getInt(4), bytes.size)
    buffer.position(header)

    val layouts = arrayOfNulls<Layout>(16)
    val now = Collector()
    var clock = 0L
    var stopped: Long? = null
    var sport = 0
    var subSport = 0
    fun millis(seconds: Long) = (seconds + 631_065_600) * 1000

    while (buffer.position() < end) {
        val head = byte()
        val squeezed = head and 0x80 != 0
        if (!squeezed && head and 0x40 != 0) {
            byte()
            val order = if (byte() == 0) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
            val message = buffer.order(order).getShort().toInt() and 0xffff
            val fields = List(byte()) { Field(byte(), byte(), byte()) }
            val extra = if (head and 0x20 != 0) List(byte()) { byte(); byte().also { byte() } }.sum() else 0
            layouts[head and 0x0f] = Layout(message, order, fields, extra)
            continue
        }
        val layout = checkNotNull(layouts[if (squeezed) head shr 5 and 3 else head and 0x0f])
        buffer.order(layout.order)
        val values = mutableMapOf<Int, Long>()
        layout.fields.forEach { field ->
            val next = buffer.position() + field.size
            val signed = field.type and 0x1f in setOf(1, 3, 5)
            val (value, none) = when (field.size) {
                1 -> buffer.get().let { if (signed) it.toLong() to 0x7fL else (it.toLong() and 0xff) to 0xffL }
                2 -> buffer.getShort().let { if (signed) it.toLong() to 0x7fffL else (it.toLong() and 0xffff) to 0xffffL }
                4 -> buffer.getInt().let {
                    if (signed) it.toLong() to 0x7fffffffL else (it.toLong() and 0xffffffffL) to 0xffffffffL
                }
                else -> 0L to 0L
            }
            if (value != none) values[field.number] = value
            buffer.position(next)
        }
        buffer.position(buffer.position() + layout.extra)
        values[253]?.let { clock = it }
        if (squeezed) {
            val low = (head and 0x1f).toLong()
            clock += (low - (clock and 0x1f)) and 0x1f
        }
        val at = millis(clock)
        when (layout.message) {
            20 -> if (clock > 0) {
                now.seen(at)
                val lat = values[0]
                val lon = values[1]
                val alt = (values[78] ?: values[2])?.let { it / 5.0 - 500 }
                val turn = 180.0 / (1L shl 31)
                if (lat != null && lon != null) now.place(at, lat * turn, lon * turn, alt)
                values[3]?.takeIf { it in 20..250 }?.let { now.heartRate += Reading(at, it.toInt()) }
                values[4]?.takeIf { it > 0 }?.let { now.cadence += Reading(at, it.toInt()) }
                values[5]?.let { now.metres = maxOf(now.metres, it / 100.0) }
            }
            21 -> if (values[0] == 0L) when (values[1]) {
                0L -> {
                    stopped?.let { now.pauses += Pause(it, at) }
                    stopped = null
                }
                1L, 4L -> stopped = stopped ?: at
            }
            18 -> {
                sport = values[5]?.toInt() ?: sport
                subSport = values[6]?.toInt() ?: subSport
                now.kcal += values[11]?.toInt() ?: 0
                values[2]?.let {
                    now.seen(millis(it))
                    now.seen(millis(it) + (values[7] ?: 0))
                }
                values[9]?.let { now.metres = maxOf(now.metres, it / 100.0) }
            }
        }
    }
    now.sport = when {
        sport == 15 || subSport == 14 -> Sport.ROWING
        sport == 1 -> Sport.RUNNING
        sport == 2 -> if (subSport in setOf(5, 6, 58)) Sport.BIKE else Sport.CYCLING
        sport == 11 || sport == 17 -> Sport.WALKING
        else -> Sport.OTHER
    }
    return checkNotNull(now.workout()) { "Empty" }
}

fun Profile.toJson(): String = JSONObject().apply {
    weightKg?.let { put("weightKg", it) }
    heightCm?.let { put("heightCm", it) }
    birthYear?.let { put("birthYear", it) }
    metresPerTurn?.let { put("metresPerTurn", it) }
    maxHeartRate?.let { put("maxHeartRate", it) }
    put("sex", sex.name)
    put("strokeMetres", strokeMetres)
    put("forceKg", JSONObject().also { json -> forceKg.forEach { (level, force) -> json.put("$level", force) } })
}.toString()

fun profileFromJson(text: String): Profile {
    val json = JSONObject(text)
    val force = json.optJSONObject("forceKg") ?: JSONObject()
    return Profile(
        weightKg = if (json.has("weightKg")) json.getDouble("weightKg") else null,
        heightCm = if (json.has("heightCm")) json.getInt("heightCm") else null,
        birthYear = if (json.has("birthYear")) json.getInt("birthYear") else null,
        sex = Sex.valueOf(json.getString("sex")),
        strokeMetres = json.getDouble("strokeMetres"),
        forceKg = (1..Profile.LEVELS).filter { force.has("$it") }.associateWith { force.getDouble("$it") },
        metresPerTurn = if (json.has("metresPerTurn")) json.getDouble("metresPerTurn") else null,
        maxHeartRate = if (json.has("maxHeartRate")) json.getInt("maxHeartRate") else null,
    )
}

/** Everything worth keeping in one file, which [readImport] takes back. */
fun writeBackup(
    output: OutputStream, workouts: List<Workout>, profile: Profile, settings: String? = null,
) = ZipOutputStream(output).use { zip ->
    fun put(name: String, text: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(text.toByteArray())
        zip.closeEntry()
    }
    put("profile.json", profile.toJson())
    settings?.let { put("settings.json", it) }
    workouts.forEach { put("workouts/${it.id}.json", it.toJson()) }
}

/** The ones that are not there yet: two workouts that share half their time are the same one from two apps. */
fun newOnes(present: List<Workout>, found: List<Workout>): List<Workout> {
    val kept = mutableListOf<Workout>()
    // First what holds most, so the version with route and heart rate wins.
    found.sortedByDescending { it.track.size + it.heartRate.size }.forEach { new ->
        val known = (present.asSequence() + kept).any {
            val shared = minOf(it.end, new.end) - maxOf(it.start, new.start)
            it.id == new.id || shared * 2 > minOf(it.end - it.start, new.end - new.start)
        }
        if (!known) kept += new
    }
    return kept
}
