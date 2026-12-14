# LockIn Design: Matte Hardware

Flat, tactile, like a well-made desk timer: matte off-white, white cards, dark mono type, one orange accent. Light theme only for now, with dark status bar icons.

## Colours
| Name | Value | Use |
|---|---|---|
| Matte | #EDEDE8 | Screen background |
| Card | #FFFFFF | Cards |
| Ink | #111111 | Main text |
| Muted | #5C5C57 | Secondary text |
| Line | #D4D4CF | Borders, dividers, empty segments |
| Orange | #FF5500 | Main buttons, filled segments, selected, switch ON |
| Charcoal | #161615 | Floating pill (Evening) |
| PillBezel | #2E2E2C | Evening pill border & empty segments |
| BreakPill | #F4F4F0 | Break and Paused pill background |
| AfternoonStone | #E8D9BC | Floating pill (Afternoon) |
| AfternoonBezel | #C2B294 | Afternoon pill border & tray border |
| Green | #16A34A | Break dot, verified |
| Red | #DC2626 | Overtime warning only |

White text on orange or green must be bold and at least 19sp so it stays readable. Do not use orange for small text.

## Type and shape
- Hybrid offline typography (no runtime downloads): JetBrains Mono (bundled with licence file) for big timers, numeric readouts (`tnum`), and uppercase hardware headings/tags; clean system SansSerif for section titles, body text, lists, buttons, and pill text labels for readability.
- Screen headings (`01 /` .. `04 /`) and buttons bold, in capitals. Body text in sentence case.
- Screen heading size 22sp, big timer about 72sp, body 15-16sp. Nothing under 12sp.
- Card corners 14dp, buttons 10dp, soft small shadow. Screen padding 24dp.
- Touch targets 48dp minimum, main buttons 56dp.

## Progress bar
Exactly 8 segments, filling left to right, in a thin bordered tray. Filled = round(elapsed / total x 8). Example: 09:30 left of 25:00 shows 5 filled. Use this one component everywhere.

## Navigation
Bottom bar with four tabs: Focus, Tasks, Reality, Rules. Only these four screens carry headings "01 /" to "04 /". No numbers on any other screen. No navigation on lock screens.

## Screens
1. **Setup:** LockIn heading, permission rows marked Required or Optional, each with Allow, the vivo help card, Continue.
2. **01 / Focus:** countdown, bar, status card ("Locked · Normal" / "Locked · Strict" / "Paused · Normal", "1 break left", **Pause timer** / **Resume focus** + **Pause left MM:SS** and 2-min pause warning in Normal only, **Use break** / **End break early**), current task, proof button (**Strict mode only**). With no session running, a Start session button.
3. **Session setup:** 25 / 45 / 60 / 90 buttons, breaks, pause limit for Normal mode (10 / 15 / 20 min, locked during session), allowed study app, today's tasks to select, Start -> prompt choosing **Normal** (can pause) or **Strict** (no pause/early off).
4. **02 / Tasks and Proof:** Today and Session views with "done" counts that match the list, add task, proof vault, Submit new proof.
5. **03 / Reality:** waking years in very large type, the basis line ("at 3h 30m a day, over 50 years"), share of waking life, app bars, Export Report.
6. **04 / Rules:** blacklist or whitelist, app switches, daily limit, parent alert row, "Rules locked during session", plus debug-only Test Log card (`SHARE LOG` / `DELETE LOGS`). Switch ON means blocked.
7. **Parent alert:** student name, parent number field, exact previews for **both** Overtime and Pause limit SMS messages, re-agreement notice when updated, SIM choice when no default SMS SIM is set, on/off switch (off by default, requests `SEND_SMS` only when turned on), SMS send/failure status for Overtime and Pause alerts, Save. In debug Demo mode only, shows a separate demo phone number field (never reuses the parent number).
8. **Focus lock:** "Blocked: [app]", countdown, bar, task, **Return to Focus** (orange), Use Break (outline), proof button (**Strict mode only**), emergency exit.
9. **Limit reached:** "Daily limit over", "[App] is locked until midnight", **Close** (orange), Unlock anyway (small link), emergency exit. Once 10m overtime is reached, locks again as **Overtime limit over** with **Close** and emergency exit only (no Unlock anyway).
10. **Overtime warning:** 4dp red border, heading "Parent SMS in 01:45" in red, "[App] is past today's limit" in the middle, one solid red **Close app** button, emergency exit. No proof button. Shown for 5 seconds at 8:00 overtime, then shrinks to the red Warning pill so the app remains usable until 10:00 overtime. If alerts are off, the heading is "Over your limit" and nothing mentions SMS.
11. **Time report:** LockIn report title, the fields in `rules.md`, Save PNG, Save PDF.

## Proof button
Shown during **Strict** focus sessions only (hidden in Normal mode) on Focus and Focus lock, following the proof rules in `rules.md`. 25-minute Strict session: **Add proof**. Longer Strict sessions: disabled grey "Upload proof in 12:00" until allowed, then **Upload proof** in orange.

## Emergency exit
Small text "Hold 10s for emergency exit" with a 48dp touch area. While held, a thin bar fills over 10 seconds. Releasing early resets it.

## Proof vault status
Green dot, "Verified", then the task name and time. Never show codes or file IDs.

## Floating pill
Below the status bar (status bar height + 8dp), draggable left, centre or right. Shown only while this app is in the background. Corner radius 24dp, 48dp tall. Under half the screen width, except the warning. Tap reopens the app, long-press drags the whole pill (no drag handle).

Focus pill adapts automatically to time of day:
- Morning (05:00–11:59): chalk white `#FFFFFF`, Line border, Ink `#111111` text/shield, orange dot & 8-segment bar.
- Afternoon (12:00–17:59): warm sunlit stone `#E8D9BC`, warm stone border `#C2B294`, Ink `#111111` text/shield, orange dot & 8-segment bar.
- Evening (18:00–04:59): charcoal `#161615`, 1dp dark bezel `#2E2E2C`, white text/shield, orange dot & 8-segment bar.

| State | Width | Look | Content |
|---|---|---|---|
| Focus | 176dp | time-of-day palette (Morning white, Afternoon warm stone, Evening charcoal) | orange dot, shield, time, 8-segment bar |
| Break | 176dp | #F4F4F0, 1dp Line border, Ink text | green dot, BREAK 04:32 |
| Paused | 176dp | #F4F4F0, 1dp Line border, Ink text (Normal mode) | muted dot, PAUSED 18:40 |
| Warning | 232dp | charcoal, 2dp red border | red triangle, SMS IN 01:45 · CLOSE APP (alerts off or in cooldown: OVER LIMIT · CLOSE APP). Tap goes home |
| Verified | 196dp | solid green, white bold | PROOF VERIFIED with a tick, 1.5 s |
