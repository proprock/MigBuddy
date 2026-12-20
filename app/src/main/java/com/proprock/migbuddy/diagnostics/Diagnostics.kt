package com.proprock.migbuddy.diagnostics

import com.proprock.migbuddy.alerts.AlertMethod
import com.proprock.migbuddy.session.EventOutcome
import com.proprock.migbuddy.session.TransitionKind

/**
 * Debug-only record of session decisions. Only the fields below are allowed: no coordinates,
 * tickets, session tokens, alarm references or raw platform payloads. Times are elapsed
 * monotonic nanoseconds.
 */
data class DiagnosticRecord(val atNanos: Long, val event: DiagnosticEvent)

enum class Phase { IDLE, COUNTDOWN, REGISTERING, MONITORING, ALERTING }

enum class SubscriptionResult { REGISTERED, REGISTRATION_FAILED, REMOVED, REMOVAL_FAILED }

enum class StopSource { SCREEN, NOTIFICATION }

sealed interface DiagnosticEvent {
    data class Activated(
        val windowNanos: Long,
        val sound: Boolean,
        val vibration: Boolean,
        val countdownSeconds: Int,
    ) : DiagnosticEvent
    data class StateChanged(val from: Phase, val to: Phase) : DiagnosticEvent
    data object CountdownCompleted : DiagnosticEvent
    data class Subscription(val result: SubscriptionResult, val reason: String? = null) : DiagnosticEvent

    /**
     * One delivered transition. [deliveryDelayNanos] is receipt minus event time;
     * [pairDifferenceNanos], set only for a match, is the gap between the paired event times.
     */
    data class Transition(
        val kind: TransitionKind,
        val eventTimeNanos: Long,
        val receivedAtNanos: Long,
        val deliveryDelayNanos: Long,
        val batchIndex: Int,
        val batchSize: Int,
        val outcome: EventOutcome,
        val pairDifferenceNanos: Long? = null,
    ) : DiagnosticEvent

    data class Matched(val vehicleExitNanos: Long, val walkingEnterNanos: Long, val pairDifferenceNanos: Long) : DiagnosticEvent
    data class AlarmStarted(val sound: Boolean, val vibration: Boolean, val failed: List<AlertMethod>) : DiagnosticEvent
    data class Stopped(val source: StopSource) : DiagnosticEvent
    data class Error(val kind: String, val reason: String? = null) : DiagnosticEvent
    data class Interrupted(val orphans: Int) : DiagnosticEvent
    data class MalformedDelivery(val reason: String) : DiagnosticEvent
}

fun interface DiagnosticsRecorder {
    fun record(record: DiagnosticRecord)

    companion object {
        /** Release builds record nothing. */
        val None = DiagnosticsRecorder { }
    }
}
