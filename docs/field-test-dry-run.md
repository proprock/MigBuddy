# Field test sheet dry run (WD-023)

> Written before WD-032. The log lines, the correlation window and the pair analysis below show the old format and rule; use docs/field-test-sheet.md for current trials.

> **Synthetic data.** These two trials were invented to check that `docs/field-test-sheet.md` captures what WD-024–WD-028 need. They are not field observations and must not be counted toward the targets.

### Trial D1 (synthetic success)

| Field | Value |
| --- | --- |
| Date | 2026-12-21 (dry run) |
| Build | 0.1.0, commit 2bb90a2, debug |
| Device / Android | Pixel 10 Pro / API 37 |
| Transport mode | tram |
| Screen state | unlocked, app in front |
| Do Not Disturb, battery saver | off, off |
| Activation delay, window | 5 s, 10 s |
| Measurement method, precision | stopwatch laps, ±1 s |
| Qualifying trial | yes |

Observed timeline:

| Moment | Observed s | Notes |
| --- | --- | --- |
| Button press | 0 | |
| Boarding | 60 | |
| Stop on board 1 | 180–200 | no reminder, correct |
| Exit (foot on platform) | 420 | |
| First walking step | 424 | |
| First perceptible reminder | 446.5 | vibration first, sound 0.3 s later |
| Stop pressed | 452 | notification |

App timeline (Activated monotonic 1000.000 s):

| Event | Monotonic | Stopwatch s |
| --- | --- | --- |
| Activated | 1000.000 | 0 |
| Countdown completed | 1005.002 | 5.0 |
| Subscription REGISTERED | 1005.050 | 5.1 |
| `Transition VEHICLE_EXIT event 1421.000 s received 1446.000 s delay 25.000 s [1/2] STORED` | 1446.000 | event 421, receipt 446 |
| `Transition WALKING_ENTER event 1429.000 s received 1446.000 s delay 17.000 s [2/2] MATCHED pair 8.000 s` | 1446.000 | event 429, receipt 446 |
| `Matched exit 1421.000 s walking 1429.000 s pair 8.000 s` | 1446.001 | 446.0 |
| `Alarm started sound=true vibration=true` | 1446.200 | 446.2 |
| `Stopped from NOTIFICATION`, `Subscription REMOVED` | 1452.0 | 452 |

Derived:

| Measure | Value |
| --- | --- |
| Button press → first signal | 446.5 s (includes the 5 s delay) |
| First step → first signal | 446.5 − 424 = **22.5 s** (within the targets) |
| Recognition delay | 429 − 424 = 5 s |
| Callback delivery delay | EXIT 25 s, WALKING 17 s |
| Waiting for vehicle-exit evidence | 0 s (both arrived in one batch) |
| Alert startup delay | 446.5 − 446.2 = 0.3 s |
| Pair difference | 8 s |

Outcome: expected reminder after exit; actual reminder at 446.5 s. Classification **hit**. No resets. Stopped from the notification; sound and vibration ended and the notification was removed. No OS restrictions. The reminder was useful: it came while still at the platform.

### Trial D2 (synthetic miss with no transition logged)

| Field | Value |
| --- | --- |
| Date | 2026-12-21 (dry run) |
| Build | 0.1.0, commit 2bb90a2, debug |
| Device / Android | Pixel 10 Pro / API 37 |
| Transport mode | bus |
| Screen state | locked from boarding to exit |
| Do Not Disturb, battery saver | off, on |
| Activation delay, window | 5 s, 10 s |
| Measurement method, precision | stopwatch laps, ±1 s |
| Qualifying trial | yes |

Observed timeline:

| Moment | Observed s | Notes |
| --- | --- | --- |
| Button press | 0 | |
| Boarding | 30 | |
| Stops on board 1–2 | 120, 210 | |
| Exit | 300 | |
| First walking step | 303 | |
| First perceptible reminder | none | waited until 400 |
| Stop pressed | 400 | screen |

App timeline (Activated monotonic 5000.000 s):

| Event | Monotonic | Stopwatch s |
| --- | --- | --- |
| Activated | 5000.000 | 0 |
| Countdown completed | 5005.003 | 5.0 |
| Subscription REGISTERED | 5005.070 | 5.1 |
| Transition entries | none | — |
| `Stopped from SCREEN`, `Subscription REMOVED` | 5400.0 | 400 |

Derived: every reminder and transition measure is blank because no transition and no reminder were logged. Recognition and delivery delays cannot be split.

Outcome: expected reminder after exit; actual none. Classification **miss**, cause **no transition logged**. Battery saver was on; note it in "OS restrictions observed". This miss counts against the 1-in-10 target even though the log contains nothing after registration: the observed timeline is the evidence.

## Late callback versus wide pair

Two fragments run through the sheet's rule:

| Log fragment | Reading |
| --- | --- |
| `WALKING_ENTER event 1429.000 s received 1500.000 s delay 71.000 s … MATCHED pair 8.000 s` | **Late callback.** The pair is within the window, but delivery took 71 s, so first step → signal is over 60 s. This is a miss caused by delivery, not by the window. |
| `VEHICLE_EXIT event 1421.000 s … delay 3.000 s STORED`, `WALKING_ENTER event 1436.000 s … delay 2.000 s STORED` (no `Matched`) | **Wide pair.** The events arrived promptly but are 15 s apart, beyond the 10 s window. This is evidence for WD-026 to consider a wider window. |

## Dry-run findings

- The template captured both trials without extra fields.
- The miss is recorded from the observed timeline alone.
- The summary row can be filled for both trials.
- The conversion `stopwatch = monotonic − Activated` needs the `Activated` line, so the Diagnostics log must not be cleared before the trial ends. This is now stated in the sheet's "How to take times".
