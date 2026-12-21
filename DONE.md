# MigBuddy completed work

## Stage 1

- [x] **WD-001 — Create a reproducible Android project** (SPEC §3, AC 1–13)

  **Needs** none. Confirm the application ID before using it in public builds. Check the installed Android Studio, JDK and SDK. Record compatible Gradle, plugin and Kotlin versions and the latest stable target supported by that toolchain. Confirm the proposed minimum SDK and UI stack. Compare alternatives and obtain agreement before adding dependencies beyond the agreed stack.

  Create the Gradle wrapper, one app module, a launcher activity, resource folders and local, device, debug and release source sets. Add the required `com.google.android.gms:play-services-location` dependency. Document setup and the actual commands in README.md.

  **Verify** from a clean checkout with `./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug`. Install the debug build on a phone and open the launcher. Document `./gradlew :app:connectedDebugAndroidTest` for later device tests. Distinguish empty suites from passing tests.

  **Evidence:** project scaffold and wrapper created on `feature/stage-1-platform`. All 94 Gradle tasks executed successfully in a clean source copy; debug and unsigned release APKs built, unit test task reported `NO-SOURCE`, and lint reported 0 errors and 8 warnings (dependency upgrades, backup rules and icon). Installed the debug APK on a physical Pixel 10 Pro (Android 17 / API 37). ADB installation succeeded and `am start -W` returned `Status: ok`; `dumpsys activity` confirmed `MainActivity` was the top resumed activity. Application ID is provisional until owner confirmation for public builds.

- [x] **WD-002 — Prove that a background transition can reach an alert** (SPEC §§2.3–2.5, 6, AC 8, 10)

  **Needs** WD-001. Check the linked Android references and current platform rules for the chosen SDKs. Write a version table covering permissions, notification channels, explicit PendingIntent delivery, receiver lifetime, background start limits and sustained playback. If a foreground service is needed, identify its permitted start point, type, permissions and shutdown path.

  Use a small debug experiment on a Play Services phone. Arm from a visible activity, put another app in front, then lock the phone. Check real transition delivery separately from a controlled attempt to start and stop a repeating alert. Label simulated inputs. Remove temporary triggers after the experiment.

  **Verify** record OS version, observed callbacks, playback, Stop and any restrictions in a short technical note. A foreground-only success does not establish background delivery. If Android blocks the proposed path, resolve the lifecycle design before building the dependent adapters. Do not add polling or bypass system policy.

  **Evidence:** [platform experiment notes](docs/platform-experiment.md). Pixel 10 Pro, Android 17/API 37. A background callback-started service started vibration but audio focus was denied. A fresh WALKING ENTER reached a user-initiated foreground session service while the screen was locked and noninteractive; the service changed type from `specialUse` to `mediaPlayback`, received audio focus and started both sound and vibration, confirmed by the owner. Activity Stop and controlled notification Stop released outputs and successfully unregistered. The historical event replay, permission and notification-channel evidence and selected lifecycle are documented. Temporary experiment components and the device log were removed; the baseline APK was reinstalled and launched. The build, release build and lint succeeded after cleanup; unit test task was `NO-SOURCE`. The tested source is preserved at `8806d2c`. Real tram/bus calibration and supported-version checks remain in later tasks.

## Stage 2

- [x] **WD-003 — Define session inputs and outputs** (SPEC §§2.2–2.4, AC 2–7)

  **Needs** WD-001. In a platform-independent Kotlin package, model Idle, Countdown, Monitoring and Alerting. Represent registration in progress separately from confirmed monitoring. Define a session token, immutable alert choices, window duration, monitoring start time and pending evidence. Keep alarm sound references opaque to the core.

  Define inputs for user actions, timer ticks, registration results, transition batches and failures. Return state plus explicit commands for the platform to execute. Keep original event time and callback time in the same monotonic units. Inject the clock.

  **Verify** a fresh instance is Idle with no evidence or side effects. An inactive instance ignores callbacks. Starting with both alert methods off produces a validation result and no timer.

  **Evidence:** `SessionContractTest` (4 tests). Validation tests failed before implementation, then all passed. Debug/release builds and lint passed. The core is platform-independent and contains no Android calls.

- [x] **WD-004 — Implement activation and cancellation** (SPEC §§2.1–2.2, AC 2, 3, 10)

  **Needs** WD-003. On valid activation, allocate a new token, snapshot settings and clear prior evidence. Derive remaining seconds from a five-second monotonic deadline. Show 5 through 1. On expiry request registration once. Show a cancellable starting status until success. Only then enter Monitoring and establish the event cutoff.

  Cancel the timer on a second tap. Invalidate the token on cancellation or failure. A late successful registration must cause cleanup of that registration without disturbing a newer session.

  **Verify** advance fake time to 4.999 s and 5 s. Test a delayed tick, repeated expiry, cancellation at each stage, failure, late success after Stop and reactivation with a fresh token. No path reports Monitoring before success.

  **Evidence:** `SessionActivationTest` (11 tests, 15 cumulative). All 11 assertions failed before implementation, then passed with the full build, unit and lint matrix. A registration in flight survives cancellation only as a token awaiting its result; late success emits cleanup for that token only.

- [x] **WD-005 — Correlate transitions using event time** (SPEC §2.3, AC 4, 5, 11)

  **Needs** WD-004. Accept only current-session events at or after the cutoff while Monitoring. Process each batch in event-time order. Record IN_VEHICLE EXIT and WALKING ENTER independently. Compare their absolute timestamp difference with the session window. Use an inclusive boundary as the proposed interpretation of “within”. No prior vehicle ENTER is required.

  **Verify** with a 10 s window, EXIT at +2 s and WALKING at +12 s match even when received together at +40 s. Reverse the order. Test one time unit outside the window, either event alone, unrelated activity, pre-activation events, a prior token and two events received together but far apart in event time.

  **Evidence:** `SessionCorrelationTest` (11 tests, 26 cumulative). Six positive/evidence assertions failed before the implementation, then all passed. Both event orders, inclusive boundary, delayed and unordered batches, cutoff, old token, unrelated and impossible future timestamps passed the full build/test/lint matrix. Alerting records the matched timestamps; platform effects are added by WD-007.

