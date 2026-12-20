# MigBuddy MVP implementation plan

The project owner approved this 27-task plan for [SPEC.md v0.2](./SPEC.md).

Build an unofficial Android companion that reminds a passenger to close a MigAppka ticket after leaving a vehicle and starting to walk. The passenger activates each session and closes the ticket manually.

## In scope

Follow [SPEC.md v0.2](./SPEC.md). AC numbers refer to §4. Start from an empty Android project. Use Kotlin, Gradle and Google Play Services activity transitions. The proposed baseline is Compose with Material 3, Android 10 (API 29) and local DataStore preferences. Confirm those choices in WD-001.

- Ship one passenger screen, background monitoring, a persistent reminder with Stop, and English, Polish and Russian resources.
- Include a debug-only Diagnostics screen and physical journey trials. Ten seconds is the first experiment. WD-026 determines the release value.
- Keep ticket access, automatic activation, GPS, route and fare logic, custom classifiers, step counting, wearables, accounts, analytics and cloud services outside the MVP. Never transmit movement data.

## How to use this backlog

Work in order. **Needs** lists direct prerequisites. Names of packages, files and internal types are suggestions. Keep one app module unless evidence requires more. For each behavior, write the indicated failing test first, implement the smallest change and rerun the test. Use fake time and platform adapters in local tests. Keep physical checks separate.

Run the relevant checks from WD-001 and review the diff before closing a ticket. Record evidence in DONE.md when all its checks pass. Leave blocked work here with the missing evidence. Give new findings a fresh ID. Never mark a field test complete from a simulated callback.

## 1. Establish a build and test the platform assumptions

Completed; see [DONE.md](DONE.md).

## 2. Make session behavior deterministic

- [ ] **WD-003 — Define session inputs and outputs** (SPEC §§2.2–2.4, AC 2–7)

  **Needs** WD-001. In a platform-independent Kotlin package, model Idle, Countdown, Monitoring and Alerting. Represent registration in progress separately from confirmed monitoring. Define a session token, immutable alert choices, window duration, monitoring start time and pending evidence. Keep alarm sound references opaque to the core.

  Define inputs for user actions, timer ticks, registration results, transition batches and failures. Return state plus explicit commands for the platform to execute. Keep original event time and callback time in the same monotonic units. Inject the clock.

  **Verify** a fresh instance is Idle with no evidence or side effects. An inactive instance ignores callbacks. Starting with both alert methods off produces a validation result and no timer.

- [ ] **WD-004 — Implement activation and cancellation** (SPEC §§2.1–2.2, AC 2, 3, 10)

  **Needs** WD-003. On valid activation, allocate a new token, snapshot settings and clear prior evidence. Derive remaining seconds from a five-second monotonic deadline. Show 5 through 1. On expiry request registration once. Show a cancellable starting status until success. Only then enter Monitoring and establish the event cutoff.

  Cancel the timer on a second tap. Invalidate the token on cancellation or failure. A late successful registration must cause cleanup of that registration without disturbing a newer session.

  **Verify** advance fake time to 4.999 s and 5 s. Test a delayed tick, repeated expiry, cancellation at each stage, failure, late success after Stop and reactivation with a fresh token. No path reports Monitoring before success.

- [ ] **WD-005 — Correlate transitions using event time** (SPEC §2.3, AC 4, 5, 11)

  **Needs** WD-004. Accept only current-session events at or after the cutoff while Monitoring. Process each batch in event-time order. Record IN_VEHICLE EXIT and WALKING ENTER independently. Compare their absolute timestamp difference with the session window. Use an inclusive boundary as the proposed interpretation of “within”. No prior vehicle ENTER is required.

  **Verify** with a 10 s window, EXIT at +2 s and WALKING at +12 s match even when received together at +40 s. Reverse the order. Test one time unit outside the window, either event alone, unrelated activity, pre-activation events, a prior token and two events received together but far apart in event time.

- [ ] **WD-006 — Expire evidence and handle resumed travel** (SPEC §2.3, AC 5, 6, 11)

  **Needs** WD-005. Establish the ordering guarantees across callbacks from the platform references. Expire evidence only when later event times or a documented delivery bound rule out a valid partner. Never discard an entire delayed batch based on receipt time. If delivery can reorder events, document the retention policy and its limits and test it across batches.

  On IN_VEHICLE ENTER before a match, clear both pending kinds and retain a reset cutoff so older evidence cannot revive the pair. Define deterministic handling for equal timestamps. Keep eligible new evidence when an older event expires.

  **Verify** test EXIT → ENTER → WALKING and the reverse partial pair, a late pre-reset event, repeated same-kind events, an expired pair followed by a valid partner, and a valid pair split across delayed callbacks. Confirm a fresh pair after reset can still alert.

