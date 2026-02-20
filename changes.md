# Changes — BT Device Filtering & UI Cleanup

## Overview

Two rounds of improvements were made to the SleepAlfa Android app:

**Round 1:** Bluetooth device list filtering, grouping, and sorting + UI cleanup across all screens.

**Round 2:** UI rework based on real-device testing — removed unused features, improved defaults, added device-type-specific icons (like blueman), fixed device card layout issues.

---

## Round 2 Changes (UI Rework)

### Removed Features

- **"Group by Manufacturer" chip and all grouping code** — removed `groupByManufacturer` state, `Header` sealed subclass, `buildGroupedList()`, and `HeaderViewHolder`. Section header layout is no longer used.
- **"Nearby" chip** — removed `nearbyOnly` filter and `NEARBY_RSSI_THRESHOLD` constant.
- **Sort chip in filter bar** — sort is no longer a chip in the scrollable filter bar.

### New Defaults

- **BLE Only: ON by default** — most wearables are BLE; classic devices are hidden unless user unchecks.
- **Sort: Signal Strength by default** — closest/strongest devices appear first automatically.
- **Hide Unnamed: ON by default** — devices with no advertised name (null/blank) are hidden.

### New Feature: Hide Unnamed Devices

- New "Named Only" filter chip (checked by default).
- Filters based on `BleDeviceInfo.hasName()` which checks `name != null && name.isNotBlank()`.
- Hides the many un-named BLE beacons that clutter scan results.

### Sort Redesign

- Sort selector moved from the chip bar to the **status row** as an always-visible clickable `TextView` with a dropdown arrow.
- Shows current sort mode ("Sort: Signal", "Sort: Name", "Sort: Default").
- Tapping it opens the same `PopupMenu` as before.

### Device Card Improvements

- **Device name now spans full width** — no longer truncated by the connect button on the right. Allows up to 2 lines.
- **Connect button replaced with icon button** — `ImageButton` using a custom `ic_connect.xml` drawable, positioned below the info rows (right-aligned). Saves horizontal space.
- **"Connected" label** — when connected, the icon is hidden and a green "Connected" text label appears in its place.
- **Device type badge fix** — badge is now left-aligned under the icon (not center-constrained between icon edges), uses white text on purple background, 9sp font, and has internal padding in the drawable to prevent text clipping (the "U" in "Unknown" was being cut off).

### Device-Category-Specific Icons

Like the blueman applet, each device now shows an icon appropriate to its Bluetooth device class:

| Major Device Class | Icon | Drawable |
|-------------------|------|----------|
| AUDIO_VIDEO | Headphones | `ic_headphones.xml` |
| PHONE | Smartphone | `ic_phone.xml` |
| COMPUTER | Laptop | `ic_computer.xml` |
| WEARABLE | Watch | `ic_watch.xml` |
| HEALTH | Heart | `ic_health.xml` |
| PERIPHERAL | Keyboard | `ic_keyboard.xml` |
| TOY | Gamepad | `ic_gamepad.xml` |
| (unknown/other) | Bluetooth logo | `ic_bluetooth.xml` |

Wearable and Health devices are tinted orange; all others are tinted purple.

### New Code in BleDeviceInfo.kt

- `hasName(): Boolean` — returns true if device has a non-null, non-blank advertised name.
- `getDeviceCategory(): DeviceCategory` — maps `majorDeviceClass` to a `DeviceCategory` enum value.
- `DeviceCategory` enum — AUDIO, PHONE, COMPUTER, WEARABLE, HEALTH, PERIPHERAL, TOY, UNKNOWN.

---

## 1. Bluetooth Device Filtering / Grouping / Ordering

### Architecture

Three new Kotlin files were created to support the filtering system:

| File | Purpose |
|------|---------|
| `bluetooth/OuiLookup.kt` | OUI (Organizationally Unique Identifier) lookup table mapping the first 3 bytes of a Bluetooth MAC address to manufacturer names. Contains ~100 entries covering Apple, Samsung, Google, Xiaomi, Huawei, Garmin, Fitbit, Polar, Oura, Whoop, Sony, Bose, Espressif, Nordic Semiconductor, and many more. |
| `bluetooth/DeviceFilterManager.kt` | Centralized filter/sort/group engine. Accepts raw `BleDeviceInfo` list and produces a display-ready list of `DeviceListItem` (sealed class with `Header` and `Device` subtypes). |
| `DeviceAdapter.kt` (rewritten) | Now supports two view types — section headers and device cards. Maintains an internal raw device list and delegates to `DeviceFilterManager` for reprocessing whenever filters change. |

### Three Filtering Approaches

All three approaches are implemented as **independently toggleable** Material Filter Chips in a horizontally scrollable bar at the top of the scanning area. They compose freely with each other:

#### 1.1 BLE Only Filter (`chipBleOnly`)

- **What it does:** Hides Classic Bluetooth devices, showing only BLE and Dual-mode devices.
- **Implementation:** `DeviceFilterManager` filters on `deviceType == BLE || deviceType == DUAL`.
- **Why:** Most wearables/health devices are BLE. This removes irrelevant Classic-only devices (printers, speakers, etc.) from the scan results.

