# Field test sheet and acceptance targets (WD-023)

Use this sheet for every real journey in WD-024, WD-025 and WD-028. Copy the trial template once per trial into a report file named `docs/field-results-<YYYY-MM-DD>.md`. Keep raw Diagnostics logs on the phone or a private machine: they are never committed or shared.

## Agreed targets

Agreed with the owner on 2026-12-21 before any field trial.

| Target | Value |
| --- | --- |
| Journey coverage | At least **5 tram and 5 bus** qualifying journeys. Each journey passes at least one stop where the passenger stays on board. At least 2 per mode must run with the **screen locked** from boarding to exit. |
| Missed reminders | At most **1 miss in 10** qualifying exits, counted across both modes. |
| False alarms | **0** reminders while still on board (including at a stop where the passenger stays on board) or without a ride. |
| Reminder latency (first walking step → first perceptible signal) | **Median ≤ 30 s** and **maximum ≤ 60 s** over trials that produced a reminder. |
| Starting window | 10 s (WD-026 decides the release value). |

**Every exit ends the ride.** The passenger stops the ticket on leaving a vehicle and activates a new one in the next vehicle, so a reminder is expected at every exit, transfers included. A transfer is therefore two trials, each with its own Watch my back session. A *stop on board* is only a vehicle stop at which the passenger does not leave.

A trial **qualifies** when the passenger actually rode and left the vehicle and then walked.

A **miss** is a qualifying trial with no reminder within 60 s of the first walking step.

A **false alarm** is a reminder while still on board, including at a stop on board, or in a journey without a ride.

If coverage is met but a target fails, record that result. WD-026 then compares windows or repeats trials. A release is not signed off on a failing target.

## Privacy rules

- Identify trials only by an anonymous number: T01, T02 and so on.
- Do not record stop names, lines, addresses, coordinates, ticket data or account identifiers. Use a generic place such as "stop 3 of 5".
- Times are clock times to the second on one clock, or seconds relative to the button press. Monotonic times from Diagnostics are copied as printed.
- Paste only the needed Diagnostics lines, never the whole log.

## How to take times

Use one timeline per trial. The **reference clock** is a stopwatch or a timestamped voice note on a second device, started at the Watch my back press.

| Time | How |
| --- | --- |
| Button press | Stopwatch start = 0 s. Also copy the Diagnostics `Activated` monotonic time. |
| Boarding, each stop on board, exit (doors open, foot on platform) | Stopwatch lap. |
| First walking step after leaving the vehicle | Stopwatch lap at the first deliberate step away from the doors. |
| First perceptible reminder | Stopwatch lap when sound or vibration is first noticed. Note which one. |
| App events | From Diagnostics: `Countdown completed`, `Subscription REGISTERED` (monitoring cutoff), each `Transition … event … received … delay …`, `Matched … pair …`, `Alarm started`. |

Do not clear the Diagnostics log until the trial is recorded: the `Activated` line anchors the conversion. Convert app times to the stopwatch timeline as `stopwatch = monotonic − Activated monotonic`. Record the measurement method and precision for each trial. A hand-pressed stopwatch is about ±1 s.

## Trial template

```markdown
### Trial T__

| Field | Value |
| --- | --- |
| Date | YYYY-MM-DD |
| Build | versionName, commit, debug/release |
| Device / Android | Pixel 10 Pro / Android __ |
| Transport mode | tram / bus / none (walk-only control) |
| Screen state | unlocked app in front / other app in front (name category only) / locked / off |
| Do Not Disturb, battery saver | on/off, on/off |
| Activation delay, window | __ s, __ s |
| Measurement method, precision | stopwatch laps ±1 s / voice note ±0.5 s / … |
| Qualifying trial | yes / no (why) |

Observed timeline (stopwatch seconds after button press):

| Moment | Observed s | Notes |
| --- | --- | --- |
| Button press | 0 | |
| Boarding | | |
| Stop on board 1 (doors open / close) | | |
| Stop on board 2 … | | |
| Exit (foot on platform) | | |
| First walking step | | |
| Standing after exit before walking (if any) | from __ to __ | |
| First perceptible reminder | | sound / vibration / none |
| Stop pressed (screen / notification) | | |

App timeline (Diagnostics, converted to stopwatch seconds):

| Event | Monotonic | Stopwatch s |
| --- | --- | --- |
| Activated | | 0 |
| Countdown completed | | |
| Subscription REGISTERED (monitoring cutoff) | | |
| Transition IN_VEHICLE EXIT: event / received / delay / outcome | | |
| Transition WALKING ENTER: event / received / delay / outcome | | |
| Transition IN_VEHICLE ENTER (reset): event / received / outcome | | |
| Matched: pair difference | | |
| Alarm started | | |
| Stop / Subscription REMOVED | | |

Derived (leave blank and state why if an input is missing):

| Measure | Formula | Value |
| --- | --- | --- |
| Button press → first signal | reminder − 0 (includes the activation delay) | |
| First step → first signal (target ≤ 30 s median, ≤ 60 s max) | reminder − first step | |
| Recognition delay | WALKING ENTER event − first step | |
| Callback delivery delay | receipt − event time (per transition; printed as `delay`) | |
| Waiting for vehicle-exit evidence | max(EXIT receipt − WALKING receipt, 0) | |
| Alert startup delay | first signal − Alarm started | |
| Pair difference (not a delay) | abs(EXIT event − WALKING event); printed as `pair` | |

Outcome:

| Field | Value |
| --- | --- |
| Expected | reminder after exit / no reminder |
| Actual | reminder at __ s / no reminder |
| Classification | hit / miss / false alarm / correct silence |
| Miss cause (if any) | no transition logged / only one kind logged / pair wider than window / reset before pair / late callback (> 60 s) / delivery blocked by OS / other |
| Reset reasons seen | none / IN_VEHICLE ENTER at __ s |
| Stop result | stopped from screen / notification; sound and vibration ended: yes/no; notification removed: yes/no |
| OS restrictions observed | battery optimization prompt, notification blocked, DND, none |
| Remarks | Would the reminder have been useful at this moment? |
```

## How to tell a late callback from a wide pair

- **Late callback.** The pair difference is within the window, but `delay` (receipt − event) is large. In the log, `Matched` appears long after the first step even though the `pair` value is small.
- **Wide pair.** Both transitions are logged with any delay, but `pair` is larger than the window, so the outcome stays `STORED` and no `Matched` line appears.
- **Missing evidence.** One or both kinds never appear in the log. The sheet still records the miss from the observed timeline: the expected outcome is a reminder and the actual outcome is none.

## Summary table (one per report)

| Trial | Mode | Screen | Qualifying | Expected | Actual | First step → signal s | Pair s | Max delivery delay s | Classification | Miss cause |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| T01 | | | | | | | | | | |

Report totals against the targets:
- qualifying trials per mode and how many were locked;
- misses out of qualifying exits;
- false alarms;
- median and maximum of first step → signal.
