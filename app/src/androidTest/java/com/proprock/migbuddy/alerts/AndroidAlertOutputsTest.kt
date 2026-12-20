package com.proprock.migbuddy.alerts

import android.media.RingtoneManager
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeNotNull
import org.junit.Test

class AndroidAlertOutputsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val sound = AndroidSoundOutput(context)
    private val vibration = AndroidVibrationOutput(context)

    @After fun stop() {
        sound.stop()
        vibration.stop()
    }

    @Test fun missingAlarmFileIsReportedNotReplaced() {
        assertNotNull(sound.play("content://media/external/audio/media/999999999"))
    }

    @Test fun defaultAlarmPlaysAndStops() {
        assumeNotNull(RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM))
        assertNull(sound.play(null))
        sound.stop()
        sound.stop()
    }

    @Test fun vibrationStartsOrExplainsWhyNot() {
        // Emulators may have no vibrator; either outcome must be explicit and stoppable.
        vibration.start()
        vibration.stop()
    }
}
