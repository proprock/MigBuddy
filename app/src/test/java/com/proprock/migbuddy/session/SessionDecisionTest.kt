package com.proprock.migbuddy.session

import org.junit.Assert.assertEquals
import org.junit.Test

/** Every delivered event gets a recorded decision, including ignored ones. */
class SessionDecisionTest {
    private val f = SessionFixture()

    private fun SessionUpdate.outcomes() = decisions.map { it.outcome }

    @Test fun matchedPairNamesItsPartnerInEventTimeOrder() {
        val m = f.monitor()
        val s = m.startedAtNanos
        val update = f.deliver(m.session.token, s + 40 * SECOND, walking(s + 12 * SECOND), exit(s + 2 * SECOND))
        assertEquals(listOf(EventOutcome.STORED, EventOutcome.MATCHED), update.outcomes())
        assertEquals(listOf(exit(s + 2 * SECOND), walking(s + 12 * SECOND)), update.decisions.map { it.event })
        assertEquals(listOf(1, 0), update.decisions.map { it.batchIndex })
        assertEquals(s + 2 * SECOND, update.decisions[1].partnerNanos)
    }

    @Test fun eventsAfterTheMatchAreReportedAsIgnored() {
        val m = f.monitor()
        val s = m.startedAtNanos
        val update = f.deliver(m.session.token, s + 40 * SECOND, exit(s + SECOND), walking(s + 2 * SECOND), exit(s + 3 * SECOND))
        assertEquals(listOf(EventOutcome.STORED, EventOutcome.MATCHED, EventOutcome.AFTER_MATCH), update.outcomes())
    }

    @Test fun rejectionsNameTheirReason() {
        val m = f.monitor()
        val s = m.startedAtNanos
        f.deliver(m.session.token, s + 10 * SECOND, exit(s + SECOND))
        val update = f.deliver(
            m.session.token, s + 20 * SECOND,
            exit(s - 1), exit(s + 21 * SECOND), exit(s + SECOND), enter(s + 3 * SECOND), walking(s + 4 * SECOND),
            TransitionEvent(TransitionKind.OTHER, s + 6 * SECOND),
        )
        assertEquals(
            listOf(
                EventOutcome.BEFORE_MONITORING, EventOutcome.DUPLICATE, EventOutcome.RESET,
                EventOutcome.STORED, EventOutcome.OTHER, EventOutcome.AFTER_RECEIPT,
            ),
            update.outcomes(),
        )
        val late = f.deliver(m.session.token, s + 30 * SECOND, walking(s + 2 * SECOND))
        assertEquals(listOf(EventOutcome.BEFORE_RESET), late.outcomes())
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
