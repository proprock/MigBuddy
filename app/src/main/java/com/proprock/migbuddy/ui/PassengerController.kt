package com.proprock.migbuddy.ui

import com.proprock.migbuddy.alarms.AlarmCatalog
import com.proprock.migbuddy.alarms.AlarmCatalogResult
import com.proprock.migbuddy.alarms.AlarmResolution
import com.proprock.migbuddy.prerequisites.PermissionResponse
import com.proprock.migbuddy.prerequisites.PrerequisiteChecker
import com.proprock.migbuddy.prerequisites.PrerequisiteStatus
import com.proprock.migbuddy.prerequisites.RequiredPermission
import com.proprock.migbuddy.prerequisites.ServicesStatus
import com.proprock.migbuddy.alerts.AlertMethod
import com.proprock.migbuddy.coordinator.SessionPort
import com.proprock.migbuddy.coordinator.SessionView
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.MAX_COUNTDOWN_SECONDS
import com.proprock.migbuddy.session.MIN_COUNTDOWN_SECONDS
import com.proprock.migbuddy.session.SessionIssue
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.settings.AlarmSettingsRepository
import com.proprock.migbuddy.settings.SettingsLoadResult
import com.proprock.migbuddy.settings.SettingsWriteResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Screen-side owner of preferences and activation checks. The session itself belongs to
 * [session]; this class only asks it to start or stop and reads its state.
 */
