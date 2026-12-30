package io.github.jeroenzzx.salustua

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseLap
import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import kotlin.math.roundToInt

data class Day(
    val date: LocalDate,
    val steps: Int? = null,
    val sleepMinutes: Int? = null,
    val restingHeartRate: Int? = null,
    val oxygen: Int? = null,
)

/** Hands workouts to Health Connect. Every record has a fixed name, so saving again replaces it. */
class HealthStore(private val context: Context, private val workouts: WorkoutStore, private val settings: Settings) {
    private val client by lazy { HealthConnectClient.getOrCreate(context) }
    private val oneAtATime = Mutex()

    val available get() = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    suspend fun allowed(permissions: Set<String>) =
        available && client.permissionController.getGrantedPermissions().containsAll(permissions)

    private suspend fun granted() =
        if (available) client.permissionController.getGrantedPermissions() else emptySet()

    /** Imported workouts stay out: they came from an app that most likely shared them already. */
    private fun waiting(since: Long) = workouts.all.value.filter { it.end >= since && !it.inHealth && !it.imported }

    private fun needed(workout: Workout) = if (workout.track.isEmpty()) WRITE else ALL

    /** Whether something waits for a permission that was not asked for before, such as the one for routes. */
    suspend fun blocked(): Boolean {
        val since = settings.autoHealthSince ?: return false
        val granted = granted()
        return available && waiting(since).any { !granted.containsAll(needed(it)) }
    }

    /** Hands over what is still waiting. What fails now is tried again when the app next opens. */
    suspend fun sync() = oneAtATime.withLock {
        val since = settings.autoHealthSince ?: return@withLock
        attempt {
            val granted = granted()
            // Each apart, so one that is refused does not hold up the rest.
            waiting(since).filter { granted.containsAll(needed(it)) }.forEach { attempt { save(it) } }
        }
    }