- [x] **WD-006 — Expire evidence and handle resumed travel** (SPEC §2.3, AC 5, 6, 11)

  **Needs** WD-005. Establish the ordering guarantees across callbacks from the platform references. Expire evidence only when later event times or a documented delivery bound rule out a valid partner. Never discard an entire delayed batch based on receipt time. If delivery can reorder events, document the retention policy and its limits and test it across batches.

  On IN_VEHICLE ENTER before a match, clear both pending kinds and retain a reset cutoff so older evidence cannot revive the pair. Define deterministic handling for equal timestamps. Keep eligible new evidence when an older event expires.

  **Verify** test EXIT → ENTER → WALKING and the reverse partial pair, a late pre-reset event, repeated same-kind events, an expired pair followed by a valid partner, and a valid pair split across delayed callbacks. Confirm a fresh pair after reset can still alert.

  **Evidence:** `SessionEvidenceTest` (11 tests, 37 cumulative). Seven reset assertions failed before implementation, then all passed, including out-of-order batches, ties, late reset, deduplication, delayed callbacks and new matches. Full build/test/lint passed. See [retention policy and platform references](docs/session-core.md); there is no documented inter-callback delivery bound, so retention is session-scoped, with expiry at a reset, match or Stop.

- [x] **WD-007 — Make alerting and Stop idempotent** (SPEC §§2.2–2.5, AC 4, 7, 11)

  **Needs** WD-006. Commit Alerting on the first match before dispatching effects. Request unregistration and start the chosen outputs once. Ignore subsequent matches, including the rest of the same batch. Stop must invalidate the session, silence outputs, remove notifications, cancel work and clear evidence. Do not wait for remote cleanup to silence the phone.

  **Verify** count commands with fakes for duplicate batches, two valid pairs in one batch, Stop during alert startup, repeated Stop, a stale Stop from an old notification and a new session. Confirm one reminder per activation and no automatic restart.

  **Evidence:** `SessionAlertTest` (11 tests, 48 cumulative). All 11 assertions failed before the effect implementation, then passed with the full build/test/lint matrix. The core commits Alerting before returning one unregister and one alert command; Stop invalidates the token, cancels local work and silences before remote cleanup. Both choice combinations, duplicate batches, stale notification Stop and new sessions are covered. Actual Android resource ownership remains in WD-012–WD-017.

## Stage 3

- [x] **WD-008 — Store alarm preferences locally** (SPEC §§2.1, 3, AC 1, 9)

  **Needs** WD-003. Implement a settings repository with sound enabled, vibration enabled and the system default alarm selected on first use. Store the sound reference and both switches together. Distinguish loading, missing settings and read/write errors. Keep movement and live session data out of this store.

  **Verify** test initial values, independent changes, reopening the store, a failed write and a failed read. A failed operation must not claim the choice was saved.

  **Evidence:** `AlarmSettingsRepositoryTest` (4 tests, 52 cumulative); four failing tests before implementation, then all passed, including reopening a real temporary DataStore, independent alarm/vibration/reference edits and read/write failure. DataStore Preferences 1.1.7 stores choices atomically; null reference represents system default. Loading is represented by the caller while the suspend operation is unresolved. Full build/test/lint succeeded (0 lint errors, 9 warnings).

- [x] **WD-009 — List and validate system alarms** (SPEC §§2.1, 2.4, AC 1, 7, 9)

  **Needs** WD-008. Wrap the system alarm catalog. Expose a default entry and available alarm titles with stable references. Resolve saved selections on load and before starting. If the selection disappears, explain the problem and offer the system default or vibration. Never silently enable a disabled method.

  **Verify** use a fake catalog with duplicate titles, a removed alarm and no usable sounds. Check on a phone that the selected entry survives relaunch and matches the system alarm list.

  **Evidence:** `AlarmResolutionTest` (7 tests, 59 cumulative), six expected failing assertions before implementation then all green. `AndroidAlarmCatalogTest` passed on physical Pixel 10 Pro, Android 17: real system URI/title matched, selected reference saved and recovered from a reopened temporary DataStore, and catalog resolution succeeded. User alarm settings were not changed. Full build/test/lint succeeded (0 lint errors, 9 warnings).

- [x] **WD-010 — Render the single main screen** (SPEC §§2.1–2.2, 2.6, AC 1–3, 9)

  **Needs** WD-004, WD-009. Use default English resources for the title MigBuddy, the exact introductory sentence from §2.1, Sound alarm, the alarm dropdown, Vibration, a compact status and one primary button. Bind a preview or fake state holder first. Follow system light and dark themes.

  Disable the dropdown when sound is off. Explain why activation is unavailable when both switches are off. Lock preferences outside Idle. Render Watch my back, the live “Monitoring starts in 5 s…” countdown with cancellation, a pending registration status and Stop for Monitoring and Alerting.

  **Verify** UI tests cover every state, button action, enabled control and countdown value. Inspect light and dark layouts at large font size on a small screen. All controls must remain reachable.

  **Evidence:** `PassengerControllerTest` (9 tests, 68 cumulative unit tests), `PassengerScreenTest` (12 tests) and `MainActivityTest` (live countdown survives activity recreation and can be cancelled) passed on the MigBuddy_API32 emulator, with the release build and lint (0 errors, 10 warnings). Light and dark layouts were inspected in the running app at the default size and at 320×480 dp with 2× font; all controls were reachable. Colours and shapes follow MigAppka screenshots supplied by the owner, without its logo or artwork. Poppins Regular and SemiBold (SIL OFL 1.1, from the Google Fonts repository) are bundled; Poppins has no Cyrillic, so Russian falls back to the system font. Polish and Russian screens were inspected during the countdown at the default size. The screen was not checked on a physical phone. No activity registration exists yet, so after the countdown the app returns to Idle and says monitoring is unavailable; WD-012 and WD-013 replace this.

