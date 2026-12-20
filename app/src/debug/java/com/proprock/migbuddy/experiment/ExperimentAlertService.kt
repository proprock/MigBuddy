package com.proprock.migbuddy.experiment

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

class ExperimentAlertService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    private var focus: AudioFocusRequest? = null
    private lateinit var audio: AudioManager
    private lateinit var vibrator: Vibrator

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AudioManager::class.java)
        vibrator = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val mode = intent?.action
        if (mode == "STOP") {
            record(this, "Notification Stop received")
            unregister(this)
            stopSelf()
            return START_NOT_STICKY
        }
        if (mode !in listOf("CONTROLLED", "REAL_CALLBACK", "ARM_SESSION", "REAL_PREARMED")) { stopSelf(); return START_NOT_STICKY }
        stopOutputs()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("wd002-alert", "WD-002 reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        val stop = PendingIntent.getService(this, 3, Intent(this, javaClass).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, "wd002-alert")
            .setContentTitle("WD-002 $mode")
            .setContentText("Temporary experiment. Tap Stop to silence.")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_media_pause, "Stop", stop).build())
            .build()
        val serviceType = if (mode == "ARM_SESSION" && Build.VERSION.SDK_INT >= 34)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        startForeground(2, notification, serviceType)
        record(this, "$mode service foreground type=$serviceType")
        if (mode == "ARM_SESSION") {
            handler.postDelayed({ record(this, "Session safety timeout"); unregister(this); stopSelf() }, 240_000)
        } else {
            handler.postDelayed({ startOutputs(mode!!) }, if (mode == "CONTROLLED") 15_000 else 0)
        }
        return START_NOT_STICKY
    }

    private fun startOutputs(mode: String) {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        try {
            focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes).setOnAudioFocusChangeListener { change ->
                    Log.i(TAG, "audio focus change=$change")
                    if (change == AudioManager.AUDIOFOCUS_LOSS) stopSelf()
                }.build()
            val result = audio.requestAudioFocus(focus!!)
            record(this, "$mode audio focus result=$result")
            if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                ringtone = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                ringtone?.apply { audioAttributes = attributes; isLooping = true; play() }
                record(this, "$mode ringtone isPlaying=${ringtone?.isPlaying}")
            }
        } catch (error: RuntimeException) { Log.e(TAG, "$mode sound failure", error) }
        try {
            vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 600), 0), attributes)
            record(this, "$mode vibration requested")
        } catch (error: RuntimeException) { Log.e(TAG, "$mode vibration failure", error) }
        // Bound this temporary experiment if an operator cannot reach Stop.
        handler.postDelayed({ record(this, "Experiment safety timeout"); stopSelf() }, 45_000)
    }

    private fun stopOutputs() {
        handler.removeCallbacksAndMessages(null)
        ringtone?.stop()
        ringtone = null
        vibrator.cancel()
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }

    override fun onDestroy() {
        stopOutputs()
        stopForeground(STOP_FOREGROUND_REMOVE)
        record(this, "Outputs stopped; service destroyed")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
