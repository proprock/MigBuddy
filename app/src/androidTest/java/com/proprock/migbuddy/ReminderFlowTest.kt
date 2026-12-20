package com.proprock.migbuddy

import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.proprock.migbuddy.prerequisites.RequiredPermission
import com.proprock.migbuddy.prerequisites.manifestName
import com.proprock.migbuddy.session.SessionInput
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.session.TransitionEvent
import com.proprock.migbuddy.session.TransitionKind
import com.proprock.migbuddy.transitions.TransitionReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import com.proprock.migbuddy.testing.SessionTestRule
import org.junit.Before
import org.junit.Rule
import org.junit.rules.RuleChain
import org.junit.Test

/**
 * Real screen, coordinator, notification and alert outputs with scripted Play services; only the
 * transition batch is injected, because recognition cannot be driven on a test device.
 */
@OptIn(ExperimentalTestApi::class)
class ReminderFlowTest {
    val rule = createAndroidComposeRule<MainActivity>()
    @get:Rule val chain: RuleChain = RuleChain.outerRule(SessionTestRule()).around(rule)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val coordinator get() = context.sessionCoordinator
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)

    @Before fun grantPermissions() {
        RequiredPermission.entries.forEach {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, it.manifestName ?: return@forEach)
        }
    }

    /** The coordinator outlives each test's activity, so never leave a session behind. */
    @After fun endSession() {
        instrumentation.runOnMainSync { coordinator.stop() }
    }

    private fun monitoring(): com.proprock.migbuddy.session.SessionToken {
        rule.waitUntilAtLeastOneExists(hasTestTag("primary_action") and isEnabled(), 5_000)
        rule.onNodeWithTag("primary_action").performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag("status") and hasText("Monitoring"), 20_000)
        return (coordinator.view.value.state as SessionState.Monitoring).session.token
    }

    /** Events happen after monitoring began and before their delivery, as the machine requires. */
    private fun deliver(token: com.proprock.migbuddy.session.SessionToken, vararg kinds: TransitionKind) {
        val started = (coordinator.view.value.state as SessionState.Monitoring).startedAtNanos
        Thread.sleep(500)
        val now = SystemClock.elapsedRealtimeNanos()
        val events = kinds.mapIndexed { i, kind -> TransitionEvent(kind, started + (i + 1) * 100_000_000L) }
        instrumentation.runOnMainSync {
            coordinator.onTransitionReport(TransitionReport.Batch(SessionInput.Transitions(token, events, now)))
        }
    }

    private fun alarmPlaying() = audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (!condition()) {
            check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for $what" }
            Thread.sleep(100)
        }
    }

    private fun assertReminder() {
        rule.waitUntilAtLeastOneExists(hasTestTag("status") and hasText("Alerting"), 5_000)
        val shown = notifications.activeNotifications.single { it.id == 1 }.notification
        assertEquals("reminder", shown.channelId)
        waitFor("the alarm to play", ::alarmPlaying)
    }

    private fun assertNothingLeft() {
        waitFor("the session to end") { coordinator.view.value.state == SessionState.Idle }
        waitFor("the notification to go") { notifications.activeNotifications.isEmpty() }
        waitFor("the alarm to stop") { !alarmPlaying() }
        rule.waitUntilAtLeastOneExists(hasTestTag("status") and hasText("Inactive"), 5_000)
    }

    @Test fun exitThenWalkingRemindsAndScreenStopEndsEverything() {
        val token = monitoring()
        deliver(token, TransitionKind.VEHICLE_EXIT, TransitionKind.WALKING_ENTER)
        assertReminder()
        rule.onNodeWithTag("primary_action").performClick()
        assertNothingLeft()
    }

    @Test fun walkingThenExitRemindsAndNotificationStopEndsEverything() {
        val token = monitoring()
        deliver(token, TransitionKind.WALKING_ENTER, TransitionKind.VEHICLE_EXIT)
        assertReminder()
        val stop = notifications.activeNotifications.single { it.id == 1 }.notification.actions.single()
        assertTrue(stop.title.toString() == "Stop")
        stop.actionIntent.send()
        assertNothingLeft()
    }

    /** A locale or theme change recreates the activity; the reminder must keep sounding. */
    @Test fun reminderSurvivesActivityRecreation() {
        val token = monitoring()
        deliver(token, TransitionKind.VEHICLE_EXIT, TransitionKind.WALKING_ENTER)
        assertReminder()
        rule.activityRule.scenario.recreate()
        rule.waitUntilAtLeastOneExists(hasTestTag("status") and hasText("Alerting"), 5_000)
        assertTrue(coordinator.view.value.state is SessionState.Alerting)
        assertTrue(alarmPlaying())
        rule.onNodeWithTag("primary_action").performClick()
        assertNothingLeft()
    }
}
