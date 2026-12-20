package com.proprock.migbuddy.ui

import com.proprock.migbuddy.coordinator.SessionPort
import com.proprock.migbuddy.coordinator.SessionView
import com.proprock.migbuddy.session.ActiveSession
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.session.SessionToken
import kotlinx.coroutines.flow.MutableStateFlow

/** Starts a countdown immediately and stops at once, like the coordinator seen from the screen. */
class FakeSessionPort : SessionPort {
    override val view = MutableStateFlow(SessionView())
    val starts = mutableListOf<AlertChoices>()
    var stops = 0

    override fun start(choices: AlertChoices) {
        starts += choices
        val session = ActiveSession(SessionToken("session-${starts.size}"), choices, 1)
        view.value = view.value.copy(state = SessionState.Countdown(session, 5, 5))
    }

    override fun stop() {
        stops++
        view.value = view.value.copy(state = SessionState.Idle)
    }
}
