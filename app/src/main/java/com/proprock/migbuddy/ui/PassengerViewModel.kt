package com.proprock.migbuddy.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.proprock.migbuddy.alarms.AndroidAlarmCatalog
import com.proprock.migbuddy.prerequisites.AndroidPrerequisiteChecker
import com.proprock.migbuddy.prerequisites.PermissionResponse
import com.proprock.migbuddy.session.MonotonicClock
import com.proprock.migbuddy.settings.alarmSettingsRepository
import kotlinx.coroutines.launch

/** Keeps the controller and countdown alive across locale and theme changes. */
class PassengerViewModel(application: Application) : AndroidViewModel(application) {
    private val controller = PassengerController(
        repository = alarmSettingsRepository(application),
        catalog = AndroidAlarmCatalog(application),
        prerequisites = AndroidPrerequisiteChecker(application),
        clock = MonotonicClock { SystemClock.elapsedRealtimeNanos() },
    )
    val state = controller.state
    val permissionRequest = controller.permissionRequest

    init {
        load()
    }

    fun load() = run { load() }
    fun changeSound(enabled: Boolean) = run { changeSound(enabled) }
    fun changeVibration(enabled: Boolean) = run { changeVibration(enabled) }
    fun selectAlarm(reference: String?) = run { selectAlarm(reference) }
    fun primaryAction() = run {
        primaryAction()
        runCountdown()
    }
    fun permissionRequestLaunched() = controller.permissionRequestLaunched()
    fun permissionsAnswered(response: PermissionResponse) = run {
        permissionsAnswered(response)
        runCountdown()
    }
    fun refreshOnReturn() = run {
        refreshPrerequisites()
        refreshCatalog()
    }

    private fun run(action: suspend PassengerController.() -> Unit) {
        viewModelScope.launch { controller.action() }
    }
}
