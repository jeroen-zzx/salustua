package io.github.jeroenzzx.salustua

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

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
        try {
            val granted = granted()
            waiting(since).filter { granted.containsAll(needed(it)) }.forEach { save(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Salustua", "Health Connect", e)
        }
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
                    Sport.OTHER -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
                },
                title = context.getString(workout.sport.title),
                segments = workout.pauses.filter { it.to > it.from }.map {
                    ExerciseSegment(
                        Instant.ofEpochMilli(it.from), Instant.ofEpochMilli(it.to),
                        ExerciseSegment.EXERCISE_SEGMENT_TYPE_PAUSE,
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
        if (workout.heartRate.isNotEmpty()) {
            records += HeartRateRecord(
                startTime = start,
                startZoneOffset = zone,
                endTime = end,
                endZoneOffset = zone,
                samples = workout.heartRate.map {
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
        workout.metres?.takeIf { (workout.rowing == null || settings.shareRowingDistance) && it > 0 }?.let {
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

    private fun name(id: Long, part: String) = "salustua-$id-$part"

    companion object {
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
        val BODY = setOf(
            HealthPermission.getReadPermission(WeightRecord::class),
            HealthPermission.getReadPermission(HeightRecord::class),
        )
    }
}
