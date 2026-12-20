package com.proprock.migbuddy.coordinator

import com.proprock.migbuddy.alerts.AlertFailure
import com.proprock.migbuddy.alerts.AlertMethod
import com.proprock.migbuddy.diagnostics.DiagnosticEvent
import com.proprock.migbuddy.diagnostics.DiagnosticRecord
import com.proprock.migbuddy.diagnostics.DiagnosticsRecorder
import com.proprock.migbuddy.diagnostics.Phase
import com.proprock.migbuddy.diagnostics.StopSource
import com.proprock.migbuddy.diagnostics.SubscriptionResult
import com.proprock.migbuddy.session.ActiveSession
import com.proprock.migbuddy.session.EventOutcome
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.MonotonicClock
import com.proprock.migbuddy.session.SessionInput
import com.proprock.migbuddy.session.SessionIssue
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.session.SessionToken
import com.proprock.migbuddy.session.TransitionEvent
import com.proprock.migbuddy.session.TransitionKind
import com.proprock.migbuddy.transitions.TransitionReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SECOND = 1_000_000_000L

class SessionCoordinatorTest {
    private class FakeScheduler {
        var nowNanos = 0L
        private val tasks = mutableListOf<Pair<Long, () -> Unit>>()
        val scheduler = Scheduler { delayMillis, action ->
            val task = nowNanos + delayMillis * 1_000_000L to action
            tasks += task
            Cancellable { tasks.remove(task) }
        }

        fun advance(seconds: Long) {
            val end = nowNanos + seconds * SECOND
            while (true) {
                val next = tasks.filter { it.first <= end }.minByOrNull { it.first } ?: break
                tasks.remove(next)
                nowNanos = next.first
                next.second()
            }
            nowNanos = end
        }

        val pending get() = tasks.size
    }

    private class FakeTransitions : TransitionPort {
        val registered = mutableListOf<SessionToken>()
        val unregistered = mutableListOf<SessionToken>()
        override fun register(token: SessionToken) { registered += token }
        override fun unregister(token: SessionToken) { unregistered += token }
        /** Requests minus removals, as the fake platform would see them. */
        val active get() = registered.count() - unregistered.distinct().count { it in registered }
    }

    private class FakeService : SessionService {
        val events = mutableListOf<String>()
        var failure: RuntimeException? = null
        override fun start() { failure?.let { throw it }; events += "start" }
        override fun switchToMediaPlayback() { events += "media" }
        override fun stop() { events += "stop" }
    }

    private class FakeOutputs : AlertOutputs {
        val started = mutableListOf<ActiveSession>()
        val stopped = mutableListOf<SessionToken>()
        var failures = emptyList<AlertFailure>()
        override fun start(session: ActiveSession): List<AlertFailure> { started += session; return failures }
        override fun stop(token: SessionToken) { stopped += token }
    }

    private class FakeNotifications : SessionNotifications {
        val rendered = mutableListOf<SessionState>()
        var removals = 0
        var blocked = false
        override fun render(state: SessionState): Boolean {
            rendered += state
            return !blocked
        }
        override fun removeAll() { removals++ }
        val kinds get() = rendered.map { it::class.simpleName }
        val reminders get() = rendered.filterIsInstance<SessionState.Alerting>().map { it.session.token }
    }

    private class FakeLedger(initial: Set<SessionToken> = emptySet()) : CleanupLedger {
        var saved = initial
        override fun load() = saved
        override fun save(tokens: Set<SessionToken>) { saved = tokens }
    }

    private val ledger = FakeLedger()
    private val records = mutableListOf<DiagnosticRecord>()
    private inline fun <reified T : DiagnosticEvent> recorded() = records.map { it.event }.filterIsInstance<T>()
    private val time = FakeScheduler()
    private val transitions = FakeTransitions()
    private val service = FakeService()
    private val outputs = FakeOutputs()
    private val notifications = FakeNotifications()
    private val coordinator = SessionCoordinator(
        MonotonicClock { time.nowNanos }, time.scheduler, transitions, service, outputs, notifications, ledger = ledger,
        diagnostics = DiagnosticsRecorder { records += it },
    )

