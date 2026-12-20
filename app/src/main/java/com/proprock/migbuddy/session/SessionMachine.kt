package com.proprock.migbuddy.session

/** The application coordinator must dispatch inputs serially and execute returned commands in order. */
class SessionMachine(private val clock: MonotonicClock) {
    var state: SessionState = SessionState.Idle
        private set

    fun dispatch(input: SessionInput): SessionUpdate {
        if (input is SessionInput.Start && state == SessionState.Idle) {
            if (!input.choices.sound && !input.choices.vibration) {
                return SessionUpdate(state, issue = SessionIssue.NoAlertMethods)
            }
            if (input.windowNanos <= 0) {
                return SessionUpdate(state, issue = SessionIssue.InvalidWindow)
            }
        }
        return SessionUpdate(state)
    }
}
