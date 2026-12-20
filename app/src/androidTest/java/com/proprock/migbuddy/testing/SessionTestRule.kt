package com.proprock.migbuddy.testing

import androidx.test.platform.app.InstrumentationRegistry
import com.proprock.migbuddy.prerequisites.RequiredPermission
import com.proprock.migbuddy.prerequisites.manifestName
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.DEFAULT_COUNTDOWN_SECONDS
import com.proprock.migbuddy.sessionCoordinator
import com.proprock.migbuddy.settings.SettingsLoadResult
import com.proprock.migbuddy.settings.alarmSettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource

/**
 * Outer rule for screen tests: grants permissions, resets the scripted Play services and uses the
 * default 5 s delay. The device's saved choices are restored afterwards, even when a test fails.
 */
class SessionTestRule : ExternalResource() {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val repository = alarmSettingsRepository(context)
    private var saved: AlertChoices? = null

    override fun before() {
        RequiredPermission.entries.mapNotNull { it.manifestName }
            .forEach { instrumentation.uiAutomation.grantRuntimePermission(context.packageName, it) }
        FakePlayServices.reset()
        runBlocking {
            saved = when (val loaded = repository.load()) {
                is SettingsLoadResult.Loaded -> loaded.choices
                is SettingsLoadResult.Missing -> loaded.choices
                is SettingsLoadResult.Failed -> null
            }
            repository.update { it.copy(countdownSeconds = DEFAULT_COUNTDOWN_SECONDS) }
        }
    }

    override fun after() {
        instrumentation.runOnMainSync { context.sessionCoordinator.stop() }
        FakePlayServices.reset()
        saved?.let { choices -> runBlocking { repository.update { choices } } }
    }
}