    private fun restartedProcess(leftover: Set<SessionToken>): SessionCoordinator {
        val restarted = SessionCoordinator(
            MonotonicClock { time.nowNanos }, time.scheduler, transitions, service, outputs, notifications,
            ledger = FakeLedger(leftover),
        )
        restarted.reconcile()
        return restarted
    }
    private val both = AlertChoices(sound = true, vibration = true, soundReference = null)
    private val state get() = coordinator.view.value.state
    private val token get() = transitions.registered.last()

    private fun monitoring(choices: AlertChoices = both): SessionToken {
        coordinator.start(choices)
        time.advance(5)
        coordinator.onTransitionReport(TransitionReport.Registered(token))
        assertTrue(state is SessionState.Monitoring)
        time.advance(10) // events below happen between registration and their delivery
        return token
    }

    private fun batch(token: SessionToken, vararg events: Pair<TransitionKind, Long>) =
        TransitionReport.Batch(SessionInput.Transitions(token, events.map { TransitionEvent(it.first, it.second) }, time.nowNanos))

    @Test fun startsServiceImmediatelyAndCountsDownEverySecond() {
        coordinator.start(both)
        assertEquals(listOf("start"), service.events)
        val shown = mutableListOf<Int>()
        repeat(4) {
            shown += (state as SessionState.Countdown).remainingSeconds
            time.advance(1)
        }
        shown += (state as SessionState.Countdown).remainingSeconds
        assertEquals(listOf(5, 4, 3, 2, 1), shown)
        assertTrue(transitions.registered.isEmpty())
        time.advance(1)
        assertTrue(state is SessionState.Registering)
        assertEquals(1, transitions.registered.size)
    }

    @Test fun cancelledCountdownNeverRegistersAndStopsService() {
        coordinator.start(both)
        time.advance(2)
        coordinator.stop()
        time.advance(10)
        assertEquals(SessionState.Idle, state)
        assertTrue(transitions.registered.isEmpty())
        assertEquals(listOf("start", "stop"), service.events)
        assertEquals(0, time.pending)
    }

    @Test fun detachedScreenStillReachesOneAlertFromReceiverBatches() {
        val session = monitoring()
        coordinator.onTransitionReport(batch(session, TransitionKind.VEHICLE_EXIT to 7 * SECOND))
        coordinator.onTransitionReport(batch(session, TransitionKind.WALKING_ENTER to 12 * SECOND))
        assertTrue(state is SessionState.Alerting)
        assertEquals(listOf(session), outputs.started.map { it.token })
        assertEquals(listOf(session), notifications.reminders)
        assertEquals(listOf(session), transitions.unregistered)
        assertEquals(listOf("start", "media"), service.events)
    }

    @Test fun twoSimultaneousMatchesProduceOneAlert() {
        val session = monitoring()
        val first = batch(session, TransitionKind.VEHICLE_EXIT to 7 * SECOND, TransitionKind.WALKING_ENTER to 8 * SECOND)
        val second = batch(session, TransitionKind.WALKING_ENTER to 9 * SECOND, TransitionKind.VEHICLE_EXIT to 10 * SECOND)
        coordinator.onTransitionReport(first)
        coordinator.onTransitionReport(second)
        assertEquals(1, outputs.started.size)
        assertEquals(1, transitions.unregistered.size)
    }

    @Test fun vibrationOnlyAlertKeepsMonitoringServiceType() {
        val session = monitoring(both.copy(sound = false))
        coordinator.onTransitionReport(batch(session, TransitionKind.VEHICLE_EXIT to 7 * SECOND, TransitionKind.WALKING_ENTER to 8 * SECOND))
        assertEquals(listOf("start"), service.events)
    }

    @Test fun stopDuringRegistrationRemovesLateSubscription() {
        coordinator.start(both)
        time.advance(5)
        val session = token
        coordinator.stop()
        assertEquals(SessionState.Idle, state)
        coordinator.onTransitionReport(TransitionReport.Registered(session))
        assertEquals(SessionState.Idle, state)
        assertEquals(0, transitions.active)
        assertTrue(transitions.unregistered.count { it == session } >= 1)
    }

