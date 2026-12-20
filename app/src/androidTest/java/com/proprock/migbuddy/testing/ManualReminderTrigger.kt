package com.proprock.migbuddy.testing

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.proprock.migbuddy.session.SessionInput
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.session.TransitionEvent
import com.proprock.migbuddy.session.TransitionKind
import com.proprock.migbuddy.sessionCoordinator
import com.proprock.migbuddy.settings.SettingsLoadResult
import com.proprock.migbuddy.settings.alarmSettingsRepository
import com.proprock.migbuddy.transitions.TransitionReport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Manual helper for WD-024, never part of the default suite. It starts a session with the saved
 * choices and, after `waitSeconds` (default 20), injects a matching exit/walking pair, so a person
 * can lock the phone or open another app first. It then waits up to `holdSeconds` (default 120) for
 * Stop from the screen or notification. Run with `-e manualTrigger true`.
 */
class ManualReminderTrigger {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val context = instrumentation.targetContext
    private val coordinator get() = context.sessionCoordinator

    @Test fun remindAfterDelay() {
        assumeTrue("Manual helper; pass manualTrigger=true", args.getString("manualTrigger") == "true")
        // At least 2 s, so both injected events lie between monitoring start and receipt.
        val wait = maxOf(args.getString("waitSeconds")?.toLong() ?: 20, 2)
        val hold = args.getString("holdSeconds")?.toLong() ?: 120
        val choices = runBlocking {
            when (val loaded = alarmSettingsRepository(context).load()) {
                is SettingsLoadResult.Loaded -> loaded.choices
                is SettingsLoadResult.Missing -> loaded.choices
                else -> error("Saved choices could not be read")
            }
        }
        instrumentation.runOnMainSync { coordinator.start(choices) }
        val session = waitFor((choices.countdownSeconds + 15) * 1000L) { coordinator.view.value.state as? SessionState.Monitoring }
        Thread.sleep(wait * 1000)
        val now = SystemClock.elapsedRealtimeNanos()
        val exit = maxOf(now - 3_000_000_000, session.startedAtNanos + 100_000_000)
        val batch = SessionInput.Transitions(
            session.session.token,
            listOf(TransitionEvent(TransitionKind.VEHICLE_EXIT, exit), TransitionEvent(TransitionKind.WALKING_ENTER, exit + 1_000_000_000)),
            now,
        )
        instrumentation.runOnMainSync { coordinator.onTransitionReport(TransitionReport.Batch(batch)) }
        val stopped = runCatching { waitFor(hold * 1000) { coordinator.view.value.state.takeIf { it == SessionState.Idle } } }.isSuccess
        instrumentation.runOnMainSync { coordinator.stop() }
        assertTrue("Nobody pressed Stop within $hold s", stopped)
    }

    private fun <T : Any> waitFor(millis: Long, value: () -> T?): T {
        val end = SystemClock.uptimeMillis() + millis
        while (SystemClock.uptimeMillis() < end) {
            value()?.let { return it }
            Thread.sleep(200)
        }
        error("Timed out after $millis ms in state ${coordinator.view.value.state}")
    }
}
