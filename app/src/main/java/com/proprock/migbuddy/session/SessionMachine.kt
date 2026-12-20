package com.proprock.migbuddy.session

import java.util.UUID

private const val NANOS_PER_SECOND = 1_000_000_000L
private const val COUNTDOWN_SECONDS = 5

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
        is SessionInput.Transitions -> SessionUpdate(state)
    }

    private fun start(input: SessionInput.Start): SessionUpdate {
        if (state != SessionState.Idle) return SessionUpdate(state)
        if (!input.choices.sound && !input.choices.vibration) {
            return SessionUpdate(state, issue = SessionIssue.NoAlertMethods)
        }
        if (input.windowNanos <= 0) return SessionUpdate(state, issue = SessionIssue.InvalidWindow)

        val session = ActiveSession(SessionToken(UUID.randomUUID().toString()), input.choices, input.windowNanos)
        val deadline = clock.nowNanos() + COUNTDOWN_SECONDS * NANOS_PER_SECOND
        return change(
            SessionState.Countdown(session, deadline, COUNTDOWN_SECONDS),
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
        return change(SessionState.Idle, issue = SessionIssue.RegistrationFailed(input.reason))
    }

    private fun stop(token: SessionToken?, issue: SessionIssue? = null): SessionUpdate {
        val current = state
        val active = current.activeSession() ?: return SessionUpdate(state)
        if (token != null && active.token != token) return SessionUpdate(state)
        val commands = when (current) {
            is SessionState.Countdown -> listOf(SessionCommand.CancelCountdown(active.token))
            is SessionState.Registering, is SessionState.Monitoring -> listOf(SessionCommand.Unregister(active.token))
            else -> emptyList()
        }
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