- [x] **WD-011 — Check prerequisites before starting** (SPEC §§2.5, 3, AC 10)

  **Needs** WD-002, WD-010. Declare applicable permissions from the version table. Request ACTIVITY_RECOGNITION and notification permission where required in response to activation. Check Play Services availability and whether required notifications can be shown. Explain denial, blocked settings or unavailable services with a recovery action. Return to Idle on failure.

  **Verify** fake each denial, permanent denial, cancelled prompt, unavailable services, duplicate permission result and successful retry. No rejected path starts a countdown or subscription. Test first-run prompts on the supported OS versions where behavior differs.

  **Evidence:** implemented, with every case above covered by `PassengerPrerequisitesTest` (13 tests, 81 cumulative) and `PassengerScreenTest`. Real prompts were checked on API 32 and API 37 emulators: denial, permanent denial, settings recovery, grant and countdown. On API 37 also a theme change during the prompt, notifications denied alone, and disabled Play Services with its repair dialog. On the physical Pixel 10 Pro (API 37) the granted path reached the countdown. Lint reports 0 errors; `InvalidFragmentVersionForActivityResult` is suppressed in `MainActivity`, which is not a `FragmentActivity`. On an Android 10 (API 29) emulator the first denial explained the problem. “Deny & don’t ask again” led to the settings recovery, and granting in settings cleared the notice. A fresh grant reached the countdown. All 15 instrumentation tests passed on API 29, 32 and 37.

- [x] **WD-029 — Explain an unready default alarm** (SPEC §§2.1, 2.4, AC 1)

  Found during WD-011. On a freshly booted Android 10 emulator, the system default alarm was unreadable until media scanning finished. The screen said “The selected alarm is no longer available”, which misdescribes a default that is not ready yet. Distinguish a missing default from a removed selection, or retry the catalog once it becomes available. Activation must stay blocked until a readable sound exists or sound is disabled.

  **Verify** with a fake catalog whose default is temporarily unavailable, and on a freshly booted emulator.

  **Evidence:** a new `DefaultUnavailable` resolution replaces the misleading “selected alarm” message when the system default is chosen but unreadable. Try again and returning to the app re-read the catalog only while the chosen sound is unusable and the session is Idle. Activation stays blocked until then. Tests: `AlarmResolutionTest`, two new `PassengerControllerTest` cases (83 unit tests in total), and `PassengerScreenTest.unreadableDefaultExplainsDelayAndOffersRetry`; the first two controller tests failed to compile before the change. On a freshly wiped Android 10 emulator the new message and Try again appeared at first launch; after the media scan, Try again enabled Watch my back and the permission prompt followed. The release build succeeded, lint reported 0 errors, and all 16 instrumentation tests passed on API 29 and API 32.

## Stage 4

- [x] **WD-012 — Build the activity transition adapter** (SPEC §§2.3, 2.5, AC 3–6, 10)

  **Needs** WD-002, WD-007. Register exactly IN_VEHICLE EXIT, WALKING ENTER and IN_VEHICLE ENTER via the Transition API. Use a session-specific PendingIntent targeting a BroadcastReceiver. Follow the verified delivery rules from WD-002. Keep the same identity for removal. Report success and failure asynchronously.

  Validate incoming results, preserve all original timestamps, sample monotonic receipt time once per callback and forward the complete batch with its token. Report malformed payloads safely. Do not query GPS or poll sensors.

  **Verify** capture the request with a fake client. Check the three subscriptions, identity used for removal, multi-event conversion, missing result, registration failure, repeated removal and cleanup failure. Confirm real registration and removal on a phone.

  **Evidence:** `TransitionRegistrarTest` (9 tests) and `TransitionBatchTest` (5 tests), 97 unit tests in total; both failed to compile before the implementation. They cover the three subscriptions, removal identity (also after process recreation), multi-event conversion, missing token or result, invalid timestamps, registration failure, repeated and late removal, and cleanup failure with retry. Each session gets its own explicit, mutable broadcast PendingIntent; its token is in the intent data, so removal rebuilds an equal identity. The non-exported receiver samples receipt time once and forwards the whole batch to the session owner installed in WD-013. Until then, deliveries are logged and dropped. `GmsTransitionRegistrationTest` registered and removed a real subscription through Google Play services on the API 32 emulator and the physical Pixel 10 Pro (API 37). All 18 instrumentation tests passed on API 32, and lint reported 0 errors.

- [x] **WD-013 — Serialize commands outside the activity** (SPEC §§2.2–2.5, AC 2–7, 10)

  **Needs** WD-011, WD-012. Give one application-level coordinator ownership of the state machine, clock, timers and effect dispatch. Connect UI actions, permission results, receiver batches and registration callbacks through one ordered input path. Expose read-only state to the screen. Use fake notification and alarm adapters until WD-016. Follow the [WD-002 verified lifecycle](docs/platform-experiment.md): start the user-initiated foreground session while the activation activity is visible and before the countdown can outlive that visibility. Keep it alive until Stop or terminal failure. Use the appropriate foreground-service type for monitoring and switch to media playback for sound.

  Route detectable failures through the same owner. Cancel stale work, surface the cause and recovery step, and keep failed cleanup visible without accepting events for a closed session.

  **Verify** integration tests drive activation through registration to a match with the screen detached. Race Stop against registration success and two simultaneous matching inputs. Reattach the screen and confirm one current state, one subscription at most and one alert command.

  **Evidence:** `SessionCoordinator`, created by `MigBuddyApplication`, owns the `SessionMachine`, the clock, countdown timers and every command. UI actions, registration results and receiver batches go through one FIFO queue on the main thread, and inputs submitted during processing run after the current one. The screen reads `SessionView` (state, last issue with a serial, failed cleanup) and no longer has a machine or countdown of its own. `SessionCoordinatorTest` (14 tests) covers these paths with fakes: countdown ticks, cancellation without registration, a screen-detached activation through to a match, two simultaneous matches (one alert, one unregister), Stop racing a late registration (no subscription left), registration and service-start failures, issue serials, failed cleanup kept visible, closed-session events ignored, cleanup retried on the next start, and reentrant inputs. In total there are 111 unit tests.

  `SessionForegroundService` starts when the user activates, while the screen is visible. It always calls `startForeground` first and stops through a main-thread flag, never `stopService`, so a quick cancel cannot crash it. Its type is `specialUse` on API 34+ and switches to `mediaPlayback` for sound alerts; on API 29–33 the manifest types apply. The notification is a minimal placeholder: the final content, Stop action and reminder text belong to WD-014. Sound, vibration and the reminder notification are logging placeholders until WD-015/WD-016.

  Devices: on API 29 and 32 emulators all 19 instrumentation tests passed, including `MainActivityTest.countdownRegistersMonitoringAndStopReturnsToIdle` through real Play services. `dumpsys` showed the service in the foreground during the session and gone after Stop. A session started and then put behind the home screen (API 32) or a switched-off screen (API 29) still reached Monitoring. On the Pixel 10 Pro (API 37) the screen was switched off immediately after activation; registration was logged 5.02 s later while dozing, with the service in the foreground as `specialUse` (0x40000000). The session stayed in Monitoring for 14 minutes with the screen off. Stop from the app then removed the subscription and the service.

  Two defects were found on Android 10 and fixed. Play services 20.24 checks `com.google.android.gms.permission.ACTIVITY_RECOGNITION`, which is now declared. A failed registration then also showed a cleanup failure for a subscription that never existed; the registrar now skips removal after a failed request (`failedRegistrationHasNothingToRemove`). Orphaned subscriptions after process death remain WD-017.

