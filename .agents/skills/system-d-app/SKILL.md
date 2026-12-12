---
name: system-d-app
description: Build rules and UI design for System D, an offline Android screen-time reduction app for students (Kotlin, Jetpack Compose). Use for any work on its screens, app locking, focus timer, daily limit, floating pill, proof upload, parent SMS, waking-years report or export.
---

# System D: 1-Bit Pocket OS

A native Android app that helps students cut screen time. It adds friction. It is not a security lock, and a user can still force-stop or uninstall it. Never claim otherwise in the app or its docs.

## Read before coding
- `references/rules.md`: session, limit, overtime, SMS, proof and report behaviour.
- `references/design.md`: colours, sizes, screens and the floating pill.
- `resources/*.png`: design sheets for the look only. Where a sheet disagrees with the text, the text wins.

## Stack
- Kotlin, Jetpack Compose, minSdk 29.
- Room (SQLite) for all data. No server, no account, no analytics.
- Foreground service with `foregroundServiceType="specialUse"`, and inside its `<service>` element a `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="Keeps a student's focus timer and app lock running"/>`.
- `UsageStatsManager.queryEvents()` with `ACTIVITY_RESUMED` to detect the app in front.
- `TYPE_APPLICATION_OVERLAY` for the lock screen and pill. Do not add an Accessibility service.
- Permissions: PACKAGE_USAGE_STATS, SYSTEM_ALERT_WINDOW, FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED, REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, SEND_SMS, CAMERA, QUERY_ALL_PACKAGES.
- Ask for SEND_SMS only when the student turns parent alerts on. Ask for CAMERA only at first proof capture.

## Build order
Finish and test each stage before starting the next.
1. Project setup, theme, permission checklist.
2. Room data, quest log, blacklist and whitelist.
3. Focus timer service, breaks, floating pill. Test 30 minutes with the screen off on a real phone.
4. App detection, lock screens, daily limit, emergency exit.
5. Overtime warning and parent SMS.
6. Proof upload checks.
7. Waking years, time report, PNG and PDF export.
8. Signed APK, clean install test.

If time is short, cut OCR keyword matching first, then PDF export (keep PNG).

## Working rules
- Ask before changing any behaviour in `references/rules.md`.
- Put time values (25 min, 8 min, 10 min) in one config file so demo mode can shorten them.
- After each stage, say what was built, what was tested on a device and what was not. An emulator run is not a device test.
- Never put a real phone number in code, tests or screenshots.
- Do not invent student quotes, survey results or pilot numbers for the DTI material.
