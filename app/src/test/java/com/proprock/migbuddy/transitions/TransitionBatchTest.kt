package com.proprock.migbuddy.transitions

import com.google.android.gms.location.ActivityTransition.ACTIVITY_TRANSITION_ENTER
import com.google.android.gms.location.ActivityTransition.ACTIVITY_TRANSITION_EXIT
import com.google.android.gms.location.DetectedActivity
import com.proprock.migbuddy.session.SessionInput
import com.proprock.migbuddy.session.SessionToken
import com.proprock.migbuddy.session.TransitionEvent
import com.proprock.migbuddy.session.TransitionKind
import org.junit.Assert.assertEquals
import org.junit.Test

class TransitionBatchTest {
    private val token = SessionToken("one")

    @Test fun convertsEveryEventAndKeepsOriginalTimes() {
        val report = convertBatch("one", listOf(
            RawTransition(DetectedActivity.IN_VEHICLE, ACTIVITY_TRANSITION_EXIT, 2_000),
            RawTransition(DetectedActivity.WALKING, ACTIVITY_TRANSITION_ENTER, 12_000),
            RawTransition(DetectedActivity.IN_VEHICLE, ACTIVITY_TRANSITION_ENTER, 13_000),
            RawTransition(DetectedActivity.STILL, ACTIVITY_TRANSITION_ENTER, 14_000),
        ), receivedAtNanos = 40_000)
        assertEquals(
            TransitionReport.Batch(SessionInput.Transitions(token, listOf(
                TransitionEvent(TransitionKind.VEHICLE_EXIT, 2_000),
                TransitionEvent(TransitionKind.WALKING_ENTER, 12_000),
                TransitionEvent(TransitionKind.VEHICLE_ENTER, 13_000),
                TransitionEvent(TransitionKind.OTHER, 14_000),
            ), 40_000)),
            report.single(),
        )
    }

    @Test fun missingResultIsReportedForItsSession() {
        assertEquals(listOf(TransitionReport.Malformed(token, "missing transition result")), convertBatch("one", null, 1))
    }

    @Test fun missingTokenIsReported() {
        val events = listOf(RawTransition(DetectedActivity.WALKING, ACTIVITY_TRANSITION_ENTER, 5))
        assertEquals(listOf(TransitionReport.Malformed(null, "missing session token")), convertBatch(null, events, 10))
    }

    @Test fun invalidTimestampsAreDroppedAndReported() {
        val report = convertBatch("one", listOf(
            RawTransition(DetectedActivity.WALKING, ACTIVITY_TRANSITION_ENTER, -1),
            RawTransition(DetectedActivity.IN_VEHICLE, ACTIVITY_TRANSITION_EXIT, 7),
        ), receivedAtNanos = 10)
        assertEquals(
            listOf(
                TransitionReport.Malformed(token, "1 event(s) without a valid timestamp"),
                TransitionReport.Batch(SessionInput.Transitions(token, listOf(TransitionEvent(TransitionKind.VEHICLE_EXIT, 7)), 10)),
            ),
            report,
        )
    }

    @Test fun emptyResultIsReported() {
        assertEquals(listOf(TransitionReport.Malformed(token, "empty transition result")), convertBatch("one", emptyList(), 1))
    }
}