- [x] **WD-014 — Add monitoring and reminder notifications** (SPEC §§2.4–2.6, AC 7, 8, 10)

  **Needs** WD-013. Post a cancellable starting notification when required by the foreground-service lifecycle, and indicate Monitoring only after registration succeeds. Replace it on a match with “You have left public transport. Remember to close your ticket in MigAppka.” Put Stop on both notifications. Route it directly to the coordinator with the originating token. Use resources for channel names, text and actions.

  Use a sufficiently visible notification channel while keeping its own sound and vibration disabled when the alarm adapter owns those outputs. Handle blocked posting and removed permissions explicitly. Stop must dismiss all ongoing MigBuddy notifications.

  **Verify** inspect notification contents and actions for each state. Test Stop with the activity absent, a stale action after reactivation and failed posting. Verify an inactive session never leaves a monitoring notification.

  **Evidence:** the foreground service owns one session notification whose content follows the session state. During the countdown and registration it reads “Starting monitoring…”; it shows the monitoring text only after registration succeeds. On a match it switches to the reminder channel with the exact SPEC text. Every state carries Stop. Stop is a broadcast to the non-exported `StopReceiver` with the originating token, routed straight to the coordinator, so an older notification cannot stop a newer session. The “Monitoring” (default importance) and “Reminders” (high importance) channels have sound and vibration disabled. Channel names, text and the action come from resources in all three languages.

  When Android blocks the shown notification, `SessionView.notificationsBlocked` makes the screen show the notifications-blocked notice with Open settings. On Stop, all MigBuddy notifications are cancelled and the service removes its own. `SessionCoordinatorTest` (18 tests) covers notification states, failed registration leaving no notification, a stale Stop token and blocked posting; `PassengerControllerTest` covers the blocked notice (116 unit tests in total). `SessionNotifierTest` checks content, channels and actions on the device. All 23 instrumentation tests passed on API 29 and 32 emulators. On both emulators, after closing the screen with Back, the active notification read “Starting monitoring…” and then the monitoring text, and Stop in the notification shade ended the session with no notification or service left. The reminder content on a real match, and the check on the Pixel, are part of WD-016.

- [x] **WD-015 — Implement independent repeating alert outputs** (SPEC §§2.4–2.5, AC 7, 8)

  **Needs** WD-002, WD-009, WD-013. Use the background path verified in WD-002. Play the session’s selected system alarm repeatedly when enabled. Repeat a vibration pattern when enabled. Respect system notification, sound, vibration and Do Not Disturb settings. Do not change system volume or request an override.

  Keep handles for immediate cancellation. Prevent delayed startup after Stop. Release resources on Stop, teardown or startup failure. If one method fails, preserve any working enabled method and explain the failure. Keep the visual reminder available where permitted.

  **Verify** test sound only, vibration only, both, unavailable sound, partial failure, late startup and repeated shutdown. On hardware check repetition until Stop and system suppression. Record which restrictions affected playback.

  **Evidence:** `AlertController` starts only the methods enabled for the session and runs them independently. Sound plays the exact selected alarm, or the system default when none is selected, through `MediaPlayer` with alarm audio attributes and transient audio focus, looping until stopped. An unreadable file is reported rather than replaced. Vibration repeats a waveform with alarm usage. A failure of one method does not stop the other or the reminder notification. A start for a session that was already stopped is ignored, a repeated start does not layer outputs, and repeated or stale shutdown is harmless.

  The coordinator publishes failed methods in `SessionView.alertFailures`, cleared on Stop. The screen names what failed: sound, vibration or both, with strings in all three languages. `AlertControllerTest` (8 tests), plus coordinator and controller tests, bring the unit total to 126. `AndroidAlertOutputsTest` checks on the device that a missing alarm file is reported, the default alarm plays and stops twice without error, and vibration starts and stops. All 26 instrumentation tests passed on the API 29 emulator. Real sound and vibration during a reminder on the Pixel are checked with the full flow in WD-016; API 32 runs at the end of the stage.

- [x] **WD-016 — Connect the full reminder flow** (SPEC §§2.2–2.5, AC 3, 4, 7, 8)

  **Needs** WD-014, WD-015. Replace the remaining fake adapters in the app. Connect the match to immediate unregistration, notification replacement and alert delivery. Route both Stop controls through the same teardown. Ensure no queued command can resume playback after cancellation.

  **Verify** drive the real coordinator with a test transition source. Start → countdown → registration → EXIT → WALKING → Alerting → Stop must end in Idle with no output or notification. Repeat in reverse event order, with notification Stop, and with failed unregistration. Confirm detection stops at the match even while the reminder continues.

  **Evidence:** the app has no fake adapters left: the real registrar, foreground service, `SessionNotifier` and `AlertController` (with Android sound and vibration) are connected in `MigBuddyApplication`. Stop from the screen and Stop from the notification both end in the coordinator's `SessionInput.Stop`, which runs the same teardown. `AlertController` ignores a start for a session that was already stopped, so a queued command cannot resume playback.

  `ReminderFlowTest` (JVM, 4 tests) drives the real coordinator, `TransitionRegistrar` and `AlertController` with a scripted transition source and fake platform outputs. Start → countdown → registration → EXIT → WALKING → Alerting → Stop ends in Idle with no output, notification, service or subscription. The same holds in reverse event order with notification Stop. With failed unregistration the reminder still plays, the cleanup failure is shown and retried on the next start, and late events after Stop do not restart output. In every case the subscription is removed at the match while sound and vibration continue. 130 unit tests in total.

  The device test `ReminderFlowTest` uses the real screen, coordinator, Play services registration, notification and alarm audio, and injects only the transition batch. It covers both event orders, screen Stop and notification Stop. It checks the reminder channel, `USAGE_ALARM` playback and, after Stop, Idle with no notification and no playback. All 28 instrumentation tests passed on the API 29 emulator. On the Pixel 10 Pro (API 37), `ReminderFlowTest`, `SessionNotifierTest`, `AndroidAlertOutputsTest` and `MainActivityTest` (11 tests) passed through `am instrument`, leaving no MigBuddy notification or service. Real recognition and locked-screen delivery remain for WD-024/WD-025.

