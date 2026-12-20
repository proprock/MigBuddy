package com.proprock.migbuddy.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.proprock.migbuddy.alarms.AndroidAlarmCatalog
import com.proprock.migbuddy.prerequisites.AndroidPrerequisiteChecker
import com.proprock.migbuddy.prerequisites.PermissionResponse
import com.proprock.migbuddy.sessionCoordinator
import com.proprock.migbuddy.settings.alarmSettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Screen state survives configuration changes here; the session lives in the application coordinator. */
class PassengerViewModel(application: Application) : AndroidViewModel(application) {
    private val session = application.sessionCoordinator
    private val controller = PassengerController(
        repository = alarmSettingsRepository(application),
        catalog = AndroidAlarmCatalog(application),
        prerequisites = AndroidPrerequisiteChecker(application),
        session = session,
    )
    val state: StateFlow<PassengerScreenState> = combine(controller.localState, session.view) { _, view -> controller.screen(view) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, controller.screen())
    val permissionRequest = controller.permissionRequest

    init {
        load()
    }

    fun load() = run { load() }
    fun changeSound(enabled: Boolean) = run { changeSound(enabled) }
    fun changeVibration(enabled: Boolean) = run { changeVibration(enabled) }
    fun changeCountdown(delta: Int) = run { changeCountdown(delta) }
    fun selectAlarm(reference: String?) = run { selectAlarm(reference) }
    fun primaryAction() = run { primaryAction() }
    fun permissionRequestLaunched() = controller.permissionRequestLaunched()
    fun permissionsAnswered(response: PermissionResponse) = controller.permissionsAnswered(response)
    fun refreshOnReturn() = run {
        refreshPrerequisites()
        refreshCatalog()
    }

    private fun run(action: suspend PassengerController.() -> Unit) {
        viewModelScope.launch { controller.action() }
    }
}
