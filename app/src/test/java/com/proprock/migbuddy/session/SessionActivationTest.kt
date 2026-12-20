package com.proprock.migbuddy.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal const val SECOND = 1_000_000_000L
internal class FakeClock(var time: Long = 0L) : MonotonicClock {
    override fun nowNanos(): Long = time
}

internal class SessionFixture {
    val clock = FakeClock()
    val machine = SessionMachine(clock)
    val choices = AlertChoices(true, true, "alarm-reference")

    fun start(window: Long = 10 * SECOND): SessionState.Countdown {
        val state = machine.dispatch(SessionInput.Start(choices, window)).state
        assertTrue("Expected Countdown after valid activation", state is SessionState.Countdown)
        return state as SessionState.Countdown
    }

    fun register(window: Long = 10 * SECOND): SessionToken {
        val countdown = start(window)
        clock.time = countdown.deadlineNanos
        machine.dispatch(SessionInput.Tick(countdown.session.token))
        return countdown.session.token
    }

    fun monitor(window: Long = 10 * SECOND): SessionState.Monitoring {
        val token = register(window)
        val state = machine.dispatch(SessionInput.RegistrationSucceeded(token)).state
        assertTrue("Expected Monitoring after successful registration", state is SessionState.Monitoring)
        return state as SessionState.Monitoring
    }
}

class SessionActivationTest {
    @Test
    fun activationSnapshotsSettingsAndSchedulesFiveSeconds() {
        val f = SessionFixture()
        f.clock.time = 23 * SECOND
        val result = f.machine.dispatch(SessionInput.Start(f.choices, 12 * SECOND))
        assertTrue(result.state is SessionState.Countdown)
        val countdown = result.state as SessionState.Countdown
        assertEquals(5, countdown.remainingSeconds)
        assertEquals(28 * SECOND, countdown.deadlineNanos)
        assertEquals(f.choices, countdown.session.choices)
        assertEquals(12 * SECOND, countdown.session.windowNanos)
        assertEquals(listOf(SessionCommand.ScheduleCountdown(countdown.session.token, 28 * SECOND)), result.commands)
    }

    @Test
    fun countdownReportsFiveThroughOneAndRegistersAtDeadline() {
        val f = SessionFixture()
        val token = f.start().session.token
        for (elapsed in 0..4) {
            f.clock.time = elapsed * SECOND
            val update = f.machine.dispatch(SessionInput.Tick(token))
            assertEquals(5 - elapsed, (update.state as SessionState.Countdown).remainingSeconds)
            assertTrue(update.commands.isEmpty())
        }
        f.clock.time = 5 * SECOND - 1_000_000
        assertEquals(1, (f.machine.dispatch(SessionInput.Tick(token)).state as SessionState.Countdown).remainingSeconds)
        f.clock.time = 5 * SECOND
        val expiry = f.machine.dispatch(SessionInput.Tick(token))
        assertTrue(expiry.state is SessionState.Registering)
        assertEquals(listOf(SessionCommand.CancelCountdown(token), SessionCommand.Register(token)), expiry.commands)
    }

    @Test
    fun delayedTickRequestsRegistrationOnlyOnce() {
        val f = SessionFixture()
        val token = f.start().session.token
        f.clock.time = 9 * SECOND
        assertEquals(1, f.machine.dispatch(SessionInput.Tick(token)).commands.count { it is SessionCommand.Register })
        assertTrue(f.machine.dispatch(SessionInput.Tick(token)).commands.isEmpty())
    }

    @Test
    fun countdownCancellationPreventsRegistration() {
        val f = SessionFixture()
        val token = f.start().session.token
        val stop = f.machine.dispatch(SessionInput.Stop())
        assertEquals(SessionState.Idle, stop.state)
        assertTrue(stop.commands.contains(SessionCommand.CancelCountdown(token)))
        f.clock.time = 6 * SECOND
        assertTrue(f.machine.dispatch(SessionInput.Tick(token)).commands.isEmpty())
    }

