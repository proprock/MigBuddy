# Acceptance test map (WD-022)

This file maps each SPEC §4 acceptance criterion to automated tests, and lists what still needs real hardware or field trials.

## How to run

| Suite | Command | Needs |
| --- | --- | --- |
| Unit (JVM) | `./gradlew :app:testDebugUnitTest` | nothing |
| Device, default | `./gradlew :app:connectedDebugAndroidTest` | device or emulator; **no live services** |
| Device, live Play services | `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.liveServices=true -Pandroid.testInstrumentationRunnerArguments.class=com.proprock.migbuddy.transitions.GmsTransitionRegistrationTest` | Play services |
| Build and lint | `./gradlew :app:assembleDebug :app:assembleRelease :app:lintDebug :app:lintRelease` | nothing |

How the default device suite works:
- `MigBuddyTestRunner` starts `TestMigBuddyApplication`.
- That application replaces the Activity Recognition client with `FakePlayServices`. The fake is scripted, can fail on request and answers asynchronously on the main thread.
- The Play services availability check is reported as available. The real permission and notification checks still run.
- Transitions are injected into the real coordinator as `TransitionReport.Batch`.
- `SessionTestRule` grants permissions, resets the fake and uses the default 5 s delay. Afterwards it restores the device's saved choices.

The live registration test is skipped unless `liveServices=true` is passed.

Device test classes live in `app/src/androidTest`; unit test classes live in `app/src/test` and `app/src/testDebug`.

## Results at WD-022

| Check | Result |
| --- | --- |
| Clean `assembleDebug`, `assembleRelease` | passed |
| Unit tests | 164 passed |
| Lint debug and release | 0 errors |
| Device default suite, API 29 emulator | 45 passed, 1 skipped (live) |
| Device default suite, API 32 emulator | 45 passed, 1 skipped (live) |
| Live Play services registration, API 29 emulator | 2 passed |
| Pixel 10 Pro (API 37), subset via `am instrument` | see DONE.md WD-022 |

## Criteria