#### 1.2 Group by Manufacturer (`chipGroupByMfr`)

- **What it does:** Clusters devices by their inferred manufacturer, adding section headers between groups.
- **Implementation:**
  - `OuiLookup.getManufacturerOrPrefix(mac)` extracts the first 6 hex characters of the MAC address (the OUI prefix) and looks it up in an internal table.
  - Known manufacturers display their name (e.g., "Apple", "Samsung", "Garmin").
  - Unknown OUI prefixes display as "OUI: AA:BB:CC" so you still see the grouping.
  - Groups are sorted alphabetically, with "Unknown" and raw-OUI groups pushed to the bottom.
- **UI:** Section headers show manufacturer name + device count (e.g., "Samsung — 3 devices").

#### 1.3 Sort by Signal Strength / "Nearby Devices" (`chipNearby` + Sort menu)

Two complementary features address the "nearby devices" requirement:

- **"Nearby" filter chip (`chipNearby`):** Only shows devices with RSSI ≥ −70 dBm, which corresponds to roughly 3–5 metres distance. This is the "proper nearby devices thing" — it applies an actual proximity cutoff rather than just reordering.
- **Sort: Signal Strength** (via the Sort popup menu): Reorders the entire list by RSSI descending (strongest signal = closest device first). Available alongside a "Sort: Name (A-Z)" option and the default discovery-order sort.

### Composition Examples

All filters compose. For example:

- **BLE Only + Nearby + Sort: Signal** → Shows only nearby BLE devices, strongest first.
- **BLE Only + Group by Manufacturer** → BLE devices clustered by manufacturer.
- **Group by Manufacturer + Sort: Signal** → All devices grouped by manufacturer, sorted within each group by signal strength.
- **All three + Sort: Name** → Nearby BLE devices, grouped by manufacturer, alphabetically sorted within each group.

### Sort Menu

The sort chip (labelled "Sort: Default" initially) opens a `PopupMenu` with three options:

- **Sort: Default** — discovery order (as devices are found during the scan)
- **Sort: Signal** — RSSI descending (strongest first / nearest first)
- **Sort: Name** — alphabetical A-Z, with unnamed devices pushed to the end

The chip label updates to reflect the active sort mode.

### Device Count Indicator

A new `txtDeviceCount` TextView in the status row shows:

- "`N` devices" when no filters are active
- "`N` of `M` shown" when filters reduce the visible set

---

## 2. UI Cleanup

### 2.1 Home Screen (`activity_home.xml` + `HomeActivity.kt`)

| Change | Detail |
|--------|--------|
| **Top bar** | Welcome text + logout button now live in a proper `LinearLayout` bar with consistent padding (16dp horizontal, 12dp vertical). Welcome text uses `Headline6` instead of `Headline5` for better proportion. |
| **Filter bar** | New horizontally-scrollable chip bar with filter chips and sort button, including a thin vertical divider between filter and sort sections. Fading edges for visual scroll hint. |
| **Status row** | Status text, device count, and progress spinner now live in a single horizontal `LinearLayout` with proper alignment. Progress spinner fixed to 20×20dp instead of variable size. |
| **Scan button** | Now uses `MaterialButton` with `cornerRadius="8dp"` and proper horizontal margins. |
| **Connected state card** | Replaced bare `ConstraintLayout` with a `MaterialCardView` (16dp corner radius, 2dp elevation). Green connection indicator dot + bold title. Disconnect button now uses red text + red outlined style for better affordance. |
| **Bug fix** | Removed stray `x` character on line 376 that was a syntax error (between Bluetooth-enabled check and Location check in `startBleScan()`). |

### 2.2 Device Card (`item_device.xml`)

| Change | Detail |
|--------|--------|
| **Card type** | Migrated from `CardView` to `MaterialCardView` with 12dp corner radius and 1dp elevation (flatter, more modern). |
| **Signal strength indicator** | New 4dp-wide coloured strip on the left edge of the card. Colour maps to signal quality: green (excellent), light green (good), orange (fair), red (weak). |
| **Signal label** | New "Excellent" / "Good" / "Fair" / "Weak" text next to the dBm value, colour-coded to match the strip. |
| **Manufacturer info** | New `deviceManufacturer` TextView showing the OUI-inferred manufacturer name (hidden when unknown). |
| **Device type badge** | New small badge below the device icon showing "BLE", "Classic", "Dual", or "Unknown". Uses `bg_metric_badge` background. |
| **Icon improvements** | Wearable devices show star icon (orange), non-wearables show Bluetooth system icon (purple) instead of the generic help icon. Added `contentDescription` for accessibility. |
| **Layout** | Better spacing: 12dp vertical padding, 14dp start margin for text, ellipsis on device name, `maxLines=1`. |

### 2.3 Device Section Header (`item_device_section_header.xml`) — NEW

Simple horizontal layout with:

- Manufacturer name in `Overline` style, primary colour, 13sp, wide letter spacing
- Device count in `Caption` style, secondary text colour
- 16dp horizontal padding, 16dp top / 6dp bottom padding

