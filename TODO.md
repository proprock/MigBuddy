# MigBuddy MVP implementation plan

The project owner approved this 27-task plan for [SPEC.md v0.2](./SPEC.md).

Build an unofficial Android companion that reminds a passenger to close a MigAppka ticket after leaving a vehicle and starting to walk. The passenger activates each session and closes the ticket manually.

## In scope

Follow [SPEC.md v0.2](./SPEC.md). AC numbers refer to §4. Start from an empty Android project. Use Kotlin, Gradle and Google Play Services activity transitions. The proposed baseline is Compose with Material 3, Android 10 (API 29) and local DataStore preferences. Confirm those choices in WD-001.

- Ship one passenger screen, background monitoring, a persistent reminder with Stop, and English, Polish and Russian resources.
- Include a debug-only Diagnostics screen and physical journey trials. Walking always reminds; a vehicle exit reminds after a vehicle entry (WD-032). WD-026 checks the rule against the targets.
- Keep ticket access, automatic activation, GPS, route and fare logic, custom classifiers, step counting, wearables, accounts, analytics and cloud services outside the MVP. Never transmit movement data.

## How to use this backlog

Work in order. **Needs** lists direct prerequisites. Names of packages, files and internal types are suggestions. Keep one app module unless evidence requires more. For each behavior, write the indicated failing test first, implement the smallest change and rerun the test. Use fake time and platform adapters in local tests. Keep physical checks separate.

Run the relevant checks from WD-001 and review the diff before closing a ticket. Record evidence in DONE.md when all its checks pass. Leave blocked work here with the missing evidence. Give new findings a fresh ID. Never mark a field test complete from a simulated callback.

## 1. Establish a build and test the platform assumptions

Completed; see [DONE.md](DONE.md).

## 2. Make session behavior deterministic

Completed; see [DONE.md](DONE.md) and [session core behavior](docs/session-core.md).

## 3. Connect the passenger screen

Completed; see [DONE.md](DONE.md).

## 4. Run one session across Android components

Completed; see DONE.md.

## 5. Make field observations reproducible

Completed; see DONE.md.

## 6. Validate and calibrate before release

- [ ] **WD-024 — Check real background behavior on a phone** (SPEC §§2.4–2.7, AC 1–3, 7–12)

  **Needs** WD-023. On physical Android hardware with Play Services, test walking without a ride, another app in front including MigAppka, locked screen, screen off and return to the app. Exercise each alert combination and both Stop paths. Include denied permissions, blocked notifications, Do Not Disturb, process recreation and manual restart after force-stop or reboot.

  **Prepared:** `docs/phone-checklist.md` has 13 checks and a results table. `ManualReminderTrigger` (androidTest, run only with `-e manualTrigger true`) triggers a controlled reminder after a wait, for the locked-screen and app-in-front checks. Results are still to be collected with the owner.

  **Verify** record which checks used controlled inputs and which used real recognition. Confirm background entries appear in Diagnostics, sound and vibration cease on Stop and no session restarts by itself. Record unsupported cases explicitly and resolve detectable silent failures before trials.

- [ ] **WD-025 — Collect tram and bus journey evidence** (SPEC §§2.3, 2.7, AC 4–8, 11, 12)

  **Needs** WD-024. Run real boarding and alighting on both modes, including screen-off and locked journeys. Observe stops on board, traffic lights, walking inside the vehicle, resumed travel, immediate walking after exit and standing after exit before walking. Mark when a reminder would actually be useful.

  **Verify** complete the sheet for every trial, including false alarms and missing events. Compare observed behavior with classifications and callback delays. Verify a stationary stop alone gives no reminder, walking or a vehicle exit after an entry gives one, and Stop ends it. Count reminders caused by walking inside the vehicle. Preserve contrary observations for WD-026. File defects with unique IDs.

- [ ] **WD-028 — Measure end-to-end reminder latency on Pixel 10 Pro** (SPEC §§2.2–2.4, 2.7, AC 2, 8, 11, 12)

  **Needs** WD-024, WD-025. During qualifying real journeys, use an independent synchronized observation or local timestamped recording to capture the actual Watch my back button press, first walking step after leaving the vehicle, and first audible and/or perceptible reminder. Record the measurement method and its precision. Use the same timeline for the app's activation, monitoring cutoff, original WALKING ENTER event time, callback receipt and alert startup. Test both a foreground app and a locked Pixel 10 Pro; include repeated trials and missing reminders.

  **Verify** report button-press-to-signal and actual-first-step-to-signal latency separately for every qualifying trial, including the five-second activation delay in the former. Separate recognition delay (first step to event time), callback delivery delay (event time to receipt), and alert startup delay (receipt to actual output). Report individual measurements and summary statistics; never infer physical walking onset from WALKING ENTER alone.

