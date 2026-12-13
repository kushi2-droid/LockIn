# LockIn

LockIn is an offline Android screen-time reduction app built for students as a **DTI (Design Thinking and Innovation)** college project. It adds deliberate friction around distracting apps using focus timers, daily usage limits, proof-of-study checks, and a waking-years usage metric—without accounts, servers, or internet access.

> **Status note:** Stages 1 through 4 (Matte Hardware setup/theme, Room storage, to-do list, Blacklist/Whitelist app rules, focus timer/breaks/Normal vs Strict modes, time-of-day floating pill, `UsageStatsManager` foreground detection, Focus Lock & Daily Limit overlays, deferred tomorrow rule-loosening, and 10s Emergency Exit) have been tested on the target vivo Android phone (interactive + instrumented device tests). Features marked **Planned** are in upcoming stages.

---

## Features

| Feature | Status | Summary |
|---|---|---|
| Setup & permission checklist | Done | Usage Access and Display Over Other Apps required; Notifications and battery exemption optional; vivo background setup note |
| To-do list & app rules | Done | Today/Session task lists and per-app blacklist/whitelist stored locally in Room |
| Focus sessions & breaks | Done | 25 / 45 / 60 / 90 min presets, Normal (pause/resume) vs Strict prompt, up to 20% break time, one optional allowed study app, persistent across reboot |
| Floating timer pill | Done | Movable time-of-day overlay pill below the status bar (Focus, Break, and Paused states) while LockIn is in the background |
| Foreground app detection & lock shields | Done | `UsageStatsManager.queryEvents()` (`ACTIVITY_RESUMED`) detection, Focus Lock & Limit Reached overlays, daily limits with tomorrow-deferred loosening, 10s hold emergency exit |
| Overtime warning & parent SMS | Planned | 8-minute warning screen/pill and opt-in parent SMS at 10 minutes (max 1 per 24h) |
| Proof of study checks | Planned | Live photo or session-modified PDF, duplicate hash checks, and offline ML Kit OCR for Strict sessions |
| Waking-years metric & report export | Planned | 7-day rolling usage projection (`(daily hours / 16) x 50`) with PNG and PDF export |
| Demo mode | Done | 5-tap version trigger that shortens focus, break, and daily-limit timers for demonstrations (overtime/SMS demo planned for Stage 5) |

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose (`minSdk 29` / Android 10+, application ID `com.krushi.systemd`)
- **Local Storage:** Room (SQLite)
- **Background & Locking:** Foreground `Service` (`foregroundServiceType="specialUse"`), `UsageStatsManager.queryEvents()`, `WindowManager` `TYPE_APPLICATION_OVERLAY`
- **Offline OCR & Export:** ML Kit Text Recognition (offline), Android `MediaStore` (PNG / PDF) — planned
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