- [x] **WD-017 — Reconcile session state after lifecycle changes** (SPEC §§2.2, 2.5–2.6, AC 8–10)

  **Needs** WD-016. Keep the owner alive across activity recreation. For ordinary process recreation restore only verifiable live state or safely reset to Idle. Keep only the minimum cleanup information needed to remove orphaned work. Never persist a release movement history. Handle a receiver or Stop action arriving before the UI opens.

  Recheck detectable loss of prerequisites. Explain interrupted monitoring and require manual reactivation after a reset. Never start automatically after reboot or force-stop.

  **Verify** distinguish activity recreation, ordinary process death, force-stop and reboot in the test notes. Check each active phase, stale callbacks, permissions revoked during use and a subsequent clean start. No duplicate subscription, phantom active status or orphan alert may remain.

  **Evidence:** the application-level `SessionCoordinator` already survives activity recreation, so rotation during monitoring keeps the same session (emulator check and `MainActivityTest.liveCountdownSurvivesRecreationAndCanBeCancelled`). For process death, `CleanupLedger` keeps only opaque session tokens whose subscription may exist. `PreferencesCleanupLedger` writes them with `commit()` before each request and removes them after a confirmed removal or a failed registration; backup is disabled. No times, activities or movement history are stored. `MigBuddyApplication.onCreate` calls `reconcile()` before any receiver or Stop action reaches the new process. It removes leftover subscriptions and notifications, stays Idle, and reports `MonitoringInterrupted`, which the screen explains in all three languages until the next action. A batch for a session this process does not run removes that subscription. A Stop action for an unknown token is ignored. The service is `START_NOT_STICKY` and there is no boot receiver, so nothing restarts by itself. Unit tests (8 new in `SessionCoordinatorTest`, 138 in total) cover recording before the request, forgetting after removal or failed registration, an orphan removed and explained, a clean start without a notice, a failed orphan removal retried on Start, and unknown-session batches. `PreferencesCleanupLedgerTest` checks persistence on the device.

  Test notes:
  - Activity recreation (rotation): monitoring continues.
  - Ordinary process death (`kill -9` as root on the API 29 emulator): without opening the UI, no process, service or notification remained, and the system did not restart the service. On opening, the interrupted notice appeared, the subscription was removed and the ledger was empty.
  - Force-stop: same result on the API 29 and API 32 emulators and on the Pixel 10 Pro.
  - Revoking activity recognition during monitoring kills the process: same result, and the next Start re-runs the prerequisite checks.
  - Reboot of the API 29 emulator: the app did not start after boot; on opening it explained the interruption and removed the subscription.
  - Each case was checked after Monitoring, the latest active phase; countdown and registration share the same ledger path.
  - Instrumentation: 29 tests passed on API 29 and API 32, the stage-end run.

  Not checked: `kill -9` on the Pixel (needs root), and losing Play services during a session (left to WD-024).

## Stage 5

- [x] **WD-018 — Instrument session decisions in debug builds** (SPEC §2.7, AC 12, 13)

  **Needs** WD-017. Add a diagnostics interface with a debug implementation and a release no-op. For every transition record activity, direction, original monotonic time, receipt time and delivery delay. Include callback order and the decision reason even for ignored, stale or duplicate events. Keep pair difference separate from delivery delay.

  Record activation, countdown completion, subscription results, state changes, matched and unmatched evidence, expiration, resets, alarm start, cancellation and errors. Allow only the required fields. Exclude coordinates, tickets, identifiers and raw payloads.

  **Verify** replay WD-005 and WD-006 examples into a test recorder. For events at +2 and +12 received at +40, expect delays of 38 and 28 seconds and a pair difference of 10 seconds. Check each rejection reason and lifecycle event.

  **Evidence:** `SessionMachine` now returns an `EventDecision` for every delivered transition. It carries the delivered batch index, the outcome (`STORED`, `MATCHED` with partner, `RESET`, `DUPLICATE`, `BEFORE_MONITORING`, `AFTER_RECEIPT`, `BEFORE_RESET`, `AFTER_MATCH`, `OTHER`, `STALE_SESSION`, `NOT_MONITORING`) and is listed in processing order. Matching behavior is unchanged.

  `SessionCoordinator` writes `DiagnosticRecord`s through `DiagnosticsRecorder`:
  - activation, state changes and countdown completion;
  - subscription results with reason;
  - each transition with kind, original event time, receipt time, delivery delay, batch position and outcome, plus the pair difference for a match, kept separate from delay;
  - the match, alarm start with failed methods, Stop with its source (screen or notification), errors, interruption after process death and malformed deliveries.

  The model allows only these fields: no tokens, alarm references, coordinates or raw payloads. The debug source set writes records to Logcat (`MigBuddyDiagnostics`; WD-019 adds the bounded log). The release source set uses `DiagnosticsRecorder.None`, and the release APK contains no diagnostics tag.

  Tests: `SessionDecisionTest` (4) and 5 new coordinator tests. The WD-005 example (+2 s and +12 s received at +40 s) records delays of 38 s and 28 s and a pair difference of 10 s. Rejection reasons, lifecycle order, resets, failures and interruption are covered (147 unit tests). Lint has no errors in debug and release. All 29 instrumentation tests passed on the API 29 emulator. There, a real session logged activation → countdown → REGISTERED → MONITORING → Stop(SCREEN) → REMOVED. No Pixel check was needed because nothing changed in hardware behavior.