- [ ] **WD-033 — Align the field targets with the walking rule** (SPEC §2.3, AC 4–5; blocks WD-025 sign-off)

  **Context.** Under WD-032 walking always reminds, but docs/field-test-sheet.md still counts a reminder in a journey without a ride as a false alarm, keeps a 0 target for it and offers a walk-only control. A walk-only trial now always fails that target, while docs/phone-checklist.md row 2 expects a reminder.

  **Proposed:** count only reminders while still on board as false alarms; a walk-only control expects a reminder. The targets were agreed with the owner, so wait for the owner's decision.

  **Verify** the sheet, the checklist and SPEC AC 4–5 describe the same expectations.

- [ ] **WD-031 — Option to skip reminders at transfers** (future, after release; SPEC §5 candidate)

  **Context.** Today every exit ends the ride: the passenger stops the ticket on leaving and activates a new one in the next vehicle, so the app reminds at every exit. The owner asked for a future checkbox to ignore intermediate stops, for example on rides where one ticket covers a transfer.

  **Open questions before design:** how the app learns which exit is final (a time limit, a count of exits, or a manual Stop only); whether monitoring re-arms automatically after a skipped exit; how the option is shown on the passenger screen and in the notification.

  **Verify** agree the behaviour with the owner, update SPEC, then add state machine and screen tests. Field-check a transfer ride with the option on and off.

- [ ] **WD-026 — Check the detection rule against the targets** (SPEC §§2.3, 2.7, AC 11, 13)

  **Needs** WD-025, WD-028. WD-032 replaced the correlation window with the walking-or-exit rule, so there is no window to select. Report trial counts, misses, false positives and reminder delays by mode and screen state. Separate missing classifications and blocked delivery from rule errors, and count false alarms from walking inside a vehicle. Repeat field trials where the evidence is inconclusive.

  **Verify** compare results with WD-023 targets. Document the tradeoff, limitations and evidence. If the rule misses the targets, keep release blocked and record the remaining issue for the owner. Step confirmation remains outside MVP.

- [ ] **WD-027 — Audit the release build and close acceptance** (SPEC §§3–5, AC 1–13)

  **Needs** WD-026. Run the clean build and test matrix again. Inspect the merged release manifest, packaged resources, code and local storage after use. Confirm the release has no Diagnostics entry, experimental controls, detailed activity logs, persistent movement history or movement uploads.

  Install a release variant on physical hardware and repeat a background ride, locked-screen reminder and both Stop paths across separate sessions. Check the passenger screen, languages, saved settings and denial recovery.

  **Verify** link each AC below to actual test results or field observations in the acceptance report. Record build identity, device limitations and unresolved defects. Keep this ticket open until all 13 criteria have evidence. Publishing is a separate decision.

## Acceptance coverage

| SPEC §4 | Evidence to collect | Tickets |
| --- | --- | --- |
| 1 | Fresh install defaults and alarm selection | WD-008–010, WD-024 |
| 2 | Five visible ticks and cancellation without registration | WD-004, WD-010, WD-022 |
| 3 | Stop and active status only after successful registration | WD-004, WD-012–014 |
| 4 | One reminder for walking, or for a vehicle exit after an entry | WD-005, WD-007, WD-016, WD-032 |
| 5 | Exit without entry, early, stale and stationary cases | WD-005–006, WD-024–025, WD-032 |
| 6 | A vehicle entry alone gives no reminder | WD-006, WD-025, WD-032 |
| 7 | Independent outputs and immediate Stop | WD-014–016, WD-024 |
| 8 | Another app and locked-screen delivery | WD-002, WD-017, WD-024–025 |
| 9 | Preferences, locale and theme continuity | WD-008–010, WD-017, WD-021 |
| 10 | Inactive state and actionable failures | WD-011–014, WD-017 |
| 11 | Deterministic unit tests and physical journeys | WD-004–007, WD-022–025, WD-028 |
| 12 | Background diagnostics, short wall-clock log, copy and clear | WD-018–021, WD-024, WD-032 |
| 13 | Field-trial report and release inspection | WD-026–027 |
