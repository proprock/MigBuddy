package com.proprock.migbuddy.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** Walking always alerts; a vehicle exit alerts only after a vehicle entry in the same session. */
class SessionDetectionTest {
    private val f = SessionFixture()
    private val m = f.monitor()
    private val s = m.startedAtNanos
    private val token = m.session.token

    private fun SessionUpdate.trigger() = (state as SessionState.Alerting).trigger

    @Test fun walkingWithoutAVehicleAlerts() {
        assertEquals(walking(s + SECOND), f.deliver(token, s + 2 * SECOND, walking(s + SECOND)).trigger())
    }

    @Test fun vehicleEntryThenExitAlerts() {
        val entered = f.deliver(token, s + 2 * SECOND, enter(s + SECOND))
        assertTrue((entered.state as SessionState.Monitoring).vehicleSeen)
        assertTrue(entered.commands.isEmpty())
        assertEquals(exit(s + 60 * SECOND), f.deliver(token, s + 61 * SECOND, exit(s + 60 * SECOND)).trigger())
    }

    @Test fun vehicleEntryThenWalkingAlerts() {
        f.deliver(token, s + 2 * SECOND, enter(s + SECOND))
        assertEquals(walking(s + 60 * SECOND), f.deliver(token, s + 61 * SECOND, walking(s + 60 * SECOND)).trigger())
    }

    @Test fun vehicleExitWithoutEntryKeepsMonitoring() {
        val result = f.deliver(token, s + 2 * SECOND, exit(s + SECOND))
        assertEquals(m, result.state)
        assertTrue(result.commands.isEmpty())
    }

    @Test fun entryAndExitAtTheSameTimeInOneBatchAlert() {
        val result = f.deliver(token, s + 2 * SECOND, exit(s + SECOND), enter(s + SECOND))
        assertEquals(exit(s + SECOND), result.trigger())
    }

    @Test fun unorderedBatchIsProcessedByEventTime() {
        // The exit comes first in the batch but after the entry in time.
        val result = f.deliver(token, s + 40 * SECOND, exit(s + 30 * SECOND), enter(s + 2 * SECOND))
        assertEquals(exit(s + 30 * SECOND), result.trigger())
    }

    @Test fun entryBeforeMonitoringDoesNotArmTheExit() {
        val result = f.deliver(token, s + 2 * SECOND, enter(s - 1), exit(s + SECOND))
        assertFalse((result.state as SessionState.Monitoring).vehicleSeen)
    }

    @Test fun walkingBeforeMonitoringIsIgnored() {
        assertEquals(m, f.deliver(token, s + SECOND, walking(s - 1)).state)
    }

    @Test fun eventsAfterTheirReceiptTimeAreIgnored() {
        assertEquals(m, f.deliver(token, s + SECOND, walking(s + 2 * SECOND)).state)
    }

    @Test fun unrelatedActivityChangesNothing() {
        assertEquals(m, f.deliver(token, s + 2 * SECOND, TransitionEvent(TransitionKind.OTHER, s + SECOND)).state)
    }

    @Test fun priorSessionTokenCannotAlert() {
        f.machine.dispatch(SessionInput.Stop())
        val current = f.monitor()
        val result = f.deliver(token, current.startedAtNanos + 2 * SECOND, walking(current.startedAtNanos + SECOND))
        assertEquals(current, result.state)
        assertTrue(result.commands.isEmpty())
    }
}
