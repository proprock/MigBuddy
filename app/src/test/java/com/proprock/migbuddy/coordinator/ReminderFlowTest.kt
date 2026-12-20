package com.proprock.migbuddy.coordinator

import com.proprock.migbuddy.alerts.AlertController
import com.proprock.migbuddy.alerts.SoundOutput
import com.proprock.migbuddy.alerts.VibrationOutput
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.MonotonicClock
import com.proprock.migbuddy.session.SessionInput
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.session.SessionToken
import com.proprock.migbuddy.session.TransitionEvent
import com.proprock.migbuddy.session.TransitionKind
import com.proprock.migbuddy.transitions.TransitionClient
import com.proprock.migbuddy.transitions.TransitionRegistrar
import com.proprock.migbuddy.transitions.TransitionReport
import com.proprock.migbuddy.transitions.TransitionSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SECOND = 1_000_000_000L

/** The real coordinator, registrar and alert controller, driven by a scripted transition source. */
class ReminderFlowTest {
    private var now = 0L
    private val timers = mutableListOf<Pair<Long, () -> Unit>>()
    private val scheduler = Scheduler { delayMillis, action ->
        val task = now + delayMillis * 1_000_000L to action
        timers += task
        Cancellable { timers.remove(task) }
    }

    private fun advance(seconds: Long) {
        val end = now + seconds * SECOND
        while (true) {
            val next = timers.filter { it.first <= end }.minByOrNull { it.first } ?: break
            timers.remove(next)
            now = next.first
            next.second()
        }
        now = end
    }

    /** Scripted Play services: registrations and removals complete when the test says so. */
    private inner class ScriptedClient : TransitionClient<String> {
        val subscriptions = mutableSetOf<String>()
        var removalFails = false
        override fun request(transitions: List<TransitionSpec>, target: String, done: (Result<Unit>) -> Unit) {
            subscriptions += target
            done(Result.success(Unit))
        }
        override fun remove(target: String, done: (Result<Unit>) -> Unit) {
            if (removalFails) return done(Result.failure(IllegalStateException("API unavailable")))
            subscriptions -= target
            done(Result.success(Unit))
        }
    }

    private class Outputs : SoundOutput, VibrationOutput {
        var sound = false
        var vibration = false
        override fun play(reference: String?): String? { sound = true; return null }
        override fun stop() { sound = false; vibration = false }
        override fun start(): String? { vibration = true; return null }
    }

    private inner class Notifications : SessionNotifications {
        var shown: SessionState? = null
        override fun render(state: SessionState): Boolean { shown = state; return true }
        override fun removeAll() { shown = null }
    }

    private inner class Service : SessionService {
        var running = false
        override fun start() { running = true }
        override fun switchToMediaPlayback() {}
        override fun stop() { running = false }
    }

    private val client = ScriptedClient()
    private val outputs = Outputs()
    private val notifications = Notifications()
    private val service = Service()
    private lateinit var coordinator: SessionCoordinator
    private val registrar = TransitionRegistrar(client, { "target:${it.value}" }) { coordinator.onTransitionReport(it) }
    private val alerts = AlertController(outputs, VibrationAdapter(outputs))

    init {
        coordinator = SessionCoordinator(MonotonicClock { now }, scheduler, registrar, service, alerts, notifications)
    }

    private class VibrationAdapter(private val outputs: Outputs) : VibrationOutput {
        override fun start() = outputs.start()
        override fun stop() { outputs.vibration = false }
    }

    private val state get() = coordinator.view.value.state

    private fun activate(): SessionToken {
        coordinator.start(AlertChoices(sound = true, vibration = true, soundReference = null))
        assertTrue(state is SessionState.Countdown)
        advance(5)
        assertTrue(state is SessionState.Monitoring)
        advance(20)
        return (state as SessionState.Monitoring).session.token
    }

    private fun deliver(token: SessionToken, vararg events: Pair<TransitionKind, Long>) = coordinator.onTransitionReport(
        TransitionReport.Batch(SessionInput.Transitions(token, events.map { TransitionEvent(it.first, it.second) }, now)),
    )

    private fun assertAlertingWithDetectionStopped() {
        assertTrue(state is SessionState.Alerting)
        assertTrue("detection stops at the match", client.subscriptions.isEmpty())
        assertTrue(outputs.sound && outputs.vibration)
        assertTrue(notifications.shown is SessionState.Alerting)
    }

    private fun assertNothingLeft() {
        assertEquals(SessionState.Idle, state)
        assertFalse(outputs.sound || outputs.vibration)
        assertEquals(null, notifications.shown)
        assertFalse(service.running)
        assertTrue(client.subscriptions.isEmpty())
    }

    @Test fun exitThenWalkingAlertsAndScreenStopCleansUp() {
        val token = activate()
        deliver(token, TransitionKind.VEHICLE_EXIT to 10 * SECOND)
        deliver(token, TransitionKind.WALKING_ENTER to 15 * SECOND)
        assertAlertingWithDetectionStopped()
        coordinator.stop()
        assertNothingLeft()
    }

    @Test fun walkingThenExitAlertsAndNotificationStopCleansUp() {
        val token = activate()
        deliver(token, TransitionKind.WALKING_ENTER to 10 * SECOND, TransitionKind.VEHICLE_EXIT to 12 * SECOND)
        assertAlertingWithDetectionStopped()
        coordinator.stop(token)
        assertNothingLeft()
    }

    @Test fun failedUnregistrationStillAlertsAndIsRetriedOnTheNextStart() {
        client.removalFails = true
        val token = activate()
        deliver(token, TransitionKind.VEHICLE_EXIT to 10 * SECOND, TransitionKind.WALKING_ENTER to 11 * SECOND)
        assertTrue(state is SessionState.Alerting)
        assertTrue(outputs.sound && outputs.vibration)
        coordinator.stop()
        assertTrue(coordinator.view.value.cleanupFailed)
        assertFalse(outputs.sound || outputs.vibration)
        client.removalFails = false
        activate()
        assertFalse(coordinator.view.value.cleanupFailed)
        assertEquals(1, client.subscriptions.size)
    }

    @Test fun lateEventsAfterStopCannotResumePlayback() {
        val token = activate()
        deliver(token, TransitionKind.VEHICLE_EXIT to 10 * SECOND, TransitionKind.WALKING_ENTER to 11 * SECOND)
        coordinator.stop()
        deliver(token, TransitionKind.VEHICLE_EXIT to 12 * SECOND, TransitionKind.WALKING_ENTER to 13 * SECOND)
        coordinator.stop(token)
        assertNothingLeft()
    }
}
