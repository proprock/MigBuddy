package com.proprock.migbuddy.ui

import com.proprock.migbuddy.alarms.AlarmCatalogResult
import com.proprock.migbuddy.alarms.AlarmOption
import com.proprock.migbuddy.prerequisites.PermissionResponse
import com.proprock.migbuddy.prerequisites.PrerequisiteStatus
import com.proprock.migbuddy.prerequisites.RequiredPermission
import com.proprock.migbuddy.prerequisites.RequiredPermission.ACTIVITY_RECOGNITION
import com.proprock.migbuddy.prerequisites.RequiredPermission.NOTIFICATIONS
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

class PassengerPrerequisitesTest {
    private object Repository : AlarmSettingsRepository {
        override suspend fun load() = SettingsLoadResult.Missing(AlertChoices(true, true, null))
        override suspend fun update(transform: (AlertChoices) -> AlertChoices) = SettingsWriteResult.Failed("unused")
    }

    private class Fixture(var status: PrerequisiteStatus) {
        val controller = PassengerController(
            Repository,
            { AlarmCatalogResult.Loaded(listOf(AlarmOption(null, null))) },
            { status },
            MonotonicClock { 0L },
        )
        val screen get() = controller.state.value
        val countingDown get() = screen.session is SessionState.Countdown

        suspend fun press() {
            if (screen.choices == null) controller.load()
            controller.primaryAction()
        }

        fun answer(status: PrerequisiteStatus, vararg permanentlyDenied: RequiredPermission) {
            this.status = status
            controller.permissionsAnswered(PermissionResponse.Answered(permanentlyDenied.toSet()))
        }

        fun assertRejected(notice: PassengerNotice) {
            assertEquals(SessionState.Idle, screen.session)
            assertEquals(notice, screen.notice)
            assertTrue("the passenger can try again", screen.canActivate)
        }
    }

    private fun status(
        vararg missing: RequiredPermission,
        services: ServicesStatus = ServicesStatus.AVAILABLE,
        visible: Boolean = true,
    ) = PrerequisiteStatus(services, missing.toSet(), visible)

    @Test fun missingPermissionsAreRequestedBeforeCountdown() = runBlocking {
        val f = Fixture(status(ACTIVITY_RECOGNITION, NOTIFICATIONS, visible = false))
        f.press()
        assertEquals(setOf(ACTIVITY_RECOGNITION, NOTIFICATIONS), f.controller.permissionRequest.value)
        assertEquals(SessionState.Idle, f.screen.session)
        assertFalse(f.screen.canActivate)
        f.controller.permissionRequestLaunched()
        assertNull(f.controller.permissionRequest.value)
        f.answer(status())
        assertTrue(f.countingDown)
    }

    @Test fun deniedActivityPermissionExplainsAndAllowsRetry() = runBlocking {
        val f = Fixture(status(ACTIVITY_RECOGNITION))
        f.press()
        f.answer(status(ACTIVITY_RECOGNITION))
        f.assertRejected(PassengerNotice.ACTIVITY_DENIED)
        f.press()
        f.answer(status())
        assertTrue(f.countingDown)
        assertNull(f.screen.notice)
    }

    @Test fun permanentlyDeniedActivityPermissionOffersSettings() = runBlocking {
        val f = Fixture(status(ACTIVITY_RECOGNITION))
        f.press()
        f.answer(status(ACTIVITY_RECOGNITION), ACTIVITY_RECOGNITION)
        f.assertRejected(PassengerNotice.ACTIVITY_BLOCKED)
        assertEquals(Recovery.APP_SETTINGS, f.screen.notice?.recovery)
    }

    @Test fun deniedNotificationsRejectStartEvenWhenActivityIsGranted() = runBlocking {
        val f = Fixture(status(ACTIVITY_RECOGNITION, NOTIFICATIONS, visible = false))
        f.press()
        f.answer(status(NOTIFICATIONS, visible = false))
        f.assertRejected(PassengerNotice.NOTIFICATIONS_DENIED)
    }

    @Test fun permanentlyDeniedNotificationsOfferNotificationSettings() = runBlocking {
        val f = Fixture(status(NOTIFICATIONS, visible = false))
        f.press()
        f.answer(status(NOTIFICATIONS, visible = false), NOTIFICATIONS)
        f.assertRejected(PassengerNotice.NOTIFICATIONS_BLOCKED)
        assertEquals(Recovery.NOTIFICATION_SETTINGS, f.screen.notice?.recovery)
    }

    @Test fun blockedNotificationsRejectStartWithoutPrompt() = runBlocking {
        val f = Fixture(status(visible = false))
        f.press()
        assertNull(f.controller.permissionRequest.value)
        f.assertRejected(PassengerNotice.NOTIFICATIONS_BLOCKED)
    }

    @Test fun cancelledPromptReturnsToIdle() = runBlocking {
        val f = Fixture(status(ACTIVITY_RECOGNITION))
        f.press()
        f.controller.permissionsAnswered(PermissionResponse.Cancelled)
        f.assertRejected(PassengerNotice.PERMISSION_REQUEST_CANCELLED)
    }

    @Test fun recoverableServicesRejectStartBeforeAskingForPermissions() = runBlocking {
        val f = Fixture(status(ACTIVITY_RECOGNITION, services = ServicesStatus.RECOVERABLE))
        f.press()
        assertNull(f.controller.permissionRequest.value)
        f.assertRejected(PassengerNotice.SERVICES_RECOVERABLE)
        assertEquals(Recovery.PLAY_SERVICES, f.screen.notice?.recovery)
    }

    @Test fun unavailableServicesRejectStart() = runBlocking {
        val f = Fixture(status(services = ServicesStatus.UNAVAILABLE))
        f.press()
        f.assertRejected(PassengerNotice.SERVICES_UNAVAILABLE)
        assertNull(f.screen.notice?.recovery)
    }

    @Test fun servicesLostDuringPromptRejectStart() = runBlocking {
        val f = Fixture(status(ACTIVITY_RECOGNITION))
        f.press()
        f.answer(status(services = ServicesStatus.UNAVAILABLE))
        f.assertRejected(PassengerNotice.SERVICES_UNAVAILABLE)
    }

    @Test fun duplicateResultDoesNotRestartCancelledSession() = runBlocking {
        val f = Fixture(status(ACTIVITY_RECOGNITION))
        f.press()
        f.answer(status())
        val session = f.screen.session
        f.answer(status())
        assertEquals(session, f.screen.session)
        f.controller.primaryAction()
        f.answer(status())
        assertEquals(SessionState.Idle, f.screen.session)
    }

    @Test fun unrequestedResultIsIgnored() = runBlocking {
        val f = Fixture(status())
        f.controller.load()
        f.answer(status())
        assertEquals(SessionState.Idle, f.screen.session)
        assertNull(f.screen.notice)
    }

    @Test fun returningWithProblemFixedClearsExplanationWithoutStarting() = runBlocking {
        val f = Fixture(status(visible = false))
        f.press()
        f.controller.refreshPrerequisites()
        assertEquals(PassengerNotice.NOTIFICATIONS_BLOCKED, f.screen.notice)
        f.status = status()
        f.controller.refreshPrerequisites()
        assertNull(f.screen.notice)
        assertEquals(SessionState.Idle, f.screen.session)
    }
}
