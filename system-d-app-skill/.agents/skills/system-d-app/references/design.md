# Design

High-contrast, pixel style, drawn with normal vector rendering so it stays readable.

## Tokens
| Name | Value | Use |
|---|---|---|
| BgOled | #000000 | Backgrounds |
| InkWhite | #FFFFFF | Text, borders, dither |
| AcidLime | #C6FF00 | Main buttons, ON switches, break, verified |
| HazardRed | #FF3B30 | Overtime warning only |
| Touch | 48dp, 56dp | Minimum target, main button |

Pixel font for big numbers and headings, a plain sans for body text. Grey text must stay readable on black (contrast 4.5:1 or more).

## Progress bar
Exactly 8 segments, filling left to right. Filled = round(elapsed / total x 8). Example: 09:30 left of 25:00 shows 5 filled. Use this one component everywhere.

## Screens
1. **Focus:** countdown, bar, shield, "1 break left", Upload Proof.
2. **Session setup:** duration, breaks, allowed study app, select tasks from today's list, Start.
3. **Tasks and Proof:** Today and Session views with "done" counts, add task, proof vault, submit button.
4. **Reality:** waking years, share of waking life, app bars, **Export Report**.
5. **Rules:** blacklist or whitelist, app switches, daily limit, parent number, message preview, alert switch. Switch ON means blocked.
6. **Focus lock:** "Blocked: [app]", countdown, bar, task, **Return to Focus** (lime), Use Break, Upload Proof, Emergency Exit (hold 10s).
7. **Limit reached:** "Daily limit over", **Close** (lime), Unlock anyway, Emergency Exit.
8. **Overtime warning:** red border, "Parent SMS in 01:45", one solid red button **Close app**, Emergency Exit. No Upload Proof. If alerts are off, do not mention an SMS.

On screens 1 and 6 the proof button follows the proof rules in `rules.md`: **Add proof** in a 25-minute session, **Upload Proof** (disabled until allowed) in longer ones.

## Floating pill
Below the status bar (status bar height + 8dp), draggable left, centre or right. Shown only while this app is in the background. Under half the screen width, except the warning. Tap reopens the app, long-press drags.

| State | Width x height | Look | Content |
|---|---|---|---|
| Focus | 176 x 48dp | black, white border | shield, time, 8-segment bar |
| Break | 176 x 48dp | black, lime border | heart, BREAK 04:32 |
| Warning | 232 x 48dp | black, red border | SMS IN 01:45, CLOSE APP (tap closes the blocked app by going home) |
| Verified | 196 x 48dp | solid lime, black text | PROOF VERIFIED, 1.5 s |

The camera-wrap pill is a future idea. Do not build it.
