package com.sleepalfa.sleepalfa.sdc

data class EnrollmentFormData(
    val fullName: String,
    val phone: String,
    val email: String?,
    val city: String,
    val sleepQualityRating: String,
    val sleepIssues: List<String>,
    val averageHours: String,
    val commitment: String,
    val travelConflict: String,
    val primaryGoal: String,
    val consentAccepted: Boolean
)

data class SdcState(
    val fullName: String,
    val phone: String,
    val enrollmentDateIso: String,
    val dailyScores: MutableList<Int?> = MutableList(SdcRules.TOTAL_DAYS) { null },
    val email: String? = null,
    val city: String = "",
    val sleepQualityRating: String = "",
    val sleepIssues: List<String> = emptyList(),
    val averageHours: String = "",
    val commitment: String = "",
    val travelConflict: String = "",
    val primaryGoal: String = ""
)
