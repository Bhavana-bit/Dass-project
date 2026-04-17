package com.sleepalfa.sleepalfa.sdc

import android.content.Context
import com.google.gson.Gson

interface SdcRepository {
    fun load(uid: String): SdcState?
    fun enroll(uid: String, data: EnrollmentFormData)
    fun submitToday(uid: String, dayIndex: Int, dayScore: Int): Boolean
}

class SharedPrefsSdcRepository(context: Context) : SdcRepository {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    override fun load(uid: String): SdcState? {
        val json = prefs.getString(key(uid), null) ?: return null
        return gson.fromJson(json, SdcState::class.java)
    }

    override fun enroll(uid: String, data: EnrollmentFormData) {
        val state = SdcState(
            fullName = data.fullName,
            phone = data.phone,
            email = data.email,
            city = data.city,
            enrollmentDateIso = java.time.LocalDate.now().toString(),
            sleepQualityRating = data.sleepQualityRating,
            sleepIssues = data.sleepIssues,
            averageHours = data.averageHours,
            commitment = data.commitment,
            travelConflict = data.travelConflict,
            primaryGoal = data.primaryGoal
        )
        save(uid, state)
    }

    override fun submitToday(uid: String, dayIndex: Int, dayScore: Int): Boolean {
        val state = load(uid) ?: return false
        if (dayIndex !in 0 until SdcRules.TOTAL_DAYS) return false
        if (state.dailyScores[dayIndex] != null) return false

        state.dailyScores[dayIndex] = dayScore
        save(uid, state)
        return true
    }

    private fun save(uid: String, state: SdcState) {
        prefs.edit().putString(key(uid), gson.toJson(state)).apply()
    }

    private fun key(uid: String): String = "sdc_state_$uid"

    private companion object {
        const val PREFS_NAME = "sleepalfa_sdc_prefs"
    }
}