- [x] **WD-019 — Retain a bounded local debug log** (SPEC §2.7, AC 12, 13)

  **Needs** WD-018. Store entries in private debug storage independent of the screen. Document a fixed retention limit and evict oldest records first. Preserve chronological recording order and original event times for delayed batches. Support observing, copying a snapshot and clearing persisted and in-memory records. Never upload logs.

  **Verify** exceed the limit, reopen storage after recreation, append while no screen is attached and clear while records arrive. Confirm old records stay removed after reopening. Simulate storage failure and check that monitoring still works and the diagnostics error is visible.

  **Evidence:**
  - **Where it lives.** `DiagnosticsLog` (debug source set only) is created by the application with `FileLogStorage` at `files/diagnostics/log.txt`. It does not depend on any screen. It exposes `entries` and `storageError` as flows, plus `snapshot()` for explicit copy and `clear()`.
  - **Retention.** The limit is fixed at 2,000 entries (documented in the README), with the oldest evicted first. The file is compacted when it reaches twice the limit.
  - **Ordering.** Entries keep recording order. A delayed batch keeps its original event time in its text, and transition text shows delay and pair difference separately.
  - **Disk work.** It runs in order on one background thread, so a clear always lands after earlier appends. Clear empties memory at once.
  - **Storage failures.** A failure is caught, kept in memory and reported in `storageError`; the next success clears it. Recording never throws into the session.
  - **Never uploaded.**
  - **Unit tests.** `DiagnosticsLogTest` (8, in `testDebug`) covers exceeding the limit, reopening in order, clear persisting after reopen, records arriving around a clear with deferred disk work, write and read failures, malformed lines and the transition text. In total there are 155 unit tests.
  - **Device tests.** `FileLogStorageTest` checks append, replace and read on the device. All 30 instrumentation tests passed on the API 29 emulator. There, a session started and then left behind Home with the screen off for 10 s was logged through MONITORING. After force-stop and reopening, the earlier entries were still in the file, followed by the interruption cleanup.
  - **Release builds** still use the no-op recorder.
  - **Not yet visible.** The storage error has no screen until WD-020, where it is checked on a device.

- [x] **WD-020 — Add the debug Diagnostics screen** (SPEC §2.7, AC 12, 13)

  **Needs** WD-019. Add a debug-only entry on the main screen. Show current state, pending evidence, active window and a live scrollable log. Provide Copy Logs and Clear Logs. Copy only on explicit action. Clearing the log must leave detection evidence intact.

  Start with 10 seconds. Validate the seconds input against empty, nonpositive and overflowing values. As a proposed policy, edit only in Idle and snapshot the value at activation. Keep experimental settings separate from the release constant.

  **Verify** change the window without rebuilding and replay a pair 11 seconds apart at settings of 10 and 12 seconds. Confirm only the second matches. Check live updates, copy contents, clear, recreation and events captured while backgrounded or locked.

  **Evidence:**
  - **Entry point.** Debug builds show a Diagnostics button at the end of the passenger screen. It comes from the debug source set through `DebugEntry`; release returns none. The release APK has no `DiagnosticsActivity` and no diagnostics strings (checked with aapt2).
  - **Screen contents.** `DiagnosticsActivity` shows the live session state, the active session's window, pending vehicle-exit and walking times with the last reset, a storage-error message, Copy Logs (clipboard only on tap), Clear Logs and a live log that auto-scrolls. Clear only touches the log; detection evidence stays in the coordinator.
  - **Window setting.** `WindowSetting` stores the experimental value in debug-only preferences, separate from `DEFAULT_WINDOW_NANOS`. It starts at 10 s and can be edited only while Idle. The coordinator now reads the window through a provider once per activation; release always supplies the constant. `parseWindowSeconds` rejects empty, non-numeric, nonpositive and too-large input (1–3600 s, including digit strings past `Long`).
  - **Unit tests.** `WindowInputTest` covers input validation. `SessionCoordinatorTest.windowIsReadAtActivationOnly` replays a pair 11 s apart: no match at 10 s (even after changing the setting mid-session), a match at 12 s on the next activation. 158 unit tests in total.
  - **Device tests on the API 29 emulator.** `DiagnosticsActivityTest` (4) covers live updates and copy to the clipboard, clear emptying the screen and file, validation messages and saving while Idle, and a storage failure shown while recording continues. `MainActivityTest.debugBuildOffersDiagnostics` checks the entry point. All 35 instrumentation tests passed.
  - **Manual check.** A session started with the screen off was later opened in Diagnostics. It showed MONITORING, the 10 s window, empty evidence, a locked window editor and the countdown and registration entries recorded while the screen was off. It survived rotation.
  - **Lint:** 0 errors in debug and release.

