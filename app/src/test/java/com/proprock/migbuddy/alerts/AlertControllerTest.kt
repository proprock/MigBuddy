package com.proprock.migbuddy.alerts

import com.proprock.migbuddy.session.ActiveSession
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.SessionToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertControllerTest {
    private class FakeSound : SoundOutput {
        val playing = mutableListOf<String?>()
        var stops = 0
        var failure: String? = null
        override fun play(reference: String?): String? {
            failure?.let { return it }
            playing += reference
            return null
        }
        override fun stop() { stops++; playing.clear() }
    }

    private class FakeVibration : VibrationOutput {
        var active = false
        var stops = 0
        var failure: String? = null
        override fun start(): String? {
            failure?.let { return it }
            active = true
            return null
        }
        override fun stop() { stops++; active = false }
    }

    private val sound = FakeSound()
    private val vibration = FakeVibration()
    private val controller = AlertController(sound, vibration)

    private fun session(sound: Boolean, vibration: Boolean, reference: String? = "content://alarm/1", token: String = "one") =
        ActiveSession(SessionToken(token), AlertChoices(sound, vibration, reference), 1)

    @Test fun soundOnlyPlaysTheSelectedAlarm() {
        assertEquals(emptyList<AlertFailure>(), controller.start(session(sound = true, vibration = false)))
        assertEquals(listOf<String?>("content://alarm/1"), sound.playing)
        assertEquals(false, vibration.active)
    }

    @Test fun vibrationOnlyNeverTouchesSound() {
        controller.start(session(sound = false, vibration = true))
        assertTrue(sound.playing.isEmpty())
        assertTrue(vibration.active)
    }

    @Test fun bothMethodsRunAndStopTogether() {
        val alert = session(sound = true, vibration = true, reference = null)
        controller.start(alert)
        assertEquals(listOf<String?>(null), sound.playing)
        assertTrue(vibration.active)
        controller.stop(alert.token)
        assertTrue(sound.playing.isEmpty())
        assertEquals(false, vibration.active)
    }

    @Test fun unavailableSoundKeepsVibrationAndExplains() {
        sound.failure = "file missing"
        val failures = controller.start(session(sound = true, vibration = true))
        assertEquals(listOf(AlertFailure(AlertMethod.SOUND, "file missing")), failures)
        assertTrue(vibration.active)
    }

    @Test fun failedVibrationKeepsSound() {
        vibration.failure = "no vibrator"
        val failures = controller.start(session(sound = true, vibration = true))
        assertEquals(listOf(AlertFailure(AlertMethod.VIBRATION, "no vibrator")), failures)
        assertEquals(1, sound.playing.size)
    }

    @Test fun startForAStoppedSessionIsIgnored() {
        val alert = session(sound = true, vibration = true)
        controller.stop(alert.token)
        assertEquals(emptyList<AlertFailure>(), controller.start(alert))
        assertTrue(sound.playing.isEmpty())
        assertEquals(false, vibration.active)
    }

    @Test fun repeatedStartDoesNotLayerOutputs() {
        val alert = session(sound = true, vibration = true)
        controller.start(alert)
        controller.start(alert)
        assertEquals(1, sound.playing.size)
    }

    @Test fun repeatedAndStaleShutdownIsHarmless() {
        val alert = session(sound = true, vibration = true)
        controller.start(alert)
        controller.stop(SessionToken("older"))
        assertEquals(1, sound.playing.size)
        controller.stop(alert.token)
        controller.stop(alert.token)
        assertEquals(1, sound.stops)
        assertEquals(1, vibration.stops)
    }
}
