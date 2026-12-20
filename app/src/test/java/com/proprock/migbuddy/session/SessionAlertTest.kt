package com.proprock.migbuddy.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionAlertTest {
    private fun SessionFixture.match(m: SessionState.Monitoring): SessionUpdate {
        val at = m.startedAtNanos + SECOND
        return deliver(m.session.token, at + SECOND, exit(at), walking(at + SECOND))
    }

    @Test
    fun commitsAlertingBeforeReturningExactlyOneStartAndUnregister() {
        val f = SessionFixture()
        val m = f.monitor()
        val result = f.match(m)
        assertTrue(f.machine.state is SessionState.Alerting)
        assertEquals(result.state, f.machine.state)
        assertEquals(listOf(SessionCommand.Unregister(m.session.token), SessionCommand.StartAlert(m.session)), result.commands)
    }

    @Test
    fun twoMatchingPairsInOneBatchStartOneAlert() {
        val f = SessionFixture()
        val m = f.monitor()
        val start = m.startedAtNanos
        val result = f.deliver(m.session.token, start + 40 * SECOND, exit(start + SECOND), walking(start + 2 * SECOND), exit(start + 20 * SECOND), walking(start + 21 * SECOND))
        assertEquals(1, result.commands.count { it is SessionCommand.StartAlert })
        assertEquals(1, result.commands.count { it is SessionCommand.Unregister })
        val match = (result.state as SessionState.Alerting).match
        assertEquals(MatchedTransitions(start + SECOND, start + 2 * SECOND), match)
    }

    @Test
    fun duplicateDeliveryDoesNotRestartAlertOrUnregisterAgain() {
        val f = SessionFixture()
        val m = f.monitor()
        val first = f.match(m)
        val duplicate = f.match(m)
        assertEquals(first.state, duplicate.state)
        assertEquals(1, (first.commands + duplicate.commands).count { it is SessionCommand.StartAlert })
        assertEquals(1, (first.commands + duplicate.commands).count { it is SessionCommand.Unregister })
        assertTrue(duplicate.commands.isEmpty())
    }

    @Test
    fun stopDuringAlertStartupSilencesAndCancelsBeforeRemoteCleanup() {
        val f = SessionFixture()
        val m = f.monitor()
        val first = f.match(m)
        assertTrue(first.commands.contains(SessionCommand.StartAlert(m.session)))
        val token = m.session.token
        val stop = f.machine.dispatch(SessionInput.Stop(token))
        assertEquals(SessionState.Idle, f.machine.state)
        assertEquals(listOf(SessionCommand.StopOutputs(token), SessionCommand.RemoveNotifications(token), SessionCommand.CancelSessionWork(token)), stop.commands)
        assertTrue(f.match(m).commands.isEmpty())
    }

    @Test
    fun repeatedStopDoesNotEmitFurtherCommands() {
        val f = SessionFixture()
        val m = f.monitor()
        f.match(m)
        val first = f.machine.dispatch(SessionInput.Stop())
        val again = f.machine.dispatch(SessionInput.Stop())
        assertEquals(1, (first.commands + again.commands).count { it is SessionCommand.StopOutputs })
        assertTrue(again.commands.isEmpty())
        assertEquals(SessionState.Idle, again.state)
    }

    @Test
    fun monitoringStopSilencesBeforeUnregister() {
        val f = SessionFixture()
        val token = f.monitor().session.token
        val stop = f.machine.dispatch(SessionInput.Stop(token))
        assertEquals(listOf(SessionCommand.StopOutputs(token), SessionCommand.RemoveNotifications(token), SessionCommand.CancelSessionWork(token), SessionCommand.Unregister(token)), stop.commands)
    }

    @Test
    fun countdownStopCancelsForegroundSessionWork() {
        val f = SessionFixture()
        val token = f.start().session.token
        val stop = f.machine.dispatch(SessionInput.Stop(token))
        assertEquals(SessionState.Idle, stop.state)
        assertTrue(stop.commands.contains(SessionCommand.CancelCountdown(token)))
        assertTrue(stop.commands.contains(SessionCommand.CancelSessionWork(token)))
        assertTrue(stop.commands.contains(SessionCommand.RemoveNotifications(token)))
        assertFalse(stop.commands.any { it is SessionCommand.Unregister })
    }

    @Test
    fun registrationFailureAlsoCancelsLocalSessionWork() {
        val f = SessionFixture()
        val token = f.register()
        val result = f.machine.dispatch(SessionInput.RegistrationFailed(token, "permission denied"))
        assertEquals(SessionState.Idle, result.state)
        assertTrue(result.commands.contains(SessionCommand.StopOutputs(token)))
        assertTrue(result.commands.contains(SessionCommand.RemoveNotifications(token)))
        assertTrue(result.commands.contains(SessionCommand.CancelSessionWork(token)))
    }

    @Test
    fun staleNotificationStopDoesNotAffectNewSession() {
        val f = SessionFixture()
        val old = f.monitor()
        f.match(old)
        f.machine.dispatch(SessionInput.Stop(old.session.token))
        val fresh = f.monitor()
        assertNotEquals(old.session.token, fresh.session.token)
        val staleStop = f.machine.dispatch(SessionInput.Stop(old.session.token))
        assertEquals(fresh, staleStop.state)
        assertTrue(staleStop.commands.isEmpty())
        assertEquals(1, f.match(fresh).commands.count { it is SessionCommand.StartAlert })
    }

    @Test
    fun alertUsesOnlySelectedSoundChoice() {
        verifySelectedChoices(AlertChoices(true, false, "alarm-reference"))
    }

    @Test
    fun alertUsesOnlySelectedVibrationChoice() {
        verifySelectedChoices(AlertChoices(false, true, null))
    }

    private fun verifySelectedChoices(choices: AlertChoices) {
        val f = SessionFixture()
        val c = f.machine.dispatch(SessionInput.Start(choices, 10 * SECOND)).state as SessionState.Countdown
        f.clock.time = c.deadlineNanos
        f.machine.dispatch(SessionInput.Tick(c.session.token))
        val m = f.machine.dispatch(SessionInput.RegistrationSucceeded(c.session.token)).state as SessionState.Monitoring
        val commands = f.match(m).commands.filterIsInstance<SessionCommand.StartAlert>()
        assertEquals(listOf(SessionCommand.StartAlert(m.session)), commands)
        assertEquals(choices, commands.single().session.choices)
    }
}