- [ ] **WD-007 — Make alerting and Stop idempotent** (SPEC §§2.2–2.5, AC 4, 7, 11)

  **Needs** WD-006. Commit Alerting on the first match before dispatching effects. Request unregistration and start the chosen outputs once. Ignore subsequent matches, including the rest of the same batch. Stop must invalidate the session, silence outputs, remove notifications, cancel work and clear evidence. Do not wait for remote cleanup to silence the phone.

  **Verify** count commands with fakes for duplicate batches, two valid pairs in one batch, Stop during alert startup, repeated Stop, a stale Stop from an old notification and a new session. Confirm one reminder per activation and no automatic restart.

## 3. Connect the passenger screen

- [ ] **WD-008 — Store alarm preferences locally** (SPEC §§2.1, 3, AC 1, 9)

  **Needs** WD-003. Implement a settings repository with sound enabled, vibration enabled and the system default alarm selected on first use. Store the sound reference and both switches together. Distinguish loading, missing settings and read/write errors. Keep movement and live session data out of this store.

  **Verify** test initial values, independent changes, reopening the store, a failed write and a failed read. A failed operation must not claim the choice was saved.

- [ ] **WD-009 — List and validate system alarms** (SPEC §§2.1, 2.4, AC 1, 7, 9)

  **Needs** WD-008. Wrap the system alarm catalog. Expose a default entry and available alarm titles with stable references. Resolve saved selections on load and before starting. If the selection disappears, explain the problem and offer the system default or vibration. Never silently enable a disabled method.

  **Verify** use a fake catalog with duplicate titles, a removed alarm and no usable sounds. Check on a phone that the selected entry survives relaunch and matches the system alarm list.

- [ ] **WD-010 — Render the single main screen** (SPEC §§2.1–2.2, 2.6, AC 1–3, 9)

  **Needs** WD-004, WD-009. Use default English resources for the title MigBuddy, the exact introductory sentence from §2.1, Sound alarm, the alarm dropdown, Vibration, a compact status and one primary button. Bind a preview or fake state holder first. Follow system light and dark themes.

  Disable the dropdown when sound is off. Explain why activation is unavailable when both switches are off. Lock preferences outside Idle. Render Watch my back, the live “Monitoring starts in 5 s…” countdown with cancellation, a pending registration status and Stop for Monitoring and Alerting.

  **Verify** UI tests cover every state, button action, enabled control and countdown value. Inspect light and dark layouts at large font size on a small screen. All controls must remain reachable.

- [ ] **WD-011 — Check prerequisites before starting** (SPEC §§2.5, 3, AC 10)

  **Needs** WD-002, WD-010. Declare applicable permissions from the version table. Request ACTIVITY_RECOGNITION and notification permission where required in response to activation. Check Play Services availability and whether required notifications can be shown. Explain denial, blocked settings or unavailable services with a recovery action. Return to Idle on failure.

  **Verify** fake each denial, permanent denial, cancelled prompt, unavailable services, duplicate permission result and successful retry. No rejected path starts a countdown or subscription. Test first-run prompts on the supported OS versions where behavior differs.

## 4. Run one session across Android components

- [ ] **WD-012 — Build the activity transition adapter** (SPEC §§2.3, 2.5, AC 3–6, 10)

  **Needs** WD-002, WD-007. Register exactly IN_VEHICLE EXIT, WALKING ENTER and IN_VEHICLE ENTER via the Transition API. Use a session-specific PendingIntent targeting a BroadcastReceiver. Follow the verified delivery rules from WD-002. Keep the same identity for removal. Report success and failure asynchronously.

  Validate incoming results, preserve all original timestamps, sample monotonic receipt time once per callback and forward the complete batch with its token. Report malformed payloads safely. Do not query GPS or poll sensors.

  **Verify** capture the request with a fake client. Check the three subscriptions, identity used for removal, multi-event conversion, missing result, registration failure, repeated removal and cleanup failure. Confirm real registration and removal on a phone.

