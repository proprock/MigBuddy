package com.proprock.migbuddy

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.proprock.migbuddy.prerequisites.RequiredPermission
import com.proprock.migbuddy.prerequisites.manifestName
import com.proprock.migbuddy.testing.SessionTestRule
import org.junit.Before
import org.junit.Rule
import org.junit.rules.RuleChain
import org.junit.Test

/** Uses the real view model. Starting and cancelling never changes saved preferences. */
@OptIn(ExperimentalTestApi::class)
class MainActivityTest {
    val rule = createAndroidComposeRule<MainActivity>()
    @get:Rule val chain: RuleChain = RuleChain.outerRule(SessionTestRule()).around(rule)

    @Before fun grantPermissions() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        for (permission in RequiredPermission.entries.mapNotNull { it.manifestName }) {
            instrumentation.uiAutomation.grantRuntimePermission(instrumentation.targetContext.packageName, permission)
        }
    }

    @Test fun liveCountdownSurvivesRecreationAndCanBeCancelled() {
        val button = hasTestTag("primary_action")
        rule.waitUntilAtLeastOneExists(button and isEnabled(), 5_000)
        rule.onNodeWithTag("primary_action").performClick()
        rule.waitUntilAtLeastOneExists(button and hasText("Monitoring starts in 4 seconds…"), 3_000)

        rule.activityRule.scenario.recreate()

        rule.waitUntilAtLeastOneExists(button and hasText("Monitoring starts in", substring = true), 2_000)
        rule.onNodeWithTag("primary_action").performClick()
        rule.waitUntilAtLeastOneExists(button and hasText("Watch my back"), 2_000)
        rule.onNodeWithTag("status").assertTextContains("Inactive")
    }

        @Test fun countdownRegistersMonitoringAndStopReturnsToIdle() {
        val button = hasTestTag("primary_action")
        val status = hasTestTag("status")
        rule.waitUntilAtLeastOneExists(button and isEnabled(), 5_000)
        rule.onNodeWithTag("primary_action").performClick()
        rule.waitUntilAtLeastOneExists(status and hasText("Monitoring"), 20_000)
        rule.onNodeWithTag("primary_action").assertTextContains("Stop").performClick()
        rule.waitUntilAtLeastOneExists(status and hasText("Inactive"), 5_000)
        rule.waitUntilAtLeastOneExists(button and hasText("Watch my back"), 2_000)
    }

    @Test fun debugBuildOffersDiagnostics() {
        rule.onNodeWithTag("open_diagnostics").performScrollTo().assertTextContains("Diagnostics")
    }
}