- [x] **WD-021 — Complete localization and appearance checks** (SPEC §2.6, AC 9, 12)

  **Needs** WD-020. Audit all passenger and debug strings, including validation, errors, permission explanations, notification channels and actions, accessibility labels and countdown plurals. Use English default resources with Polish and Russian translations. Follow the system or app locale and system theme without an in-app language picker.

  **Verify** compare resource keys and placeholders. Inspect all screens, status changes, notifications and countdown values 5 to 1 in en, pl and ru plus an unsupported locale. Check large text and screen-reader labels. Change locale and theme mid-session and confirm the same timer, registration or alarm continues.

  **Evidence:**
  - **Resource audit.** A script compared keys and placeholders for main and debug resources in en/pl/ru. There are no missing or extra keys and no placeholder mismatches; `app_name` is untranslatable.
  - **Plurals.** The countdown was the abbreviated “%d s”; it now uses `plurals/countdown_button` (en one/other; pl and ru one/few/many/other), so a screen reader hears “5 seconds”. The debug window-limit message was also converted. Lint reports no PluralsCandidate warning.
  - **Per-app language.** `generateLocaleConfig` with `resources.properties` (en-US default) adds `localeConfig` (en-US, pl, ru), so the Android 13+ per-app language setting lists the supported languages.
  - **Notification language.** `MigBuddyApplication.onConfigurationChanged` redraws the active session notification in the new language; the session itself is untouched (`configurationChangeRedrawsOnlyAnActiveSessionNotification`).
  - **Pixel 10 Pro, app language switched mid-session.** The switch used `cmd locale set-app-locales`, so the phone's system settings were untouched. The order was pl → ru → de (unsupported) → system. Screen, countdown (“za 1 sekundę…”), status, Stop and the notification changed language at once. German fell back to English. The Diagnostics log showed one activation and one registration, and the countdown completed 5.00 s after activation. The app locale was then reset.
  - **API 29 emulator, appearance.** At font scale 2.0 the passenger screen scrolls, the primary button stays visible and the notification text wraps. Dark mode switched during a session redrew the screen dark and kept the same session (one activation, one registration, countdown 5.00 s). Font scale and night mode were restored.
  - **Accessibility labels.** The alarm selector exposes “Alarm sound: …”. Status has a polite live region, and the countdown text is spoken in full words.
  - **Alarm continuity.** `ReminderFlowTest.reminderSurvivesActivityRecreation` checks that alarm playback continues while the activity is recreated, as a locale or theme change does.
  - **Tests.** 159 unit tests. All 36 instrumentation tests passed on API 29 and on API 32 (the stage-end run). On the Pixel, `ReminderFlowTest`, `MainActivityTest` and `DiagnosticsActivityTest` (10) passed.
  - **Not checked live.** A system-wide locale change on API 29 did not apply without a full reconfiguration, so the emulator was wiped back to English. System locale behavior is covered by the same resources as the per-app switch.

## Stage 6

- [x] **WD-030 — Choose the activation delay on the passenger screen** (owner request before WD-022; SPEC §§2.1–2.2, AC 1–2)

  Add a MigAppka-style delay selector (large round − and + buttons around a large number) in the alert section. Changing it updates the number in the introduction and the countdown on the button. Order the controls as delay, Vibration, Sound alarm, alarm list.

  **Evidence:**
  - **Model and storage.** `AlertChoices.countdownSeconds` (1–60 s, default 5) is saved with the other preferences under `countdown_seconds`. An out-of-range stored value falls back to 5.
  - **Session machine.** It counts down the chosen delay and rejects an out-of-range value with `InvalidCountdown`.
  - **Controller.** `changeCountdown(±1)` clamps to the range and, like the other preferences, is locked while a session is active.
  - **Diagnostics.** The activation record now includes the delay.
  - **Strings.** The introduction and the stepper's spoken value use plurals in en/pl/ru. The minus and plus buttons have spoken labels (“Shorter/Longer delay”), and they are disabled at the bounds.
  - **Docs.** SPEC §2.1, the detection algorithm and AC 1–2 are updated.
  - **Unit tests.** Countdown length, invalid delay, persistence with default and fallback, and stepping, bounds and locking; 164 unit tests in total.
  - **Screen tests.** `PassengerScreenTest.delayStepperUpdatesTextAndCountdown` checks the number, spoken value, introduction (“waits 6 seconds”, “1 second”), bounds and the button countdown (“60 seconds…”). `controlsAreOrderedDelayVibrationSoundSelector` checks the order.
  - **Device run.** All 38 instrumentation tests passed on the API 32 emulator, the emulator already running.
  - **Manual check.** Three taps on + set 8 s and the introduction changed. The countdown completed 8.00 s after activation according to the Diagnostics log. Light and dark themes were inspected.

- [x] **WD-022 — Run the automated acceptance scenarios** (SPEC §4, AC 1–12)

  **Needs** WD-021. Add any missing integration and device UI tests across the real screen, coordinator and adapters with fake external inputs. Cover first launch, relaunch, countdown cancellation, permission and registration errors, both event orders, no-match cases, resets, duplicate delivery, Stop from both surfaces and debug controls. Keep the default suite independent of live services.

  **Verify** run WD-001 build, unit, lint and connected checks. Record test names against AC numbers and identify cases still requiring real hardware. A passing injected flow cannot prove classification accuracy or locked-screen delivery.

  **Evidence:**
  - **Device suite without live services.** `MigBuddyApplication` exposes two overridable live-service boundaries: the Activity Recognition client and the prerequisite checker. `MigBuddyTestRunner` starts `TestMigBuddyApplication` with `FakePlayServices`, a scripted client that answers asynchronously and can fail on request. The real permission and notification checks are kept, and Play services availability is reported as available.
  - **Live test opt-in.** `GmsTransitionRegistrationTest.registersAndRemovesTheSessionSubscription` runs only with `liveServices=true`.
  - **Device settings protected.** `SessionTestRule` grants permissions, resets the fake, uses the default 5 s delay and restores the device's saved choices afterwards.
  - **New `AcceptanceTest` scenarios:** cancelled countdown registers nothing; registration failure is explained and inactive; lone, distant and reset-separated evidence keeps monitoring silently; duplicate and second matching batches give one reminder and one unregistration; stale-session events are ignored; preferences survive closing and relaunching the screen. Device `ReminderFlowTest` already covers both event orders, screen and notification Stop, and an alert surviving recreation. Debug controls are covered by `DiagnosticsActivityTest`.
  - **AC mapping.** `docs/acceptance-tests.md` lists the test names for AC 1–13, the commands, and the cases that need real hardware or field trials: AC 8, AC 11 journeys, AC 13 calibration and real recognition.
  - **Matrix runs.** Clean assembleDebug and assembleRelease passed. 164 unit tests passed. Lint debug and release had 0 errors. The default device suite passed 45/45 on the API 29 and API 32 emulators, with the live test skipped. The live Play services test passed on API 29.
  - **Pixel 10 Pro.** `AcceptanceTest`, `ReminderFlowTest` and `MainActivityTest` (12) passed through `am instrument`. Afterwards the saved preferences were sound on, vibration on, the user's alarm and a 5 s delay; no service remained.
  - **Scenario fix.** The first run of the reset scenario failed because the scenario itself contained a valid 8 s pair. The timing was corrected, and the scenario now fails without the reset.

