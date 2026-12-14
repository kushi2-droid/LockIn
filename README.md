# LockIn

[![Download Latest APK](https://img.shields.io/badge/Download-Latest%20APK-FF5500?style=for-the-badge&logo=android&logoColor=white)](https://github.com/kushi2-droid/LockIn/releases/latest)

LockIn is an offline Android screen-time reduction app built for students as a **DTI (Design Thinking and Innovation)** college project. It adds deliberate friction around distracting apps using focus timers, daily usage limits, proof-of-study checks, and a waking-years usage metric—without accounts, servers, or internet access.

> **Status note:** All 8 build stages (Matte Hardware setup/theme, Room storage, to-do list, Blacklist/Whitelist app rules, focus timer/breaks/Normal vs Strict modes with Normal pause limits, time-of-day floating pill, entry-level `UsageStatsManager` detection, Focus Lock & Daily Limit overlays, deferred tomorrow rule-loosening, 10s Emergency Exit, 8m Overtime Warning + Red Pill, opt-in OS-confirmed Overtime & Pause Parent SMS alerts + 10m post-overtime lock, offline ML Kit proof verification / Proof Vault, debug-only MediaStore test log, Waking Years + receipt-style PNG/PDF Time Report export, and R8-optimized signed release APK clean install) have been tested on physical Android phones.

---

## Features

| Feature | Status | Summary |
|---|---|---|
| Setup & permission checklist | Done | Usage Access and Display Over Other Apps required; Notifications and battery exemption optional; vivo background setup note |
| To-do list & app rules | Done | Today/Session task lists and per-app blacklist/whitelist stored locally in Room |
| Focus sessions & breaks | Done | 25 / 45 / 60 / 90 min presets, Normal (10 / 15 / 20 min total pause limit, 2m warning, incomplete + locked on timeout) vs Strict prompt, up to 20% break time, one optional allowed study app, persistent across reboot |
| Floating timer pill | Done | Movable time-of-day overlay pill below the status bar (Focus, Break, Paused, Warning, and Verified states) while LockIn is in the background |
| Entry-level detection & lock shields | Done | `UsageStatsManager.queryEvents()` (`ACTIVITY_RESUMED` + `ACTIVITY_PAUSED`) entry-level Home bounce + Focus Lock / Limit Reached overlays, protected unlock/Settings/payment/proof flows, daily limits with tomorrow-deferred loosening, 10s hold emergency exit |
| Overtime, pause limit & parent SMS | Done | 8-minute warning screen (5s) -> red warning pill, opt-in OS-confirmed parent SMS at 10m overtime or exceeded Normal pause limit (independent 24h cooldowns, explicit dual-preview agreement), and hard lock without Unlock anyway past 10m overtime |
| Proof of study checks | Done | Live camera photo or session-modified PDF, SHA-256 & 64-bit `dHash` duplicate checks, offline ML Kit OCR (`>= 15` words + task keyword), Proof Vault, and Strict early finish |
| Automatic test log (debug builds) | Done | Debug-only MediaStore change log (`Downloads/LockIn/lockin_log_DATE.txt`, 2 MB max, 7-day retention, Share/Delete controls, zero PII; disabled in release builds) |
| Waking-years metric & report export | Done | 7-day rolling usage projection (`(daily hours / 16) x 50`), 8-segment per-app daily averages, weekly summary, and receipt-style PNG (`Pictures/LockIn`) & PDF (`Downloads/LockIn`) export |
| Signed release APK | Done | R8-optimized signed release build (Demo mode & debug logging stripped) verified by clean install on device |

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose (`minSdk 29` / Android 10+, application ID `com.krushi.systemd`)
- **Local Storage:** Room (SQLite)
- **Background & Locking:** Foreground `Service` (`foregroundServiceType="specialUse"`), `UsageStatsManager.queryEvents()`, `WindowManager` `TYPE_APPLICATION_OVERLAY`
- **Offline OCR & Export:** ML Kit Text Recognition (offline, Latin), Android `MediaStore` / `PdfDocument` (PNG / PDF)
- **Build System:** Gradle Kotlin DSL

---

## Build and Install

### Prerequisites
- **Android Studio** (or JDK + Android SDK with `platform-tools` / `adb`)
- A physical Android phone running **Android 10 (API 29)** or newer with USB Debugging or Wireless Debugging enabled

### Steps
1. Clone the repository:
   ```bash
   git clone https://github.com/kushi2-droid/LockIn.git
   cd LockIn
   ```
2. Build the debug APK and run unit tests:
   - **Windows:**
     ```powershell
     .\gradlew.bat testDebugUnitTest assembleDebug
     ```
   - **macOS / Linux:**
     ```bash
     ./gradlew testDebugUnitTest assembleDebug
     ```
   *(Android Studio creates `local.properties` automatically with your local SDK path; keep it untracked.)*
3. Install onto your connected phone:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
4. During setup, grant **Usage Access** and **Display Over Other Apps** to continue. **Notifications** and **Battery exemption** can be skipped and granted later. `SEND_SMS` is only requested when turning on parent alerts, and `CAMERA` is only requested at first proof capture.

### Signed Release APK
To build a signed release APK (`app/build/outputs/apk/release/app-release.apk`, with Demo mode and debug logging stripped and R8 enabled):
1. Generate a local `.jks` keystore outside the repository (e.g. via `keytool`) and create a gitignored `keystore.properties` file in the project root with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`.
2. Build and install:
   ```powershell
   .\gradlew.bat assembleRelease
   adb install app/build/outputs/apk/release/app-release.apk
   ```
*(Keep `.jks`/`.keystore` and `keystore.properties` untracked—never commit signing keys.)*

---

## Privacy

- **Fully offline:** LockIn does not declare `INTERNET`, has no backend server, creates no accounts, and sends no analytics or telemetry.
- **On-device data:** App selections, tasks, session timers, usage metrics, proof hashes, and optional parent alert numbers remain on the device.
- **No Accessibility service or VPN:** Foreground app detection uses `UsageStatsManager`, and lock overlays use `TYPE_APPLICATION_OVERLAY`.

---

## Limits

- **Friction, not a security lock:** LockIn is designed to interrupt automatic scrolling habits. A student can still force-stop or uninstall the app from Android settings, or use the built-in 10-second hold Emergency Exit.
- **OEM background policies:** Some devices (such as vivo phones) apply extra auto-start and background battery controls outside Android's standard battery exemption prompt; those controls must be checked in device settings so timers are not killed when the screen is off.
- **Parent SMS constraints:** Opt-in alerts require cellular signal and a configured SMS SIM on the device.
