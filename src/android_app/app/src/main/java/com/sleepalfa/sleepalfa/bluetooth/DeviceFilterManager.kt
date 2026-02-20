package com.sleepalfa.sleepalfa.bluetooth

/**
 * Centralised manager for filtering and sorting BLE scan results.
 *
 * Supports three independently toggleable features:
 *   1. **BLE Only** (default: on) – hide Classic-only devices
 *   2. **Hide Unnamed** (default: on) – hide devices with no advertised name
 *   3. **Sort by Signal / Name** – reorder devices (default: Signal Strength)
 */
class DeviceFilterManager {

    // ── Public state ────────────────────────────────────────────────────────

    var bleOnly: Boolean = true
    var hideUnnamed: Boolean = true
    var sortMode: SortMode = SortMode.SIGNAL

    enum class SortMode(val displayName: String) {
        DEFAULT("Default"),
        SIGNAL("Signal Strength"),
        NAME("Name (A-Z)")
    }

    // ── Sealed list-item hierarchy ──────────────────────────────────────────

    sealed class DeviceListItem {
        /** A single device row. */
        data class Device(
            val info: BleDeviceInfo
        ) : DeviceListItem()
    }

    // ── Core processing pipeline ────────────────────────────────────────────

    /**
     * Takes raw discovered devices and returns a display-ready list of
     * [DeviceListItem]s based on the current filter / sort state.
     */
    fun process(devices: List<BleDeviceInfo>): List<DeviceListItem> {
        var filtered = devices.toList()

        // ── 1. Filter ───────────────────────────────────────────────────────
        if (bleOnly) {
            filtered = filtered.filter {
                it.deviceType == BleDeviceInfo.DeviceType.BLE ||
                it.deviceType == BleDeviceInfo.DeviceType.DUAL
            }
        }
        if (hideUnnamed) {
            filtered = filtered.filter { it.hasName() }
        }

        // ── 2. Sort ─────────────────────────────────────────────────────────
        filtered = applySorting(filtered)

        // ── 3. Flat list ────────────────────────────────────────────────────
        return filtered.map { DeviceListItem.Device(it) }
    }

    /**
     * Returns a human-readable summary of the active filters for status text.
     */
    fun getActiveFilterSummary(): String {
        val parts = mutableListOf<String>()
        if (bleOnly) parts += "BLE only"
        if (hideUnnamed) parts += "Named only"
        if (sortMode != SortMode.DEFAULT) parts += "Sorted: ${sortMode.displayName}"
        return if (parts.isEmpty()) "" else parts.joinToString(" · ")
    }

    // ── Internals ───────────────────────────────────────────────────────────

    private fun applySorting(devices: List<BleDeviceInfo>): List<BleDeviceInfo> {
        return when (sortMode) {
            SortMode.DEFAULT -> devices                                   // discovery order
            SortMode.SIGNAL  -> devices.sortedByDescending { it.rssi }    // strongest first
            SortMode.NAME    -> devices.sortedBy {
                it.name?.lowercase() ?: "\uFFFF"                          // nulls last
            }
        }
    }
}
