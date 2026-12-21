# Field test sheet and acceptance targets (WD-023)

Use this sheet for every real journey in WD-024, WD-025 and WD-028. Copy the trial template once per trial into a report file named `docs/field-results-<YYYY-MM-DD>.md`. Keep raw Diagnostics logs on the phone or a private machine: they are never committed or shared.

## Agreed targets

Agreed with the owner on 2026-12-21 before any field trial; the false-alarm target was narrowed the same day for WD-032 (WD-033).

| Target | Value |
| --- | --- |
| Journey coverage | At least **5 tram and 5 bus** qualifying journeys. Each journey passes at least one stop where the passenger stays on board. At least 2 per mode must run with the **screen locked** from boarding to exit. |
| Missed reminders | At most **1 miss in 10** qualifying exits, counted across both modes. |
| False alarms | **0** reminders while still on board (including at a stop where the passenger stays on board). |
| Reminder latency (first walking step → first perceptible signal) | **Median ≤ 30 s** and **maximum ≤ 60 s** over trials that produced a reminder. |
| Detection rule | Walking reminds; a vehicle exit reminds after a vehicle entry (WD-032). |

**Every exit ends the ride.** The passenger stops the ticket on leaving a vehicle and activates a new one in the next vehicle, so a reminder is expected at every exit, transfers included. A transfer is therefore two trials, each with its own Watch my back session. A *stop on board* is only a vehicle stop at which the passenger does not leave.

A trial **qualifies** when the passenger actually rode and left the vehicle and then walked.

A **miss** is a qualifying trial with no reminder within 60 s of the first walking step.

A **false alarm** is a reminder while still on board, including at a stop on board. Note when it followed walking inside the vehicle. A walk-only control without a ride expects a reminder once walking starts (WD-032, owner decision 2026-12-21).

If coverage is met but a target fails, record that result. WD-026 then reviews the rule or repeats trials. A release is not signed off on a failing target.

## Privacy rules

- Identify trials only by an anonymous number: T01, T02 and so on.
- Do not record stop names, lines, addresses, coordinates, ticket data or account identifiers. Use a generic place such as "stop 3 of 5".
- Times are clock times to the second on one clock, or seconds relative to the button press. Diagnostics times are copied as printed.
- Paste only the needed Diagnostics lines, never the whole log.

## How to take times

Use one timeline per trial. The **reference clock** is a stopwatch or a timestamped voice note on a second device, started at the Watch my back press.

| Time | How |
| --- | --- |
| Button press | Stopwatch start = 0 s. Also copy the time of the Diagnostics `Button` line. |
| Boarding, each stop on board, exit (doors open, foot on platform) | Stopwatch lap. |
| First walking step after leaving the vehicle | Stopwatch lap at the first deliberate step away from the doors. |
| First perceptible reminder | Stopwatch lap when sound or vibration is first noticed. Note which one. |
| App events | From Diagnostics: `Pause over`, `Monitoring started` (monitoring cutoff), each `Vehicle enter`, `Vehicle exit` and `Walking` line with its decision and, when late, `(event HH:mm:ss)`, `Alarm`, `Stop`. |

Do not clear the Diagnostics log until the trial is recorded: the `Button` line anchors the conversion. Each line starts with the phone's clock time when it was recorded; a late transition also shows its own event time. Convert app times to the stopwatch timeline as `stopwatch = line time − Button line time`. Phone times are whole seconds. Record the measurement method and precision for each trial. A hand-pressed stopwatch is about ±1 s.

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
| Activation delay | __ s |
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

| Event | Phone time | Stopwatch s |
| --- | --- | --- |
| Button | | 0 |
| Pause over | | |
| Monitoring started (monitoring cutoff) | | |
| Vehicle enter: received / event / decision | | |
| Vehicle exit: received / event / decision | | |
| Walking: received / event / decision | | |
| Alarm | | |
| Stop / Subscription removed | | |

Derived (leave blank and state why if an input is missing):

| Measure | Formula | Value |
| --- | --- | --- |
| Button press → first signal | reminder − 0 (includes the activation delay) | |
| First step → first signal (target ≤ 30 s median, ≤ 60 s max) | reminder − first step | |
| Recognition delay | alerting event time − first step | |
| Callback delivery delay | line time − `(event …)` time; 0 when no event time is printed (under 1 s) | |
| Alert startup delay | first signal − Alarm | |

Outcome:

| Field | Value |
| --- | --- |
| Expected | reminder after exit / reminder after walking (walk-only control) / no reminder |
| Actual | reminder at __ s / no reminder |
| Classification | hit / miss / false alarm / correct silence |
| Alerting event | Walking / Vehicle exit / none |
| Miss cause (if any) | no transition logged / exit without vehicle enter and no walking / late callback (> 60 s) / delivery blocked by OS / other |
| Stop result | stopped from screen / notification; sound and vibration ended: yes/no; notification removed: yes/no |
| OS restrictions observed | battery optimization prompt, notification blocked, DND, none |
| Remarks | Would the reminder have been useful at this moment? |
```

## How to tell a late callback from a missing event

- **Late callback.** The alerting line shows `(event HH:mm:ss)` well before the line time, so the reminder came long after the first step even though recognition was prompt.
- **Missing event.** No `Walking` line and no `Vehicle exit: ALERT` line appear. A `Vehicle exit: ignored, no vehicle enter seen` line means the ride started before monitoring. The sheet still records the miss from the observed timeline: the expected outcome is a reminder and the actual outcome is none.

## Summary table (one per report)

| Trial | Mode | Screen | Qualifying | Expected | Actual | Alerting event | First step → signal s | Max delivery delay s | Classification | Miss cause |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| T01 | | | | | | | | | | |

Report totals against the targets:
- qualifying trials per mode and how many were locked;
- misses out of qualifying exits;
- false alarms;
- median and maximum of first step → signal.
