package com.proprock.migbuddy.transitions

import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.DetectedActivity
import com.proprock.migbuddy.session.SessionInput
import com.proprock.migbuddy.session.SessionToken
import com.proprock.migbuddy.session.TransitionEvent
import com.proprock.migbuddy.session.TransitionKind

data class RawTransition(val activityType: Int, val transitionType: Int, val elapsedRealtimeNanos: Long)

/** Converts one delivery. Valid events keep their original order and timestamps. */
fun convertBatch(token: String?, events: List<RawTransition>?, receivedAtNanos: Long): List<TransitionReport> {
    val session = token?.takeIf { it.isNotBlank() }?.let(::SessionToken)
        ?: return listOf(TransitionReport.Malformed(null, "missing session token"))
    if (events == null) return listOf(TransitionReport.Malformed(session, "missing transition result"))
    if (events.isEmpty()) return listOf(TransitionReport.Malformed(session, "empty transition result"))
    val (valid, invalid) = events.partition { it.elapsedRealtimeNanos > 0 }
    val reports = mutableListOf<TransitionReport>()
    if (invalid.isNotEmpty()) {
        reports += TransitionReport.Malformed(session, "${invalid.size} event(s) without a valid timestamp")
    }
    if (valid.isNotEmpty()) {
        val converted = valid.map { TransitionEvent(it.kind(), it.elapsedRealtimeNanos) }
        reports += TransitionReport.Batch(SessionInput.Transitions(session, converted, receivedAtNanos))
    }
    return reports
}

private fun RawTransition.kind(): TransitionKind = when {
    activityType == DetectedActivity.IN_VEHICLE && transitionType == ActivityTransition.ACTIVITY_TRANSITION_EXIT -> TransitionKind.VEHICLE_EXIT
    activityType == DetectedActivity.IN_VEHICLE && transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER -> TransitionKind.VEHICLE_ENTER
    activityType == DetectedActivity.WALKING && transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER -> TransitionKind.WALKING_ENTER
    else -> TransitionKind.OTHER
}
