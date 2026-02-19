package com.sleepalfa.sleepalfa.extraction.models

/**
 * Snapshot of a registered device as reported by a cloud / local data source.
 * Platform-agnostic — no Android imports.
 */
data class DeviceInfo(
    val deviceId: String,
    val modelId: String,
    val mac: String,
    val registerTime: String,
    val boundUserId: String? = null,
    val boundTime: String? = null
)

/**
 * High-level device-model metadata.
 */
data class DeviceModelInfo(
    val deviceModelId: String,
    val modelName: String,
    val deviceName: String,
    val deviceCount: Int,
    val activateDeviceCount: Int
)

/**
 * User profile as provided by a device platform.
 */
data class UserInfo(
    val userId: String,
    val userName: String,
    val registerTime: String,
    val nickName: String? = null,
    /** 0 = Male, 1 = Female. */
    val sex: Int? = null,
    val birthday: String? = null,
    /** Height in cm. */
    val height: Int? = null,
    /** Weight in grams. */
    val weightGrams: Int? = null,
    val phone: String? = null,
    val email: String? = null
)
