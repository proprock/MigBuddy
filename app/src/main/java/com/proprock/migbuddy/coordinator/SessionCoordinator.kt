package com.proprock.migbuddy.coordinator

import com.proprock.migbuddy.alerts.AlertFailure
import com.proprock.migbuddy.diagnostics.DiagnosticEvent
import com.proprock.migbuddy.diagnostics.DiagnosticRecord
import com.proprock.migbuddy.diagnostics.DiagnosticsRecorder
import com.proprock.migbuddy.diagnostics.Phase
import com.proprock.migbuddy.diagnostics.StopSource
import com.proprock.migbuddy.diagnostics.SubscriptionResult
import com.proprock.migbuddy.session.ActiveSession
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.MonotonicClock
import com.proprock.migbuddy.session.SessionCommand
import com.proprock.migbuddy.session.SessionInput
import com.proprock.migbuddy.session.SessionIssue
import com.proprock.migbuddy.session.SessionMachine
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.session.SessionToken
import com.proprock.migbuddy.session.SessionUpdate
import com.proprock.migbuddy.transitions.TransitionReport
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val NANOS_PER_MILLI = 1_000_000L
private const val NANOS_PER_SECOND = 1_000_000_000L

/** Initial experimental correlation window (SPEC §2.3); WD-026 decides the release value. */
const val DEFAULT_WINDOW_NANOS = 10 * NANOS_PER_SECOND

fun interface Cancellable { fun cancel() }

fun interface Scheduler { fun schedule(delayMillis: Long, action: () -> Unit): Cancellable }

interface TransitionPort {
    fun register(token: SessionToken)
    fun unregister(token: SessionToken)
}

/** The foreground service that keeps a session alive while the screen is not visible. */
interface SessionService {
    /** Must be called while the activating screen is visible. Throws when Android refuses the start. */
    fun start()
    fun switchToMediaPlayback()
    fun stop()
}

interface AlertOutputs {
    /** Starts every enabled method it can and returns the ones that failed. */
    fun start(session: ActiveSession): List<AlertFailure>
    fun stop(token: SessionToken)
}

/** One ongoing notification that follows the active session's state. */
interface SessionNotifications {
    /** Shows [state] for an active session; returns false when Android blocks the notification. */
    fun render(state: SessionState): Boolean
    fun removeAll()
}

/** [serial] distinguishes repeated issues with equal content. */
data class ReportedIssue(val serial: Long, val issue: SessionIssue)

data class SessionView(
    val state: SessionState = SessionState.Idle,
    val issue: ReportedIssue? = null,
    /** True while removal of an ended session's subscription has failed and not yet been retried successfully. */
    val cleanupFailed: Boolean = false,
    /** True while the active session's notification cannot be shown. */
    val notificationsBlocked: Boolean = false,
    /** Enabled alert methods that could not start for the current reminder. */
    val alertFailures: List<AlertFailure> = emptyList(),
)

/**
 * Tokens whose Play services subscription may still exist, kept across process death so an orphan
 * can be removed. Only opaque tokens are stored: no times, activities or movement history.
 */
interface CleanupLedger {
    fun load(): Set<SessionToken>
    fun save(tokens: Set<SessionToken>)
}

class MemoryCleanupLedger : CleanupLedger {
    private var tokens = emptySet<SessionToken>()
    override fun load() = tokens
    override fun save(tokens: Set<SessionToken>) { this.tokens = tokens }
}

/** What the screen may do with a session; implemented by [SessionCoordinator]. */
interface SessionPort {
    val view: StateFlow<SessionView>
    fun start(choices: AlertChoices)
    fun stop()
}

/**
 * Sole owner of the session state machine, its timers and its effects. Every input passes
 * through one FIFO queue; callers must use a single thread (the main thread on Android).
 * Inputs submitted while an earlier one is being processed run after it, in order.
 */
