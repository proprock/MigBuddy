package com.proprock.migbuddy.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun SessionFixture.deliver(
    token: SessionToken,
    receipt: Long,
    vararg events: TransitionEvent,
): SessionUpdate {
    clock.time = receipt
    return machine.dispatch(SessionInput.Transitions(token, events.toList(), receipt))
}

internal fun exit(at: Long) = TransitionEvent(TransitionKind.VEHICLE_EXIT, at)
internal fun walking(at: Long) = TransitionEvent(TransitionKind.WALKING_ENTER, at)
internal fun enter(at: Long) = TransitionEvent(TransitionKind.VEHICLE_ENTER, at)

class SessionCorrelationTest {
    @Test
    fun inclusiveTenSecondWindowMatchesEvenWhenBatchArrivesLate() {
        val f = SessionFixture()
        val monitoring = f.monitor()
        val start = monitoring.startedAtNanos
        val result = f.deliver(monitoring.session.token, start + 40 * SECOND, exit(start + 2 * SECOND), walking(start + 12 * SECOND))
        assertTrue(result.state is SessionState.Alerting)
    }

    @Test
    fun walkingBeforeVehicleExitAlsoMatches() {
        val f = SessionFixture()
        val monitoring = f.monitor()
        val start = monitoring.startedAtNanos
        assertTrue(f.deliver(monitoring.session.token, start + 40 * SECOND, walking(start + 2 * SECOND), exit(start + 12 * SECOND)).state is SessionState.Alerting)
    }

    @Test
    fun unorderedBatchIsProcessedByEventTime() {
        val f = SessionFixture()
        val monitoring = f.monitor()
        val start = monitoring.startedAtNanos
        assertTrue(f.deliver(monitoring.session.token, start + 30 * SECOND, walking(start + 12 * SECOND), exit(start + 2 * SECOND)).state is SessionState.Alerting)
    }

    @Test
    fun oneTimeUnitBeyondInclusiveWindowDoesNotMatch() {
        val f = SessionFixture()
        val monitoring = f.monitor()
        val start = monitoring.startedAtNanos
        val result = f.deliver(monitoring.session.token, start + 40 * SECOND, exit(start + 2 * SECOND), walking(start + 12 * SECOND + 1))
        assertTrue(result.state is SessionState.Monitoring)
        assertTrue(result.commands.isEmpty())
    }

    @Test
    fun vehicleExitAloneIsRemembered() {
        val f = SessionFixture()
        val monitoring = f.monitor()
        val eventTime = monitoring.startedAtNanos + SECOND
        val result = f.deliver(monitoring.session.token, eventTime, exit(eventTime))
        val evidence = (result.state as SessionState.Monitoring).evidence
        assertEquals(setOf(eventTime), evidence.vehicleExitTimes)
        assertTrue(evidence.walkingEnterTimes.isEmpty())
        assertTrue(result.commands.isEmpty())
    }

    @Test
    fun walkingAloneIsRemembered() {
        val f = SessionFixture()
        val monitoring = f.monitor()
        val eventTime = monitoring.startedAtNanos + SECOND
        val result = f.deliver(monitoring.session.token, eventTime, walking(eventTime))
        val evidence = (result.state as SessionState.Monitoring).evidence
        assertEquals(setOf(eventTime), evidence.walkingEnterTimes)
        assertTrue(evidence.vehicleExitTimes.isEmpty())
        assertTrue(result.commands.isEmpty())
    }

    @Test
    fun unrelatedActivityDoesNotRecordEvidence() {
        val f = SessionFixture()
        val monitoring = f.monitor()
        val eventTime = monitoring.startedAtNanos + SECOND
        val result = f.deliver(monitoring.session.token, eventTime, TransitionEvent(TransitionKind.OTHER, eventTime))
        assertEquals(monitoring, result.state)
    }

    @Test
    fun eventBeforeMonitoringCutoffIsIgnored() {
        val f = SessionFixture()
        val monitoring = f.monitor()
        val start = monitoring.startedAtNanos
        val result = f.deliver(monitoring.session.token, start + SECOND, exit(start - 1), walking(start))
        val evidence = (result.state as SessionState.Monitoring).evidence
        assertTrue(evidence.vehicleExitTimes.isEmpty())
        assertEquals(setOf(start), evidence.walkingEnterTimes)
    }

    @Test
    fun priorSessionTokenCannotContributeEvidence() {
        val f = SessionFixture()
        val old = f.monitor().session.token
        f.machine.dispatch(SessionInput.Stop())
        val current = f.monitor()
        val start = current.startedAtNanos
        val result = f.deliver(old, start + SECOND, exit(start), walking(start + SECOND))
        assertEquals(current, result.state)
        assertTrue(result.commands.isEmpty())
    }

    @Test
    fun simultaneousReceiptDoesNotMatchEventsFarApart() {
        val f = SessionFixture()
        val monitoring = f.monitor()
        val start = monitoring.startedAtNanos
        val result = f.deliver(monitoring.session.token, start + 120 * SECOND, exit(start + SECOND), walking(start + 90 * SECOND))
        assertTrue(result.state is SessionState.Monitoring)
    }

    @Test
    fun eventsAfterTheirReceiptTimeAreIgnored() {
        val f = SessionFixture()
        val monitoring = f.monitor()
        val start = monitoring.startedAtNanos
        val result = f.deliver(monitoring.session.token, start + SECOND, exit(start + 2 * SECOND), walking(start + 3 * SECOND))
        assertEquals(monitoring, result.state)
    }
}