class PassengerController(
    private val repository: AlarmSettingsRepository,
    private val catalog: AlarmCatalog,
    private val prerequisites: PrerequisiteChecker,
    private val session: SessionPort,
) {
    private val mutableState = MutableStateFlow(PassengerScreenState())

    /** Screen-owned fields only; combine with the session view through [screen]. */
    val localState: StateFlow<PassengerScreenState> = mutableState.asStateFlow()
    private var acknowledgedIssue = 0L
    /** The complete screen state: local fields plus the session's current state and unacknowledged issue. */
    fun screen(view: SessionView = session.view.value): PassengerScreenState {
        val local = mutableState.value
        val issue = view.issue?.takeIf { it.serial > acknowledgedIssue }?.issue
        return local.copy(
            session = view.state,
            notice = local.notice ?: issue?.let(::noticeFor)
                ?: PassengerNotice.NOTIFICATIONS_BLOCKED.takeIf { view.notificationsBlocked }
                ?: alertNotice(view.alertFailures.map { it.method }.toSet()),
            cleanupFailed = view.cleanupFailed,
        )
    }

    private fun noticeFor(issue: SessionIssue): PassengerNotice? = when (issue) {
        is SessionIssue.RegistrationFailed -> PassengerNotice.REGISTRATION_FAILED
        is SessionIssue.PlatformFailure -> PassengerNotice.SESSION_FAILED
        SessionIssue.MonitoringInterrupted -> PassengerNotice.MONITORING_INTERRUPTED
        // The screen prevents these inputs; nothing to explain.
        SessionIssue.NoAlertMethods, SessionIssue.InvalidWindow, SessionIssue.InvalidCountdown -> null
    }

    private fun alertNotice(failed: Set<AlertMethod>): PassengerNotice? = when (failed) {
        emptySet<AlertMethod>() -> null
        setOf(AlertMethod.SOUND) -> PassengerNotice.ALERT_SOUND_FAILED
        setOf(AlertMethod.VIBRATION) -> PassengerNotice.ALERT_VIBRATION_FAILED
        else -> PassengerNotice.ALERT_FAILED
    }

    private val idle get() = session.view.value.state == SessionState.Idle
    private val mutablePermissionRequest = MutableStateFlow<Set<RequiredPermission>?>(null)

    /** Non-null until the activity reports that it launched the system prompt. */
    val permissionRequest = mutablePermissionRequest.asStateFlow()
    private var awaitingPermissions = false

    suspend fun load() {
        if (screen().busy || !idle) return
        mutableState.value = mutableState.value.copy(busy = true, notice = null)
        val loaded = repository.load()
        val choices = when (loaded) {
            is SettingsLoadResult.Missing -> loaded.choices
            is SettingsLoadResult.Loaded -> loaded.choices
            is SettingsLoadResult.Failed -> {
                mutableState.value = mutableState.value.copy(choices = null, busy = false, notice = PassengerNotice.SETTINGS_READ_FAILED)
                return
            }
        }
        mutableState.value = mutableState.value.copy(choices = choices, catalog = catalog.load(), busy = false)
    }

    /** Re-reads the catalog when the chosen sound cannot be used, for example after returning to the app. */
    suspend fun refreshCatalog() {
        val screen = screen()
        if (screen.busy || !idle || screen.choices == null) return
        if (screen.alarmResolution.let { it == null || it is AlarmResolution.Available || it == AlarmResolution.SoundDisabled }) return
        mutableState.value = mutableState.value.copy(busy = true)
        val refreshed = catalog.load()
        mutableState.value = mutableState.value.copy(catalog = refreshed, busy = false)
    }

    suspend fun changeSound(enabled: Boolean) = save { it.copy(sound = enabled) }
    suspend fun changeVibration(enabled: Boolean) = save { it.copy(vibration = enabled) }

    /** Steps the activation delay by [delta] seconds, staying within the allowed range. */
    suspend fun changeCountdown(delta: Int) = save {
        it.copy(countdownSeconds = (it.countdownSeconds + delta).coerceIn(MIN_COUNTDOWN_SECONDS, MAX_COUNTDOWN_SECONDS))
    }

    suspend fun selectAlarm(reference: String?) {
        val screen = screen()
        val options = (screen.catalog as? AlarmCatalogResult.Loaded)?.options.orEmpty()
        if (screen.choices?.sound != true || options.none { it.reference == reference && it.available }) return
        save { it.copy(soundReference = reference) }
    }

    private suspend fun save(transform: (AlertChoices) -> AlertChoices) {
        if (!screen().preferencesEnabled) return
        mutableState.value = mutableState.value.copy(busy = true, notice = null)
        when (val result = repository.update(transform)) {
            is SettingsWriteResult.Saved -> mutableState.value = mutableState.value.copy(choices = result.choices, busy = false)
            is SettingsWriteResult.Failed -> mutableState.value = mutableState.value.copy(busy = false, notice = PassengerNotice.SETTINGS_WRITE_FAILED)
        }
    }

    suspend fun primaryAction() {
        acknowledgedIssue = session.view.value.issue?.serial ?: acknowledgedIssue
        if (!idle) {
            session.stop()
            return
        }
        if (!screen().canActivate) return
        mutableState.value = mutableState.value.copy(busy = true, notice = null)
        val refreshed = catalog.load()
        mutableState.value = mutableState.value.copy(catalog = refreshed, busy = false)
        if (!screen().canActivate) return
        val status = prerequisites.check()
        if (status.services == ServicesStatus.AVAILABLE && status.missingPermissions.isNotEmpty()) {
            awaitingPermissions = true
            mutableState.value = mutableState.value.copy(busy = true)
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
        mutableState.value = mutableState.value.copy(busy = false)
        startIfReady(prerequisites.check(), response)
    }

    /** Call when the user returns, possibly from system settings. */
    fun refreshPrerequisites() {
        if (screen().notice?.prerequisite == true && problem(prerequisites.check(), null) == null) {
            mutableState.value = mutableState.value.copy(notice = null)
        }
    }

    private fun startIfReady(status: PrerequisiteStatus, response: PermissionResponse?) {
        val problem = problem(status, response)
        if (problem != null) {
            mutableState.value = mutableState.value.copy(notice = problem)
            return
        }
        val choices = screen().choices ?: return
        session.start(choices)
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
}