### 2.4 Login Screen (`activity_login.xml`)

| Change | Detail |
|--------|--------|
| **Vertical centering** | Root layout now uses `gravity="center_vertical"` so the form is centred on screen. |
| **Padding** | Increased from 24dp to 32dp for better breathing room. |
| **Title** | Added `textStyle="bold"`, increased bottom padding to 24dp. |
| **Button** | Migrated to `MaterialButton` with `cornerRadius="8dp"`, increased top margin to 24dp. |
| **Toggle text** | Centred horizontally with `layout_gravity="center_horizontal"`, added 8dp padding for larger touch target. |
| **Spacing** | Password field margin-top increased from 12dp to 16dp for better grouping. |

### 2.5 Health Data Screen (`activity_health_data.xml`)

| Change | Detail |
|--------|--------|
| **Background** | Added explicit `colorBackground` for consistency. |
| **Header** | Title + subtitle now wrapped in a `LinearLayout` for tighter grouping. Title is now bold. |
| **Record list** | Added 12dp horizontal padding for card inset from screen edges. |
| **Buttons** | Migrated to `MaterialButton` with `cornerRadius="8dp"` and 16dp horizontal margins. Bottom button gets 12dp bottom margin. |
| **Health record card** | Corner radius increased from 8dp to 12dp; elevation reduced from 2dp to 1dp for flatter look. Removed stroke. |

### 2.6 Resource Additions

**`strings.xml`** — 12 new string resources:

- `filter_ble_only`, `filter_nearby`, `filter_group_manufacturer`
- `sort_default`, `sort_signal`, `sort_name`, `sort_by`
- `device_count`, `device_count_filtered`
- `connect`, `disconnect`, `device_connected`

**`colors.xml`** — 5 new colour resources:

- `signal_excellent` (#388E3C), `signal_good` (#689F38), `signal_fair` (#F9A825), `signal_weak` (#D32F2F)
- `surface_variant` (#F5F5F5)

**`menu/menu_sort.xml`** — NEW: Popup menu definition for the sort chip with three items.

---

## Files Changed Summary

### New Files

| Path | Description |
|------|-------------|
| `java/.../bluetooth/OuiLookup.kt` | MAC → manufacturer lookup (100+ OUI entries) |
| `java/.../bluetooth/DeviceFilterManager.kt` | Filter/sort engine with sealed `DeviceListItem` hierarchy |
| `res/layout/item_device_section_header.xml` | Section header layout for grouped device list |
| `res/menu/menu_sort.xml` | Sort popup menu definition |
| `res/drawable/ic_headphones.xml` | Headphones icon for AUDIO_VIDEO devices |
| `res/drawable/ic_watch.xml` | Watch icon for WEARABLE devices |
| `res/drawable/ic_phone.xml` | Smartphone icon for PHONE devices |
| `res/drawable/ic_computer.xml` | Laptop icon for COMPUTER devices |
| `res/drawable/ic_bluetooth.xml` | Generic Bluetooth icon (fallback) |
| `res/drawable/ic_speaker.xml` | Speaker icon (reserved) |
| `res/drawable/ic_keyboard.xml` | Keyboard icon for PERIPHERAL devices |
| `res/drawable/ic_gamepad.xml` | Gamepad icon for TOY devices |
| `res/drawable/ic_health.xml` | Heart icon for HEALTH devices |
| `res/drawable/ic_connect.xml` | Connect icon for device card button |

### Modified Files

| Path | Description |
|------|-------------|
| `java/.../DeviceAdapter.kt` | Full rewrite: flat adapter with device-category icons, ImageButton connect, no headers |
| `java/.../HomeActivity.kt` | Removed Nearby/Group chips, added Hide Unnamed chip, sort moved to status row as clickable TextView, BLE Only default on |
| `java/.../bluetooth/BleDeviceInfo.kt` | Added `hasName()`, `getDeviceCategory()`, and `DeviceCategory` enum |
| `java/.../bluetooth/DeviceFilterManager.kt` | Removed grouping/nearby, added hideUnnamed filter, defaults: bleOnly=true, sortMode=SIGNAL |
| `res/layout/activity_home.xml` | Simplified filter chip bar (2 chips), sort selector moved to status row, removed chip bar divider + sort chip |
| `res/layout/item_device.xml` | Device name spans full width (2 lines allowed), connect button replaced with icon button below info rows, badge left-aligned + white text, device-category-aware icon |
| `res/layout/activity_login.xml` | Centered layout, better spacing, MaterialButton, centered toggle |
| `res/layout/activity_health_data.xml` | Grouped header, horizontal padding, MaterialButtons, background colour |
| `res/layout/item_health_record.xml` | Updated corner radius and elevation |
| `res/values/strings.xml` | Added `filter_hide_unnamed`, removed `filter_nearby`/`filter_group_manufacturer` |
| `res/values/colors.xml` | 5 colour definitions for signal strength + surface variant |
| `res/drawable/bg_metric_badge.xml` | Added internal padding to prevent text clipping |