    @Test fun stopSilencesBeforeCleanupAndEndsInIdle() {
        val session = monitoring()
        coordinator.onTransitionReport(batch(session, TransitionKind.VEHICLE_EXIT to 7 * SECOND, TransitionKind.WALKING_ENTER to 8 * SECOND))
        coordinator.stop()
        assertEquals(SessionState.Idle, state)
        assertEquals(listOf(session), outputs.stopped)
        assertEquals(1, notifications.removals)
        assertEquals("stop", service.events.last())
        coordinator.stop()
        assertEquals(1, outputs.stopped.size)
    }

    @Test fun registrationFailureReturnsToIdleWithVisibleCause() {
        coordinator.start(both)
        time.advance(5)
        coordinator.onTransitionReport(TransitionReport.RegistrationFailed(token, "API unavailable"))
        assertEquals(SessionState.Idle, state)
        assertEquals(SessionIssue.RegistrationFailed("API unavailable"), coordinator.view.value.issue?.issue)
        assertEquals("stop", service.events.last())
    }

    @Test fun serviceStartFailureReturnsToIdleWithoutCountdown() {
        service.failure = IllegalStateException("start not allowed")
        coordinator.start(both)
        assertEquals(SessionState.Idle, state)
        assertEquals(SessionIssue.PlatformFailure("start not allowed"), coordinator.view.value.issue?.issue)
        time.advance(10)
        assertTrue(transitions.registered.isEmpty())
    }

    @Test fun eachIssueIsReportedOnceWithItsOwnSerial() {
        coordinator.start(both)
        time.advance(5)
        coordinator.onTransitionReport(TransitionReport.RegistrationFailed(token, "first"))
        val first = coordinator.view.value.issue!!
        coordinator.start(both)
        time.advance(5)
        coordinator.onTransitionReport(TransitionReport.RegistrationFailed(token, "second"))
        assertTrue(coordinator.view.value.issue!!.serial > first.serial)
    }

    @Test fun failedCleanupStaysVisibleAndClosedSessionIgnoresEvents() {
        val session = monitoring()
        coordinator.stop()
        coordinator.onTransitionReport(TransitionReport.RemovalFailed(session, "binder died"))
        assertTrue(coordinator.view.value.cleanupFailed)
        coordinator.onTransitionReport(batch(session, TransitionKind.VEHICLE_EXIT to 7 * SECOND, TransitionKind.WALKING_ENTER to 8 * SECOND))
        assertEquals(SessionState.Idle, state)
        assertTrue(outputs.started.isEmpty())
    }

    @Test fun nextActivationRetriesFailedCleanup() {
        val session = monitoring()
        coordinator.stop()
        coordinator.onTransitionReport(TransitionReport.RemovalFailed(session, "binder died"))
        val removals = transitions.unregistered.size
        coordinator.start(both)
        assertEquals(removals + 1, transitions.unregistered.size)
        coordinator.onTransitionReport(TransitionReport.Removed(session))
        assertFalse(coordinator.view.value.cleanupFailed)
    }

    @Test fun reattachedObserverSeesOneCurrentState() {
        val session = monitoring()
        coordinator.onTransitionReport(batch(session, TransitionKind.WALKING_ENTER to 7 * SECOND))
        val view = coordinator.view.value
        assertTrue(view.state is SessionState.Monitoring)
        assertEquals(1, transitions.registered.size)
        assertNull(view.issue)
    }

    @Test fun inputsSubmittedDuringProcessingRunInOrder() {
        val reentrant = object : TransitionPort {
            val calls = mutableListOf<String>()
            override fun register(token: SessionToken) {
                calls += "register"
                coordinatorRef!!.onTransitionReport(TransitionReport.RegistrationFailed(token, "synchronous"))
                calls += "register returned"
            }
            override fun unregister(token: SessionToken) { calls += "unregister" }
        }
        val local = SessionCoordinator(MonotonicClock { time.nowNanos }, time.scheduler, reentrant, service, outputs, notifications)
        coordinatorRef = local
        local.start(both)
        time.advance(5)
        assertEquals(listOf("register", "register returned", "unregister"), reentrant.calls)
        assertEquals(SessionState.Idle, local.view.value.state)
    }

