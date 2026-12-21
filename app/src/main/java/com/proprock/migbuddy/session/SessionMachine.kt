package com.proprock.migbuddy.session

import java.util.UUID

private const val NANOS_PER_SECOND = 1_000_000_000L

/** The application coordinator must dispatch inputs serially and execute returned commands in order. */
class SessionMachine(private val clock: MonotonicClock) {
    var state: SessionState = SessionState.Idle
        private set

    // Cancelled requests remain here until their asynchronous result arrives, so a late
    // success can be unregistered without touching the currently active session.
    private val pendingRegistrations = mutableSetOf<SessionToken>()

    fun dispatch(input: SessionInput): SessionUpdate = when (input) {
        is SessionInput.Start -> start(input)
        is SessionInput.Stop -> stop(input.token)
        is SessionInput.Tick -> tick(input.token)
        is SessionInput.RegistrationSucceeded -> registrationSucceeded(input.token)
        is SessionInput.RegistrationFailed -> registrationFailed(input)
        is SessionInput.Failure -> stop(input.token, SessionIssue.PlatformFailure(input.reason))
        is SessionInput.Transitions -> transitions(input)
    }

    private fun start(input: SessionInput.Start): SessionUpdate {
        if (state != SessionState.Idle) return SessionUpdate(state)
        if (!input.choices.sound && !input.choices.vibration) {
            return SessionUpdate(state, issue = SessionIssue.NoAlertMethods)
        }
        val countdown = input.choices.countdownSeconds
        if (countdown !in MIN_COUNTDOWN_SECONDS..MAX_COUNTDOWN_SECONDS) {
            return SessionUpdate(state, issue = SessionIssue.InvalidCountdown)
        }

        val session = ActiveSession(SessionToken(UUID.randomUUID().toString()), input.choices)
        val deadline = clock.nowNanos() + countdown * NANOS_PER_SECOND
        return change(
            SessionState.Countdown(session, deadline, countdown),
            listOf(SessionCommand.ScheduleCountdown(session.token, deadline)),
        )
    }

    private fun tick(token: SessionToken): SessionUpdate {
        val countdown = state as? SessionState.Countdown ?: return SessionUpdate(state)
        if (countdown.session.token != token) return SessionUpdate(state)
        val remaining = countdown.deadlineNanos - clock.nowNanos()
        if (remaining > 0) {
            val seconds = ((remaining - 1) / NANOS_PER_SECOND + 1).toInt()
            return change(countdown.copy(remainingSeconds = seconds))
        }
        pendingRegistrations.add(token)
        return change(
            SessionState.Registering(countdown.session),
            listOf(SessionCommand.CancelCountdown(token), SessionCommand.Register(token)),
        )
    }

    private fun registrationSucceeded(token: SessionToken): SessionUpdate {
        if (!pendingRegistrations.remove(token)) return SessionUpdate(state)
        val registering = state as? SessionState.Registering
        if (registering?.session?.token != token) {
            return SessionUpdate(state, listOf(SessionCommand.Unregister(token)))
        }
        return change(SessionState.Monitoring(registering.session, clock.nowNanos()))
    }

    private fun registrationFailed(input: SessionInput.RegistrationFailed): SessionUpdate {
        if (!pendingRegistrations.remove(input.token)) return SessionUpdate(state)
        val registering = state as? SessionState.Registering
        if (registering?.session?.token != input.token) return SessionUpdate(state)
        return stop(input.token, SessionIssue.RegistrationFailed(input.reason))
    }

    private fun transitions(input: SessionInput.Transitions): SessionUpdate {
        val monitoring = state as? SessionState.Monitoring
        if (monitoring == null || monitoring.session.token != input.token) {
            val outcome = if (monitoring == null) EventOutcome.NOT_MONITORING else EventOutcome.STALE_SESSION
            return SessionUpdate(state, decisions = input.events.mapIndexed { i, event -> EventDecision(event, i, outcome) })
        }

        val decisions = mutableListOf<EventDecision>()
        var vehicleSeen = monitoring.vehicleSeen
        var trigger: TransitionEvent? = null
        // A vehicle ENTER sorts first at equal times, so an exit stamped with it still alerts.
        val ordered = input.events.withIndex().sortedWith(compareBy<IndexedValue<TransitionEvent>> { it.value.eventTimeNanos }
            .thenBy { if (it.value.kind == TransitionKind.VEHICLE_ENTER) 0 else 1 })
        for ((index, event) in ordered) {
            val outcome = when {
                trigger != null -> EventOutcome.AFTER_ALERT
                event.eventTimeNanos < monitoring.startedAtNanos -> EventOutcome.BEFORE_MONITORING
                event.eventTimeNanos > input.receivedAtNanos -> EventOutcome.AFTER_RECEIPT
                event.kind == TransitionKind.WALKING_ENTER -> EventOutcome.ALERT
                event.kind == TransitionKind.VEHICLE_EXIT -> if (vehicleSeen) EventOutcome.ALERT else EventOutcome.NO_VEHICLE
                event.kind == TransitionKind.VEHICLE_ENTER -> EventOutcome.VEHICLE_SEEN.also { vehicleSeen = true }
                else -> EventOutcome.OTHER
            }
            if (outcome == EventOutcome.ALERT) trigger = event
            decisions += EventDecision(event, index, outcome)
        }
        val alerted = trigger
        val update = if (alerted != null) alert(monitoring.session, alerted) else change(monitoring.copy(vehicleSeen = vehicleSeen))
        return update.copy(decisions = decisions)
    }

    private fun alert(session: ActiveSession, trigger: TransitionEvent): SessionUpdate = change(
        SessionState.Alerting(session, trigger),
        listOf(SessionCommand.Unregister(session.token), SessionCommand.StartAlert(session)),
    )

    private fun stop(token: SessionToken?, issue: SessionIssue? = null): SessionUpdate {
        val current = state
        val active = current.activeSession() ?: return SessionUpdate(state)
        if (token != null && active.token != token) return SessionUpdate(state)
        val cleanup = when (current) {
            is SessionState.Countdown -> listOf(SessionCommand.CancelCountdown(active.token))
            is SessionState.Registering, is SessionState.Monitoring -> listOf(SessionCommand.Unregister(active.token))
            else -> emptyList()
        }
        val commands = listOf(
            SessionCommand.StopOutputs(active.token),
            SessionCommand.RemoveNotifications(active.token),
            SessionCommand.CancelSessionWork(active.token),
        ) + cleanup
        return change(SessionState.Idle, commands, issue)
    }

    private fun change(
        next: SessionState,
        commands: List<SessionCommand> = emptyList(),
        issue: SessionIssue? = null,
    ): SessionUpdate {
        state = next
        return SessionUpdate(state, commands, issue)
    }
}

private fun SessionState.activeSession(): ActiveSession? = when (this) {
    SessionState.Idle -> null
    is SessionState.Countdown -> session
    is SessionState.Registering -> session
    is SessionState.Monitoring -> session
    is SessionState.Alerting -> session
}
