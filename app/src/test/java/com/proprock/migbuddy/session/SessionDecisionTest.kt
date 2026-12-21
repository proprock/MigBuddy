package com.proprock.migbuddy.session

import org.junit.Assert.assertEquals
import org.junit.Test

/** Every delivered event gets a recorded decision, including ignored ones. */
class SessionDecisionTest {
    private val f = SessionFixture()

    private fun SessionUpdate.outcomes() = decisions.map { it.outcome }

    @Test fun decisionsFollowEventTimeAndKeepBatchPositions() {
        val m = f.monitor()
        val s = m.startedAtNanos
        val update = f.deliver(m.session.token, s + 40 * SECOND, exit(s + 12 * SECOND), enter(s + 2 * SECOND))
        assertEquals(listOf(EventOutcome.VEHICLE_SEEN, EventOutcome.ALERT), update.outcomes())
        assertEquals(listOf(enter(s + 2 * SECOND), exit(s + 12 * SECOND)), update.decisions.map { it.event })
        assertEquals(listOf(1, 0), update.decisions.map { it.batchIndex })
    }

    @Test fun eventsAfterTheAlertAreReportedAsIgnored() {
        val m = f.monitor()
        val s = m.startedAtNanos
        val update = f.deliver(m.session.token, s + 40 * SECOND, walking(s + SECOND), walking(s + 2 * SECOND))
        assertEquals(listOf(EventOutcome.ALERT, EventOutcome.AFTER_ALERT), update.outcomes())
    }

    @Test fun rejectionsNameTheirReason() {
        val m = f.monitor()
        val s = m.startedAtNanos
        val update = f.deliver(
            m.session.token, s + 20 * SECOND,
            walking(s - 1), exit(s + SECOND), walking(s + 21 * SECOND),
            TransitionEvent(TransitionKind.OTHER, s + 6 * SECOND),
        )
        assertEquals(
            listOf(EventOutcome.BEFORE_MONITORING, EventOutcome.NO_VEHICLE, EventOutcome.OTHER, EventOutcome.AFTER_RECEIPT),
            update.outcomes(),
        )
    }

    @Test fun staleAndInactiveDeliveriesAreRecorded() {
        val m = f.monitor()
        val s = m.startedAtNanos
        val stale = f.deliver(SessionToken("old"), s + 5 * SECOND, exit(s + SECOND))
        assertEquals(listOf(EventOutcome.STALE_SESSION), stale.outcomes())
        f.machine.dispatch(SessionInput.Stop())
        val idle = f.deliver(m.session.token, s + 6 * SECOND, exit(s + 2 * SECOND))
        assertEquals(listOf(EventOutcome.NOT_MONITORING), idle.outcomes())
    }
}
