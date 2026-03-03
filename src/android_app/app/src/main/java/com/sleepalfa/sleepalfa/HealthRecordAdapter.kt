package com.sleepalfa.sleepalfa

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.sleepalfa.sleepalfa.extraction.models.*

/**
 * RecyclerView adapter for displaying [HealthRecord]s as cards.
 */
class HealthRecordAdapter :
    ListAdapter<HealthRecord, HealthRecordAdapter.RecordViewHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecordViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_health_record, parent, false)
        return RecordViewHolder(view)
    }

    override fun onBindViewHolder(holder: RecordViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class RecordViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val ctx = view.context
        private val txtType: TextView = view.findViewById(R.id.txtRecordType)
        private val txtTime: TextView = view.findViewById(R.id.txtRecordTime)
        private val txtValue: TextView = view.findViewById(R.id.txtRecordValue)
        private val txtDetail: TextView = view.findViewById(R.id.txtRecordDetail)

        fun bind(record: HealthRecord) {
            txtType.text = formatMetricType(record.metricType)
            txtTime.text = record.collectionTime

            when (record) {
                is HeartRateRecord -> {
                    txtValue.text = ctx.getString(R.string.health_heart_rate_value, record.heartRate)
                    hideDetail()
                }
                is BloodOxygenRecord -> {
                    txtValue.text = ctx.getString(R.string.health_spo2_value, record.spo2)
                    hideDetail()
                }
                is BloodPressureRecord -> {
                    txtValue.text = ctx.getString(R.string.health_bp_value, record.systolic, record.diastolic)
                    hideDetail()
                }
                is BloodSugarRecord -> {
                    txtValue.text = ctx.getString(R.string.health_blood_sugar_value, record.bloodSugar.toString())
                    hideDetail()
                }
                is HrvRecord -> {
                    txtValue.text = ctx.getString(R.string.health_hrv_value, record.hrv)
                    hideDetail()
                }
                is SleepRecord -> {
                    val hours = record.sleepDurationMinutes / 60
                    val mins = record.sleepDurationMinutes % 60
                    txtValue.text = ctx.getString(R.string.health_sleep_duration, hours, mins)
                    showDetail(
                        ctx.getString(
                            R.string.health_sleep_stages,
                            record.deepSleepMinutes,
                            record.lightSleepMinutes,
                            record.remMinutes,
                            record.wakeMinutes
                        )
                    )
                }
                is SportRecord -> {
                    txtValue.text = ctx.getString(R.string.health_sport_value, record.steps, record.calories.toString())
                    showDetail(ctx.getString(R.string.health_sport_detail, record.distance, record.exerciseDurationSeconds / 60))
                }
                is TemperatureRecord -> {
                    txtValue.text = ctx.getString(R.string.health_temperature_value, record.temperature.toString())
                    hideDetail()
                }
                is BreathingRateRecord -> {
                    txtValue.text = ctx.getString(R.string.health_breathing_value, record.breathingRate)
                    hideDetail()
                }
                is EcgRecord -> {
                    txtValue.text = ctx.getString(R.string.health_ecg_value, record.heartRate, record.hrv)
                    val diag = record.diagnosis
                    if (diag != null) {
                        showDetail(
                            if (diag.isNormal) ctx.getString(R.string.health_ecg_normal)
                            else ctx.getString(R.string.health_ecg_abnormal, diag.qrsType, diag.afFlag)
                        )
                    } else hideDetail()
                }
                is EcgVoltageRecord -> {
                    txtValue.text = ctx.getString(R.string.health_ecg_voltage, record.voltageSamples.size)
                    hideDetail()
                }
                else -> {
                    txtValue.text = record.metricType.name
                    hideDetail()
                }
            }
        }

        private fun showDetail(text: String) {
            txtDetail.text = text
            txtDetail.visibility = View.VISIBLE
        }

        private fun hideDetail() {
            txtDetail.visibility = View.GONE
        }

        private fun formatMetricType(type: HealthMetricType): String =
            type.name.replace('_', ' ')
    }

    companion object {
        // All HealthRecord implementations are data classes, so equals() is auto-generated.
        @SuppressLint("DiffUtilEquals")
        private val DIFF = object : DiffUtil.ItemCallback<HealthRecord>() {
            override fun areItemsTheSame(old: HealthRecord, new: HealthRecord) =
                old.recordId == new.recordId

            override fun areContentsTheSame(old: HealthRecord, new: HealthRecord) =
                old == new
        }
    }
}
