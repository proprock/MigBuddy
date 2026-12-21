# Session detection rule

## Time base

The portable state machine and Android Transition API exchange elapsed monotonic nanoseconds. The five-second countdown is measured against a single deadline. Human-facing countdowns use seconds; trial summaries use seconds or milliseconds. Event and callback receipt times are independent. Events before confirmed registration or later than their recorded receipt are invalid for the current session.

## Event ordering (WD-006)

Google's [ActivityTransitionResult reference](https://developers.google.com/android/reference/com/google/android/gms/location/ActivityTransitionResult) specifies that a result's list is time-ordered and may contain historical events. The [ActivityTransitionEvent reference](https://developers.google.com/android/reference/com/google/android/gms/location/ActivityTransitionEvent) describes elapsed event timestamps and allows historical events. The [Android transition guide](https://developer.android.com/develop/sensors-and-location/location/transitions) describes per-result ordering and device-dependent recognition latency. These references establish neither a maximum delivery delay nor a total order across separate callbacks. The Pixel experiment (WD-002) also observed replay of previous events upon registration.

The core sorts each batch by event timestamp; at equal timestamps a vehicle ENTER comes first. Replayed or delayed events from before monitoring began are ignored.

## Walking or vehicle exit (WD-032)

The earlier rule needed a vehicle EXIT and a WALKING ENTER within a correlation window. A field run showed no vehicle EXIT at all, so the reminder never came. The rule is now:

- `WALKING ENTER` triggers the reminder, with or without a vehicle entry.
- `IN_VEHICLE ENTER` sets the session's `vehicleSeen` flag. A repeat changes nothing.
- `IN_VEHICLE EXIT` triggers the reminder only while `vehicleSeen` is set; otherwise it is logged as ignored.

The flag is the only state kept between callbacks, so no evidence accumulates. A passenger who presses the button already on board usually has no vehicle ENTER after monitoring begins, so only walking can wake them. Walking inside a vehicle can also trigger a reminder; WD-025 counts how often.

## Session ownership and effect dispatch (WD-007)

The `SessionMachine` accepts serialized inputs from a single application coordinator. Each update commits the new state before returning commands. `Register` and `Unregister` initiate asynchronous platform work. The coordinator must dispatch their outcomes with their original token and must not wait for remote cleanup before executing local alert or Stop commands.

The first alerting event produces one unregister request and one alert command containing the immutable session choices. The rest of the batch and subsequent callbacks are ignored while Alerting. Stop invalidates the token immediately, orders output silence, notification removal and cancellation of local work before any registration cleanup, and returns Idle. Repeat Stop and token-stale Stop are no-ops. The coordinator must verify the matching active token and Alerting state both when executing a queued alert command and when asynchronous output resources become available, releasing stale resources immediately. Cancelling local work must preserve eventual registration results so late successful requests can be removed by their original token. The hardware adapters and their races are implemented and verified in WD-012–WD-017.