| AC | Automated evidence | Still needs hardware or field data |
| --- | --- | --- |
| 1. First-launch defaults, 5 s delay | `AlarmSettingsRepositoryTest.missingSettingsUseSystemDefaultAndBothMethodsEnabled`, `delayIsSavedAndDefaultsToFiveSeconds`; `PassengerControllerTest.initialLoadUsesDefaultSettingsAndCatalog`; `PassengerScreenTest.idleActionsAreAvailableAndForwardChoices`; `AndroidAlarmCatalogTest` | A truly fresh install on the phone (WD-024) |
| 2. Visible countdown of the chosen delay; cancel registers nothing | `SessionActivationTest` (incl. `countdownUsesTheChosenDelay`, `delayOutsideTheAllowedRangeIsRejected`); `SessionCoordinatorTest.startsServiceImmediatelyAndCountsDownEverySecond`; `PassengerScreenTest.delayStepperUpdatesTextAndCountdown`; `MainActivityTest.liveCountdownSurvivesRecreationAndCanBeCancelled`; `AcceptanceTest.cancelledCountdownRegistersNothing` | — |
| 3. Stop and active status only after registration | `SessionCoordinatorTest.notificationSaysMonitoringOnlyAfterRegistration`; `MainActivityTest.countdownRegistersMonitoringAndStopReturnsToIdle`; `AcceptanceTest.registrationFailureIsExplained`; live `GmsTransitionRegistrationTest.registersAndRemovesTheSessionSubscription` | — |
| 4. Either order → one reminder | `SessionCorrelationTest` (`inclusiveTenSecondWindowMatchesEvenWhenBatchArrivesLate`, `walkingBeforeVehicleExitAlsoMatches`, `unorderedBatchIsProcessedByEventTime`); `SessionAlertTest` (`twoMatchingPairsInOneBatchStartOneAlert`, `duplicateDeliveryDoesNotRestartAlertOrUnregisterAgain`); coordinator `ReminderFlowTest` (JVM); device `ReminderFlowTest` (both orders); `AcceptanceTest.duplicateDeliveryRemindsOnce` | Real recognition on tram and bus (WD-025) |
| 5. Alone, standing, stale → no reminder | `SessionCorrelationTest` (`vehicleExitAloneIsRemembered`, `walkingAloneIsRemembered`, `unrelatedActivityDoesNotRecordEvidence`, `eventBeforeMonitoringCutoffIsIgnored`, `priorSessionTokenCannotContributeEvidence`, `oneTimeUnitBeyondInclusiveWindowDoesNotMatch`); `SessionDecisionTest`; `AcceptanceTest.noMatchOrResetKeepsMonitoringSilently`, `staleSessionEventsAreIgnored` | Standing still and walking without a ride, in the field (WD-024/025) |
| 6. Resumed travel clears evidence | `SessionEvidenceTest` (`vehicleReentryClears…`, `delayedPreResetEvidenceCannotRevivePair`, `resetWinsAtEqualTimestampRegardlessOfBatchOrder`, `freshPairCanAlertAfterReset`); `AcceptanceTest.noMatchOrResetKeepsMonitoringSilently` | Intermediate stops on real journeys (WD-025) |
| 7. Independent outputs; Stop from both surfaces | `AlertControllerTest`; `SessionAlertTest` (`alertUsesOnlySelected…`, `stopDuringAlertStartup…`, `staleNotificationStopDoesNotAffectNewSession`); `SessionCoordinatorTest.failedAlertMethodIsReportedUntilStop`, `stopFromAnOlderSessionNotificationIsIgnored`; device `ReminderFlowTest` (screen Stop, notification Stop); `AndroidAlertOutputsTest`; `SessionNotifierTest` | Audible and perceptible output on the phone (WD-024) |
| 8. Reminder with another app open or screen locked | Coordinator is application-scoped (`ReminderFlowTest`, JVM); `ReminderFlowTest.reminderSurvivesActivityRecreation`; earlier manual checks (WD-013: registration 5 s after locking the Pixel) | **Hardware only:** background and locked-screen delivery of real transitions (WD-024, WD-025, WD-028) |
| 9. Preferences survive restart; locale and theme keep the session | `AlarmSettingsRepositoryTest.independentUpdatesAndReopeningPreserveAllChoices`; `AcceptanceTest.preferencesSurviveRelaunch`; `MainActivityTest.liveCountdownSurvivesRecreationAndCanBeCancelled`; `ReminderFlowTest.reminderSurvivesActivityRecreation`; `SessionCoordinatorTest.configurationChangeRedrawsOnlyAnActiveSessionNotification` | Manual locale/theme checks recorded in WD-021 |
| 10. Denial, unavailable services, registration failure → explained, inactive | `PassengerPrerequisitesTest` (all 13); `PassengerScreenTest` notices; `SessionCoordinatorTest.registrationFailureLeavesNoNotification`, `leftoverSubscriptionAfterProcessDeathIsRemovedAndExplained`; `AcceptanceTest.registrationFailureIsExplained` | Real permission prompts were checked manually in WD-011; process death and force-stop in WD-017 |
| 11. State machine unit coverage; physical journeys | `SessionActivationTest`, `SessionCorrelationTest`, `SessionEvidenceTest`, `SessionAlertTest`, `SessionDecisionTest`, `SessionContractTest` (ordering, reset, cancellation, duplicates). The machine keeps evidence instead of expiring it on receipt time; see docs/session-core.md | **Field only:** walking, tram and bus journeys with intermediate stops and screen off (WD-024, WD-025) |
| 12. Diagnostics: transitions, decisions, background events, copy, clear, live window | `SessionCoordinatorTest.lateBatchRecordsDelaysSeparatelyFromPairDifference`, `ignoredEventsAreRecordedWithTheirReason`, `lifecycleIsRecordedInOrder`, `windowIsReadAtActivationOnly`; `DiagnosticsLogTest`; `WindowInputTest`; `DiagnosticsActivityTest` (live log, copy, clear, window validation, storage error); `MainActivityTest.debugBuildOffersDiagnostics` | Events captured during real background journeys (WD-024) |
| 13. Calibrated window documented; no diagnostics in release | Release no-op recorder (`DiagnosticsRecorder.None`), release has no `DiagnosticsActivity` or diagnostics strings (checked with aapt2 in WD-020) | **Field only:** calibration (WD-026); release audit (WD-027) |

## Limits of injected tests

A passing injected flow proves the app's decisions and teardown. It cannot prove any of the following:
- Activity Recognition classifies tram, bus or walking correctly.
- Callbacks arrive while the phone is locked or dozing.
- Output is audible under Do Not Disturb or at the user's volume.

Those are the hardware items in the table above.
