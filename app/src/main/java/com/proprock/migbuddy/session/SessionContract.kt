package com.proprock.migbuddy.session

/** All times use elapsed monotonic nanoseconds, never wall-clock time. */
fun interface MonotonicClock {
    fun nowNanos(): Long
}

@JvmInline
value class SessionToken(val value: String)

const val DEFAULT_COUNTDOWN_SECONDS = 5
const val MIN_COUNTDOWN_SECONDS = 1
const val MAX_COUNTDOWN_SECONDS = 60

/**
 * A platform-specific alarm reference remains opaque to the session. [countdownSeconds] is the
 * delay between activation and monitoring, chosen by the passenger.
 */
data class AlertChoices(
    val sound: Boolean,
    val vibration: Boolean,
    val soundReference: String?,
    val countdownSeconds: Int = DEFAULT_COUNTDOWN_SECONDS,
)

data class ActiveSession(val token: SessionToken, val choices: AlertChoices, val windowNanos: Long)

data class PendingEvidence(
    val vehicleExitTimes: Set<Long> = emptySet(),
    val walkingEnterTimes: Set<Long> = emptySet(),
    val resetAtNanos: Long? = null,
)

sealed interface SessionState {
    data object Idle : SessionState
    data class Countdown(val session: ActiveSession, val deadlineNanos: Long, val remainingSeconds: Int) : SessionState
    data class Registering(val session: ActiveSession) : SessionState
    data class Monitoring(
        val session: ActiveSession,
        val startedAtNanos: Long,
        val evidence: PendingEvidence = PendingEvidence(),
    ) : SessionState
    data class Alerting(val session: ActiveSession, val match: MatchedTransitions) : SessionState
}

data class MatchedTransitions(val vehicleExitNanos: Long, val walkingEnterNanos: Long)

enum class TransitionKind { VEHICLE_EXIT, WALKING_ENTER, VEHICLE_ENTER, OTHER }
data class TransitionEvent(val kind: TransitionKind, val eventTimeNanos: Long)

sealed interface SessionInput {
    data class Start(val choices: AlertChoices, val windowNanos: Long) : SessionInput
    data class Stop(val token: SessionToken? = null) : SessionInput
    data class Tick(val token: SessionToken) : SessionInput
    data class RegistrationSucceeded(val token: SessionToken) : SessionInput
    data class RegistrationFailed(val token: SessionToken, val reason: String) : SessionInput
    data class Transitions(
        val token: SessionToken,
        val events: List<TransitionEvent>,
        val receivedAtNanos: Long,
    ) : SessionInput
    data class Failure(val token: SessionToken, val reason: String) : SessionInput
}

sealed interface SessionCommand {
    data class ScheduleCountdown(val token: SessionToken, val deadlineNanos: Long) : SessionCommand
    data class CancelCountdown(val token: SessionToken) : SessionCommand
    /** Start an asynchronous registration; always deliver its eventual result. */
    data class Register(val token: SessionToken) : SessionCommand
    /** Request asynchronous cleanup without blocking local alert/Stop effects. */
    data class Unregister(val token: SessionToken) : SessionCommand
    /** Execute only while the matching token remains Alerting, including delayed startup. */
    data class StartAlert(val session: ActiveSession) : SessionCommand
    data class StopOutputs(val token: SessionToken) : SessionCommand
    data class RemoveNotifications(val token: SessionToken) : SessionCommand
    /** Cancel local timers, pending output startup and session service work; preserve registration results. */
    data class CancelSessionWork(val token: SessionToken) : SessionCommand
}

sealed interface SessionIssue {
    data object NoAlertMethods : SessionIssue
    data object InvalidWindow : SessionIssue
    data object InvalidCountdown : SessionIssue
    data class RegistrationFailed(val reason: String) : SessionIssue
    data class PlatformFailure(val reason: String) : SessionIssue
    /** A session's process ended without Stop; the user must start again. */
    data object MonitoringInterrupted : SessionIssue
}

data class SessionUpdate(
    val state: SessionState,
    val commands: List<SessionCommand> = emptyList(),
    val issue: SessionIssue? = null,
    /** One entry per delivered event, in processing (event-time) order. */
    val decisions: List<EventDecision> = emptyList(),
)

/** Why the machine accepted or ignored one delivered transition. */
enum class EventOutcome {
    /** Kept as unmatched evidence. */
    STORED,
    MATCHED,
    /** Vehicle ENTER cleared earlier evidence. */
    RESET,
    DUPLICATE,
    BEFORE_MONITORING,
    /** Event time later than its receipt; the timestamp is invalid. */
    AFTER_RECEIPT,
    /** Not later than the last reset. */
    BEFORE_RESET,
    /** Processed after the session already matched in this batch. */
    AFTER_MATCH,
    /** Not one of the three subscribed transitions. */
    OTHER,
    /** Delivered for a session other than the active one. */
    STALE_SESSION,
    NOT_MONITORING,
}

/** [batchIndex] is the event's position as delivered; [partnerNanos] is set for [EventOutcome.MATCHED]. */
data class EventDecision(
    val event: TransitionEvent,
    val batchIndex: Int,
    val outcome: EventOutcome,
    val partnerNanos: Long? = null,
)
