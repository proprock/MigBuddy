package com.proprock.migbuddy.diagnostics

import android.content.ClipboardManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.proprock.migbuddy.coordinator.DEFAULT_WINDOW_NANOS
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

@OptIn(ExperimentalTestApi::class)
class DiagnosticsActivityTest {
    @get:Rule val rule = createAndroidComposeRule<DiagnosticsActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val log get() = DebugDiagnostics.create(context)
    private val window get() = DebugDiagnostics.window(context)
    private val directory = File(context.filesDir, "diagnostics")

    private fun record(text: String) = InstrumentationRegistry.getInstrumentation().runOnMainSync {
        log.record(DiagnosticRecord(1, DiagnosticEvent.MalformedDelivery(text)))
    }

    @Before fun start() = rule.runOnUiThread { log.clear() }

    @After fun restore() {
        window.set(DEFAULT_WINDOW_NANOS / 1_000_000_000L)
        if (directory.isFile) directory.delete()
        rule.runOnUiThread { log.clear() }
    }

    @Test fun logUpdatesLiveAndCopiesOnlyOnRequest() {
        rule.onNodeWithTag("log_empty").assertExists()
        record("first entry")
        rule.waitUntilAtLeastOneExists(hasText("Malformed delivery: first entry", substring = true), 5_000)
        rule.onNodeWithTag("copy_logs").performClick()
        val clip = rule.activity.getSystemService(ClipboardManager::class.java).primaryClip!!
        assertTrue(clip.getItemAt(0).text.contains("Malformed delivery: first entry"))
    }

    @Test fun clearEmptiesTheScreenAndTheFile() {
        record("to be cleared")
        rule.waitUntilAtLeastOneExists(hasText("to be cleared", substring = true), 5_000)
        rule.onNodeWithTag("clear_logs").performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag("log_empty"), 5_000)
        Thread.sleep(500)
        assertEquals(emptyList<String>(), File(directory, "log.txt").takeIf { it.exists() }?.readLines().orEmpty())
    }

    @Test fun windowInputIsValidatedAndSavedWhileIdle() {
        val input = rule.onNodeWithTag("window_input")
        input.performTextReplacement("")
        rule.onNodeWithText("Enter the number of seconds.").assertExists()
        rule.onNodeWithTag("save_window").assertIsNotEnabled()
        input.performTextReplacement("0")
        rule.onNodeWithText("The window must be at least 1 second.").assertExists()
        input.performTextReplacement("99999999999999999999")
        rule.onNodeWithText("The window can be at most 3600 seconds.").assertExists()
        input.performTextReplacement("12")
        rule.onNodeWithTag("save_window").assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals(12L, window.seconds.value)
        assertEquals(12_000_000_000L, window.windowNanos())
    }

    @Test fun storageFailureIsShownWhileRecordingContinues() {
        directory.deleteRecursively()
        directory.writeText("not a directory")
        record("kept in memory")
        rule.waitUntilAtLeastOneExists(hasTestTag("diagnostics_storage_error"), 5_000)
        rule.onNodeWithText("kept in memory", substring = true).assertExists()
    }
}
