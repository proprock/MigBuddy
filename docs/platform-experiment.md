# WD-002 — Background transition and alert experiment

Status: documentation review started; hardware evidence pending. No device was attached to ADB at the initial check.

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
