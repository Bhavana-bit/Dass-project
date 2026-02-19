package com.sleepalfa.sleepalfa.extraction.sleepring

/**
 * Configuration required to connect to the Yucheng Open API.
 *
 * Obtain [accessKey] and [accessSecret] from Yucheng personnel.
 * The [baseUrl] defaults to the standard Yucheng cloud endpoint;
 * override it for staging / self-hosted environments.
 */
data class SleepRingConfig(
    val accessKey: String,
    val accessSecret: String,
    val baseUrl: String = "https://open.yuchengtech.com"
) {
    init {
        require(accessKey.isNotBlank()) { "accessKey must not be blank" }
        require(accessSecret.isNotBlank()) { "accessSecret must not be blank" }
        require(baseUrl.isNotBlank()) { "baseUrl must not be blank" }
    }

    /** Full URL to the token endpoint. */
    val tokenUrl: String
        get() = "$baseUrl/api/token?accessKey=$accessKey&accessSecret=$accessSecret"

    /** Build a health-metric endpoint URL for the 30-day batch retrieval. */
    fun batchUrl(resource: String, accessToken: String, latestId: String? = null, deviceModel: String? = null): String {
        val sb = StringBuilder("$baseUrl/api/v1/health_metrics/$resource/get/30d?accessToken=$accessToken")
        latestId?.let { sb.append("&latestId=$it") }
        deviceModel?.let { sb.append("&deviceModel=$it") }
        return sb.toString()
    }

    /** Build a per-user health-metric endpoint URL. */
    fun userMetricUrl(resource: String, accessToken: String, userId: String, latestId: String? = null): String {
        val sb = StringBuilder("$baseUrl/api/v1/health_metrics/user/$resource?accessToken=$accessToken&userId=$userId")
        latestId?.let { sb.append("&latestId=$it") }
        return sb.toString()
    }

    /** Build a per-device health-metric endpoint URL. */
    fun deviceMetricUrl(
        resource: String,
        accessToken: String,
        deviceId: String? = null,
        deviceMac: String? = null,
        latestId: String? = null
    ): String {
        val sb = StringBuilder("$baseUrl/api/v1/health_metrics/device/$resource?accessToken=$accessToken")
        deviceId?.let { sb.append("&deviceId=$it") }
        deviceMac?.let { sb.append("&deviceMac=$it") }
        latestId?.let { sb.append("&latestId=$it") }
        return sb.toString()
    }

    /** Device list endpoint. */
    fun deviceListUrl(accessToken: String, latestId: String? = null, deviceModel: String? = null): String {
        val sb = StringBuilder("$baseUrl/api/v1/device/list?accessToken=$accessToken")
        latestId?.let { sb.append("&latestId=$it") }
        deviceModel?.let { sb.append("&deviceModel=$it") }
        return sb.toString()
    }

    /** Device model list endpoint. */
    fun deviceModelListUrl(accessToken: String): String =
        "$baseUrl/api/v1/device/model/list?accessToken=$accessToken"

    /** User list endpoint (paginated, 1000/page). */
    fun userListUrl(accessToken: String, page: Int = 1, deviceModel: String? = null): String {
        val sb = StringBuilder("$baseUrl/api/v1/user/list?accessToken=$accessToken&page=$page")
        deviceModel?.let { sb.append("&deviceModel=$it") }
        return sb.toString()
    }
}
