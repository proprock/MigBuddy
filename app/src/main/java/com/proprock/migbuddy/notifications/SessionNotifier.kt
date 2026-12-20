package com.proprock.migbuddy.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.proprock.migbuddy.MainActivity
import com.proprock.migbuddy.R
import com.proprock.migbuddy.coordinator.SessionNotifications
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.session.SessionToken
import com.proprock.migbuddy.sessionCoordinator

const val SESSION_NOTIFICATION_ID = 1
private const val MONITORING_CHANNEL = "session"
private const val REMINDER_CHANNEL = "reminder"
private const val ACTION_STOP = "com.proprock.migbuddy.action.STOP"
private const val SESSION_SCHEME = "migbuddy-stop"

/**
 * Builds the single session notification. The foreground service owns it; its content follows the
 * session state, and both channels leave sound and vibration to the alert outputs.
 */
class SessionNotifier(context: Context) : SessionNotifications {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(NotificationManager::class.java)

    override fun render(state: SessionState): Boolean {
        if (state == SessionState.Idle) {
            removeAll()
            return true
        }
        val notification = build(state)
        manager.notify(SESSION_NOTIFICATION_ID, notification)
        return canShow(notification.channelId)
    }

    override fun removeAll() {
        manager.cancelAll()
    }

    fun build(state: SessionState): Notification {
        createChannels()
        val token = state.token
        val reminder = state is SessionState.Alerting
        val text = context.getString(
            when (state) {
                is SessionState.Monitoring -> R.string.notification_monitoring
                is SessionState.Alerting -> R.string.notification_reminder
                else -> R.string.notification_starting
            },
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = Notification.Builder(context, if (reminder) REMINDER_CHANNEL else MONITORING_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setCategory(if (reminder) Notification.CATEGORY_REMINDER else Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(!reminder)
            .setOngoing(true)
        if (token != null) {
            builder.addAction(Notification.Action.Builder(null, context.getString(R.string.stop), stopIntent(context, token)).build())
        }
        return builder.build()
    }

    private fun canShow(channelId: String): Boolean =
        manager.areNotificationsEnabled() && manager.getNotificationChannel(channelId)?.importance != NotificationManager.IMPORTANCE_NONE

    private fun createChannels() {
        manager.createNotificationChannels(
            listOf(
                channel(MONITORING_CHANNEL, R.string.channel_session, NotificationManager.IMPORTANCE_DEFAULT),
                channel(REMINDER_CHANNEL, R.string.channel_reminder, NotificationManager.IMPORTANCE_HIGH),
            ),
        )
    }

    private fun channel(id: String, name: Int, importance: Int) =
        NotificationChannel(id, context.getString(name), importance).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
}

/** Carries the originating token, so Stop from an older notification cannot end a newer session. */
fun stopIntent(context: Context, token: SessionToken): PendingIntent = PendingIntent.getBroadcast(
    context,
    0,
    Intent(context, StopReceiver::class.java).setAction(ACTION_STOP).setData(Uri.fromParts(SESSION_SCHEME, token.value, null)),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

class StopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = intent.data?.takeIf { it.scheme == SESSION_SCHEME }?.schemeSpecificPart ?: return
        context.sessionCoordinator.stop(SessionToken(token))
    }
}

private val SessionState.token: SessionToken?
    get() = when (this) {
        SessionState.Idle -> null
        is SessionState.Countdown -> session.token
        is SessionState.Registering -> session.token
        is SessionState.Monitoring -> session.token
        is SessionState.Alerting -> session.token
    }
