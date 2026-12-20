# WD-002 — Background transition and alert experiment

Status: complete on the physical Pixel 10 Pro running Android 17. Real locked-screen callback reached the prearmed service, both outputs were confirmed by the operator, notification Stop was verified, and temporary triggers were removed.

## Platform requirements (target API 37)

| Android API | Requirements and constraints |
| --- | --- |
| 29–30 | Runtime `ACTIVITY_RECOGNITION`; notification channels; declare `VIBRATE` and `FOREGROUND_SERVICE` for applicable outputs. |
| 31–32 | Specify PendingIntent mutability. Use an explicit, component-targeted mutable broadcast PendingIntent for transition payloads; use immutable intents for application-owned Stop actions. Background foreground-service starts are restricted, with an activity-transition exemption. |
| 33 | Ask for `POST_NOTIFICATIONS` and check app/channel notification availability before reporting monitoring active. |
| 34 | Explicit mutable PendingIntent target is required. Declare the appropriate foreground-service type and its permission; `mediaPlayback` requires `FOREGROUND_SERVICE_MEDIA_PLAYBACK`. |
| 35–36 | Audio focus on target 35+ requires a foreground app or foreground service. Do not start playback from a boot receiver. |
| 37 | Android 17 additionally requires foreground service while-in-use (WIU) eligibility for target-37 background audio. An allowed background start alone may lack WIU eligibility. Playback can be silently suppressed. |

Use a non-exported manifest receiver targeted by the registration PendingIntent. Process the original batch promptly and return from `onReceive`; hand sustained playback to a service with ongoing notification and Stop action. Remove the subscription with its original PendingIntent, stop playback and vibration, release focus/resources, remove the notification and stop the service on Stop or terminal failure.

## Experiment decisions to resolve

For target 37, compare a callback-started `mediaPlayback` service to a user-initiated service started while the activity is visible. The latter must have an appropriate service type for its actual work throughout monitoring; confirm the lifecycle and type eligibility before choosing it. The five-second countdown may expire after the activity becomes invisible. Do not use exact-alarm permission merely to obtain audio privileges. Do not implement polling or change system sound settings.

The platform documentation describes event ordering within a delivered batch but does not establish a cross-callback delivery bound. Preserve event and receipt timestamps separately; revisit retention in WD-006.

## Hardware protocol (pending)

1. Record OS/API, app build, Play Services availability and permissions.
2. From the visible debug activity, register the three required transitions. Record registration success/failure and monotonic callback timestamps. Move to another app, lock the phone and exercise real walking and vehicle transitions. Record all callbacks or their absence.
3. Independently test a clearly marked controlled trigger for sustained playback and Stop. Record whether the service starts, whether audio is actually audible while locked and whether vibration and notification Stop work. A controlled trigger has no evidentiary value for activity classification.
4. On API 37, record audio-focus results and look for `AudioHardening` in logcat. Record callback-started versus user-initiated service behavior separately, including OS restrictions.
5. Remove the temporary debug triggers and subscription after the experiment. Keep this ticket open until the lifecycle works on real hardware.

## References