    private var coordinatorRef: SessionCoordinator? = null

    @Test fun notificationSaysMonitoringOnlyAfterRegistration() {
        coordinator.start(both)
        time.advance(5)
        assertEquals(listOf("Countdown", "Registering"), notifications.kinds)
        coordinator.onTransitionReport(TransitionReport.Registered(token))
        assertEquals(listOf("Countdown", "Registering", "Monitoring"), notifications.kinds)
    }

    @Test fun registrationFailureLeavesNoNotification() {
        coordinator.start(both)
        time.advance(5)
        coordinator.onTransitionReport(TransitionReport.RegistrationFailed(token, "API unavailable"))
        assertEquals(1, notifications.removals)
        assertTrue(notifications.rendered.none { it is SessionState.Monitoring })
    }

    @Test fun stopFromAnOlderSessionNotificationIsIgnored() {
        val old = monitoring()
        coordinator.stop()
        coordinator.start(both)
        coordinator.stop(old)
        assertTrue(state is SessionState.Countdown)
        coordinator.stop((state as SessionState.Countdown).session.token)
        assertEquals(SessionState.Idle, state)
    }

    @Test fun blockedPostingIsReportedUntilANotificationIsShown() {
        notifications.blocked = true
        coordinator.start(both)
        assertTrue(coordinator.view.value.notificationsBlocked)
        notifications.blocked = false
        time.advance(5)
        assertFalse(coordinator.view.value.notificationsBlocked)
    }

    @Test fun failedAlertMethodIsReportedUntilStop() {
        outputs.failures = listOf(AlertFailure(AlertMethod.SOUND, "file missing"))
        val session = monitoring()
        coordinator.onTransitionReport(batch(session, TransitionKind.VEHICLE_EXIT to 7 * SECOND, TransitionKind.WALKING_ENTER to 8 * SECOND))
        assertEquals(outputs.failures, coordinator.view.value.alertFailures)
        assertTrue("the visual reminder is still shown", notifications.reminders.isNotEmpty())
        coordinator.stop()
        assertTrue(coordinator.view.value.alertFailures.isEmpty())
    }

    @Test fun subscriptionIsRecordedBeforeRequestAndForgottenAfterRemoval() {
        coordinator.start(both)
        time.advance(5)
        assertEquals(setOf(token), ledger.saved)
        coordinator.onTransitionReport(TransitionReport.Registered(token))
        coordinator.stop()
        assertEquals(setOf(token), ledger.saved)
        coordinator.onTransitionReport(TransitionReport.Removed(token))
        assertTrue(ledger.saved.isEmpty())
    }

    @Test fun failedRegistrationLeavesNothingToClean() {
        coordinator.start(both)
        time.advance(5)
        coordinator.onTransitionReport(TransitionReport.RegistrationFailed(token, "API unavailable"))
        assertTrue(ledger.saved.isEmpty())
    }

    @Test fun cancelledCountdownRecordsNothing() {
        coordinator.start(both)
        time.advance(2)
        coordinator.stop()
        assertTrue(ledger.saved.isEmpty())
    }

    @Test fun leftoverSubscriptionAfterProcessDeathIsRemovedAndExplained() {
        val orphan = SessionToken("from-dead-process")
        val restarted = restartedProcess(setOf(orphan))
        assertEquals(listOf(orphan), transitions.unregistered)
        assertEquals(SessionState.Idle, restarted.view.value.state)
        assertEquals(SessionIssue.MonitoringInterrupted, restarted.view.value.issue?.issue)
        assertTrue("never restarts by itself", transitions.registered.isEmpty() && service.events.isEmpty())
    }

    @Test fun cleanProcessStartExplainsNothing() {
        val restarted = restartedProcess(emptySet())
        assertNull(restarted.view.value.issue)
        assertTrue(transitions.unregistered.isEmpty())
    }