- [ ] **WD-013 — Serialize commands outside the activity** (SPEC §§2.2–2.5, AC 2–7, 10)

  **Needs** WD-011, WD-012. Give one application-level coordinator ownership of the state machine, clock, timers and effect dispatch. Connect UI actions, permission results, receiver batches and registration callbacks through one ordered input path. Expose read-only state to the screen. Use fake notification and alarm adapters until WD-016. Follow the [WD-002 verified lifecycle](docs/platform-experiment.md): start the user-initiated foreground session while the activation activity is visible and before the countdown can outlive that visibility. Keep it alive until Stop or terminal failure. Use the appropriate foreground-service type for monitoring and switch to media playback for sound.

  Route detectable failures through the same owner. Cancel stale work, surface the cause and recovery step, and keep failed cleanup visible without accepting events for a closed session.

  **Verify** integration tests drive activation through registration to a match with the screen detached. Race Stop against registration success and two simultaneous matching inputs. Reattach the screen and confirm one current state, one subscription at most and one alert command.

- [ ] **WD-014 — Add monitoring and reminder notifications** (SPEC §§2.4–2.6, AC 7, 8, 10)

  **Needs** WD-013. Post a cancellable starting notification when required by the foreground-service lifecycle, and indicate Monitoring only after registration succeeds. Replace it on a match with “You have left public transport. Remember to close your ticket in MigAppka.” Put Stop on both notifications. Route it directly to the coordinator with the originating token. Use resources for channel names, text and actions.

  Use a sufficiently visible notification channel while keeping its own sound and vibration disabled when the alarm adapter owns those outputs. Handle blocked posting and removed permissions explicitly. Stop must dismiss all ongoing MigBuddy notifications.

  **Verify** inspect notification contents and actions for each state. Test Stop with the activity absent, a stale action after reactivation and failed posting. Verify an inactive session never leaves a monitoring notification.

- [ ] **WD-015 — Implement independent repeating alert outputs** (SPEC §§2.4–2.5, AC 7, 8)

  **Needs** WD-002, WD-009, WD-013. Use the background path verified in WD-002. Play the session’s selected system alarm repeatedly when enabled. Repeat a vibration pattern when enabled. Respect system notification, sound, vibration and Do Not Disturb settings. Do not change system volume or request an override.

  Keep handles for immediate cancellation. Prevent delayed startup after Stop. Release resources on Stop, teardown or startup failure. If one method fails, preserve any working enabled method and explain the failure. Keep the visual reminder available where permitted.

  **Verify** test sound only, vibration only, both, unavailable sound, partial failure, late startup and repeated shutdown. On hardware check repetition until Stop and system suppression. Record which restrictions affected playback.

- [ ] **WD-016 — Connect the full reminder flow** (SPEC §§2.2–2.5, AC 3, 4, 7, 8)

  **Needs** WD-014, WD-015. Replace the remaining fake adapters in the app. Connect the match to immediate unregistration, notification replacement and alert delivery. Route both Stop controls through the same teardown. Ensure no queued command can resume playback after cancellation.

  **Verify** drive the real coordinator with a test transition source. Start → countdown → registration → EXIT → WALKING → Alerting → Stop must end in Idle with no output or notification. Repeat in reverse event order, with notification Stop, and with failed unregistration. Confirm detection stops at the match even while the reminder continues.

- [ ] **WD-017 — Reconcile session state after lifecycle changes** (SPEC §§2.2, 2.5–2.6, AC 8–10)

  **Needs** WD-016. Keep the owner alive across activity recreation. For ordinary process recreation restore only verifiable live state or safely reset to Idle. Keep only the minimum cleanup information needed to remove orphaned work. Never persist a release movement history. Handle a receiver or Stop action arriving before the UI opens.

  Recheck detectable loss of prerequisites. Explain interrupted monitoring and require manual reactivation after a reset. Never start automatically after reboot or force-stop.

  **Verify** distinguish activity recreation, ordinary process death, force-stop and reboot in the test notes. Check each active phase, stale callbacks, permissions revoked during use and a subsequent clean start. No duplicate subscription, phantom active status or orphan alert may remain.

## 5. Make field observations reproducible

- [ ] **WD-018 — Instrument session decisions in debug builds** (SPEC §2.7, AC 12, 13)

  **Needs** WD-017. Add a diagnostics interface with a debug implementation and a release no-op. For every transition record activity, direction, original monotonic time, receipt time and delivery delay. Include callback order and the decision reason even for ignored, stale or duplicate events. Keep pair difference separate from delivery delay.

  Record activation, countdown completion, subscription results, state changes, matched and unmatched evidence, expiration, resets, alarm start, cancellation and errors. Allow only the required fields. Exclude coordinates, tickets, identifiers and raw payloads.

  **Verify** replay WD-005 and WD-006 examples into a test recorder. For events at +2 and +12 received at +40, expect delays of 38 and 28 seconds and a pair difference of 10 seconds. Check each rejection reason and lifecycle event.

