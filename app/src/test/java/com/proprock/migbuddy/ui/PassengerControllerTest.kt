package com.proprock.migbuddy.ui

import com.proprock.migbuddy.alarms.AlarmCatalog
import com.proprock.migbuddy.alarms.AlarmCatalogResult
import com.proprock.migbuddy.alarms.AlarmOption
import com.proprock.migbuddy.prerequisites.PrerequisiteStatus
import com.proprock.migbuddy.prerequisites.ServicesStatus
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.MAX_COUNTDOWN_SECONDS
import com.proprock.migbuddy.session.MIN_COUNTDOWN_SECONDS
import com.proprock.migbuddy.alerts.AlertFailure
import com.proprock.migbuddy.alerts.AlertMethod
import com.proprock.migbuddy.coordinator.ReportedIssue
import com.proprock.migbuddy.session.SessionIssue
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.settings.AlarmSettingsRepository
import com.proprock.migbuddy.settings.SettingsLoadResult
import com.proprock.migbuddy.settings.SettingsWriteResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PassengerControllerTest {
    private class Repository(var choices: AlertChoices = AlertChoices(true, true, null)) : AlarmSettingsRepository {
        var readFailure = false
        var writeFailure = false
        override suspend fun load(): SettingsLoadResult = if (readFailure) SettingsLoadResult.Failed("unreadable") else SettingsLoadResult.Missing(choices)
        override suspend fun update(transform: (AlertChoices) -> AlertChoices): SettingsWriteResult {
            if (writeFailure) return SettingsWriteResult.Failed("unwritable")
            choices = transform(choices)
            return SettingsWriteResult.Saved(choices)
        }
    }

    private class Catalog : AlarmCatalog {
        var result: AlarmCatalogResult = AlarmCatalogResult.Loaded(listOf(AlarmOption(null, null), AlarmOption("alarm:a", "Chime")))
        var loads = 0
        override suspend fun load() = result.also { loads++ }
    }

    private class Fixture {
        val repository = Repository()
        val catalog = Catalog()
        var prerequisites = READY
        val session = FakeSessionPort()
        val controller = PassengerController(repository, catalog, { prerequisites }, session)
        val screen get() = controller.screen()
    }

    private companion object {
        val READY = PrerequisiteStatus(ServicesStatus.AVAILABLE, emptySet(), notificationsVisible = true)
    }

    @Test fun initialLoadUsesDefaultSettingsAndCatalog() = runBlocking {
        val f = Fixture()
        assertNull(f.screen.choices)
        f.controller.load()
        assertEquals(AlertChoices(true, true, null), f.screen.choices)
        assertTrue(f.screen.canActivate)
    }

    @Test fun readFailureLeavesPreferencesUnavailableUntilRetry() = runBlocking {
        val f = Fixture()
        f.repository.readFailure = true
        f.controller.load()
        assertNull(f.screen.choices)
        assertEquals(PassengerNotice.SETTINGS_READ_FAILED, f.screen.notice)
        assertFalse(f.screen.canActivate)
        f.repository.readFailure = false
        f.controller.load()
        assertTrue(f.screen.canActivate)
    }

    @Test fun failedWriteKeepsPreviouslySavedPreferences() = runBlocking {
        val f = Fixture()
        f.controller.load()
        f.repository.writeFailure = true
        f.controller.changeSound(false)
        assertEquals(AlertChoices(true, true, null), f.screen.choices)
        assertEquals(PassengerNotice.SETTINGS_WRITE_FAILED, f.screen.notice)
    }

    @Test fun settingsChangesPersistIndependentlyAndBothOffRejectsStart() = runBlocking {
        val f = Fixture()
        f.controller.load()
        f.controller.selectAlarm("alarm:a")
        f.controller.changeSound(false)
        assertEquals(AlertChoices(false, true, "alarm:a"), f.screen.choices)
        f.controller.changeVibration(false)
        assertFalse(f.screen.canActivate)
        f.controller.primaryAction()
        assertEquals(SessionState.Idle, f.screen.session)
    }

    @Test fun rechecksCatalogBeforeStartingAndRejectsRemovedSound() = runBlocking {
        val f = Fixture()
        f.controller.load()
        f.controller.selectAlarm("alarm:a")
        f.catalog.result = AlarmCatalogResult.Loaded(listOf(AlarmOption(null, null)))
        f.controller.primaryAction()
        assertEquals(SessionState.Idle, f.screen.session)
        assertFalse(f.screen.canActivate)
        assertEquals("alarm:a", f.screen.choices?.soundReference)
    }

    @Test fun defaultAlarmBecomingReadableIsFoundOnRefresh() = runBlocking {
        val f = Fixture()
        f.catalog.result = AlarmCatalogResult.Loaded(listOf(AlarmOption(null, null, available = false), AlarmOption("alarm:a", "Chime")))
        f.controller.load()
        assertFalse(f.screen.canActivate)
        f.catalog.result = AlarmCatalogResult.Loaded(listOf(AlarmOption(null, null), AlarmOption("alarm:a", "Chime")))
        f.controller.refreshCatalog()
        assertTrue(f.screen.canActivate)
        assertEquals(null, f.screen.choices?.soundReference)
    }


    @Test fun startHandsChoicesToSessionAndLocksSettings() = runBlocking {
        val f = Fixture()
        f.controller.load()
        f.controller.primaryAction()
        assertEquals(listOf(AlertChoices(true, true, null)), f.session.starts)
        assertTrue(f.screen.session is SessionState.Countdown)
        f.controller.changeSound(false)
        assertTrue(f.screen.choices!!.sound)
        f.controller.primaryAction()
        assertEquals(1, f.session.stops)
        assertEquals(SessionState.Idle, f.screen.session)
    }

    @Test fun refreshSkipsUsableAlarmAndActiveSession() = runBlocking {
        val f = Fixture()
        f.controller.load()
        val loads = f.catalog.loads
        f.controller.refreshCatalog()
        assertEquals(loads, f.catalog.loads)
        f.controller.primaryAction()
        f.catalog.result = AlarmCatalogResult.Loaded(listOf(AlarmOption(null, null, available = false)))
        val countdownLoads = f.catalog.loads
        f.controller.refreshCatalog()
        assertEquals(countdownLoads, f.catalog.loads)
    }

    @Test fun sessionIssueIsExplainedUntilTheNextAction() = runBlocking {
        val f = Fixture()
        f.controller.load()
        f.session.view.value = f.session.view.value.copy(issue = ReportedIssue(1, SessionIssue.RegistrationFailed("API unavailable")))
        assertEquals(PassengerNotice.REGISTRATION_FAILED, f.screen.notice)
        f.controller.primaryAction()
        f.session.stop()
        assertEquals(null, f.screen.notice)
        f.session.view.value = f.session.view.value.copy(issue = ReportedIssue(2, SessionIssue.PlatformFailure("refused")))
        assertEquals(PassengerNotice.SESSION_FAILED, f.screen.notice)
    }

    @Test fun failedCleanupIsShown() {
        val f = Fixture()
        f.session.view.value = f.session.view.value.copy(cleanupFailed = true)
        assertTrue(f.screen.cleanupFailed)
    }

    @Test fun blockedSessionNotificationOffersSettings() {
        val f = Fixture()
        f.session.view.value = f.session.view.value.copy(notificationsBlocked = true)
        assertEquals(PassengerNotice.NOTIFICATIONS_BLOCKED, f.screen.notice)
        assertEquals(Recovery.NOTIFICATION_SETTINGS, f.screen.notice?.recovery)
    }

    @Test fun alertFailuresNameTheMethodThatFailed() {
        val f = Fixture()
        fun failed(vararg methods: AlertMethod) {
            f.session.view.value = f.session.view.value.copy(alertFailures = methods.map { AlertFailure(it, "reason") })
        }
        failed(AlertMethod.SOUND)
        assertEquals(PassengerNotice.ALERT_SOUND_FAILED, f.screen.notice)
        failed(AlertMethod.VIBRATION)
        assertEquals(PassengerNotice.ALERT_VIBRATION_FAILED, f.screen.notice)
        failed(AlertMethod.SOUND, AlertMethod.VIBRATION)
        assertEquals(PassengerNotice.ALERT_FAILED, f.screen.notice)
    }

    @Test fun delayStepsWithinBoundsAndIsLockedDuringASession() = runBlocking {
        val f = Fixture()
        f.controller.load()
        f.controller.changeCountdown(+1)
        assertEquals(6, f.screen.choices!!.countdownSeconds)
        repeat(10) { f.controller.changeCountdown(-1) }
        assertEquals(MIN_COUNTDOWN_SECONDS, f.screen.choices!!.countdownSeconds)
        repeat(70) { f.controller.changeCountdown(+1) }
        assertEquals(MAX_COUNTDOWN_SECONDS, f.screen.choices!!.countdownSeconds)
        f.controller.primaryAction()
        assertEquals(MAX_COUNTDOWN_SECONDS, f.session.starts.single().countdownSeconds)
        f.controller.changeCountdown(-1)
        assertEquals(MAX_COUNTDOWN_SECONDS, f.screen.choices!!.countdownSeconds)
    }
}
