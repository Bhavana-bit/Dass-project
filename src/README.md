# Source Code

Place your project source files in this folder.

## Android App — Ring BLE Data Extraction

### Overview

The app connects to a YCBT-compatible smart ring over Bluetooth Low Energy
and extracts all stored health history data directly from the device.
This replaces the previous cloud-based Yucheng API approach — **no internet
connection or API credentials are required**.

### Key Components

| File | Purpose |
|------|---------|
| `app/libs/ycbtsdk-release-4.0.5.aar` | YCBT SDK binary (local AAR) |
| `extraction/sleepring/RingBleDataExtractor.kt` | Wraps the YCBT SDK to pull all history data types and serialise them to JSON |
| `HealthDataActivity.kt` | UI: "Fetch Ring Data" button → JSON preview → share via system share sheet |
| `HomeActivity.kt` | Wires the "Fetch Ring Data" button (visible when a device is connected) |
| `res/xml/file_paths.xml` | FileProvider paths for sharing exported JSON files |

### Data Flow

1. User connects to the ring via the BLE scanner on the Home screen.
2. User taps **Fetch Ring Data** → `HealthDataActivity` opens.
3. Tapping **Fetch Ring Data** in that screen calls `RingBleDataExtractor.extractAllHistoryAsJson()`.
4. The extractor sequentially fetches: Sport, Sleep, Heart Rate, Blood Pressure, Composite (SpO₂/temp/HRV/…), Comprehensive (lipids/uric acid/ketones), and Body/Pressure data.
5. Results are aggregated into a single JSON object and written to a cache file.
6. A monospace preview of the JSON is shown on screen.
7. Tapping **Share Raw Data** launches the Android share sheet (`Intent.ACTION_SEND`) with the JSON file attached via `FileProvider`.

### Adding the SDK

The YCBT SDK AAR lives at `app/libs/ycbtsdk-release-4.0.5.aar`.
It is referenced in `app/build.gradle.kts` via:

```kotlin
implementation(files("libs/ycbtsdk-release-4.0.5.aar"))
```

If you update the SDK version, replace the AAR file and update the filename
in `build.gradle.kts`.