    @Test fun failedOrphanRemovalIsShownAndRetriedOnStart() {
        val orphan = SessionToken("from-dead-process")
        val restarted = restartedProcess(setOf(orphan))
        restarted.onTransitionReport(TransitionReport.RemovalFailed(orphan, "API unavailable"))
        assertTrue(restarted.view.value.cleanupFailed)
        restarted.start(both)
        assertEquals(listOf(orphan, orphan), transitions.unregistered)
    }

    @Test fun batchForAnUnknownSessionRemovesItsSubscription() {
        val stranger = SessionToken("unknown")
        coordinator.onTransitionReport(batch(stranger, TransitionKind.VEHICLE_EXIT to 1))
        assertEquals(listOf(stranger), transitions.unregistered)
        assertEquals(SessionState.Idle, state)
        assertEquals(setOf(stranger), ledger.saved)
    }

    @Test fun batchForTheCurrentSessionDoesNotRemoveIt() {
        val session = monitoring()
        coordinator.onTransitionReport(batch(session, TransitionKind.VEHICLE_EXIT to 7 * SECOND))
        assertTrue(transitions.unregistered.isEmpty())
    }

    @Test fun lateBatchRecordsDelaysSeparatelyFromPairDifference() {
        coordinator.start(both)
        time.advance(5)
        coordinator.onTransitionReport(TransitionReport.Registered(token))
        val start = time.nowNanos
        time.advance(40)
        coordinator.onTransitionReport(batch(token, TransitionKind.VEHICLE_EXIT to start + 2 * SECOND, TransitionKind.WALKING_ENTER to start + 12 * SECOND))
        val events = recorded<DiagnosticEvent.Transition>()
        assertEquals(listOf(38 * SECOND, 28 * SECOND), events.map { it.deliveryDelayNanos })
        assertEquals(listOf(EventOutcome.STORED, EventOutcome.MATCHED), events.map { it.outcome })
        assertEquals(listOf(null, 10 * SECOND), events.map { it.pairDifferenceNanos })
        assertEquals(listOf(start + 40 * SECOND), events.map { it.receivedAtNanos }.distinct())
        assertEquals(10 * SECOND, recorded<DiagnosticEvent.Matched>().single().pairDifferenceNanos)
    }

    @Test fun ignoredEventsAreRecordedWithTheirReason() {
        val session = monitoring()
        coordinator.onTransitionReport(batch(SessionToken("old"), TransitionKind.VEHICLE_EXIT to 7 * SECOND))
        coordinator.onTransitionReport(batch(session, TransitionKind.WALKING_ENTER to 1))
        assertEquals(
            listOf(EventOutcome.STALE_SESSION, EventOutcome.BEFORE_MONITORING),
            recorded<DiagnosticEvent.Transition>().map { it.outcome },
        )
    }

    @Test fun lifecycleIsRecordedInOrder() {
        val session = monitoring()
        coordinator.onTransitionReport(batch(session, TransitionKind.VEHICLE_EXIT to 7 * SECOND, TransitionKind.WALKING_ENTER to 8 * SECOND))
        coordinator.stop()
        coordinator.onTransitionReport(TransitionReport.Removed(session))
        val kinds = records.map { it.event::class.simpleName }
        assertEquals(
            listOf(
                "Activated", "StateChanged", "CountdownCompleted", "StateChanged", "Subscription", "StateChanged",
                "Transition", "Transition", "Matched", "StateChanged", "AlarmStarted", "Stopped", "StateChanged", "Subscription",
            ),
            kinds,
        )
        assertEquals(
            listOf(Phase.IDLE to Phase.COUNTDOWN, Phase.COUNTDOWN to Phase.REGISTERING, Phase.REGISTERING to Phase.MONITORING,
                Phase.MONITORING to Phase.ALERTING, Phase.ALERTING to Phase.IDLE),
            recorded<DiagnosticEvent.StateChanged>().map { it.from to it.to },
        )
        assertEquals(listOf(SubscriptionResult.REGISTERED, SubscriptionResult.REMOVED), recorded<DiagnosticEvent.Subscription>().map { it.result })
        assertEquals(StopSource.SCREEN, recorded<DiagnosticEvent.Stopped>().single().source)
        assertTrue(records.zipWithNext().all { (a, b) -> a.atNanos <= b.atNanos })
    }

