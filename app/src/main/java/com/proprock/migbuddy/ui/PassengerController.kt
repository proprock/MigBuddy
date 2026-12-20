package com.proprock.migbuddy.ui

import com.proprock.migbuddy.alarms.AlarmCatalog
import com.proprock.migbuddy.alarms.AlarmCatalogResult
import com.proprock.migbuddy.alarms.AlarmResolution
import com.proprock.migbuddy.prerequisites.PermissionResponse
import com.proprock.migbuddy.prerequisites.PrerequisiteChecker
import com.proprock.migbuddy.prerequisites.PrerequisiteStatus
import com.proprock.migbuddy.prerequisites.RequiredPermission
import com.proprock.migbuddy.prerequisites.ServicesStatus
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.MonotonicClock
import com.proprock.migbuddy.session.SessionCommand
import com.proprock.migbuddy.session.SessionInput
import com.proprock.migbuddy.session.SessionMachine
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.settings.AlarmSettingsRepository
import com.proprock.migbuddy.settings.SettingsLoadResult
import com.proprock.migbuddy.settings.SettingsWriteResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val COUNTDOWN_POLL_MILLIS = 100L

/** Screen-side owner for the current stage. The application coordinator replaces session effects in WD-013. */
class PassengerController(
    private val repository: AlarmSettingsRepository,
    private val catalog: AlarmCatalog,
    private val prerequisites: PrerequisiteChecker,
    clock: MonotonicClock,
) {
    private val machine = SessionMachine(clock)
    private val mutableState = MutableStateFlow(PassengerScreenState())
    val state = mutableState.asStateFlow()
    private val mutablePermissionRequest = MutableStateFlow<Set<RequiredPermission>?>(null)

    /** Non-null until the activity reports that it launched the system prompt. */
    val permissionRequest = mutablePermissionRequest.asStateFlow()
    private var awaitingPermissions = false

    suspend fun load() {
        if (state.value.busy || machine.state != SessionState.Idle) return
        mutableState.value = state.value.copy(busy = true, notice = null)
        val loaded = repository.load()
        val choices = when (loaded) {
            is SettingsLoadResult.Missing -> loaded.choices
            is SettingsLoadResult.Loaded -> loaded.choices
            is SettingsLoadResult.Failed -> {
                mutableState.value = state.value.copy(choices = null, busy = false, notice = PassengerNotice.SETTINGS_READ_FAILED)
                return
            }
        }
        mutableState.value = state.value.copy(choices = choices, catalog = catalog.load(), busy = false)
    }

    /** Re-reads the catalog when the chosen sound cannot be used, for example after returning to the app. */
    suspend fun refreshCatalog() {
        val screen = state.value
        if (screen.busy || machine.state != SessionState.Idle || screen.choices == null) return
        if (screen.alarmResolution.let { it == null || it is AlarmResolution.Available || it == AlarmResolution.SoundDisabled }) return
        mutableState.value = screen.copy(busy = true)
        val refreshed = catalog.load()
        mutableState.value = state.value.copy(catalog = refreshed, busy = false)
    }

    suspend fun changeSound(enabled: Boolean) = save { it.copy(sound = enabled) }
    suspend fun changeVibration(enabled: Boolean) = save { it.copy(vibration = enabled) }

    suspend fun selectAlarm(reference: String?) {
        val screen = state.value
        val options = (screen.catalog as? AlarmCatalogResult.Loaded)?.options.orEmpty()
        if (screen.choices?.sound != true || options.none { it.reference == reference && it.available }) return
        save { it.copy(soundReference = reference) }
    }

    private suspend fun save(transform: (AlertChoices) -> AlertChoices) {
        if (!state.value.preferencesEnabled) return
        mutableState.value = state.value.copy(busy = true, notice = null)
        when (val result = repository.update(transform)) {
            is SettingsWriteResult.Saved -> mutableState.value = state.value.copy(choices = result.choices, busy = false)
            is SettingsWriteResult.Failed -> mutableState.value = state.value.copy(busy = false, notice = PassengerNotice.SETTINGS_WRITE_FAILED)
        }
    }

    suspend fun primaryAction() {
        if (machine.state != SessionState.Idle) {
            dispatch(SessionInput.Stop())
            return
        }
        if (!state.value.canActivate) return
        mutableState.value = state.value.copy(busy = true, notice = null)
        val refreshed = catalog.load()
        mutableState.value = state.value.copy(catalog = refreshed, busy = false)
        if (!state.value.canActivate) return
        val status = prerequisites.check()
        if (status.services == ServicesStatus.AVAILABLE && status.missingPermissions.isNotEmpty()) {
            awaitingPermissions = true
            mutableState.value = state.value.copy(busy = true)
            mutablePermissionRequest.value = status.missingPermissions
            return
        }
        startIfReady(status, response = null)
    }

    fun permissionRequestLaunched() {
        mutablePermissionRequest.value = null
    }

    /** Ignores duplicate results and results of a request made by an earlier process. */
    fun permissionsAnswered(response: PermissionResponse) {
        if (!awaitingPermissions) return
        awaitingPermissions = false
        mutableState.value = state.value.copy(busy = false)
        startIfReady(prerequisites.check(), response)
    }

    /** Call when the user returns, possibly from system settings. */
    fun refreshPrerequisites() {
        if (state.value.notice?.prerequisite == true && problem(prerequisites.check(), null) == null) {
            mutableState.value = state.value.copy(notice = null)
        }
    }

    private fun startIfReady(status: PrerequisiteStatus, response: PermissionResponse?) {
        val problem = problem(status, response)
        if (problem != null) {
            mutableState.value = state.value.copy(notice = problem)
            return
        }
        val choices = state.value.choices ?: return
        dispatch(SessionInput.Start(choices, 10_000_000_000L))
    }

    private fun problem(status: PrerequisiteStatus, response: PermissionResponse?): PassengerNotice? {
        val missing = status.missingPermissions
        val blocked = (response as? PermissionResponse.Answered)?.permanentlyDenied.orEmpty()
        return when {
            status.services == ServicesStatus.RECOVERABLE -> PassengerNotice.SERVICES_RECOVERABLE
            status.services == ServicesStatus.UNAVAILABLE -> PassengerNotice.SERVICES_UNAVAILABLE
            missing.isNotEmpty() && response == PermissionResponse.Cancelled -> PassengerNotice.PERMISSION_REQUEST_CANCELLED
            RequiredPermission.ACTIVITY_RECOGNITION in missing ->
                if (RequiredPermission.ACTIVITY_RECOGNITION in blocked) PassengerNotice.ACTIVITY_BLOCKED
                else PassengerNotice.ACTIVITY_DENIED
            RequiredPermission.NOTIFICATIONS in missing ->
                if (RequiredPermission.NOTIFICATIONS in blocked) PassengerNotice.NOTIFICATIONS_BLOCKED
                else PassengerNotice.NOTIFICATIONS_DENIED
            !status.notificationsVisible -> PassengerNotice.NOTIFICATIONS_BLOCKED
            else -> null
        }
    }

    /** Drives the countdown that is active now; returns once it completes or is cancelled. */
    suspend fun runCountdown(pause: suspend (Long) -> Unit = { delay(it) }) {
        val token = countdownToken() ?: return
        while (countdownToken() == token) {
            pause(COUNTDOWN_POLL_MILLIS)
            // A countdown restarted during the pause has its own runner.
            if (countdownToken() == token) tick()
        }
    }

    private fun countdownToken() = (machine.state as? SessionState.Countdown)?.session?.token

    fun tick() {
        val countdown = machine.state as? SessionState.Countdown ?: return
        dispatch(SessionInput.Tick(countdown.session.token))
    }

    private fun dispatch(input: SessionInput) {
        val update = machine.dispatch(input)
        mutableState.value = state.value.copy(session = update.state)
        // Stage 3 does not register activities. Do not claim that monitoring has started.
        val registration = update.commands.filterIsInstance<SessionCommand.Register>().singleOrNull() ?: return
        val failed = machine.dispatch(SessionInput.RegistrationFailed(registration.token, "Monitoring adapter unavailable"))
        mutableState.value = state.value.copy(session = failed.state, notice = PassengerNotice.MONITORING_UNAVAILABLE)
    }
}
