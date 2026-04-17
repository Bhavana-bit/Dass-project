package com.sleepalfa.sleepalfa.data.ingest

import com.sleepalfa.sleepalfa.extraction.models.HealthRecord
import com.sleepalfa.sleepalfa.extraction.models.SleepRecord

/** Records bucketed by how they will be stored. Output of [RecordPartitioner]. */
internal data class Partition(
    val sleep: List<SleepRecord>,
    val biometrics: List<HealthRecord>,
    val activity: List<HealthRecord>
)

/**
 * Splits an incoming batch of [HealthRecord]s by their [StorageClass]. A
 * single pass; pure function; no I/O \u2014 easy to unit-test.
 */
internal class RecordPartitioner {

    fun partition(records: List<HealthRecord>): Partition {
        val sleep = ArrayList<SleepRecord>()
        val bio = ArrayList<HealthRecord>()
        val act = ArrayList<HealthRecord>()

        for (r in records) {
            when (MetricClassification.classOf(r.metricType)) {
                StorageClass.SLEEP_SESSION -> (r as? SleepRecord)?.let(sleep::add)
                StorageClass.BIOMETRIC     -> bio.add(r)
                StorageClass.ACTIVITY      -> act.add(r)
            }
        }
        return Partition(sleep, bio, act)
    }
}