- [x] **WD-023 — Prepare a field test sheet and acceptance targets** (SPEC §§2.3, 2.7, AC 8, 11–13)

  **Needs** WD-022. Create an English calibration report template. Before trials agree with the owner on journey coverage and acceptable missed reminders, false alarms and delay. Record build, Android version, transport mode, screen state, window, observed boarding, exit and first walking times relative to session start, expected outcome and actual reminder time or absence.

  Include space for event times, receipt delays, pair difference, reset reasons, Stop results and OS restrictions. Include the timing fields required by WD-028. Use anonymous trial numbers. Keep raw logs local and exclude locations and identifiers from shared results.

  **Verify** dry-run one successful case and one missing-event case. Confirm the sheet captures a miss even when the log contains no transition and distinguishes a late callback from a wide event pair.

  **Evidence:**
  - **Agreed targets** (owner, 2026-12-21, before any trial), recorded in `docs/field-test-sheet.md`:
    - at least 5 tram and 5 bus qualifying journeys, each passing a stop on board, and at least 2 per mode with a locked screen;
    - at most 1 missed reminder in 10 qualifying exits;
    - 0 false alarms;
    - from first walking step to first perceptible signal, median ≤ 30 s and maximum ≤ 60 s;
    - starting window 10 s.
  - **Sheet contents.** Definitions of a qualifying trial, a miss and a false alarm; privacy rules (anonymous trial numbers, no stops, lines, locations or identifiers; raw logs stay local); and how to take times on one stopwatch timeline with conversion from Diagnostics monotonic times.
  - **Per-trial template.** Build, Android, mode, screen state, DND and battery saver, delay and window, measurement method and precision. Observed boarding, stops, exit, first step and reminder. App events with event time, receipt, delivery delay, outcome, pair difference, resets, alarm start and Stop results. The WD-028 derived timings: button → signal, first step → signal, recognition delay, callback delivery delay, wait for exit evidence, alert startup delay. A classification with miss causes, OS restrictions and a summary table.
  - **Dry run** (`docs/field-test-dry-run.md`, marked synthetic). One success (first step → signal 22.5 s, pair 8 s, delays 25 s and 17 s) and one bus miss with no transition logged, which the sheet records from the observed timeline alone. A worked example separates a late callback (pair 8 s, delay 71 s) from a wide pair (15 s apart, prompt delivery). The dry run showed that the Diagnostics log must not be cleared before a trial is recorded; the sheet now says so.

- [x] **WD-032 — Remind on walking, or on a vehicle exit after an entry; short wall-clock Diagnostics log** (SPEC §§2.3, 2.7, AC 4–6, 11–13)

  **Context.** A practical run gave no reminder: no vehicle EXIT was detected, and the old rule needed an EXIT and a WALKING ENTER within a 10 s window. The owner approved this rule on 2026-12-21: after the pause, walking always reminds; a vehicle ENTER sets a flag, after which a vehicle EXIT or walking reminds. The owner also asked for a short English log in the form `yyyy-MM-dd HH:mm:ss text`.

  **Change.** `SessionMachine` keeps one `vehicleSeen` flag instead of paired evidence. `Alerting` records the triggering event. The correlation window, its debug setting and editor, `PendingEvidence`, `MatchedTransitions`, `SessionIssue.InvalidWindow`, the `Matched` and `StateChanged` diagnostic events and the `Phase` enum are removed. The Diagnostics screen shows whether a vehicle entry was seen. Log lines are stamped with the wall clock when recorded; a transition delivered at least 1 s late also shows its own event time. Lines are stored already formatted, so a reboot does not shift them. SPEC, README, session-core, acceptance, field-sheet and phone-checklist docs follow the new rule; WD-026 now checks the rule instead of selecting a window.

  **Evidence:** `./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestKotlin` passed: 151 JVM tests, 0 failures; lint 0 errors, the same dependency, backup, icon and `UseKtx` warnings as before. Instrumentation tests compile but were not run on a device. Field behaviour is still open in WD-024–WD-026.

- [x] **WD-033 — Align the field targets with the walking rule** (SPEC §2.3, AC 4–5)

  **Context.** Under WD-032 walking always reminds, so a walk-only trial could never meet the old target of 0 reminders without a ride. The owner agreed on 2026-12-21 to count only reminders while still on board as false alarms; a walk-only control expects a reminder.

  **Evidence:** docs/field-test-sheet.md targets, definitions and the expected-outcome field now match SPEC AC 4–5 and docs/phone-checklist.md row 2. Documentation only; no code checks needed.

- [x] **WD-034 — Add a launcher icon** (SPEC §3)

  **Context.** The app had no launcher icon (lint `MissingApplicationIcon`). The owner chose concept B on 2026-12-21: a phone with steps walking away from it, on white, in a warm yellow-orange-red-purple palette that echoes MigAppka without copying its mark.

  **Change.** An adaptive icon in `mipmap-anydpi` (minSdk 29 needs no PNGs): vector foreground, white background and a monochrome layer for themed icons. The manifest sets `android:icon` and `android:roundIcon`. The notification icon is unchanged.

  **Evidence:** `./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug` passed; `MissingApplicationIcon` is gone and no new lint warning appeared. Installed on the Pixel 10 Pro; App info shows the new icon.

- [x] **WD-035 — Make Diagnostics text readable in the dark theme** (SPEC §2.7)

  **Context.** The Diagnostics screen painted only a background, so its text kept the default dark color on the dark theme.

  **Change.** The screen sits in a `Surface` that supplies the theme's content color.

  **Evidence:** `./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestKotlin` passed with no new lint warnings. On the Pixel 10 Pro the title, state and log lines are readable in both dark and light themes. No automated colour test was added.

- [x] **WD-036 — Rearrange the Diagnostics screen** (SPEC §2.7)

  **Context.** The owner asked on 2026-12-21 for the state in brackets right of the title, the log below it, and the two log buttons at the bottom like the passenger screen.

  **Change.** The title reads `Diagnostics (STATE)`; the log fills the remaining space; Copy Logs and Clear Logs sit side by side in a pinned bottom panel styled like the passenger screen's action panel. The unused `diagnostics_state` string is removed in all three locales.

  **Evidence:** `./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestKotlin` passed with no new lint warnings. Installed on the Pixel 10 Pro; the dark-theme screen shows the new layout.
