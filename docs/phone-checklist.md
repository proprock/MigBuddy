# Phone checklist (WD-024)

Use this checklist on the Pixel 10 Pro with the debug build. Each check states its input:

- **Controlled**: the reminder is triggered by the helper below.
- **Real**: Android Activity Recognition supplies the transitions.

Record the result for each check in the table at the end, and note anything unexpected.

Roles. The owner does everything on the phone itself: system settings, Do Not Disturb, permissions, notifications, opening MigAppka, locking, rebooting. The developer runs adb commands and reads the Diagnostics log. The developer never changes the phone's system settings.

## Controlled reminder helper

The helper starts a session with the saved choices. After a wait, it injects a matching vehicle-exit and walking pair, then waits for Stop. It does not use live Play services, so the reminder does not depend on recognition.

```bash
adb -s <serial> shell am instrument -w -e manualTrigger true -e waitSeconds 30 -e holdSeconds 120 -e class com.proprock.migbuddy.testing.ManualReminderTrigger com.proprock.migbuddy.test/com.proprock.migbuddy.testing.MigBuddyTestRunner
```

Install both APKs first with `./gradlew :app:installDebug :app:installDebugAndroidTest`.

- During `waitSeconds` (minimum 2), lock the phone or open another app.
- The run reports `OK` when Stop was pressed within `holdSeconds`, and fails with "Nobody pressed Stop" otherwise.
- Instrumentation restarts the app process, so start the helper only when no session is active.

## Checks

| # | Check | Input | Steps | Expected |
| --- | --- | --- | --- | --- |
| 1 | First-launch defaults (AC 1) | — | Only with the owner's OK, because it erases MigBuddy's saved choices: uninstall and install the debug build, then open the app. | Sound and vibration both on, the system default alarm selected, delay 5 s. |
| 2 | Walking without a ride (AC 5) | Real | Start Watch my back, lock the phone, walk 5–10 min outdoors, then return to the app and press Stop. | No reminder. Diagnostics shows `WALKING_ENTER` and other entries received while locked, with outcome `STORED`. No `Matched`. |
| 3 | Locked screen (AC 7, 8) | Controlled | Run the helper with `waitSeconds 30` and lock the phone. | Sound and vibration while locked, plus the reminder notification on the lock screen. Stop from the notification ends both, and the notification disappears. |
| 4 | Another app in front, MigAppka (AC 8) | Controlled | Run the helper, then open MigAppka yourself and stay on its screen. | The reminder starts over MigAppka. Stop from the notification shade. |
| 5 | Screen off, return to app (AC 7) | Controlled | Run the helper, turn the screen off, and wait for the reminder. Turn the screen on, unlock, open MigBuddy and press Stop on the main screen. | The screen shows Alerting. Stop on the screen ends sound and vibration and removes the notification. |
| 6 | Sound only (AC 7) | Controlled | Turn vibration off on the main screen, then run the helper. | Sound and no vibration. |
| 7 | Vibration only (AC 7) | Controlled | Turn vibration on and sound off, then run the helper. | Vibration and no sound. Restore both afterwards. |
| 8 | Do Not Disturb (AC 7, 8) | Controlled | The owner turns DND on with their usual settings, then runs the helper. | Record what was audible and perceptible. Alarm-usage sound is allowed when DND permits alarms. Turn DND back off. |
| 9 | Blocked notifications (AC 10) | — | The owner turns off MigBuddy notifications in app info, then presses Watch my back. | Countdown does not start. An explanation and the settings action appear. Restore the notifications. |
| 10 | Denied activity permission (AC 10) | — | The owner revokes Physical activity for MigBuddy, presses Watch my back and denies the prompt. | An explanation appears with a retry or settings action. Nothing starts. Grant the permission again. |
| 11 | Force-stop during monitoring (AC 9, 10) | Real registration | Start Watch my back and wait for Monitoring. Then the developer runs `adb shell am force-stop com.proprock.migbuddy`, or the owner uses Force stop in app info. Open the app. | The notification is gone and the session does not restart. On opening, the app shows "monitoring interrupted". Diagnostics shows `Interrupted` and the leftover subscription removed. |
| 12 | Reboot during monitoring (AC 9, 10) | Real registration | Start Watch my back, then the owner reboots the phone and opens MigBuddy afterwards. | Nothing starts by itself after boot. Opening the app shows "monitoring interrupted". |
| 13 | Diagnostics copy and clear (AC 12) | — | After checks 2–12, copy the log, then clear it. | The copy holds the background entries. Do not paste it into the repo. Clear empties the list. |

Checks 3 to 8 depend on the controlled helper. Real recognition of vehicle exit is checked during rides in WD-025.

## Results

| # | Date | Build | Result | Notes |
| --- | --- | --- | --- | --- |
| 1 | 2026-12-21 | 0.1.0 debug, 03c52ba | passed | After uninstall and install: vibration and sound checked, "System default alarm", delay 5, intro text "waits 5 seconds", status Inactive. Runtime permissions not yet granted. |
| 2 | | | | |
| 3 | | | | |
| 4 | | | | |
| 5 | | | | |
| 6 | | | | |
| 7 | | | | |
| 8 | | | | |
| 9 | | | | |
| 10 | | | | |
| 11 | | | | |
| 12 | | | | |
| 13 | | | | |

Record unsupported cases explicitly. A silent failure, where nothing happens and nothing is explained, is a defect to fix before WD-025.
