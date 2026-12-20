package com.proprock.migbuddy.coordinator

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.util.Log
import com.proprock.migbuddy.notifications.SESSION_NOTIFICATION_ID
import com.proprock.migbuddy.notifications.SessionNotifier
import com.proprock.migbuddy.session.SessionToken
import com.proprock.migbuddy.sessionCoordinator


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
        val notification = SessionNotifier(this).build(sessionCoordinator.view.value.state)
        startForeground(SESSION_NOTIFICATION_ID, notification, type)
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

/**
 * Stores only opaque session tokens. Written with commit() so the token is on disk before the
 * subscription request leaves the process.
 */
class PreferencesCleanupLedger(context: Context) : CleanupLedger {
    private val preferences = context.getSharedPreferences("session_cleanup", Context.MODE_PRIVATE)

    override fun load(): Set<SessionToken> =
        preferences.getStringSet(KEY_TOKENS, emptySet()).orEmpty().mapTo(mutableSetOf(), ::SessionToken)

    override fun save(tokens: Set<SessionToken>) {
        if (!preferences.edit().putStringSet(KEY_TOKENS, tokens.mapTo(mutableSetOf()) { it.value }).commit()) {
            Log.w(TAG, "Could not save session cleanup state")
        }
    }

    private companion object {
        const val KEY_TOKENS = "tokens"
        const val TAG = "MigBuddySession"
    }
}