    @Test fun errorsResetsAndFailuresAreRecorded() {
        outputs.failures = listOf(AlertFailure(AlertMethod.SOUND, "file missing"))
        val session = monitoring()
        coordinator.onTransitionReport(batch(session, TransitionKind.VEHICLE_ENTER to 6 * SECOND))
        coordinator.onTransitionReport(TransitionReport.Malformed(session, "missing result"))
        coordinator.onTransitionReport(batch(session, TransitionKind.VEHICLE_EXIT to 7 * SECOND, TransitionKind.WALKING_ENTER to 8 * SECOND))
        coordinator.stop(session)
        coordinator.start(AlertChoices(sound = false, vibration = false, soundReference = null))
        assertEquals(EventOutcome.RESET, recorded<DiagnosticEvent.Transition>().first().outcome)
        assertEquals("missing result", recorded<DiagnosticEvent.MalformedDelivery>().single().reason)
        assertEquals(listOf(AlertMethod.SOUND), recorded<DiagnosticEvent.AlarmStarted>().single().failed)
        assertEquals(StopSource.NOTIFICATION, recorded<DiagnosticEvent.Stopped>().single().source)
        assertEquals("NoAlertMethods", recorded<DiagnosticEvent.Error>().single().kind)
    }

    @Test fun registrationFailureAndInterruptionAreRecorded() {
        coordinator.start(both)
        time.advance(5)
        coordinator.onTransitionReport(TransitionReport.RegistrationFailed(token, "API unavailable"))
        assertEquals(SubscriptionResult.REGISTRATION_FAILED, recorded<DiagnosticEvent.Subscription>().single().result)
        assertEquals("API unavailable", recorded<DiagnosticEvent.Error>().single().reason)
        val restarted = SessionCoordinator(
            MonotonicClock { time.nowNanos }, time.scheduler, transitions, service, outputs, notifications,
            ledger = FakeLedger(setOf(SessionToken("orphan"))), diagnostics = DiagnosticsRecorder { records += it },
        )
        restarted.reconcile()
        assertEquals(1, recorded<DiagnosticEvent.Interrupted>().single().orphans)
    }

    @Test fun windowIsReadAtActivationOnly() {
        var setting = 10 * SECOND
        val tunable = SessionCoordinator(
            MonotonicClock { time.nowNanos }, time.scheduler, transitions, service, outputs, notifications,
            windowNanos = { setting },
        )
        fun session(): SessionToken {
            tunable.start(both)
            time.advance(5)
            tunable.onTransitionReport(TransitionReport.Registered(token))
            time.advance(20)
            return token
        }
        fun pair11sApart(session: SessionToken) {
            val start = (tunable.view.value.state as SessionState.Monitoring).startedAtNanos
            tunable.onTransitionReport(batch(session, TransitionKind.VEHICLE_EXIT to start + SECOND, TransitionKind.WALKING_ENTER to start + 12 * SECOND))
        }
        val first = session()
        setting = 12 * SECOND // changed mid-session: the running session keeps 10 s
        pair11sApart(first)
        assertTrue(tunable.view.value.state is SessionState.Monitoring)
        tunable.stop()
        val second = session()
        pair11sApart(second)
        assertTrue(tunable.view.value.state is SessionState.Alerting)
    }

    @Test fun configurationChangeRedrawsOnlyAnActiveSessionNotification() {
        coordinator.refreshNotification()
        assertTrue(notifications.rendered.isEmpty())
        val session = monitoring()
        val before = notifications.rendered.size
        coordinator.refreshNotification()
        assertEquals(before + 1, notifications.rendered.size)
        assertEquals(session, (notifications.rendered.last() as SessionState.Monitoring).session.token)
        assertTrue(transitions.registered.size == 1 && service.events == listOf("start"))
    }
}
