package com.proprock.migbuddy.alerts

import com.proprock.migbuddy.coordinator.AlertOutputs
import com.proprock.migbuddy.session.ActiveSession
import com.proprock.migbuddy.session.SessionToken

enum class AlertMethod { SOUND, VIBRATION }

data class AlertFailure(val method: AlertMethod, val reason: String)

/** Returns null when output started, otherwise the reason it could not. */
interface SoundOutput {
    /** [reference] null means the system default alarm. Plays repeatedly until [stop]. */
    fun play(reference: String?): String?
    fun stop()
}

interface VibrationOutput {
    /** Repeats a pattern until [stop]. */
    fun start(): String?
    fun stop()
}

/**
 * Runs the session's enabled methods independently: one failing never prevents the other.
 * A session stopped before its start arrives is never started. Single-threaded.
 */
class AlertController(private val sound: SoundOutput, private val vibration: VibrationOutput) : AlertOutputs {
    private var active: SessionToken? = null
    private var soundOn = false
    private var vibrationOn = false
    private val stopped = mutableSetOf<SessionToken>()

    override fun start(session: ActiveSession): List<AlertFailure> {
        if (session.token in stopped || session.token == active) return emptyList()
        active?.let(::stop)
        active = session.token
        val failures = mutableListOf<AlertFailure>()
        if (session.choices.sound) {
            val failure = sound.play(session.choices.soundReference)
            if (failure == null) soundOn = true else failures += AlertFailure(AlertMethod.SOUND, failure)
        }
        if (session.choices.vibration) {
            val failure = vibration.start()
            if (failure == null) vibrationOn = true else failures += AlertFailure(AlertMethod.VIBRATION, failure)
        }
        return failures
    }

    override fun stop(token: SessionToken) {
        stopped += token
        if (active != token) return
        if (soundOn) sound.stop()
        if (vibrationOn) vibration.stop()
        soundOn = false
        vibrationOn = false
        active = null
    }
}
