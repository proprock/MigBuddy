package com.proprock.migbuddy

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

/** Uses the real view model. Starting and cancelling never changes saved preferences. */
@OptIn(ExperimentalTestApi::class)
class MainActivityTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun liveCountdownSurvivesRecreationAndCanBeCancelled() {
        val button = hasTestTag("primary_action")
        rule.waitUntilAtLeastOneExists(button and isEnabled(), 5_000)
        rule.onNodeWithTag("primary_action").performClick()
        rule.waitUntilAtLeastOneExists(button and hasText("Monitoring starts in 4 s…"), 3_000)

        rule.activityRule.scenario.recreate()

        rule.waitUntilAtLeastOneExists(button and hasText("Monitoring starts in", substring = true), 2_000)
        rule.onNodeWithTag("primary_action").performClick()
        rule.waitUntilAtLeastOneExists(button and hasText("Watch my back"), 2_000)
        rule.onNodeWithTag("status").assertTextContains("Inactive")
    }
}
