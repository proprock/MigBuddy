package com.proprock.migbuddy.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionContractTest {
    private val clock = MonotonicClock { 0L }
    private val token = SessionToken("old")

    @Test
    fun freshMachineIsIdle() {
        val machine = SessionMachine(clock)
        assertEquals(SessionState.Idle, machine.state)
    }

    @Test
    fun inactiveMachineIgnoresCallbacks() {
        val machine = SessionMachine(clock)
        val callbacks = listOf(
            SessionInput.Tick(token),
            SessionInput.RegistrationSucceeded(token),
            SessionInput.RegistrationFailed(token, "denied"),
            SessionInput.Transitions(token, listOf(TransitionEvent(TransitionKind.WALKING_ENTER, 1)), 2),
            SessionInput.Failure(token, "interrupted"),
        )
        for (callback in callbacks) {
            val result = machine.dispatch(callback)
            assertEquals(SessionState.Idle, result.state)
            assertTrue(result.commands.isEmpty())
            assertNull(result.issue)
        }
    }

    @Test
    fun activationWithBothOutputsDisabledIsRejected() {
        val machine = SessionMachine(clock)
        val result = machine.dispatch(SessionInput.Start(AlertChoices(false, false, "opaque"), 10_000_000_000))
        assertEquals(SessionState.Idle, result.state)
        assertEquals(SessionIssue.NoAlertMethods, result.issue)
        assertTrue(result.commands.isEmpty())
    }

    @Test
    fun invalidWindowIsRejected() {
        val machine = SessionMachine(clock)
        val result = machine.dispatch(SessionInput.Start(AlertChoices(true, false, "opaque"), 0))
        assertEquals(SessionState.Idle, result.state)
        assertEquals(SessionIssue.InvalidWindow, result.issue)
        assertTrue(result.commands.isEmpty())
    }
}
