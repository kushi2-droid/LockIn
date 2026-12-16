# LockIn

[![Download Latest APK](https://img.shields.io/badge/Download-Latest%20APK-FF5500?style=for-the-badge&logo=android&logoColor=white)](https://github.com/kushi2-droid/LockIn/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-161615?style=for-the-badge)](LICENSE)
![Platform](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?style=for-the-badge&logo=android&logoColor=white)

**LockIn** is an offline Android screen-time reduction app built for students as a **DTI (Design Thinking and Innovation)** college project. Built in Kotlin and Jetpack Compose with a **Matte Hardware** UI, it adds deliberate friction around distracting apps using focus timers, daily usage limits, offline proof-of-study checks, and a waking-years usage metric—without accounts, servers, or internet access.

> **Verification status:** All 8 build stages—including entry-level `UsageStatsManager` detection, Pause Limit, overtime parent SMS alerts, offline ML Kit proof verification, receipt-style PNG/PDF Time Report export, and clean-install verification of the R8-optimized signed release APK—have been tested on physical Android devices.

---

## Download & Install (Prebuilt APK)

If you just want to try LockIn on your phone without building from source:

1. Download **`LockIn-v*-release.apk`** (and optionally `SHA256SUMS.txt`) from [GitHub Releases](https://github.com/kushi2-droid/LockIn/releases/latest).
2. *(Optional)* Verify the download checksum:
   - **PowerShell:** `Get-FileHash LockIn-v*-release.apk -Algorithm SHA256`
   - **macOS / Linux:** `sha256sum -c SHA256SUMS.txt`
3. Install the APK on an **Android 10 (API 29)+** phone (allow installing from your browser/files app if prompted).
4. Complete the setup checklist:
   - **Required to continue:** **Usage Access** and **Display Over Other Apps**
   - **Optional (can be granted later):** **Notifications** and **Battery optimization exemption**
   - **On-demand permissions:** `SEND_SMS` is requested only when enabling Parent Alerts, and `CAMERA` is requested only at first proof capture.

---

## Features

| Feature | Status | What It Does |
|---|---|---|
| **Setup & OEM Checklist** | Done | Guides required permissions (Usage Access, Display Over Other Apps), optional permissions (Notifications, Battery exemption), and OEM background tips (e.g., vivo auto-start/battery settings). |
| **To-Do List & App Rules** | Done | Local Room-backed Today/Session task lists paired with per-app Blacklist or Whitelist blocking modes. |
| **Focus Sessions & Breaks** | Done | `25 / 45 / 60 / 90` min presets, **Normal** mode (`10 / 15 / 20` min total pause budget with a 2m warning) vs **Strict** mode, up to 20% break time, one optional allowed study app, and reboot recovery. |
| **Floating Timer Pill** | Done | Movable time-of-day overlay pill anchored below the status bar (`Focus`, `Break`, `Paused`, `Warning`, and `Verified` states) while LockIn runs in the background. |
| **Entry-Level Detection & Shields** | Done | Processes `UsageStatsManager.queryEvents()` (`ACTIVITY_RESUMED` / `ACTIVITY_PAUSED`) to bounce Home and show Focus Lock or Limit Reached overlays while excluding unlock, Settings, payment, and active proof camera/picker flows; includes 10s-hold Emergency Exit and tomorrow-deferred rule loosening. |
| **Overtime, Pause Limit & Parent SMS** | Done | Shows an 8m full-screen warning (5s) before shrinking to a red warning pill, enforces a hard lock without *Unlock anyway* past 10m overtime, and supports opt-in OS-confirmed parent SMS alerts for 10m overtime or exceeded Normal pause limits (independent 24h cooldowns, dual-preview agreement). |
| **Proof of Study & Proof Vault** | Done | Verifies study breaks/early finishes offline using live camera photos or session-modified PDFs via SHA-256 + 64-bit `dHash` duplicate detection and offline ML Kit OCR (`>= 15` words + task keyword). |
| **Waking Years & Report Export** | Done | Computes 7-day rolling usage projection (`(daily hours / 16) x 50`), 8-segment per-app daily averages, weekly summary, and exports receipt-style PNG (`Pictures/LockIn`) and PDF (`Downloads/LockIn`) Time Reports. |
| **Debug Test Log & Signed Release** | Done | Debug builds write automatic MediaStore change logs (`Downloads/LockIn/lockin_log_DATE.txt`, 2 MB cap, 7-day retention, Share/Delete actions, zero PII); Demo mode and test logging are stripped from R8-optimized signed release builds. |

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose (`minSdk 29` / Android 10+, `targetSdk 37`, package `com.krushi.systemd`)
- **Local Persistence:** Room (SQLite)
- **Monitoring & Overlays:** Foreground `Service` (`foregroundServiceType="specialUse"`), `UsageStatsManager.queryEvents()`, `WindowManager` (`TYPE_APPLICATION_OVERLAY`)
- **Offline OCR & Export:** ML Kit Text Recognition (on-device Latin), `MediaStore`, `PdfDocument` (PNG / PDF)
- **Build & CI:** Gradle Kotlin DSL, R8 optimization, GitHub Actions signed release workflow

---

## Project Structure

```text
app/src/main/java/com/krushi/systemd/
├── apps/          # Installed launcher app discovery & icons
├── config/        # App preferences & session/demo configuration
├── data/          # Room database, DAOs, entities, and rule/overtime models
├── logging/       # Debug-only MediaStore diagnostic test logger
├── monitor/       # UsageStatsManager event tracking & foreground enforcement
├── overlay/       # Lock screens, overtime warning, and floating timer pill
├── permissions/   # Onboarding & runtime permission state checks
├── proof/         # Camera/PDF capture, SHA-256/dHash checks, offline ML Kit OCR
├── reality/       # Waking-years math & receipt PNG/PDF Time Report exporter
├── service/       # Foreground monitoring service, boot recovery & notifications
├── sms/           # Opt-in parent SMS dispatch with cooldowns & confirmation
├── timer/         # Timestamp-driven focus, break, pause & emergency-exit timers
└── ui/            # Matte Hardware theme, components & Jetpack Compose screens
```

---

## Build from Source

### Prerequisites
- **Android Studio** (or **JDK 17** + Android SDK Platform **37** with `platform-tools` / `adb`)
- A physical Android phone running **Android 10 (API 29)** or newer with USB Debugging or Wireless Debugging enabled

### Debug Build & Unit Tests
1. Clone the repository:
   ```bash
   git clone https://github.com/kushi2-droid/LockIn.git
   cd LockIn
   ```
2. Run unit tests and assemble the debug APK:
   - **Windows (PowerShell):**
     ```powershell
     .\gradlew.bat testDebugUnitTest assembleDebug
     ```
   - **macOS / Linux:**
     ```bash
     ./gradlew testDebugUnitTest assembleDebug
     ```
   *(Android Studio generates `local.properties` with your local SDK path automatically; keep it untracked.)*
3. Install onto a connected device:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

### Signed Release Build
Release builds strip Demo mode and debug logging and enable R8 optimization:
1. Create a `.jks` keystore outside the repository (e.g., via `keytool`) and add a gitignored `keystore.properties` file in the project root containing `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`.
2. Build and install:
   ```powershell
   .\gradlew.bat assembleRelease
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```
   Automated tagged releases (`v*`) are also built and published by [`.github/workflows/release.yml`](.github/workflows/release.yml), producing `LockIn-<tag>-release.apk` and `SHA256SUMS.txt`.

---

## Privacy

- **100% offline:** `INTERNET` and `ACCESS_NETWORK_STATE` permissions are explicitly removed from the manifest (`tools:node="remove"`), `android:allowBackup="false"` is set, and there are no accounts, backend servers, or analytics.
- **On-device storage:** App rules, tasks, focus timers, usage history, proof hashes, and optional parent phone numbers stay locally on the phone.
- **No Accessibility Service or VPN:** App detection uses `UsageStatsManager`, and blocking uses standard `TYPE_APPLICATION_OVERLAY` windows.

---

## Limits

- **Deliberate friction, not a security lock:** LockIn is designed to interrupt automatic app-opening habits. A student can still force-stop or uninstall the app from Android settings, or use the built-in 10-second hold Emergency Exit.
- **OEM background restrictions:** Devices with aggressive background task killers (such as vivo phones) enforce separate auto-start and battery controls outside Android's standard battery exemption prompt; enable those in device settings so timers stay alive with the screen off.
- **Parent SMS dependency:** Opt-in parent alerts require cellular signal and an active SMS-capable SIM card.

---

## License

Licensed under the [MIT License](LICENSE).