- [ ] **WD-019 — Retain a bounded local debug log** (SPEC §2.7, AC 12, 13)

  **Needs** WD-018. Store entries in private debug storage independent of the screen. Document a fixed retention limit and evict oldest records first. Preserve chronological recording order and original event times for delayed batches. Support observing, copying a snapshot and clearing persisted and in-memory records. Never upload logs.

  **Verify** exceed the limit, reopen storage after recreation, append while no screen is attached and clear while records arrive. Confirm old records stay removed after reopening. Simulate storage failure and check that monitoring still works and the diagnostics error is visible.

- [ ] **WD-020 — Add the debug Diagnostics screen** (SPEC §2.7, AC 12, 13)

  **Needs** WD-019. Add a debug-only entry on the main screen. Show current state, pending evidence, active window and a live scrollable log. Provide Copy Logs and Clear Logs. Copy only on explicit action. Clearing the log must leave detection evidence intact.

  Start with 10 seconds. Validate the seconds input against empty, nonpositive and overflowing values. As a proposed policy, edit only in Idle and snapshot the value at activation. Keep experimental settings separate from the release constant.

  **Verify** change the window without rebuilding and replay a pair 11 seconds apart at settings of 10 and 12 seconds. Confirm only the second matches. Check live updates, copy contents, clear, recreation and events captured while backgrounded or locked.

- [ ] **WD-021 — Complete localization and appearance checks** (SPEC §2.6, AC 9, 12)

  **Needs** WD-020. Audit all passenger and debug strings, including validation, errors, permission explanations, notification channels and actions, accessibility labels and countdown plurals. Use English default resources with Polish and Russian translations. Follow the system or app locale and system theme without an in-app language picker.

  **Verify** compare resource keys and placeholders. Inspect all screens, status changes, notifications and countdown values 5 to 1 in en, pl and ru plus an unsupported locale. Check large text and screen-reader labels. Change locale and theme mid-session and confirm the same timer, registration or alarm continues.

## 6. Validate and calibrate before release

- [ ] **WD-022 — Run the automated acceptance scenarios** (SPEC §4, AC 1–12)

  **Needs** WD-021. Add any missing integration and device UI tests across the real screen, coordinator and adapters with fake external inputs. Cover first launch, relaunch, countdown cancellation, permission and registration errors, both event orders, no-match cases, resets, duplicate delivery, Stop from both surfaces and debug controls. Keep the default suite independent of live services.

  **Verify** run WD-001 build, unit, lint and connected checks. Record test names against AC numbers and identify cases still requiring real hardware. A passing injected flow cannot prove classification accuracy or locked-screen delivery.

- [ ] **WD-023 — Prepare a field test sheet and acceptance targets** (SPEC §§2.3, 2.7, AC 8, 11–13)

  **Needs** WD-022. Create an English calibration report template. Before trials agree with the owner on journey coverage and acceptable missed reminders, false alarms and delay. Record build, Android version, transport mode, screen state, window, observed boarding, exit and first walking times relative to session start, expected outcome and actual reminder time or absence.

  Include space for event times, receipt delays, pair difference, reset reasons, Stop results and OS restrictions. Include the timing fields required by WD-028. Use anonymous trial numbers. Keep raw logs local and exclude locations and identifiers from shared results.

  **Verify** dry-run one successful case and one missing-event case. Confirm the sheet captures a miss even when the log contains no transition and distinguishes a late callback from a wide event pair.

- [ ] **WD-024 — Check real background behavior on a phone** (SPEC §§2.4–2.7, AC 1–3, 7–12)

  **Needs** WD-023. On physical Android hardware with Play Services, test walking without a ride, another app in front including MigAppka, locked screen, screen off and return to the app. Exercise each alert combination and both Stop paths. Include denied permissions, blocked notifications, Do Not Disturb, process recreation and manual restart after force-stop or reboot.

  **Verify** record which checks used controlled inputs and which used real recognition. Confirm background entries appear in Diagnostics, sound and vibration cease on Stop and no session restarts by itself. Record unsupported cases explicitly and resolve detectable silent failures before trials.

