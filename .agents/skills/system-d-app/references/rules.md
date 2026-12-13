# Behaviour rules

## Two separate controls
| Control | What the student sets | What happens |
|---|---|---|
| Daily limit | Total minutes per day for blocked apps | When used up, blocked apps lock until midnight |
| Focus session | Duration, breaks, task | Blocked apps lock for the session |

## Focus session
- Minimum 25 minutes. Presets 25, 45, 60, 90.
- Break count and length are chosen before starting, at most 20% of the session in total.
- Tasks for the session are selected from today's list, or added there and then. See To-do list.
- Rules, limits and parent settings are frozen while a session runs.
- One study app can be allowed for that session, chosen before starting.
- Focus mode prompt (after setting the timer and tapping Start): ask **Normal** or **Strict**.
  - **Normal:** allows pausing and resuming the focus timer from saved remaining time. Blocked apps remain locked while paused (only a break or Emergency Exit unlocks). Proof upload is not shown in Normal mode; sessions do not end early except via Stage 4 Emergency Exit (which logs them incomplete).
  - **Strict:** disables pausing and turning off early so the timer runs to 00:00 (only accepted proof on longer sessions or Stage 4 Emergency Exit can end early).
- The session ends at 00:00. Longer Strict sessions (45, 60, 90) can also end early with accepted proof.
- A running session is restored after reboot.

## To-do list
- **Today:** the student adds everything planned for the day.
- **Session:** before starting, the student selects which of today's tasks to work on.
- Tasks can be ticked off during or after a session. Show "2 of 4 done" for both the session and the day.
- Unfinished tasks stay on the list for the next day.
- The proof keyword can match the title of any selected task.

## Daily limit and overtime
1. Limit used up: show the Limit Reached screen. Main button **Close**. Small link **Unlock anyway**.
2. After Unlock anyway, count time only while a blocked app is in front and the screen is on. This is overtime.
3. Overtime adds up across the whole day. Closing the app or turning the screen off pauses the count and never resets it.
4. At 8 minutes: show the full-screen red Overtime Warning for 5 seconds, then shrink to the red floating pill so the app remains usable (counting down until SMS if alerts are on, or reading OVER LIMIT · CLOSE APP if alerts are off).
5. At 10 minutes: dispatch one parent SMS only if alerts are on (at most one per 24 hours, recorded and displayed as sent only after the OS confirms sending succeeded), and lock blocked apps again until midnight without offering Unlock anyway (only the 10-second Emergency Exit gives a temporary 5-minute unlock).
6. Unlock anyway is not offered during a focus session.
7. Once today's limit is used up, changes that loosen the rules (such as turning the daily limit off, raising the daily limit, unblocking any blocked app, or switching to a less restrictive mode) apply starting tomorrow instead of today.

## Emergency exit
- Hold for 10 seconds on any lock screen.
- Unlocks for 5 minutes, then locks again. 5 minute cooldown before it can be used again.
- Never counts as overtime and never sends an SMS.
- A focus session used this way is logged as incomplete.

## Always allowed
Phone dialer, emergency calls, Android Settings, default SMS app, launcher, keyboard, camera and file picker during proof upload, and this app.

## Proof of study
- Only shown during **Strict** focus sessions (removed from Normal mode).
- **25-minute Strict session:** no early finish. The button reads **Add proof**, saves to the proof vault and unlocks nothing.
- **Longer Strict sessions (45, 60, 90):** accepted proof ends the session early, only after 25 minutes of focus time, not counting breaks. Before that, the button is disabled and shows the time left.
- Photo: live camera only. PDF: modified during the session.
- Reject a file whose SHA-256 was used before, and a photo whose perceptual hash is very close to an earlier one. This catches near-identical shots, not every re-photo.
- OCR (ML Kit, offline): at least 15 words and one keyword from the task title. Test with real handwriting early. If it rejects honest notes, turn this check off and tell the user.
- Accepted proof shows PROOF VERIFIED for 1.5 seconds.

## Parent alert
- Off by default. The student enters the number and sees the exact message before turning it on.
- Message: "LockIn: [Name] used locked apps for 10 minutes after the daily limit."
- Sent on the default SMS SIM (`SubscriptionManager.getDefaultSmsSubscriptionId()`). If none is set, ask the student to choose a SIM when turning alerts on.
- API 31 and up: `context.getSystemService(SmsManager::class.java).createForSubscriptionId(subId)`. API 29 and 30: `SmsManager.getSmsManagerForSubscriptionId(subId)`. Never `SmsManager.getDefault()`.
- Needs mobile signal. Confirm sending via Android's `sentIntent` result (`RESULT_OK`), only show "SMS sent" when confirmed, and show in the app if sending failed.
- In Demo mode, send only to a separate typed demo phone number—never to the real parent number.

## Waking years
- Daily average = last 7 days of use of blocked apps.
- Waking years = (daily hours / 16) x 50. Waking-life share = daily hours / 16.
- Check value: 3h 30m a day gives 10.9 years and 22%.
- With under 7 days of data, show how many days the figure is based on.
- Always show the basis next to the figure: "at [daily average] a day, over 50 years".

## Time report
- Export button on the Reality screen. PNG to MediaStore.Images, PDF to MediaStore.Downloads.
- Shows: LockIn report title, date range, waking years, daily average per app, focus time **this week**, tasks done, proofs accepted, parent alerts sent.
- Label every figure as daily or weekly.

## Saved state
- Never keep timers only in memory. Save `sessionEndEpochMs`, `breakEndEpochMs`, `overtimeMs` and `lastSmsEpochMs` in Room, and rebuild from them after a reboot or process kill.
- Update `overtimeMs` every few seconds while it is counting.
- Daily limit and overtime are keyed by `LocalDate.now()` (YYYY-MM-DD). Do not rely on a midnight alarm.
- While the phone stays on, check timers against `SystemClock.elapsedRealtime()` so changing the clock does not end a session.

## Demo mode
Debug builds only (not available in the final signed release APK). Tap the version number 5 times. Show a DEMO label on screen.
- Demo mode keeps its own separate usage, overtime, and SMS cooldown counters, reset each time Demo mode is turned on.
- 25 min preset: 15 s. 45, 60 and 90 min presets: 60 s.
- Early proof unlock: after 5 s (longer presets only). Demo this on the 45 min preset.
- Daily limit: 20 s. Overtime warning: at 8 s (5 s full-screen warning, then red pill). SMS: at 20 s, then pill reads `OVER LIMIT · CLOSE APP`.
- Send demo SMS only to a separate typed demo phone number (never the real parent number).

## Distribution note
APK through GitHub Releases. Android developer verification is due to reach India in 2027 (no exact date seen), so check the current rules before release.
