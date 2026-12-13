---
name: system-d-app
description: Build rules and Matte Hardware UI design for LockIn, an offline Android screen-time reduction app for students (Kotlin, Jetpack Compose). Use for any work on its screens, theme, app locking, focus timer, daily limit, floating pill, proof upload, parent SMS, waking-years report or export.
---

# LockIn: Matte Hardware

A native Android app that helps students cut screen time. It adds friction. It is not a security lock, and a user can still force-stop or uninstall it. Never claim otherwise in the app or its docs.

This version replaces the old black "1-Bit Pocket OS" look. If any of that styling is in the code (black background, lime, pixel font), restyle it to `references/design.md` before adding new features.

## Read before coding
- `references/rules.md`: session, limit, overtime, SMS, proof and report behaviour.
- `references/design.md`: colours, type, screens and the floating pill.
- `resources/*.png`: style references only. Do not copy their text or numbers. Where a picture disagrees with the text, the text wins.

## Stack
- Kotlin, Jetpack Compose, minSdk 29. Package and application ID `com.krushi.systemd`.
- Room (SQLite) for all data. No server, no account, no analytics.
- Foreground service with `foregroundServiceType="specialUse"`, and inside its `<service>` element a `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="Keeps a student's focus timer and app lock running"/>`.
- `UsageStatsManager.queryEvents()` with `ACTIVITY_RESUMED` to detect the app in front.
- `TYPE_APPLICATION_OVERLAY` for the lock screen and pill. Do not add an Accessibility service.
- Permissions: PACKAGE_USAGE_STATS, SYSTEM_ALERT_WINDOW, FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED, REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, SEND_SMS, CAMERA, QUERY_ALL_PACKAGES.
- Only Usage Access and Display Over Other Apps are required to continue past setup. Notifications and battery exemption can be skipped and granted later.
- Ask for SEND_SMS only when the student turns parent alerts on. Ask for CAMERA only at first proof capture.
- The test phone is a vivo. Show a short help card for auto-start and background battery use. Do not invent vivo menu names; ask the user to check them on the phone.

## Build order
Finish and test each stage before starting the next.
1. Project setup, theme, permission checklist.
2. Room data, to-do list, blacklist and whitelist.
3. Focus timer service, breaks, floating pill. Test 30 minutes with the screen off on a real phone.
4. App detection, lock screens, daily limit, emergency exit.
5. Overtime warning and parent SMS.
6. Proof upload checks.
7. Waking years, time report, PNG and PDF export.
8. Signed APK, clean install test.

If time is short, cut OCR keyword matching first, then PDF export (keep PNG).

## Working rules
- Ask before changing any behaviour in `references/rules.md`.
- Keep colours, fonts and sizes in one theme file. No hard-coded colours in screens.
- Put time values (25 min, 8 min, 10 min) in one config file so demo mode can shorten them.
- After each stage, say what was built, what was tested on a device and what was not. An emulator run is not a device test.
- Never put a real phone number in code, tests or screenshots.
- Do not invent student quotes, survey results or pilot numbers for the DTI material.
