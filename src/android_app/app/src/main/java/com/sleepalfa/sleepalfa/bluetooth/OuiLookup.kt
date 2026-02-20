package com.sleepalfa.sleepalfa.bluetooth

/**
 * OUI (Organizationally Unique Identifier) lookup utility.
 *
 * The first 3 bytes (6 hex characters) of a Bluetooth MAC address form the OUI,
 * which is assigned by IEEE to device manufacturers. This allows inferring the
 * manufacturer of a Bluetooth device from its MAC address.
 *
 * This table includes common Bluetooth/BLE device manufacturers, especially
 * those producing wearables, health devices, phones, and audio peripherals.
 */
object OuiLookup {

    /**
     * Returns the manufacturer name for a given MAC address, or "Unknown" if
     * the OUI prefix is not in our database.
     */
    fun getManufacturer(macAddress: String): String {
        val prefix = normalizePrefix(macAddress) ?: return "Unknown"
        return OUI_TABLE[prefix] ?: "Unknown"
    }

    /**
     * Returns the manufacturer name for display, falling back to the OUI prefix
     * itself (e.g. "OUI: A4:C1:38") when not found in the table.
     */
    fun getManufacturerOrPrefix(macAddress: String): String {
        val prefix = normalizePrefix(macAddress) ?: return "Unknown"
        return OUI_TABLE[prefix] ?: "OUI: ${formatPrefix(prefix)}"
    }

    /**
     * Returns true if the manufacturer is known for the given MAC address.
     */
    fun isKnownManufacturer(macAddress: String): Boolean {
        val prefix = normalizePrefix(macAddress) ?: return false
        return OUI_TABLE.containsKey(prefix)
    }

    /**
     * Gets the OUI prefix string (uppercase, no separators) from a MAC address.
     */
    fun getOuiPrefix(macAddress: String): String? = normalizePrefix(macAddress)

    private fun normalizePrefix(macAddress: String): String? {
        val cleaned = macAddress.uppercase().replace("[^0-9A-F]".toRegex(), "")
        if (cleaned.length < 6) return null
        return cleaned.substring(0, 6)
    }

    private fun formatPrefix(prefix: String): String {
        return "${prefix.substring(0, 2)}:${prefix.substring(2, 4)}:${prefix.substring(4, 6)}"
    }

    // ── OUI Database ────────────────────────────────────────────────────────
    // Source: IEEE OUI registry (subset of most common BT/BLE manufacturers)
    // Format: 6 uppercase hex chars → manufacturer name

