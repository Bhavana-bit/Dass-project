package com.sleepalfa.sleepalfa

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
        private val txtType: TextView = view.findViewById(R.id.txtRecordType)
        private val txtTime: TextView = view.findViewById(R.id.txtRecordTime)
        private val txtValue: TextView = view.findViewById(R.id.txtRecordValue)
        private val txtDetail: TextView = view.findViewById(R.id.txtRecordDetail)

        fun bind(record: HealthRecord) {
            txtType.text = formatMetricType(record.metricType)
            txtTime.text = record.collectionTime

            when (record) {
                is HeartRateRecord -> {
                    txtValue.text = "${record.heartRate} bpm"
                    hideDetail()
                }
                is BloodOxygenRecord -> {
                    txtValue.text = "SpO₂: ${record.spo2}%"
                    hideDetail()
                }
                is BloodPressureRecord -> {
                    txtValue.text = "${record.systolic}/${record.diastolic} mmHg"
                    hideDetail()
                }
                is BloodSugarRecord -> {
                    txtValue.text = "Blood Sugar: ${record.bloodSugar}"
                    hideDetail()
                }
                is HrvRecord -> {
                    txtValue.text = "HRV: ${record.hrv} ms"
                    hideDetail()
                }
                is SleepRecord -> {
                    val hours = record.sleepDurationMinutes / 60
                    val mins = record.sleepDurationMinutes % 60
                    txtValue.text = "Sleep: ${hours}h ${mins}m"
                    showDetail(
                        "Deep ${record.deepSleepMinutes}m · " +
                                "Light ${record.lightSleepMinutes}m · " +
                                "REM ${record.remMinutes}m · " +
                                "Awake ${record.wakeMinutes}m"
                    )
                }
                is SportRecord -> {
                    txtValue.text = "${record.steps} steps · ${record.calories} kcal"
                    showDetail("Distance: ${record.distance}m · Duration: ${record.exerciseDurationSeconds / 60}m")
                }
                is TemperatureRecord -> {
                    txtValue.text = "Temp: ${record.temperature}°C"
                    hideDetail()
                }
                is BreathingRateRecord -> {
                    txtValue.text = "Breathing: ${record.breathingRate} brpm"
                    hideDetail()
                }
                is EcgRecord -> {
                    txtValue.text = "ECG — HR: ${record.heartRate} bpm, HRV: ${record.hrv} ms"
                    val diag = record.diagnosis
                    if (diag != null) {
                        showDetail(if (diag.isNormal) "Normal sinus rhythm" else "Abnormality detected (QRS ${diag.qrsType}, AF ${diag.afFlag})")
                    } else hideDetail()
                }
                is EcgVoltageRecord -> {
                    txtValue.text = "ECG Voltage — ${record.voltageSamples.size} samples"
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
        private val DIFF = object : DiffUtil.ItemCallback<HealthRecord>() {
            override fun areItemsTheSame(old: HealthRecord, new: HealthRecord) =
                old.recordId == new.recordId

            override fun areContentsTheSame(old: HealthRecord, new: HealthRecord) =
                old == new
        }
    }
}
