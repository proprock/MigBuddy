# MigBuddy - Initial Software Requirements Specification

**Version:** 0.2 (MVP draft)

## 1. Purpose

MigBuddy is an independent, unofficial Android companion application for MigAppka. MigAppka offers pay-per-stop public transport tickets that passengers must manually close at the end of their journey. Forgetting to close a ticket may result in being charged the maximum fare.

MigBuddy shall remind the passenger to close their ticket when it detects that a vehicle journey has ended and the passenger has started walking. It shall not purchase, close, or modify tickets in MigAppka.

## 2. Functional requirements

### 2.1 Main screen

The application shall have a simple, single-screen interface containing:

- Application title: **MigBuddy**.
- Introductory text: “Once activated, MigBuddy waits N seconds and then monitors your movement. As soon as you leave public transport and start walking, it alerts you to close your ticket in MigAppka.” N is the chosen activation delay.
- An activation delay selector in the MigAppka style: large round minus and plus buttons around a large number of seconds. The delay is 1 to 60 seconds, 5 by default, in steps of 1 second.
- **Vibration** checkbox, enabled by default.
- **Sound alarm** checkbox, enabled by default.
- A drop-down list of available system alarm sounds, with the system default alarm sound preselected. Disable the selector when Sound alarm is unchecked.
- The alert controls appear in this order: activation delay, Vibration, Sound alarm, alarm sound list.
- A primary action button labeled **Watch my back** in the idle state.
- A compact status indicator describing the current monitoring state.

The alarm preferences, selected sound and activation delay shall be retained between application launches and cannot be changed during an active session. At least one alert method must be enabled before monitoring can be activated.

### 2.2 User interaction and application states

| State | Primary button | Behavior |
| --- | --- | --- |
| Idle | Watch my back | Monitoring is inactive. The user can change alarm preferences. |
| Countdown | Monitoring starts in 5 s… | Display a live countdown from 5 to 1 seconds. Tapping the button cancels activation. |
| Monitoring | Stop | Monitor the required activity transitions. Tapping Stop cancels monitoring. |
| Alerting | Stop | Play the selected alarm sound and/or vibrate. Tapping Stop immediately silences all alerts and ends monitoring. |

When the countdown expires, the application shall automatically enter Monitoring. Alarm preferences shall remain unchanged throughout the active session. Once an alert has been triggered, activity detection shall stop to prevent duplicate alerts. A new monitoring session requires explicit user activation.

### 2.3 Journey detection

Use the Google Play Services **Activity Recognition Transition API** as the primary detection mechanism. Subscribe to activity transitions and handle the results through a `PendingIntent` and a `BroadcastReceiver`.

The required detection events are:

- `IN_VEHICLE` + `ACTIVITY_TRANSITION_EXIT`: the detected vehicle journey has ended.
- `WALKING` + `ACTIVITY_TRANSITION_ENTER`: the user has started walking.

Also subscribe to `IN_VEHICLE` + `ACTIVITY_TRANSITION_ENTER` to reset a pending exit detection when vehicle travel resumes.

Detection algorithm:

1. Start a new session when the user presses Watch my back. Wait the chosen activation delay (5 seconds by default) before accepting detection events.
2. Clear any pending event flags from previous sessions. Ignore transitions whose event timestamps precede activation of monitoring.
3. While monitoring, record each of the two required transitions independently, in either order. The vehicle EXIT event itself is sufficient evidence of a preceding vehicle activity; an earlier vehicle ENTER event is not mandatory.
4. Trigger an alert only when both required transitions have been received and the difference between their event timestamps falls within a configurable correlation window. Use 10 seconds as an initial experimental setting, not a finalized requirement. Determine the production value empirically from real tram and bus journeys, balancing missed detections against false alarms. Do not rely solely on callback arrival times, because transitions may be delivered together or with a delay.
5. Expire unmatched transition evidence when it can no longer form a valid pair, accounting for delayed or batched callback delivery. If a new `IN_VEHICLE` ENTER event occurs before the pair is completed, clear pending exit/walking evidence and continue monitoring.
6. Trigger the reminder once per session, switch to Alerting, and unregister the activity-transition subscription.

A stationary vehicle at a traffic light or stop must not, by itself, trigger an alert. Activity Recognition is probabilistic; false classification and delayed transitions are possible. Real-world testing must establish acceptable behavior before release. If classification accuracy is inadequate, consider optional step-detector confirmation as a later enhancement, not an MVP dependency.

### 2.4 Alert behavior

- If Sound alarm is enabled, play the selected system alarm sound.
- If Vibration is enabled, use a repeating vibration pattern.
- Continue or repeat enabled alert methods until the user presses Stop.
- Display a notification containing the reminder: **“You have left public transport. Remember to close your ticket in MigAppka.”** Provide a Stop action in the notification.
- Stop shall immediately cancel both sound and vibration, dismiss ongoing MigBuddy notifications, clear session data, and return the application to Idle.
- Respect operating-system notification, sound, vibration, and Do Not Disturb settings. MigBuddy shall not attempt to bypass them.

### 2.5 Background operation

Monitoring must work when the app is not visible, when MigAppka is in the foreground, and when the screen is locked, subject to Android and device power-management limitations.

Rely on Activity Recognition transition callbacks rather than continuously polling sensors. Provide an ongoing status notification while monitoring, with a Stop action. Use Android-compliant background processing and a foreground service if needed for sustained alarm playback. Do not start a new monitoring session automatically after reboot or force-stop.