    @Test
    fun registrationSuccessSetsCutoffAndClearsEvidence() {
        val f = SessionFixture()
        val token = f.register()
        f.clock.time = 7 * SECOND
        val ignored = f.machine.dispatch(SessionInput.Transitions(token, listOf(TransitionEvent(TransitionKind.WALKING_ENTER, 6 * SECOND)), f.clock.time))
        assertTrue(ignored.state is SessionState.Registering)
        val result = f.machine.dispatch(SessionInput.RegistrationSucceeded(token))
        val monitoring = result.state as SessionState.Monitoring
        assertEquals(7 * SECOND, monitoring.startedAtNanos)
        assertEquals(PendingEvidence(), monitoring.evidence)
        assertTrue(result.commands.isEmpty())
    }

    @Test
    fun registeringCancellationUnregistersAndLateSuccessCleansUp() {
        val f = SessionFixture()
        val token = f.register()
        val stop = f.machine.dispatch(SessionInput.Stop(token))
        assertEquals(SessionState.Idle, stop.state)
        assertTrue(stop.commands.contains(SessionCommand.Unregister(token)))
        val late = f.machine.dispatch(SessionInput.RegistrationSucceeded(token))
        assertEquals(SessionState.Idle, late.state)
        assertEquals(listOf(SessionCommand.Unregister(token)), late.commands)
    }

    @Test
    fun lateRegistrationDoesNotChangeNewSession() {
        val f = SessionFixture()
        val old = f.register()
        f.machine.dispatch(SessionInput.Stop())
        val fresh = f.register()
        assertNotEquals(old, fresh)
        val state = f.machine.state
        val late = f.machine.dispatch(SessionInput.RegistrationSucceeded(old))
        assertEquals(state, late.state)
        assertEquals(listOf(SessionCommand.Unregister(old)), late.commands)
        assertTrue(f.machine.dispatch(SessionInput.RegistrationSucceeded(fresh)).state is SessionState.Monitoring)
    }

    @Test
    fun registrationFailureReturnsToIdleAndInvalidatesToken() {
        val f = SessionFixture()
        val token = f.register()
        val failure = f.machine.dispatch(SessionInput.RegistrationFailed(token, "permission denied"))
        assertEquals(SessionState.Idle, failure.state)
        assertEquals(SessionIssue.RegistrationFailed("permission denied"), failure.issue)
        val fresh = f.start().session.token
        assertNotEquals(token, fresh)
        assertNull(f.machine.dispatch(SessionInput.RegistrationFailed(token, "late error")).issue)
    }

    @Test
    fun monitoringCanBeStopped() {
        val f = SessionFixture()
        val monitoring = f.monitor()
        val result = f.machine.dispatch(SessionInput.Stop(monitoring.session.token))
        assertEquals(SessionState.Idle, result.state)
        assertTrue(result.commands.contains(SessionCommand.Unregister(monitoring.session.token)))
    }

    @Test
    fun platformFailureCancelsActiveWork() {
        val f = SessionFixture()
        val token = f.start().session.token
        val result = f.machine.dispatch(SessionInput.Failure(token, "service lost"))
        assertEquals(SessionState.Idle, result.state)
        assertEquals(SessionIssue.PlatformFailure("service lost"), result.issue)
        assertTrue(result.commands.contains(SessionCommand.CancelCountdown(token)))
    }

    @Test
    fun repeatedActivationDoesNotReplaceCurrentSession() {
        val f = SessionFixture()
        val initial = f.start()
        val result = f.machine.dispatch(SessionInput.Start(AlertChoices(false, true, null), SECOND))
        assertEquals(initial, result.state)
        assertTrue(result.commands.isEmpty())
    }

    @Test fun countdownUsesTheChosenDelay() {
        val f = SessionFixture()
        val choices = f.choices.copy(countdownSeconds = 8)
        val countdown = f.machine.dispatch(SessionInput.Start(choices, 10 * SECOND)).state as SessionState.Countdown
        assertEquals(8, countdown.remainingSeconds)
        assertEquals(f.clock.time + 8 * SECOND, countdown.deadlineNanos)
    }

    @Test fun delayOutsideTheAllowedRangeIsRejected() {
        for (seconds in listOf(MIN_COUNTDOWN_SECONDS - 1, MAX_COUNTDOWN_SECONDS + 1)) {
            val f = SessionFixture()
            val update = f.machine.dispatch(SessionInput.Start(f.choices.copy(countdownSeconds = seconds), 10 * SECOND))
            assertEquals(SessionState.Idle, update.state)
            assertEquals(SessionIssue.InvalidCountdown, update.issue)
        }
    }
}
