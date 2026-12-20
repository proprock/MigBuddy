package com.proprock.migbuddy

import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.proprock.migbuddy.diagnostics.DebugDiagnostics
import com.proprock.migbuddy.session.SessionInput
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.session.SessionToken
import com.proprock.migbuddy.session.TransitionEvent
import com.proprock.migbuddy.session.TransitionKind
import com.proprock.migbuddy.testing.FakePlayServices
import com.proprock.migbuddy.testing.SessionTestRule
import com.proprock.migbuddy.transitions.TransitionReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

private const val SECOND = 1_000_000_000L

/**
 * SPEC §4 scenarios across the real screen, view model, coordinator, notification and alert
 * outputs. Play services is scripted and transitions are injected; see docs/acceptance-tests.md.
 */
@OptIn(ExperimentalTestApi::class)
class AcceptanceTest {
    val rule = createAndroidComposeRule<MainActivity>()
    @get:Rule val chain: RuleChain = RuleChain.outerRule(SessionTestRule()).around(rule)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val coordinator get() = context.sessionCoordinator
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val status = hasTestTag("status")

    private fun activate() {
        rule.waitUntilAtLeastOneExists(hasTestTag("primary_action") and isEnabled(), 5_000)
        rule.onNodeWithTag("primary_action").performClick()
    }

    private fun monitoring(): SessionState.Monitoring {
        activate()
        rule.waitUntilAtLeastOneExists(status and hasText("Monitoring"), 10_000)
        Thread.sleep(300)
        return coordinator.view.value.state as SessionState.Monitoring
    }

    /** [offsets] are seconds after monitoring began; receipt is now, so every event is in the past. */
    private fun deliver(session: SessionState.Monitoring, vararg events: Pair<TransitionKind, Long>) {
        val received = maxOf(SystemClock.elapsedRealtimeNanos(), session.startedAtNanos + events.maxOf { it.second } * SECOND)
        val batch = SessionInput.Transitions(
            session.session.token,
            events.map { TransitionEvent(it.first, session.startedAtNanos + it.second * SECOND) },
            received,
        )
        instrumentation.runOnMainSync { coordinator.onTransitionReport(TransitionReport.Batch(batch)) }
    }

    private fun alarmPlaying() = audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM }
    private fun alarmStarts() = DebugDiagnostics.create(context).entries.value.count { it.text.startsWith("Alarm started") }

    /** AC 2: cancelling during the countdown never requests detection. */
    @Test fun cancelledCountdownRegistersNothing() {
        activate()
        rule.waitUntilAtLeastOneExists(status and hasText("Countdown"), 3_000)
        rule.onNodeWithTag("primary_action").performClick()
        rule.waitUntilAtLeastOneExists(status and hasText("Inactive"), 3_000)
        Thread.sleep(6_000)
        assertTrue(FakePlayServices.requests.isEmpty())
        assertTrue(notifications.activeNotifications.isEmpty())
    }

    /** AC 3, 10: a failed registration ends in Inactive with an explanation and no leftovers. */
    @Test fun registrationFailureIsExplained() {
        FakePlayServices.registrationFailure = "API unavailable"
        activate()
        rule.waitUntilAtLeastOneExists(hasText("could not start activity detection", substring = true), 10_000)
        rule.onNodeWithTag("status").assertTextEquals("Inactive")
        assertEquals(1, FakePlayServices.requests.size)
        assertTrue(notifications.activeNotifications.isEmpty())
    }

    /** AC 5, 6: lone, distant and reset-separated evidence keeps monitoring without a reminder. */
    @Test fun noMatchOrResetKeepsMonitoringSilently() {
        val session = monitoring()
        deliver(session, TransitionKind.VEHICLE_EXIT to 1)
        deliver(session, TransitionKind.WALKING_ENTER to 12) // 11 s apart: outside the 10 s window
        // More than a window after the earlier evidence; the vehicle ENTER in between resets the pair.
        deliver(session, TransitionKind.VEHICLE_EXIT to 40, TransitionKind.VEHICLE_ENTER to 41, TransitionKind.WALKING_ENTER to 42)
        Thread.sleep(1_000)
        assertTrue(coordinator.view.value.state is SessionState.Monitoring)
        assertFalse(alarmPlaying())
        rule.onNodeWithTag("status").assertTextEquals("Monitoring")
        assertTrue(FakePlayServices.removals.isEmpty())
    }

    /** AC 4, 7: a duplicate or second matching batch gives one reminder and one unregistration. */
    @Test fun duplicateDeliveryRemindsOnce() {
        val before = alarmStarts()
        val session = monitoring()
        repeat(2) { deliver(session, TransitionKind.VEHICLE_EXIT to 1, TransitionKind.WALKING_ENTER to 2) }
        deliver(session, TransitionKind.WALKING_ENTER to 3, TransitionKind.VEHICLE_EXIT to 4)
        rule.waitUntilAtLeastOneExists(status and hasText("Alerting"), 5_000)
        Thread.sleep(500)
        assertEquals(before + 1, alarmStarts())
        assertEquals(1, FakePlayServices.removals.size)
    }

    /** AC 4: a stale batch from an earlier session never alerts the current one. */
    @Test fun staleSessionEventsAreIgnored() {
        val session = monitoring()
        val stale = SessionInput.Transitions(
            SessionToken("earlier-session"),
            listOf(TransitionEvent(TransitionKind.VEHICLE_EXIT, session.startedAtNanos + SECOND), TransitionEvent(TransitionKind.WALKING_ENTER, session.startedAtNanos + 2 * SECOND)),
            SystemClock.elapsedRealtimeNanos() + 3 * SECOND,
        )
        instrumentation.runOnMainSync { coordinator.onTransitionReport(TransitionReport.Batch(stale)) }
        Thread.sleep(500)
        assertTrue(coordinator.view.value.state is SessionState.Monitoring)
        assertFalse(alarmPlaying())
    }

    /** AC 1, 9: changed preferences survive closing and reopening the screen. */
    @Test fun preferencesSurviveRelaunch() {
        rule.waitUntilAtLeastOneExists(hasTestTag("vibration") and isEnabled(), 5_000)
        rule.onNodeWithTag("vibration").assertIsOn().performClick()
        rule.onNodeWithTag("countdown_increase").performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag("countdown_value") and hasText("6"), 3_000)
        // SessionTestRule restores the saved choices afterwards.
        rule.activityRule.scenario.close()
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitUntilAtLeastOneExists(hasTestTag("countdown_value") and hasText("6"), 5_000)
            rule.onNodeWithTag("vibration").assertIsOff()
            rule.onNodeWithTag("introduction").performScrollTo()
            rule.waitUntilAtLeastOneExists(hasText("waits 6 seconds", substring = true), 2_000)
        }
    }
}