    private suspend fun attempt(work: suspend () -> Unit) = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("Salustua", "Health Connect", e)
        Unit
    }

    suspend fun save(workout: Workout) {
        val start = Instant.ofEpochMilli(workout.start)
        val end = Instant.ofEpochMilli(workout.end)
        val zone = ZoneId.systemDefault().rules.getOffset(start)
        val version = System.currentTimeMillis()
        val granted = granted()

        fun about(part: String) = Metadata.activelyRecorded(
            device = Device(type = Device.TYPE_PHONE),
            clientRecordId = name(workout.id, part),
            clientRecordVersion = version,
        )

        val records = mutableListOf<Record>(
            ExerciseSessionRecord(
                startTime = start,
                startZoneOffset = zone,
                endTime = end,
                endZoneOffset = zone,
                metadata = about("session"),
                exerciseType = when (workout.sport) {
                    Sport.BIKE -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY
                    Sport.ROWING -> ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE
                    Sport.RUNNING -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
                    Sport.WALKING -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
                    Sport.CYCLING -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
                    // Health Connect does not know padel.
                    Sport.TENNIS, Sport.PADEL -> ExerciseSessionRecord.EXERCISE_TYPE_TENNIS
                    Sport.STRENGTH -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
                    Sport.OTHER -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
                },
                title = context.getString(workout.sport.title),
                segments = workout.pauses.filter { it.to > it.from }.map {
                    ExerciseSegment(
                        Instant.ofEpochMilli(it.from), Instant.ofEpochMilli(it.to),
                        ExerciseSegment.EXERCISE_SEGMENT_TYPE_PAUSE,
                    )
                },
                laps = workout.parts().filter { it.to > it.from }.map { part ->
                    ExerciseLap(
                        Instant.ofEpochMilli(part.from), Instant.ofEpochMilli(part.to),
                        part.metres?.takeIf { it > 0 && !workout.distanceIsGuess }?.let { Length.meters(it.toDouble()) },
                    )
                },
                exerciseRoute = workout.track.filter { it.at >= workout.start && it.at < workout.end }
                    .distinctBy { it.at }.takeIf { it.isNotEmpty() && ROUTE in granted }?.let { track ->
                        ExerciseRoute(
                            track.map {
                                ExerciseRoute.Location(
                                    Instant.ofEpochMilli(it.at), it.lat, it.lon, altitude = it.alt?.let(Length::meters),
                                )
                            },
                        )
                    },
            ),
        )
        workout.climb()?.takeIf { CLIMB in granted }?.let {
            records += ElevationGainedRecord(
                startTime = start,
                startZoneOffset = zone,
                endTime = end,
                endZoneOffset = zone,
                elevation = Length.meters(it.toDouble()),
                metadata = about("climb"),
            )
        }
        // Health Connect refuses anything outside these.
        val beats = workout.heartRate.filter { it.value in 1..300 }
        if (beats.isNotEmpty()) {
            records += HeartRateRecord(
                startTime = start,
                startZoneOffset = zone,
                endTime = end,
                endZoneOffset = zone,
                samples = beats.map {
                    HeartRateRecord.Sample(Instant.ofEpochMilli(it.at), it.value.toLong())
                },
                metadata = about("heart"),
            )
        }
        if (workout.cadence.isNotEmpty()) {
            records += CyclingPedalingCadenceRecord(
                startTime = start,
                startZoneOffset = zone,
                endTime = end,
                endZoneOffset = zone,
                samples = workout.cadence.map {
                    CyclingPedalingCadenceRecord.Sample(Instant.ofEpochMilli(it.at), it.value.toDouble())
                },
                metadata = about("cadence"),
            )
        }
        workout.kcal?.let {
            records += TotalCaloriesBurnedRecord(
                startTime = start,
                startZoneOffset = zone,
                endTime = end,
                endZoneOffset = zone,
                energy = Energy.kilocalories(it.toDouble()),
                metadata = about("calories"),
            )
        }
        workout.metres?.takeIf { (!workout.distanceIsGuess || settings.shareRowingDistance) && it > 0 }?.let {
            records += DistanceRecord(
                startTime = start,
                startZoneOffset = zone,
                endTime = end,
                endZoneOffset = zone,
                distance = Length.meters(it.toDouble()),
                metadata = about("distance"),
            )
        }
        client.insertRecords(records)
        workouts.all.value.find { it.id == workout.id }?.let { workouts.save(it.copy(inHealth = true)) }
    }

    suspend fun delete(id: Long) {
        suspend fun gone(type: kotlin.reflect.KClass<out Record>, part: String) =
            client.deleteRecords(type, emptyList(), listOf(name(id, part)))
        gone(ExerciseSessionRecord::class, "session")
        gone(HeartRateRecord::class, "heart")
        gone(CyclingPedalingCadenceRecord::class, "cadence")
        gone(TotalCaloriesBurnedRecord::class, "calories")
        gone(DistanceRecord::class, "distance")
        if (CLIMB in granted()) gone(ElevationGainedRecord::class, "climb")
    }

    /** Average weight in kilos and last height in centimetres, over the 30 days Health Connect lets an app look back. */
    suspend fun body(): Pair<Double?, Int?> {
        val recent = TimeRangeFilter.after(Instant.now() - Duration.ofDays(30))
        val weights = client.readRecords(ReadRecordsRequest(WeightRecord::class, recent)).records
        val heights = client.readRecords(ReadRecordsRequest(HeightRecord::class, recent)).records
        return weights.map { it.weight.inKilograms }.takeIf { it.isNotEmpty() }
            ?.let { (it.average() * 10).roundToInt() / 10.0 } to
            heights.maxByOrNull { it.time }?.let { (it.height.inMeters * 100).roundToInt() }
    }

    /** Steps, sleep, resting heart rate and oxygen of the last four weeks, as far as other apps put them there. */
    suspend fun days(): List<Day> {
        val zone = ZoneId.systemDefault()
        val first = LocalDate.now().minusDays(27)
        val range = TimeRangeFilter.between(first.atStartOfDay(), LocalDate.now().plusDays(1).atStartOfDay())
        val granted = granted()
        val metrics = setOfNotNull(
            StepsRecord.COUNT_TOTAL.takeIf { READ_STEPS in granted },
            RestingHeartRateRecord.BPM_AVG.takeIf { READ_RESTING in granted },
        )
        val totals = if (metrics.isEmpty()) emptyMap() else {
            client.aggregateGroupByPeriod(AggregateGroupByPeriodRequest(metrics, range, Period.ofDays(1)))
                .associate { it.startTime.toLocalDate() to it.result }
        }
        // Asked per day, Health Connect cuts a night in two at midnight.
        val sleep = if (READ_SLEEP !in granted) emptyMap() else {
            sleepPerDay(client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, range)).records.map { night ->
                val awake = night.stages.filter { it.stage in AWAKE }.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
                Slept(
                    night.metadata.dataOrigin.packageName, night.endTime.atZone(zone).toLocalDate(),
                    (Duration.between(night.startTime, night.endTime).toMinutes() - awake).toInt(),
                )
            })
        }
        val oxygen = if (READ_OXYGEN !in granted) emptyMap() else {
            client.readRecords(ReadRecordsRequest(OxygenSaturationRecord::class, range)).records
                .groupBy({ it.time.atZone(zone).toLocalDate() }, { it.percentage.value })
        }
        return (0L..27).map { first.plusDays(it) }.map { date ->
            val total = totals[date]
            Day(
                date,
                steps = total?.get(StepsRecord.COUNT_TOTAL)?.toInt(),
                sleepMinutes = sleep[date],
                restingHeartRate = total?.get(RestingHeartRateRecord.BPM_AVG)?.toInt(),
                oxygen = oxygen[date]?.average()?.roundToInt(),
            )
        }
    }

    private fun name(id: Long, part: String) = "salustua-$id-$part"

    companion object {
        private val AWAKE = setOf(
            SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED,
        )
        /** Cadence falls under the permission for workouts. */
        val WRITE = setOf(
            HealthPermission.getWritePermission(ExerciseSessionRecord::class),
            HealthPermission.getWritePermission(HeartRateRecord::class),
            HealthPermission.getWritePermission(TotalCaloriesBurnedRecord::class),
            HealthPermission.getWritePermission(DistanceRecord::class),
        )
        private const val ROUTE = HealthPermission.PERMISSION_WRITE_EXERCISE_ROUTE
        private val CLIMB = HealthPermission.getWritePermission(ElevationGainedRecord::class)
        val ALL = WRITE + ROUTE + CLIMB
        private val READ_STEPS = HealthPermission.getReadPermission(StepsRecord::class)
        private val READ_SLEEP = HealthPermission.getReadPermission(SleepSessionRecord::class)
        private val READ_RESTING = HealthPermission.getReadPermission(RestingHeartRateRecord::class)
        private val READ_OXYGEN = HealthPermission.getReadPermission(OxygenSaturationRecord::class)
        val DAILY = setOf(READ_STEPS, READ_SLEEP, READ_RESTING, READ_OXYGEN)
        val BODY = setOf(
            HealthPermission.getReadPermission(WeightRecord::class),
            HealthPermission.getReadPermission(HeightRecord::class),
        )
    }
}