If a required permission is denied, Google Play Services is unavailable, or registration fails, show a clear explanation and do not indicate that monitoring is active. Prevent silent monitoring failures wherever detectable. Restore or safely reset session state after ordinary process recreation; never display an active status for a known inactive session.

### 2.6 Localization and appearance

Support the following application languages:

- English (`en`), also used as the fallback language.
- Polish (`pl`).
- Russian (`ru`).

Automatically select the language according to the Android system/app locale. All user-facing content, including countdown text, notifications, permissions explanations, and accessibility labels, must be localized using Android string resources. No in-app language selector is required for MVP.

Support automatic switching between system light and dark themes. Theme changes must not interrupt an active monitoring session.

### 2.7 Debug logging and experimental calibration

The debug build shall provide a Diagnostics screen accessible from the main screen. It shall include:

- A configurable correlation window in seconds, available only in debug builds, so that different settings can be tested without rebuilding the application. Start experimentation at 10 seconds.
- A live, scrollable chronological event log, including events received while the app was in the background or the screen was locked.
- For every received activity transition, log the activity type, transition type, original event timestamp, callback receipt timestamp and delivery delay (using a consistent monotonic time base for elapsed-time calculations).
- Log session activation, countdown completion, subscription results, state changes, matched and unmatched transitions, event-pair time differences, window expiration, evidence resets, alarm activation, cancellation and errors. Include the reason for each detection decision, including rejected or stale events.
- Show the current monitoring state, active correlation-window value and pending event evidence.
- Provide Copy Logs and Clear Logs actions to support analysis of experimental journeys.
- Retain a bounded local debug log across ordinary process recreation. Detailed activity logs and experimental controls shall be disabled in release builds. Never upload diagnostic data automatically or record GPS coordinates, ticket data or personal identifiers.

Calibration shall include real boarding and alighting, stops where the passenger stays on board, walking inside vehicles, standing after alighting, and a locked screen. Compare event timestamp differences, callback delivery delays, false positives and missed detections across journeys. Record the results and select the production correlation window before release. If 10 seconds proves sufficient, retain it; otherwise adjust it based on evidence.

## 3. Technical requirements

- Platform: Android.
- Programming language: Kotlin.
- Development environment: Android Studio with Gradle.
- Proposed UI technology: Jetpack Compose and Material 3.
- Proposed minimum Android version: Android 10 (API 29). Target the latest stable Android SDK supported by the project toolchain.
- Activity recognition dependency: `com.google.android.gms:play-services-location`.
- Request the `ACTIVITY_RECOGNITION` runtime permission. Request notification permission where required and declare vibration and foreground-service permissions as applicable.
- Persist alarm settings locally (e.g., using Jetpack DataStore).
- Use a discrete state machine for session logic. Keep activity recognition, alert delivery, settings persistence, and UI responsibilities separate.
- No GPS, location history, network backend, account, analytics, or access to MigAppka ticket data is required. Do not collect persistent movement data in release builds or transmit user movement data. Debug-only activity transition logs are permitted locally for calibration as described in Section 2.7.
- Use English for source code, comments, and technical documentation.

## 4. Acceptance criteria

1. On first launch, both alert methods are enabled, a system alarm sound is selected by default, and the activation delay is 5 seconds.
2. Watch my back begins a visible countdown of the chosen activation delay (five seconds by default). Pressing the button during the countdown cancels it without starting detection.
3. After the countdown, the button reads Stop and monitoring becomes active only after successful registration.
4. Either event order (`IN_VEHICLE EXIT` followed by `WALKING ENTER`, or the reverse) triggers one reminder if the events satisfy the correlation window.
5. Walking alone, vehicle exit alone, standing still, or a stale event from an earlier session does not trigger a reminder.
6. If vehicle travel resumes before completion of the event pair, pending detection evidence is cleared.
7. Enabled alert methods operate independently. Stop cancels all monitoring and alerts from the main screen or notification.
8. The passenger receives a reminder while another app is open or the screen is locked, where Android permits delivery.
9. Sound and vibration preferences survive application restarts. Locale and theme changes are applied without restarting monitoring.
10. A permission denial, unavailable Google Play Services, or registration failure results in an understandable error and an inactive session.
11. The state machine is covered by unit tests for event ordering, timeout, reset, cancellation, and duplicate-event handling. Validate the detection and alert behavior on a physical Android device during walking, tram and bus journeys, including stops where the passenger stays on board and screen-off operation.

12. The debug Diagnostics screen displays received transitions and detection decisions with timestamps, including events received while the main screen is not visible. Logs can be copied and cleared, and the correlation window can be changed without rebuilding.
13. The production correlation-window value is documented and justified by real-world calibration results; detailed diagnostics and experimental controls are absent from release builds.

## 5. Out of scope for MVP

- Integration with MigAppka APIs or automated ticket closure.
- GPS tracking, fare calculation, station recognition, and route planning.
- Automatic detection of a ticket purchase or automatic monitoring activation.
- Custom activity classifiers, step counting, wearable integrations, and cloud services.

## 6. References

- Android activity transitions: https://developer.android.com/develop/sensors-and-location/location/transitions
- Activity Recognition API: https://developers.google.com/location-context/activity-recognition
- Android motion sensors: https://developer.android.com/develop/sensors-and-location/sensors/sensors_motion
