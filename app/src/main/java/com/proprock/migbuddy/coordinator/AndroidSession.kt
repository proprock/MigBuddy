package com.proprock.migbuddy.coordinator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.util.Log
import com.proprock.migbuddy.MainActivity
import com.proprock.migbuddy.R
import com.proprock.migbuddy.session.ActiveSession
import com.proprock.migbuddy.session.SessionToken

private const val TAG = "MigBuddySession"
private const val SESSION_CHANNEL = "session"
private const val SESSION_NOTIFICATION_ID = 1

class HandlerScheduler(private val handler: Handler) : Scheduler {
    override fun schedule(delayMillis: Long, action: () -> Unit): Cancellable {
        val runnable = Runnable(action)
        handler.postDelayed(runnable, delayMillis)
        return Cancellable { handler.removeCallbacks(runnable) }
    }
}

/**
 * Controls [SessionForegroundService] through main-thread flags instead of stopService, so a
 * session cancelled before the service starts still lets it call startForeground first.
 */
class AndroidSessionService(context: Context) : SessionService {
    private val context = context.applicationContext

    override fun start() {
        SessionForegroundService.wanted = true
        SessionForegroundService.mediaPlayback = false
        context.startForegroundService(Intent(context, SessionForegroundService::class.java))
    }

    override fun switchToMediaPlayback() {
        SessionForegroundService.mediaPlayback = true
        SessionForegroundService.running?.enterForeground()
    }

    override fun stop() {
        SessionForegroundService.wanted = false
        SessionForegroundService.running?.finish()
    }
}

/** Keeps the process eligible to run a session while the screen is not visible (WD-002 lifecycle). */
class SessionForegroundService : Service() {
    override fun onCreate() {
        super.onCreate()
        running = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        enterForeground()
        if (!wanted) finish()
        return START_NOT_STICKY
    }

    fun enterForeground() {
        val type = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
            mediaPlayback -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            else -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        }
        startForeground(SESSION_NOTIFICATION_ID, sessionNotification(this), type)
    }

    fun finish() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (running === this) running = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        // Accessed only on the main thread.
        internal var running: SessionForegroundService? = null
        internal var wanted = false
        internal var mediaPlayback = false
    }
}

/** Minimal ongoing notification required by the foreground service. WD-014 defines its final content and Stop. */
private fun sessionNotification(context: Context): Notification {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
        NotificationChannel(SESSION_CHANNEL, context.getString(R.string.channel_session), NotificationManager.IMPORTANCE_DEFAULT).apply {
            // The alert adapter owns sound and vibration.
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        },
    )
    val open = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    return Notification.Builder(context, SESSION_CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(context.getString(R.string.app_name))
        .setContentText(context.getString(R.string.notification_session))
        .setContentIntent(open)
        .setCategory(Notification.CATEGORY_SERVICE)
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .setOnlyAlertOnce(true)
        .setOngoing(true)
        .build()
}

/** Placeholder until WD-015 plays sound and vibration. */
object LoggingAlertOutputs : AlertOutputs {
    override fun start(session: ActiveSession) { Log.i(TAG, "Alert outputs not implemented yet: ${session.choices}") }
    override fun stop(token: SessionToken) { Log.i(TAG, "Alert outputs stopped") }
}

/** Placeholder until WD-014 posts the reminder notification. */
object LoggingReminderNotifications : ReminderNotifications {
    override fun showReminder(token: SessionToken) { Log.i(TAG, "Reminder notification not implemented yet") }
    override fun remove(token: SessionToken) { Log.i(TAG, "Reminder notification removed") }
}
