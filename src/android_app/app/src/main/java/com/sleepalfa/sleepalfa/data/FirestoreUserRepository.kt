package com.sleepalfa.sleepalfa.data

import com.google.firebase.auth.ktx.auth
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import kotlinx.coroutines.tasks.await
import java.util.Calendar

/**
 * Manages user profile data in Firestore under `users/{uid}`.
 */
object FirestoreUserRepository {

    private val db get() = Firebase.firestore
    private val uid get() = Firebase.auth.currentUser?.uid

    /** User profile as stored in Firestore. */
    data class UserProfile(
        val email: String = "",
        val username: String = "",
        val dateOfBirth: String = "",  // "YYYY-MM-DD"
        val weightKg: Double = 0.0,
        val heightCm: Int = 0,
        val gender: String = ""
    )

    /** Compute current age from a "YYYY-MM-DD" date-of-birth string. */
    fun calculateAgeFromDob(dob: String): Int {
        if (dob.isBlank()) return 0
        val parts = dob.split("-")
        if (parts.size != 3) return 0
        val year = parts[0].toIntOrNull() ?: return 0
        val month = parts[1].toIntOrNull() ?: return 0
        val day = parts[2].toIntOrNull() ?: return 0
        val today = Calendar.getInstance()
        var age = today.get(Calendar.YEAR) - year
        if (today.get(Calendar.MONTH) + 1 < month ||
            (today.get(Calendar.MONTH) + 1 == month && today.get(Calendar.DAY_OF_MONTH) < day)) {
            age--
        }
        return age
    }

    /**
     * Create or update the user profile document (merge so partial updates work).
     */
    suspend fun saveProfile(profile: UserProfile) {
        val id = uid ?: return
        val data = mapOf(
            "email" to profile.email,
            "username" to profile.username,
            "dateOfBirth" to profile.dateOfBirth,
            "weightKg" to profile.weightKg,
            "heightCm" to profile.heightCm,
            "gender" to profile.gender,
            "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
        )
        db.collection("users").document(id)
            .set(data, SetOptions.merge())
            .await()
    }

    /**
     * Create a minimal profile document on first sign-up.
     */
    suspend fun createInitialProfile(email: String, username: String = "") {
        val id = uid ?: return
        val data = mutableMapOf<String, Any>(
            "email" to email,
            "createdAt" to com.google.firebase.firestore.FieldValue.serverTimestamp(),
            "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
        )
        if (username.isNotBlank()) data["username"] = username
        db.collection("users").document(id)
            .set(data, SetOptions.merge())
            .await()
    }

    /**
     * Load the user profile from Firestore (returns from cache when offline).
     */
    suspend fun loadProfile(): UserProfile? {
        val id = uid ?: return null
        val snap = db.collection("users").document(id).get().await()
        if (!snap.exists()) return null
        return UserProfile(
            email = snap.getString("email") ?: "",
            username = snap.getString("username") ?: "",
            dateOfBirth = snap.getString("dateOfBirth") ?: "",
            weightKg = snap.getDouble("weightKg") ?: 0.0,
            heightCm = snap.getLong("heightCm")?.toInt() ?: 0,
            gender = snap.getString("gender") ?: ""
        )
    }

    /**
     * Load onboarding extras (sleep goals, occupation, health conditions).
     */
    @Suppress("UNCHECKED_CAST")
    suspend fun loadOnboardingExtras(): Map<String, Any>? {
        val id = uid ?: return null
        val snap = db.collection("users").document(id).get().await()
        if (!snap.exists()) return null
        val data = mutableMapOf<String, Any>()
        (snap.get("sleepGoals") as? List<String>)?.let { data["sleepGoals"] = it }
        snap.getString("occupation")?.let { data["occupation"] = it }
        (snap.get("healthConditions") as? List<String>)?.let { data["healthConditions"] = it }
        return data
    }

    /**
     * Save additional onboarding data (sleep goals, occupation, conditions).
     */
    suspend fun saveOnboardingExtras(extras: Map<String, Any>) {
        val id = uid ?: return
        val data = extras.toMutableMap()
        data["updatedAt"] = com.google.firebase.firestore.FieldValue.serverTimestamp()
        db.collection("users").document(id)
            .set(data, SetOptions.merge())
            .await()
    }

    /**
     * Data class for onboarding extras stored in Firestore.
     */
    data class OnboardingExtras(
        val sleepGoals: List<String> = emptyList(),
        val occupation: String = "",
        val healthConditions: List<String> = emptyList()
    )

    /**
     * Load onboarding extras (sleep goals, occupation, health conditions) from Firestore.
     */
    suspend fun loadOnboardingExtras(): OnboardingExtras? {
        val id = uid ?: return null
        val snap = db.collection("users").document(id).get().await()
        if (!snap.exists()) return null
        @Suppress("UNCHECKED_CAST")
        return OnboardingExtras(
            sleepGoals = (snap.get("sleepGoals") as? List<String>) ?: emptyList(),
            occupation = snap.getString("occupation") ?: "",
            healthConditions = (snap.get("healthConditions") as? List<String>) ?: emptyList()
        )
    }

    /**
     * Load sleep profile questionnaire answers from Firestore.
     */
    suspend fun loadSleepQuestionnaire(): Map<String, Any>? {
        val id = uid ?: return null
        val snap = db.collection("users").document(id).get().await()
        if (!snap.exists()) return null
        @Suppress("UNCHECKED_CAST")
        return snap.get("sleepQuestionnaire") as? Map<String, Any>
    }

    /**
     * Save sleep profile questionnaire answers.
     * Stored as a nested map under `sleepQuestionnaire` in the user document.
     */
    suspend fun saveSleepQuestionnaire(answers: Map<String, Any>) {
        val id = uid ?: return
        val data = mapOf(
            "sleepQuestionnaire" to answers,
            "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
        )
        db.collection("users").document(id)
            .set(data, SetOptions.merge())
            .await()
    }
}