class SessionCoordinator(
    private val clock: MonotonicClock,
    private val scheduler: Scheduler,
    private val transitions: TransitionPort,
    private val service: SessionService,
    private val outputs: AlertOutputs,
    private val notifications: SessionNotifications,
    /** Read once per activation; debug builds may supply an experimental value. */
    private val windowNanos: () -> Long = { DEFAULT_WINDOW_NANOS },
    private val ledger: CleanupLedger = MemoryCleanupLedger(),
    private val diagnostics: DiagnosticsRecorder = DiagnosticsRecorder.None,
) : SessionPort {
    private val machine = SessionMachine(clock)
    private val mutableView = MutableStateFlow(SessionView())
    override val view: StateFlow<SessionView> = mutableView.asStateFlow()

    private val queue = ArrayDeque<() -> Unit>()
    private var draining = false
    private var countdownTimer: Cancellable? = null
    private var issueSerial = 0L
    private val failedCleanup = mutableSetOf<SessionToken>()
    /** Subscriptions that may exist; persisted before each request so process death cannot lose one. */
    private val outstanding = ledger.load().toMutableSet()
    /** Removed in this process; a late batch for one must not record it again. */
    private val removed = mutableSetOf<SessionToken>()

    /**
     * Call once after process start. Subscriptions left by an earlier process are removed and the
     * interruption is explained; a new session is never started automatically.
     */
    /** Redraws the active session's notification, e.g. after a language change; the session itself is untouched. */
    fun refreshNotification() = submit {
        val current = machine.state
        if (current != SessionState.Idle) {
            mutableView.value = view.value.copy(notificationsBlocked = !notifications.render(current))
        }
    }

    fun reconcile() = submit {
        if (outstanding.isEmpty()) return@submit
        note(DiagnosticEvent.Interrupted(outstanding.size))
        mutableView.value = view.value.copy(issue = ReportedIssue(++issueSerial, SessionIssue.MonitoringInterrupted))
        notifications.removeAll()
        outstanding.toList().forEach(transitions::unregister)
    }

    override fun start(choices: AlertChoices) = submit {
        failedCleanup.toList().forEach(transitions::unregister)
        val window = windowNanos()
        if (machine.state == SessionState.Idle && (choices.sound || choices.vibration)) {
            note(DiagnosticEvent.Activated(window, choices.sound, choices.vibration, choices.countdownSeconds))
        }
        dispatch(SessionInput.Start(choices, window))
    }

    override fun stop() = submit {
        if (machine.state != SessionState.Idle) note(DiagnosticEvent.Stopped(StopSource.SCREEN))
        dispatch(SessionInput.Stop())
    }

    /** Stop from a notification; ignored unless [token] is the current session. */
    fun stop(token: SessionToken) = submit {
        if (machine.state.token == token) note(DiagnosticEvent.Stopped(StopSource.NOTIFICATION))
        dispatch(SessionInput.Stop(token))
    }

    fun onTransitionReport(report: TransitionReport) = submit {
        when (report) {
            is TransitionReport.Registered -> note(DiagnosticEvent.Subscription(SubscriptionResult.REGISTERED))
            is TransitionReport.RegistrationFailed -> note(DiagnosticEvent.Subscription(SubscriptionResult.REGISTRATION_FAILED, report.reason))
            is TransitionReport.Removed -> note(DiagnosticEvent.Subscription(SubscriptionResult.REMOVED))
            is TransitionReport.RemovalFailed -> note(DiagnosticEvent.Subscription(SubscriptionResult.REMOVAL_FAILED, report.reason))
            is TransitionReport.Malformed -> note(DiagnosticEvent.MalformedDelivery(report.reason))
            is TransitionReport.Batch -> Unit
        }
        when (report) {
            is TransitionReport.Registered -> dispatch(SessionInput.RegistrationSucceeded(report.token))
            is TransitionReport.RegistrationFailed -> {
                forget(report.token)
                dispatch(SessionInput.RegistrationFailed(report.token, report.reason))
            }
            is TransitionReport.Batch -> {
                val token = report.input.token
                if (token != machine.state.token && token !in removed) {
                    // Delivered for a session this process does not run: remove that subscription.
                    record(token)
                    transitions.unregister(token)
                }
                dispatch(report.input)
            }
            is TransitionReport.Removed -> {
                removed += report.token
                forget(report.token)
                updateCleanup { remove(report.token) }
            }
            is TransitionReport.RemovalFailed -> updateCleanup { add(report.token) }
            // Recorded above; a malformed delivery never changes the session.
            is TransitionReport.Malformed -> Unit
        }
    }

    private fun submit(work: () -> Unit) {
        queue.addLast(work)
        if (draining) return
        draining = true
        try {
            while (queue.isNotEmpty()) queue.removeFirst()()
        } finally {
            draining = false
        }
    }

    private fun dispatch(input: SessionInput) {
        val previous = view.value.state
        val update = machine.dispatch(input)
        noteUpdate(input, previous, update)
        val issue = update.issue?.let { ReportedIssue(++issueSerial, it) }
        mutableView.value = view.value.copy(state = update.state, issue = issue ?: view.value.issue)
        update.commands.forEach(::execute)
        val current = machine.state
        if (current != SessionState.Idle && (current::class != previous::class || current.token != previous.token)) {
            mutableView.value = view.value.copy(notificationsBlocked = !notifications.render(current))
        } else if (current == SessionState.Idle) {
            mutableView.value = view.value.copy(notificationsBlocked = false, alertFailures = emptyList())
        }
    }

    private fun execute(command: SessionCommand) {
        when (command) {
            is SessionCommand.ScheduleCountdown -> {
                try {
                    service.start()
                } catch (refused: RuntimeException) {
                    queue.addLast { dispatch(SessionInput.Failure(command.token, refused.message ?: refused.javaClass.simpleName)) }
                    return
                }
                scheduleTick(command.token, command.deadlineNanos)
            }
            is SessionCommand.CancelCountdown -> cancelCountdown()
            is SessionCommand.Register -> {
                record(command.token)
                transitions.register(command.token)
            }
            is SessionCommand.Unregister -> transitions.unregister(command.token)
            is SessionCommand.StartAlert -> {
                if (command.session.choices.sound) service.switchToMediaPlayback()
                val failures = outputs.start(command.session)
                note(DiagnosticEvent.AlarmStarted(command.session.choices.sound, command.session.choices.vibration, failures.map { it.method }))
                mutableView.value = view.value.copy(alertFailures = failures)
            }
            is SessionCommand.StopOutputs -> outputs.stop(command.token)
            is SessionCommand.RemoveNotifications -> notifications.removeAll()
            is SessionCommand.CancelSessionWork -> {
                cancelCountdown()
                service.stop()
            }
        }
    }

    /** Ticks at each whole second before the deadline, so the visible countdown stays aligned with it. */
    private fun scheduleTick(token: SessionToken, deadlineNanos: Long) {
        val remaining = (deadlineNanos - clock.nowNanos()).coerceAtLeast(0)
        val untilNextSecond = remaining % NANOS_PER_SECOND
        val delayNanos = if (untilNextSecond == 0L && remaining > 0) NANOS_PER_SECOND else untilNextSecond
        countdownTimer = scheduler.schedule((delayNanos + NANOS_PER_MILLI - 1) / NANOS_PER_MILLI) {
            submit {
                countdownTimer = null
                dispatch(SessionInput.Tick(token))
                val countdown = machine.state as? SessionState.Countdown
                if (countdown?.session?.token == token) scheduleTick(token, countdown.deadlineNanos)
            }
        }
    }

    private fun cancelCountdown() {
        countdownTimer?.cancel()
        countdownTimer = null
    }

    private fun note(event: DiagnosticEvent) = diagnostics.record(DiagnosticRecord(clock.nowNanos(), event))

    private fun noteUpdate(input: SessionInput, previous: SessionState, update: SessionUpdate) {
        if (input is SessionInput.Transitions) {
            for (decision in update.decisions) {
                val time = decision.event.eventTimeNanos
                note(
                    DiagnosticEvent.Transition(
                        kind = decision.event.kind,
                        eventTimeNanos = time,
                        receivedAtNanos = input.receivedAtNanos,
                        deliveryDelayNanos = input.receivedAtNanos - time,
                        batchIndex = decision.batchIndex,
                        batchSize = input.events.size,
                        outcome = decision.outcome,
                        pairDifferenceNanos = decision.partnerNanos?.let { abs(time - it) },
                    ),
                )
            }
        }
        val current = update.state
        if (previous is SessionState.Countdown && current is SessionState.Registering) note(DiagnosticEvent.CountdownCompleted)
        if (current is SessionState.Alerting && previous !is SessionState.Alerting) {
            val match = current.match
            note(DiagnosticEvent.Matched(match.vehicleExitNanos, match.walkingEnterNanos, abs(match.walkingEnterNanos - match.vehicleExitNanos)))
        }
        if (previous.phase != current.phase) note(DiagnosticEvent.StateChanged(previous.phase, current.phase))
        update.issue?.let { note(DiagnosticEvent.Error(it::class.simpleName ?: "Unknown", it.reason)) }
    }

    private fun record(token: SessionToken) {
        if (outstanding.add(token)) ledger.save(outstanding.toSet())
    }

    private fun forget(token: SessionToken) {
        if (outstanding.remove(token)) ledger.save(outstanding.toSet())
    }

    private fun updateCleanup(change: MutableSet<SessionToken>.() -> Unit) {
        failedCleanup.change()
        mutableView.value = view.value.copy(cleanupFailed = failedCleanup.isNotEmpty())
    }
}

private val SessionState.token: SessionToken?
    get() = when (this) {
        SessionState.Idle -> null
        is SessionState.Countdown -> session.token
        is SessionState.Registering -> session.token
        is SessionState.Monitoring -> session.token
        is SessionState.Alerting -> session.token
    }

private val SessionState.phase: Phase
    get() = when (this) {
        SessionState.Idle -> Phase.IDLE
        is SessionState.Countdown -> Phase.COUNTDOWN
        is SessionState.Registering -> Phase.REGISTERING
        is SessionState.Monitoring -> Phase.MONITORING
        is SessionState.Alerting -> Phase.ALERTING
    }

private val SessionIssue.reason: String?
    get() = when (this) {
        is SessionIssue.RegistrationFailed -> reason
        is SessionIssue.PlatformFailure -> reason
        else -> null
    }
