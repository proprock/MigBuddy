package com.proprock.migbuddy.ui

import com.proprock.migbuddy.alarms.AlarmCatalog
import com.proprock.migbuddy.alarms.AlarmCatalogResult
import com.proprock.migbuddy.alarms.AlarmOption
import com.proprock.migbuddy.prerequisites.PrerequisiteStatus
import com.proprock.migbuddy.prerequisites.ServicesStatus
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.MonotonicClock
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
        var now = 0L
        var prerequisites = READY
        val controller = PassengerController(repository, catalog, { prerequisites }, MonotonicClock { now })
        val screen get() = controller.state.value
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

    @Test fun startsAndCancelsCountdownWithSettingsLocked() = runBlocking {
        val f = Fixture()
        f.controller.load()
        f.controller.primaryAction()
        assertEquals(5, (f.screen.session as SessionState.Countdown).remainingSeconds)
        f.controller.changeSound(false)
        assertTrue(f.screen.choices!!.sound)
        f.now = 1_000_000_000L
        f.controller.tick()
        assertEquals(4, (f.screen.session as SessionState.Countdown).remainingSeconds)
        f.controller.primaryAction()
        assertEquals(SessionState.Idle, f.screen.session)
    }

    @Test fun countdownDoesNotReportMonitoringWithoutRealAdapter() = runBlocking {
        val f = Fixture()
        f.controller.load()
        f.controller.primaryAction()
        f.now = 5_000_000_000L
        f.controller.tick()
        assertEquals(SessionState.Idle, f.screen.session)
        assertEquals(PassengerNotice.MONITORING_UNAVAILABLE, f.screen.notice)
    }

    @Test fun runningCountdownShowsEverySecondThenEnds() = runBlocking {
        val f = Fixture()
        f.controller.load()
        f.controller.primaryAction()
        val shown = mutableListOf<Int>()
        f.controller.runCountdown { millis ->
            (f.screen.session as? SessionState.Countdown)?.let { shown.add(it.remainingSeconds) }
            f.now += millis * 1_000_000L
        }
        assertEquals(listOf(5, 4, 3, 2, 1), shown.distinct())
        assertEquals(5_000_000_000L, f.now)
        assertEquals(SessionState.Idle, f.screen.session)
    }

    @Test fun cancelledCountdownRunnerLeavesRestartedCountdownAlone() = runBlocking {
        val f = Fixture()
        f.controller.load()
        f.controller.primaryAction()
        var pauses = 0
        f.controller.runCountdown {
            pauses++
            f.controller.primaryAction()
            f.controller.primaryAction()
            f.now += 1_000_000_000L
        }
        assertEquals(1, pauses)
        assertEquals(5, (f.screen.session as SessionState.Countdown).remainingSeconds)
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
        assertTrue(f.screen.session is SessionState.Countdown)
    }
}
