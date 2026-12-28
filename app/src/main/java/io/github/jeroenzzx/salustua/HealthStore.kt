package io.github.jeroenzzx.salustua

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import java.time.Instant
import java.time.ZoneId

/** Writes a finished measurement to Health Connect. Saving the same one again replaces it. */
class HealthStore(private val context: Context) {
    val available get() = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    suspend fun allowed() = client.permissionController.getGrantedPermissions().containsAll(PERMISSIONS)

    suspend fun save(measurement: Measurement, rowing: Boolean) {
        val start = Instant.ofEpochMilli(measurement.start)
        val end = Instant.ofEpochMilli(requireNotNull(measurement.end))
        val zone = ZoneId.systemDefault().rules.getOffset(start)

        fun about(part: String) = Metadata.activelyRecorded(
            device = Device(type = Device.TYPE_PHONE),
            clientRecordId = "salustua-${measurement.start}-$part",
            clientRecordVersion = System.currentTimeMillis(),
        )

        val records = mutableListOf<Record>(
            ExerciseSessionRecord(
                startTime = start,
                startZoneOffset = zone,
                endTime = end,
                endZoneOffset = zone,
                metadata = about("session"),
                exerciseType = if (rowing) {
                    ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE
                } else {
                    ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY
                },
                title = "Salustua test",
            ),
        )
        if (measurement.heartRate.isNotEmpty()) {
            records += HeartRateRecord(
                startTime = start,
                startZoneOffset = zone,
                endTime = end,
                endZoneOffset = zone,
                samples = measurement.heartRate.map {
                    HeartRateRecord.Sample(Instant.ofEpochMilli(it.at), it.value.toLong())
                },
                metadata = about("heart"),
            )
        }
        if (!rowing && measurement.cadence.isNotEmpty()) {
            records += CyclingPedalingCadenceRecord(
                startTime = start,
                startZoneOffset = zone,
                endTime = end,
                endZoneOffset = zone,
                samples = measurement.cadence.map {
                    CyclingPedalingCadenceRecord.Sample(Instant.ofEpochMilli(it.at), it.value.toDouble())
                },
                metadata = about("cadence"),
            )
        }
        client.insertRecords(records)
    }

    companion object {
        /** Cadence falls under the permission for workouts. */
        val PERMISSIONS = setOf(
            HealthPermission.getWritePermission(ExerciseSessionRecord::class),
            HealthPermission.getWritePermission(HeartRateRecord::class),
        )
    }
}
