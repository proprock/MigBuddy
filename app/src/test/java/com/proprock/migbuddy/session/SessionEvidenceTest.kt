package com.proprock.migbuddy.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun SessionUpdate.pendingEvidence(): PendingEvidence {
    assertTrue("Expected Monitoring, got $state", state is SessionState.Monitoring)
    return (state as SessionState.Monitoring).evidence
}

class SessionEvidenceTest {
    @Test
    fun vehicleReentryClearsPriorExitBeforeWalking() {
        val f = SessionFixture()
        val m = f.monitor()
        val start = m.startedAtNanos
        val update = f.deliver(m.session.token, start + 5 * SECOND, exit(start + SECOND), enter(start + 2 * SECOND), walking(start + 3 * SECOND))
        val evidence = update.pendingEvidence()
        assertTrue(evidence.vehicleExitTimes.isEmpty())
        assertEquals(setOf(start + 3 * SECOND), evidence.walkingEnterTimes)
    }

    @Test
    fun vehicleReentryClearsPriorWalkingBeforeExit() {
        val f = SessionFixture()
        val m = f.monitor()
        val start = m.startedAtNanos
        val update = f.deliver(m.session.token, start + 5 * SECOND, walking(start + SECOND), enter(start + 2 * SECOND), exit(start + 3 * SECOND))
        val evidence = update.pendingEvidence()
        assertTrue(evidence.walkingEnterTimes.isEmpty())
        assertEquals(setOf(start + 3 * SECOND), evidence.vehicleExitTimes)
    }

    @Test
    fun delayedPreResetEvidenceCannotRevivePair() {
        val f = SessionFixture()
        val m = f.monitor()
        val start = m.startedAtNanos
        f.deliver(m.session.token, start + 10 * SECOND, enter(start + 5 * SECOND), walking(start + 6 * SECOND))
        val update = f.deliver(m.session.token, start + 20 * SECOND, exit(start + 4 * SECOND))
        val evidence = update.pendingEvidence()
        assertTrue(evidence.vehicleExitTimes.isEmpty())
        assertEquals(start + 5 * SECOND, evidence.resetAtNanos)
    }

    @Test
    fun lateResetRetainsEvidenceThatOccurredAfterIt() {
        val f = SessionFixture()
        val m = f.monitor()
        val start = m.startedAtNanos
        f.deliver(m.session.token, start + 20 * SECOND, walking(start + 12 * SECOND), walking(start + 2 * SECOND))
        val reset = f.deliver(m.session.token, start + 30 * SECOND, enter(start + 10 * SECOND))
        val evidence = reset.pendingEvidence()
        assertEquals(setOf(start + 12 * SECOND), evidence.walkingEnterTimes)
        assertTrue(f.deliver(m.session.token, start + 40 * SECOND, exit(start + 13 * SECOND)).state is SessionState.Alerting)
    }

    @Test
    fun resetWinsAtEqualTimestampRegardlessOfBatchOrder() {
        val f = SessionFixture()
        val m = f.monitor()
        val at = m.startedAtNanos + SECOND
        val result = f.deliver(m.session.token, at + SECOND, walking(at), exit(at), enter(at))
        val evidence = result.pendingEvidence()
        assertEquals(at, evidence.resetAtNanos)
        assertTrue(evidence.vehicleExitTimes.isEmpty())
        assertTrue(evidence.walkingEnterTimes.isEmpty())
    }

    @Test
    fun outOfOrderBatchResolvesResetInEventTime() {
        val f = SessionFixture()
        val m = f.monitor()
        val start = m.startedAtNanos
        val result = f.deliver(m.session.token, start + 40 * SECOND, walking(start + 8 * SECOND), enter(start + 5 * SECOND), exit(start + 2 * SECOND))
        val evidence = result.pendingEvidence()
        assertEquals(setOf(start + 8 * SECOND), evidence.walkingEnterTimes)
        assertTrue(evidence.vehicleExitTimes.isEmpty())
    }

    @Test
    fun repeatedSameKindKeepsDistinctCandidatesAndDeduplicates() {
        val f = SessionFixture()
        val m = f.monitor()
        val start = m.startedAtNanos
        val collected = f.deliver(m.session.token, start + 90 * SECOND, exit(start + SECOND), exit(start + 60 * SECOND), exit(start + SECOND))
        assertEquals(setOf(start + SECOND, start + 60 * SECOND), collected.pendingEvidence().vehicleExitTimes)
        val result = f.deliver(m.session.token, start + 100 * SECOND, walking(start + 5 * SECOND))
        assertEquals(MatchedTransitions(start + SECOND, start + 5 * SECOND), (result.state as SessionState.Alerting).match)
    }

    @Test
    fun unmatchedWidePairDoesNotPreventLaterValidMatch() {
        val f = SessionFixture()
        val m = f.monitor()
        val start = m.startedAtNanos
        val first = f.deliver(m.session.token, start + 40 * SECOND, exit(start + SECOND), walking(start + 30 * SECOND))
        assertTrue(first.state is SessionState.Monitoring)
        val result = f.deliver(m.session.token, start + 50 * SECOND, exit(start + 35 * SECOND))
        assertEquals(MatchedTransitions(start + 35 * SECOND, start + 30 * SECOND), (result.state as SessionState.Alerting).match)
    }

    @Test
    fun longReceiptGapDoesNotExpireValidDelayedPair() {
        val f = SessionFixture()
        val m = f.monitor()
        val start = m.startedAtNanos
        f.deliver(m.session.token, start + 40 * SECOND, walking(start + 12 * SECOND))
        val result = f.deliver(m.session.token, start + 120 * SECOND, exit(start + 2 * SECOND))
        assertEquals(MatchedTransitions(start + 2 * SECOND, start + 12 * SECOND), (result.state as SessionState.Alerting).match)
    }

    @Test
    fun olderDuplicateResetCannotMoveCutoffBackwards() {
        val f = SessionFixture()
        val m = f.monitor()
        val start = m.startedAtNanos
        f.deliver(m.session.token, start + 20 * SECOND, enter(start + 10 * SECOND))
        val result = f.deliver(m.session.token, start + 30 * SECOND, enter(start + 5 * SECOND), exit(start + 8 * SECOND), walking(start + 12 * SECOND))
        val evidence = result.pendingEvidence()
        assertEquals(start + 10 * SECOND, evidence.resetAtNanos)
        assertTrue(evidence.vehicleExitTimes.isEmpty())
        assertEquals(setOf(start + 12 * SECOND), evidence.walkingEnterTimes)
    }

    @Test
    fun freshPairCanAlertAfterReset() {
        val f = SessionFixture()
        val m = f.monitor()
        val start = m.startedAtNanos
        f.deliver(m.session.token, start + 4 * SECOND, exit(start + SECOND), enter(start + 3 * SECOND))
        val result = f.deliver(m.session.token, start + 20 * SECOND, exit(start + 5 * SECOND), walking(start + 6 * SECOND))
        assertEquals(MatchedTransitions(start + 5 * SECOND, start + 6 * SECOND), (result.state as SessionState.Alerting).match)
    }
}
