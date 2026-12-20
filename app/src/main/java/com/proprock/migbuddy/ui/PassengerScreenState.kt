package com.proprock.migbuddy.ui

import com.proprock.migbuddy.alarms.AlarmCatalogResult
import com.proprock.migbuddy.alarms.AlarmResolution
import com.proprock.migbuddy.alarms.resolveAlarm
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.DEFAULT_COUNTDOWN_SECONDS
import com.proprock.migbuddy.session.SessionState

enum class Recovery { APP_SETTINGS, NOTIFICATION_SETTINGS, PLAY_SERVICES }

/** Notices with [prerequisite] set disappear once the platform reports that everything is ready. */
enum class PassengerNotice(val prerequisite: Boolean = false, val recovery: Recovery? = null) {
    SETTINGS_READ_FAILED,
    SETTINGS_WRITE_FAILED,
    REGISTRATION_FAILED,
    SESSION_FAILED,
    MONITORING_INTERRUPTED,
    ALERT_SOUND_FAILED,
    ALERT_VIBRATION_FAILED,
    ALERT_FAILED,
    PERMISSION_REQUEST_CANCELLED(prerequisite = true),
    ACTIVITY_DENIED(prerequisite = true),
    ACTIVITY_BLOCKED(prerequisite = true, recovery = Recovery.APP_SETTINGS),
    NOTIFICATIONS_DENIED(prerequisite = true),
    NOTIFICATIONS_BLOCKED(prerequisite = true, recovery = Recovery.NOTIFICATION_SETTINGS),
    SERVICES_RECOVERABLE(prerequisite = true, recovery = Recovery.PLAY_SERVICES),
    SERVICES_UNAVAILABLE(prerequisite = true),
}

data class PassengerScreenState(
    val choices: AlertChoices? = null,
    val catalog: AlarmCatalogResult? = null,
    val session: SessionState = SessionState.Idle,
    val busy: Boolean = false,
    val notice: PassengerNotice? = null,
    val cleanupFailed: Boolean = false,
) {
    val preferencesEnabled: Boolean get() = choices != null && !busy && session == SessionState.Idle

    /** The activation delay shown in the introduction and the stepper. */
    val delaySeconds: Int get() = choices?.countdownSeconds ?: DEFAULT_COUNTDOWN_SECONDS
    val alarmResolution: AlarmResolution?
        get() {
            val settings = choices ?: return null
            if (!settings.sound) return AlarmResolution.SoundDisabled
            return catalog?.let { resolveAlarm(settings, it) }
        }
    val canActivate: Boolean
        get() = preferencesEnabled && choices?.let { settings ->
            (settings.sound || settings.vibration) &&
                (alarmResolution is AlarmResolution.Available || alarmResolution == AlarmResolution.SoundDisabled)
        } == true
}
