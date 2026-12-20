package com.proprock.migbuddy.alerts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.io.IOException

private val ALARM_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ALARM)
    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
    .build()

/**
 * Plays the exact selected alarm with alarm attributes, so system volume and Do Not Disturb
 * rules apply. Unlike Ringtone, MediaPlayer reports an unreadable file instead of substituting one.
 */
class AndroidSoundOutput(context: Context) : SoundOutput {
    private val context = context.applicationContext
    private val audio = this.context.getSystemService(AudioManager::class.java)
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null

    override fun play(reference: String?): String? {
        val uri = reference?.let(Uri::parse)
            ?: RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)
            ?: return "no system default alarm is set"
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(ALARM_ATTRIBUTES).build()
        if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return "audio focus was denied"
        focus = request
        val created = MediaPlayer()
        return try {
            created.setAudioAttributes(ALARM_ATTRIBUTES)
            created.setDataSource(context, uri)
            created.isLooping = true
            created.prepare()
            created.start()
            player = created
            null
        } catch (failure: IOException) {
            release(created)
            failure.message ?: "the alarm file could not be read"
        } catch (failure: RuntimeException) {
            release(created)
            failure.message ?: failure.javaClass.simpleName
        }
    }

    override fun stop() {
        player?.let(::release)
    }

    private fun release(target: MediaPlayer) {
        runCatching { if (target.isPlaying) target.stop() }
        target.release()
        if (player === target) player = null
        focus?.let(audio::abandonAudioFocusRequest)
        focus = null
    }
}

class AndroidVibrationOutput(context: Context) : VibrationOutput {
    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }

    override fun start(): String? {
        if (!vibrator.hasVibrator()) return "this device cannot vibrate"
        val pattern = VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(pattern, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, ALARM_ATTRIBUTES)
            }
            null
        } catch (failure: RuntimeException) {
            failure.message ?: failure.javaClass.simpleName
        }
    }

    override fun stop() {
        vibrator.cancel()
    }
}
