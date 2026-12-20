package com.proprock.migbuddy.ui

import com.proprock.migbuddy.alarms.AlarmCatalogResult
import com.proprock.migbuddy.alarms.AlarmResolution
import com.proprock.migbuddy.alarms.resolveAlarm
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.SessionState

enum class PassengerNotice { SETTINGS_READ_FAILED, SETTINGS_WRITE_FAILED, MONITORING_UNAVAILABLE }

data class PassengerScreenState(
    val choices: AlertChoices? = null,
    val catalog: AlarmCatalogResult? = null,
    val session: SessionState = SessionState.Idle,
    val busy: Boolean = false,
    val notice: PassengerNotice? = null,
) {
    val preferencesEnabled: Boolean get() = choices != null && !busy && session == SessionState.Idle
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