    private val OUI_TABLE = mapOf(
        // ── Apple ───────────────────────────────────────────
        "A4B197" to "Apple",
        "28FF3E" to "Apple",
        "3C0754" to "Apple",
        "F0B479" to "Apple",
        "C8D083" to "Apple",
        "AC8112" to "Apple",
        "5CF7E6" to "Apple",
        "847616" to "Apple",
        "8C8590" to "Apple",
        "D0034B" to "Apple",
        "7CD1C3" to "Apple",
        "F0D1A9" to "Apple",
        "3CE072" to "Apple",
        "BCEC5D" to "Apple",

        // ── Samsung ─────────────────────────────────────────
        "002567" to "Samsung",
        "A0D37A" to "Samsung",
        "843835" to "Samsung",
        "C45006" to "Samsung",
        "F025B7" to "Samsung",
        "CC07AB" to "Samsung",
        "E4F8EF" to "Samsung",
        "1C66AA" to "Samsung",
        "50017F" to "Samsung",
        "B82808" to "Samsung",
        "94E36D" to "Samsung",

        // ── Google ──────────────────────────────────────────
        "3C5AB4" to "Google",
        "547C30" to "Google",
        "F4F5D8" to "Google",
        "A47733" to "Google",
        "F8A9D0" to "Google",

        // ── Xiaomi ──────────────────────────────────────────
        "640980" to "Xiaomi",
        "7811DC" to "Xiaomi",
        "F8A45F" to "Xiaomi",
        "28E31F" to "Xiaomi",
        "241F9A" to "Xiaomi",
        "9C9D7E" to "Xiaomi",
        "50EC50" to "Xiaomi",
        "8CBEBE" to "Xiaomi",

        // ── Huawei ──────────────────────────────────────────
        "0025AB" to "Huawei",
        "7CC3A1" to "Huawei",
        "E0191D" to "Huawei",
        "88BFFA" to "Huawei",
        "5C7D5E" to "Huawei",
        "D0D04B" to "Huawei",
        "14B31F" to "Huawei",

        // ── Garmin ──────────────────────────────────────────
        "009443" to "Garmin",
        "C81BB4" to "Garmin",
        "E80422" to "Garmin",

        // ── Fitbit ──────────────────────────────────────────
        "C01D2F" to "Fitbit",
        "E8EB34" to "Fitbit",
        "504CE5" to "Fitbit",

        // ── Polar ───────────────────────────────────────────
        "A0E6F8" to "Polar Electro",
        "0019E4" to "Polar Electro",

        // ── Amazfit / Zepp (Huami) ──────────────────────────
        "E5F1A0" to "Huami (Amazfit)",
        "C87B23" to "Huami (Amazfit)",

        // ── Oura ────────────────────────────────────────────
        "F0AF50" to "Oura",

        // ── Whoop ───────────────────────────────────────────
        "D46E0E" to "Whoop",

        // ── Withings ────────────────────────────────────────
        "0024E4" to "Withings",

        // ── Suunto ──────────────────────────────────────────
        "000272" to "Suunto",

        // ── Fossil ──────────────────────────────────────────
        "E46251" to "Fossil",

        // ── Sony ────────────────────────────────────────────
        "001315" to "Sony",
        "7C0191" to "Sony",
        "B4F1DA" to "Sony",
        "9C5CF9" to "Sony",
        "04764E" to "Sony",

        // ── Bose ────────────────────────────────────────────
        "04527A" to "Bose",
        "0CB413" to "Bose",

        // ── JBL / Harman ────────────────────────────────────
        "C83F26" to "JBL (Harman)",
        "3453D2" to "JBL (Harman)",

        // ── Intel ───────────────────────────────────────────
        "001F3A" to "Intel",
        "008C54" to "Intel",
        "7C7A91" to "Intel",
        "B4D5BD" to "Intel",

        // ── Qualcomm ────────────────────────────────────────
        "001A11" to "Qualcomm",

        // ── Realtek ─────────────────────────────────────────
        "00248C" to "Realtek",

        // ── Broadcom ────────────────────────────────────────
        "001018" to "Broadcom",
        "0010C6" to "Broadcom",

        // ── MediaTek ────────────────────────────────────────
        "000CE7" to "MediaTek",

        // ── Texas Instruments ───────────────────────────────
        "001980" to "Texas Instruments",
        "D0394C" to "Texas Instruments",
        "D03972" to "Texas Instruments",

        // ── Nordic Semiconductor ────────────────────────────
        "CC2540" to "Nordic Semiconductor",
        "F0F5BD" to "Nordic Semiconductor",

        // ── Espressif (ESP32 BLE devices) ───────────────────
        "24A160" to "Espressif",
        "246F28" to "Espressif",
        "3092F6" to "Espressif",
        "A4CF12" to "Espressif",

        // ── Cypress / Infineon ──────────────────────────────
        "000AEB" to "Cypress Semiconductor",

        // ── Dialog Semiconductor ────────────────────────────
        "80EA96" to "Dialog Semiconductor",

        // ── OnePlus / BBK ───────────────────────────────────
        "94652D" to "OnePlus",
        "C0EEFB" to "OnePlus",

        // ── OPPO ────────────────────────────────────────────
        "3CCDDB" to "OPPO",
        "A0425F" to "OPPO",

        // ── Motorola ────────────────────────────────────────
        "005A39" to "Motorola",
        "E0757D" to "Motorola",

        // ── LG ──────────────────────────────────────────────
        "001C62" to "LG Electronics",
        "10F96F" to "LG Electronics",

        // ── Microsoft ───────────────────────────────────────
        "001DD8" to "Microsoft",
        "7C1E52" to "Microsoft",

        // ── Amazon ──────────────────────────────────────────
        "F0272D" to "Amazon",
        "7464A7" to "Amazon",
        "40B4CD" to "Amazon",

        // ── Fire-Boltt / Dafit ──────────────────────────────
        "C31039" to "Fire-Boltt",

        // ── Noise (Nexxbase) ────────────────────────────────
        "D83F1C" to "Noise",

        // ── Boat (Imagine Marketing) ────────────────────────
        "E81020" to "boAt",

        // ── Yucheng (sleep ring manufacturer) ───────────────
        "C3D0E5" to "Yucheng Technology",
        "F09F0C" to "Yucheng Technology"
    )
}