- [ ] **WD-025 — Collect tram and bus journey evidence** (SPEC §§2.3, 2.7, AC 4–8, 11, 12)

  **Needs** WD-024. Begin at 10 seconds. Run real boarding and alighting on both modes, including screen-off and locked journeys. Observe intermediate stops, traffic lights, walking inside the vehicle, resumed travel, immediate walking after exit and standing after exit before walking. Mark when a reminder would actually be useful.

  **Verify** complete the sheet for every trial, including false alarms and missing events. Compare observed behavior with classifications and callback delays. Verify a stationary stop alone gives no reminder, a qualifying pair gives one, and Stop ends it. Preserve contrary observations for WD-026. File defects with unique IDs.

- [ ] **WD-028 — Measure end-to-end reminder latency on Pixel 10 Pro** (SPEC §§2.2–2.4, 2.7, AC 2, 8, 11, 12)

  **Needs** WD-024, WD-025. During qualifying real journeys, use an independent synchronized observation or local timestamped recording to capture the actual Watch my back button press, first walking step after leaving the vehicle, and first audible and/or perceptible reminder. Record the measurement method and its precision. Use the same timeline for the app's activation, monitoring cutoff, original WALKING ENTER event time, callback receipt and alert startup. Test both a foreground app and a locked Pixel 10 Pro; include repeated trials and missing reminders.

  **Verify** report button-press-to-signal and actual-first-step-to-signal latency separately for every qualifying trial, including the five-second activation delay in the former. Separate recognition delay (first step to event time), callback delivery delay (event time to receipt), and alert startup delay (receipt to actual output). If the vehicle-exit evidence arrives later, account for that wait separately. Report individual measurements and summary statistics; never infer physical walking onset from WALKING ENTER alone.

- [ ] **WD-026 — Select and document the production window** (SPEC §§2.3, 2.7, AC 11, 13)

  **Needs** WD-025, WD-028. Compare the baseline against candidate windows using the same recorded event order and reset rules. Report trial counts, misses, false positives and reminder delays by mode and screen state. Separate missing classifications and blocked delivery from timing errors. Repeat field trials where the evidence is inconclusive.

  **Verify** compare results with WD-023 targets. Document the chosen seconds, tradeoff, limitations and evidence even if retaining 10 seconds. Set the release value and test its boundary on either side. If no setting meets the targets, keep release blocked and record the remaining issue. Step confirmation remains outside MVP.

- [ ] **WD-027 — Audit the release build and close acceptance** (SPEC §§3–5, AC 1–13)

  **Needs** WD-026. Run the clean build and test matrix again. Inspect the merged release manifest, packaged resources, code and local storage after use. Confirm the release has no Diagnostics entry, experimental controls, detailed activity logs, persistent movement history or movement uploads. Verify the calibrated value works without debug preferences.

  Install a release variant on physical hardware and repeat a background ride, locked-screen reminder and both Stop paths across separate sessions. Check the passenger screen, languages, saved settings and denial recovery.

  **Verify** link each AC below to actual test results or field observations in the acceptance report. Record build identity, device limitations and unresolved defects. Keep this ticket open until all 13 criteria have evidence. Publishing is a separate decision.

## Acceptance coverage

| SPEC §4 | Evidence to collect | Tickets |
| --- | --- | --- |
| 1 | Fresh install defaults and alarm selection | WD-008–010, WD-024 |
| 2 | Five visible ticks and cancellation without registration | WD-004, WD-010, WD-022 |
| 3 | Stop and active status only after successful registration | WD-004, WD-012–014 |
| 4 | One reminder in either event order | WD-005, WD-007, WD-016 |
| 5 | Isolated, stale and stationary cases | WD-005–006, WD-024–025 |
| 6 | Resumed travel clears both kinds of evidence | WD-006, WD-025 |
| 7 | Independent outputs and immediate Stop | WD-014–016, WD-024 |
| 8 | Another app and locked-screen delivery | WD-002, WD-017, WD-024–025 |
| 9 | Preferences, locale and theme continuity | WD-008–010, WD-017, WD-021 |
| 10 | Inactive state and actionable failures | WD-011–014, WD-017 |
| 11 | Deterministic unit tests and physical journeys | WD-004–007, WD-022–025, WD-028 |
| 12 | Background diagnostics, copy, clear and live tuning | WD-018–021, WD-024 |
| 13 | Calibration report and release inspection | WD-026–027 |
