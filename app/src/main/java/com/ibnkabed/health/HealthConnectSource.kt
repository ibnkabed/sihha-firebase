package com.ibnkabed.health

import android.content.Context
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId

/** Watch and phone data from Android Health Connect (any brand whose app writes to it). Stress is not in Health Connect. */
class HealthConnectSource(private val context: Context) : HealthSource {
    override val name = "Health Connect"
    override val metrics = listOf(Metric.STEPS, Metric.SLEEP, Metric.HEART, Metric.RESTING_HEART, Metric.EXERCISE, Metric.OXYGEN, Metric.BREATHING)

    private val perms = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(RestingHeartRateRecord::class),
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(OxygenSaturationRecord::class),
        HealthPermission.getReadPermission(RespiratoryRateRecord::class),
    )
    // Write access only for the sample-data button on a demo phone.
    private val writePerms = setOf(StepsRecord::class, SleepSessionRecord::class, HeartRateRecord::class,
        RestingHeartRateRecord::class, ExerciseSessionRecord::class).map { HealthPermission.getWritePermission(it) }.toSet()

    override fun available(context: Context) = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    override suspend fun granted() = available(context) && client.permissionController.getGrantedPermissions().containsAll(perms)

    override fun permissionContract(): ActivityResultContract<Unit, Boolean> {
        val inner = PermissionController.createRequestPermissionResultContract()
        return object : ActivityResultContract<Unit, Boolean>() {
            override fun createIntent(context: Context, input: Unit): Intent = inner.createIntent(context, perms + writePerms)
            override fun parseResult(resultCode: Int, intent: Intent?) = inner.parseResult(resultCode, intent).isNotEmpty()
        }
    }

    /** Two weeks of plausible sample records, so the section can be shown on a phone without a watch. */
    override suspend fun writeSample(): Boolean {
        val zone = ZoneId.systemDefault()
        val off = zone.rules.getOffset(java.time.Instant.now())
        val meta = androidx.health.connect.client.records.metadata.Metadata.manualEntry()
        val records = mutableListOf<androidx.health.connect.client.records.Record>()
        val rnd = java.util.Random(7)
        for (d in 0 until 14) {
            val day = LocalDate.now().minusDays(d.toLong())
            val noon = day.atTime(12, 0).atZone(zone).toInstant()
            records += StepsRecord(noon.minusSeconds(3600 * 3), off, noon, off, 5200L + rnd.nextInt(6500), meta)
            val bed = day.minusDays(1).atTime(23, 10 + rnd.nextInt(40)).atZone(zone).toInstant()
            records += SleepSessionRecord(bed, off, bed.plusSeconds(60L * (360 + rnd.nextInt(110))), off, metadata = meta)
            records += HeartRateRecord(noon, off, noon.plusSeconds(600), off,
                (0 until 5).map { HeartRateRecord.Sample(noon.plusSeconds(it * 120L), 68L + rnd.nextInt(22)) }, meta)
            records += RestingHeartRateRecord(day.atTime(7, 0).atZone(zone).toInstant(), off, 58L + rnd.nextInt(8), meta)
            if (d % 2 == 0) records += ExerciseSessionRecord(noon.plusSeconds(3600 * 5), off, noon.plusSeconds(3600 * 5 + 60L * (25 + rnd.nextInt(30))), off,
                metadata = meta, exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_WALKING)
        }
        return runCatching { client.insertRecords(records); true }.getOrDefault(false)
    }

    override suspend fun read(metric: Metric, days: Int): List<DayValue> {
        val zone = ZoneId.systemDefault()
        val start = LocalDate.now().minusDays(days.toLong() - 1).atStartOfDay()
        val end = LocalDate.now().plusDays(1).atStartOfDay()
        val range = TimeRangeFilter.between(start, end)
        suspend fun <T : Any> daily(metricKey: androidx.health.connect.client.aggregate.AggregateMetric<T>, conv: (T) -> Double): List<DayValue> =
            client.aggregateGroupByPeriod(AggregateGroupByPeriodRequest(setOf(metricKey), range, Period.ofDays(1)))
                .mapNotNull { r -> r.result[metricKey]?.let { DayValue(r.startTime.toLocalDate(), conv(it)) } }
        return when (metric) {
            Metric.STEPS -> daily(StepsRecord.COUNT_TOTAL) { it.toDouble() }
            Metric.SLEEP -> daily(SleepSessionRecord.SLEEP_DURATION_TOTAL) { it.toMinutes() / 60.0 }
            Metric.HEART -> daily(HeartRateRecord.BPM_AVG) { it.toDouble() }
            Metric.RESTING_HEART -> daily(RestingHeartRateRecord.BPM_AVG) { it.toDouble() }
            Metric.EXERCISE -> daily(ExerciseSessionRecord.EXERCISE_DURATION_TOTAL) { it.toMinutes().toDouble() }
            Metric.OXYGEN -> client.readRecords(ReadRecordsRequest(OxygenSaturationRecord::class, range)).records
                .groupBy { it.time.atZone(zone).toLocalDate() }.map { (d, l) -> DayValue(d, l.map { it.percentage.value }.average()) }.sortedBy { it.date }
            Metric.BREATHING -> client.readRecords(ReadRecordsRequest(RespiratoryRateRecord::class, range)).records
                .groupBy { it.time.atZone(zone).toLocalDate() }.map { (d, l) -> DayValue(d, l.map { it.rate }.average()) }.sortedBy { it.date }
            else -> emptyList()
        }
    }
}