- [Activity transitions](https://developer.android.com/develop/sensors-and-location/location/transitions)
- [PendingIntent and explicit intents](https://developer.android.com/guide/components/intents-filters)
- [Broadcast receiver lifecycle](https://developer.android.com/develop/background-work/background-tasks/broadcasts)
- [Foreground-service background start exemptions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)
- [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types)
- [Notifications](https://developer.android.com/develop/ui/compose/notifications)
- [Android 17 background audio hardening](https://developer.android.com/about/versions/17/changes/bg-audio)

## Pixel 10 Pro initial hardware evidence (2026-12-20)

- Android 17 (API 37); debug build 0.1.0, target 37, Play Services activity recognition dependency 21.3.0.
- Granted activity recognition and notification permissions for the experiment using ADB.
- Controlled experiment: initiated `mediaPlayback` FGS from the visible experiment screen at 19:55:03, pressed Home and switched the screen off. ADB reported `Dozing`. At 19:55:18, the app received audio focus (`AUDIOFOCUS_REQUEST_GRANTED`), ringtone reported `isPlaying=true`, and repeating alarm vibration was requested; the system vibrator record attributed the alarm to MigBuddy. No `AudioHardening` failure appeared in the inspected logs. At 19:55:48 the safety timeout released outputs and destroyed the service. This is a controlled start and timeout, not a notification Stop or a real recognition callback. Operator confirmation of actual audibility and vibration pending.
- Real callback experiment: the owner walked with the phone locked and reported vibration only. At 19:57:08, a real activity callback requested and obtained foreground-service startup; `REAL_CALLBACK` audio focus returned 0 (`AUDIOFOCUS_REQUEST_FAILED`), and vibration was requested. At 19:57:22 the service was destroyed and unregistration succeeded. The original transition line had already rotated out of logcat when the phone reconnected; its type and event/receipt times were unavailable. This rules out callback-started sound playback on the tested target/API combination. The next experiment will use a user-initiated session service with `specialUse` during monitoring and switch to `mediaPlayback` for the alert. See [foreground-service types](https://developer.android.com/develop/background-work/services/fgs/service-types#special-use). The special use must be reviewed as part of any eventual Play distribution decision.

## Second experiment log (2026-12-20)

The local experiment log recovered three deliveries of `WALKING ENTER` (activity 7, direction 0), all with event timestamp `667347220000000` ns. The plain callback-started service received it at `667350339606059` ns and failed audio focus (0). The two prearmed trials received the same historical event at `667376150843293` and `667393781088827` ns, immediately after successful registration; both special-use-to-media-playback switches succeeded, received audio focus (1), and reported ringtone playing and vibration requested. Both service shutdowns and Google subscription removals were logged. These latter trials lack proof of a fresh locked-screen event: the gate accepted buffered events from before registration. The revised experiment requires an event timestamp at or after the registration cutoff and both a noninteractive screen and locked keyguard before starting the alert. It records these values for each callback.

## Fresh locked-screen result (2026-12-20)

- Registration cutoff `667775691247026` ns; the foreground session service was started while the activity was visible (`specialUse`, type 1073741824).
- A fresh `WALKING ENTER` occurred at `667809377000000` ns and arrived at `667812520306690` ns. Event delivery delay was about 3.143 s; receipt was about 36.829 s after registration. The receiver recorded `interactive=false locked=true`.
- The same service switched to `mediaPlayback` (type 2), received audio focus (1), reported `ringtone.isPlaying=true`, and requested repeating vibration. Activity Stop then destroyed the service and removed the transition subscription approximately 6.7 s after the signal began. No service remained in `dumpsys activity services`.
- On this device, a user-visible foreground-service start followed by a type switch is a viable lifecycle for service-driven alerting on API 37. The production implementation must start the service when the user explicitly arms the session, keep the monitoring status notification, and wait for the user-configured countdown and successful registration before reporting Monitoring. Use `specialUse` during monitoring on API 34+, with a documented actual use case, and `mediaPlayback` while playing. Confirm supported older API behavior and type selection in the later adapter work. Do not rely on the callback-started sound path.
- A repeated controlled alert also obtained audio focus and started ringing/vibration; it was stopped from the activity. Notification Stop was subsequently verified as described below.

## Notification Stop and operator confirmation

The operator confirmed audible sound and vibration during the locked-screen real transition. The previous low-importance test channel was not readily visible to the operator, even though the runtime `POST_NOTIFICATIONS` and `ACTIVITY_RECOGNITION` permissions were both granted and notification appops allowed posting. The revised experiment requested permissions explicitly if absent, checked `areNotificationsEnabled()`, and used a default-importance channel with sound and vibration disabled to avoid duplicate outputs. A new channel was used because channel importance is persisted by Android. The operator confirmed seeing the notification with Stop.

A separate controlled trial produced audio focus result 1, ringtone playing, and a vibration request at elapsed times 668042816–668042895 ms. `Notification Stop received` was logged at 668047236 ms, followed by service destruction and output release at 668047289 ms (+53 ms), and successful subscription removal at 668047302 ms. The user had separately confirmed the real locked-screen sound and vibration. The controlled trial validates the notification action, not the detector.

Decision: start the user-initiated foreground session service from the visible activation activity, transition its type from `specialUse` to `mediaPlayback` when alert sound is needed, and keep Stop on the ongoing notification. Use an explicit runtime permission flow and verify whether the notification channel can be displayed. Do not mark Monitoring until successful subscription. Keep the three event subscriptions and reject historical callbacks by monotonic cutoff; the device delivered the same buffered walking event on successive registrations. The production implementation must independently test the older supported Android versions and actual tram/bus classification (WD-024/025). Before any public Play distribution, evaluate the declared special-use foreground service with the applicable policy.

## Cleanup and verification

The experiment source and results are reproducible at Git commit `8806d2c`. Removed the debug Activity, receiver, service and debug manifest. Deleted the temporary local experiment log from the Pixel after recording the observations. The standard debug and release APK manifests contain only the baseline launcher and no experiment components or recognition/foreground-service permissions. Reinstalled the baseline debug APK on Pixel and verified successful launcher start. Ran `./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug`: successful, unit tests `NO-SOURCE`, lint 0 errors and 8 existing warnings. The ordinary app is back to its WD-001 launcher while subsequent tasks implement the production flow.
