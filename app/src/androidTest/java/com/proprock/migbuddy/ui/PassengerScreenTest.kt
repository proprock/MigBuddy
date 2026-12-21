package com.proprock.migbuddy.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.proprock.migbuddy.alarms.AlarmCatalogResult
import com.proprock.migbuddy.alarms.AlarmOption
import com.proprock.migbuddy.session.ActiveSession
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.session.SessionToken
import com.proprock.migbuddy.session.TransitionEvent
import com.proprock.migbuddy.session.TransitionKind
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertContentDescriptionEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PassengerScreenTest {
    @get:Rule val rule = createComposeRule()

    private val choices = AlertChoices(true, true, null)
    private val catalog = AlarmCatalogResult.Loaded(listOf(AlarmOption(null, null), AlarmOption("content://alarms/chime", "Chime")))
    private val active = ActiveSession(SessionToken("test-session"), choices)
    private val idle = PassengerScreenState(choices = choices, catalog = catalog)

    @Test fun idleActionsAreAvailableAndForwardChoices() {
        val changes = mutableListOf<String>()
        rule.setContent {
            MigBuddyTheme {
                PassengerScreen(idle,
                    onSoundChanged = { changes.add("sound:$it") },
                    onVibrationChanged = { changes.add("vibration:$it") },
                    onAlarmSelected = { changes.add("alarm:$it") },
                    onPrimaryAction = { changes.add("start") })
            }
        }
        rule.onNodeWithText("MigBuddy").assertIsDisplayed()
        rule.onNodeWithText("Once activated, MigBuddy waits 5 seconds and then monitors your movement. As soon as you leave public transport and start walking, it alerts you to close your ticket in MigAppka.").assertIsDisplayed()
        rule.onNodeWithTag("status").assertTextContains("Inactive")
        rule.onNodeWithTag("sound_alarm").assertIsEnabled().performClick()
        rule.onNodeWithTag("vibration").assertIsEnabled().performClick()
        rule.onNodeWithTag("alarm_selector").assertIsEnabled().performClick()
        rule.onNodeWithText("Chime").performClick()
        rule.onNodeWithTag("primary_action").assertIsEnabled().assertTextContains("Watch my back").performClick()
        rule.runOnIdle { assertEquals(listOf("sound:false", "vibration:false", "alarm:content://alarms/chime", "start"), changes) }
    }

    @Test fun disabledSoundDisablesSelectorButVibrationCanStart() {
        setScreen(idle.copy(choices = choices.copy(sound = false)))
        rule.onNodeWithTag("alarm_selector").assertIsNotEnabled()
        rule.onNodeWithTag("vibration").assertIsEnabled()
        rule.onNodeWithTag("primary_action").assertIsEnabled()
    }

    @Test fun bothMethodsOffDisableStartAndExplainWhy() {
        setScreen(idle.copy(choices = choices.copy(sound = false, vibration = false)))
        rule.onNodeWithTag("alarm_selector").assertIsNotEnabled()
        rule.onNodeWithTag("primary_action").assertIsNotEnabled()
        rule.onNodeWithText("Enable at least one alert method.").performScrollTo().assertIsDisplayed()
    }

    @Test fun countdownDisplaysEachSecondAndAllowsCancellation() {
        val state = mutableStateOf(idle.copy(session = SessionState.Countdown(active, 5_000_000_000L, 5)))
        var cancels = 0
        rule.setContent {
            MigBuddyTheme {
                PassengerScreen(state.value, {}, {}, {}, { cancels++ })
            }
        }
        for (remaining in 5 downTo 1) {
            rule.runOnIdle { state.value = idle.copy(session = SessionState.Countdown(active, 5_000_000_000L, remaining)) }
            rule.onNodeWithTag("status").assertTextContains("Countdown")
            rule.onNodeWithTag("primary_action").assertTextContains("Monitoring starts in $remaining ${if (remaining == 1) "second" else "seconds"}…")
            assertPreferencesLocked()
        }
        rule.onNodeWithTag("primary_action").performClick()
        rule.runOnIdle { assertEquals(1, cancels) }
    }

    @Test fun registeringMonitoringAndAlertingLockPreferencesAndAllowStop() {
        val states = listOf(
            SessionState.Registering(active) to "Registration pending",
            SessionState.Monitoring(active, 5_000_000_000L) to "Monitoring",
            SessionState.Alerting(active, TransitionEvent(TransitionKind.WALKING_ENTER, 11_000_000_000L)) to "Alerting",
        )
        val state = mutableStateOf(idle.copy(session = states.first().first))
        var stops = 0
        rule.setContent {
            MigBuddyTheme {
                PassengerScreen(state.value, {}, {}, {}, { stops++ })
            }
        }
        for ((session, status) in states) {
            rule.runOnIdle { state.value = idle.copy(session = session) }
            rule.onNodeWithTag("status").assertTextContains(status)
            rule.onNodeWithTag("primary_action").assertTextContains("Stop")
            assertPreferencesLocked()
            rule.onNodeWithTag("primary_action").performClick()
        }
        rule.runOnIdle { assertEquals(3, stops) }
    }

    @Test fun smallScreenWithLargeFontCanReachAllControlsInLightAndDarkThemes() {
        val dark = mutableStateOf(false)
        rule.setContent {
            MigBuddyTheme(dark = dark.value) {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, 2f)) {
                    Box(Modifier.requiredSize(320.dp, 480.dp)) {
                        PassengerScreen(idle, {}, {}, {}, {})
                    }
                }
            }
        }
        for (isDark in listOf(false, true)) {
            rule.runOnIdle { dark.value = isDark }
            rule.onNodeWithTag("sound_alarm").performScrollTo().assertIsDisplayed()
            rule.onNodeWithTag("alarm_selector").performScrollTo().assertIsDisplayed()
            rule.onNodeWithTag("vibration").performScrollTo().assertIsDisplayed()
            rule.onNodeWithTag("primary_action").assertIsDisplayed().assertIsEnabled()
        }
    }

    @Test fun loadingDisablesEveryControl() {
        setScreen(PassengerScreenState(busy = true))
        rule.onNodeWithText("Loading preferences…").performScrollTo().assertIsDisplayed()
        assertEverythingDisabled()
    }

    @Test fun settingsReadFailureExplainsAndOffersRetry() {
        var retries = 0
        rule.setContent {
            MigBuddyTheme {
                PassengerScreen(PassengerScreenState(notice = PassengerNotice.SETTINGS_READ_FAILED), {}, {}, {}, {}, { retries++ })
            }
        }
        rule.onNodeWithText("Unable to load preferences. Try again.").performScrollTo().assertIsDisplayed()
        assertEverythingDisabled()
        rule.onNodeWithText("Try again").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(1, retries) }
    }

    @Test fun catalogFailureBlocksStartAndOffersRetry() {
        setScreen(idle.copy(catalog = AlarmCatalogResult.Failed("unreadable")))
        rule.onNodeWithText("Unable to list system alarms. Try again or disable sound and enable vibration.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Try again").performScrollTo().assertIsEnabled()
        rule.onNodeWithTag("alarm_selector").assertIsNotEnabled()
        rule.onNodeWithTag("primary_action").assertIsNotEnabled()
    }

    @Test fun missingAlarmBlocksStartButAllowsAnotherChoice() {
        setScreen(idle.copy(choices = choices.copy(soundReference = "content://alarms/removed")))
        rule.onNodeWithText("The selected alarm is no longer available. Choose an available alarm or disable sound and enable vibration.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("alarm_selector").assertIsEnabled()
        rule.onNodeWithTag("primary_action").assertIsNotEnabled()
    }

    @Test fun unreadableDefaultExplainsDelayAndOffersRetry() {
        var retries = 0
        val state = idle.copy(catalog = AlarmCatalogResult.Loaded(listOf(AlarmOption(null, null, available = false), AlarmOption("content://alarms/chime", "Chime"))))
        rule.setContent { MigBuddyTheme { PassengerScreen(state, {}, {}, {}, {}, { retries++ }) } }
        rule.onNodeWithText("system default alarm is not available yet", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("selected alarm is no longer available", substring = true).assertDoesNotExist()
        rule.onNodeWithTag("alarm_selector").assertIsEnabled()
        rule.onNodeWithTag("primary_action").assertIsNotEnabled()
        rule.onNodeWithText("Try again").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(1, retries) }
    }

    @Test fun noUsableAlarmBlocksStartAndSelector() {
        setScreen(idle.copy(catalog = AlarmCatalogResult.Loaded(listOf(AlarmOption(null, null, available = false)))))
        rule.onNodeWithText("No usable alarms are available. Disable sound and enable vibration.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("alarm_selector").assertIsNotEnabled()
        rule.onNodeWithTag("primary_action").assertIsNotEnabled()
    }

    @Test fun recoverableNoticesKeepControlsAvailable() {
        val state = mutableStateOf(idle)
        rule.setContent { MigBuddyTheme { PassengerScreen(state.value, {}, {}, {}, {}) } }
        for ((notice, message) in listOf(
            PassengerNotice.SETTINGS_WRITE_FAILED to "Unable to save preferences. Your previous choices are still selected. Try again.",
            PassengerNotice.REGISTRATION_FAILED to "MigBuddy could not start activity detection. Try again.",
            PassengerNotice.SESSION_FAILED to "Android stopped monitoring before it could start. Try again with MigBuddy open.",
        )) {
            rule.runOnIdle { state.value = idle.copy(notice = notice) }
            rule.onNodeWithText(message).performScrollTo().assertIsDisplayed()
            rule.onNodeWithTag("sound_alarm").assertIsEnabled()
            rule.onNodeWithTag("primary_action").assertIsEnabled()
        }
    }

    @Test fun prerequisiteNoticesExplainAndOfferTheirRecovery() {
        val state = mutableStateOf(idle)
        val recovered = mutableListOf<Recovery>()
        rule.setContent { MigBuddyTheme { PassengerScreen(state.value, {}, {}, {}, {}, onRecover = { recovered.add(it) }) } }
        val expected = listOf(
            Triple(PassengerNotice.PERMISSION_REQUEST_CANCELLED, "permission request was interrupted", null),
            Triple(PassengerNotice.ACTIVITY_DENIED, "needs the physical activity permission", null),
            Triple(PassengerNotice.ACTIVITY_BLOCKED, "Physical activity access is turned off", "Open settings"),
            Triple(PassengerNotice.NOTIFICATIONS_DENIED, "needs notifications", null),
            Triple(PassengerNotice.NOTIFICATIONS_BLOCKED, "notifications are turned off", "Open settings"),
            Triple(PassengerNotice.SERVICES_RECOVERABLE, "needs attention", "Fix Google Play services"),
            Triple(PassengerNotice.SERVICES_UNAVAILABLE, "unavailable on this device", null),
        )
        for ((notice, message, action) in expected) {
            rule.runOnIdle { state.value = idle.copy(notice = notice) }
            rule.onNodeWithText(message, substring = true).performScrollTo().assertIsDisplayed()
            rule.onNodeWithTag("primary_action").assertIsEnabled()
            if (action != null) rule.onNodeWithText(action).performScrollTo().performClick()
        }
        rule.runOnIdle {
            assertEquals(listOf(Recovery.APP_SETTINGS, Recovery.NOTIFICATION_SETTINGS, Recovery.PLAY_SERVICES), recovered)
        }
    }

    private fun assertEverythingDisabled() {
        for (tag in listOf("sound_alarm", "alarm_selector", "vibration", "primary_action")) {
            rule.onNodeWithTag(tag).assertIsNotEnabled()
        }
    }

    private fun setScreen(state: PassengerScreenState) {
        rule.setContent { MigBuddyTheme { PassengerScreen(state, {}, {}, {}, {}) } }
    }

    private fun assertPreferencesLocked() {
        rule.onNodeWithTag("sound_alarm").assertIsNotEnabled()
        rule.onNodeWithTag("alarm_selector").assertIsNotEnabled()
        rule.onNodeWithTag("vibration").assertIsNotEnabled()
        rule.onNodeWithTag("primary_action").assertIsEnabled()
    }

    @Test fun delayStepperUpdatesTextAndCountdown() {
        var state by mutableStateOf(idle)
        rule.setContent {
            MigBuddyTheme {
                PassengerScreen(state, {}, {}, {}, onPrimaryAction = {},
                    onCountdownChanged = { delta -> state = state.copy(choices = state.choices!!.copy(countdownSeconds = state.delaySeconds + delta)) })
            }
        }
        rule.onNodeWithTag("countdown_value").assertTextEquals("5")
        rule.onNodeWithTag("countdown_increase").performClick()
        rule.onNodeWithTag("countdown_value").assertTextEquals("6").assertContentDescriptionEquals("6 seconds")
        rule.onNodeWithTag("introduction").assertTextContains("waits 6 seconds", substring = true)
        state = state.copy(choices = state.choices!!.copy(countdownSeconds = 1))
        rule.onNodeWithTag("introduction").assertTextContains("waits 1 second and", substring = true)
        rule.onNodeWithTag("countdown_decrease").assertIsNotEnabled()
        state = state.copy(choices = state.choices!!.copy(countdownSeconds = 60))
        rule.onNodeWithTag("countdown_increase").assertIsNotEnabled()
        val session = ActiveSession(SessionToken("delay"), state.choices!!)
        state = state.copy(session = SessionState.Countdown(session, 0, 60))
        rule.onNodeWithTag("primary_action").assertTextContains("Monitoring starts in 60 seconds…")
        rule.onNodeWithTag("countdown_decrease").assertIsNotEnabled()
    }

    @Test fun controlsAreOrderedDelayVibrationSoundSelector() {
        setScreen(idle)
        val tops = listOf("countdown_value", "vibration", "sound_alarm", "alarm_selector")
            .map { rule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot.top }
        assertEquals(tops.sorted(), tops)
    }
}
