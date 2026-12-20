package com.proprock.migbuddy.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.proprock.migbuddy.session.AlertChoices
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AlarmSettingsRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun missingSettingsUseSystemDefaultAndBothMethodsEnabled() = runBlocking {
        withStore { repository ->
            assertEquals(SettingsLoadResult.Missing(AlertChoices(true, true, null)), repository.load())
        }
    }

    @Test fun independentUpdatesAndReopeningPreserveAllChoices() = runBlocking {
        val expected = AlertChoices(false, false, "content://alarms/chime")
        withStore { repository ->
            assertEquals(SettingsWriteResult.Saved(AlertChoices(false, true, null)), repository.update { it.copy(sound = false) })
            assertEquals(SettingsWriteResult.Saved(AlertChoices(false, false, null)), repository.update { it.copy(vibration = false) })
            assertEquals(SettingsWriteResult.Saved(expected), repository.update { it.copy(soundReference = expected.soundReference) })
        }
        withStore { reopened ->
            assertEquals(SettingsLoadResult.Loaded(expected), reopened.load())
            val defaults = expected.copy(soundReference = null)
            assertEquals(SettingsWriteResult.Saved(defaults), reopened.update { it.copy(soundReference = null) })
            assertEquals(SettingsLoadResult.Loaded(defaults), reopened.load())
        }
    }

    @Test fun failedReadIsNotReportedAsMissing() = runBlocking {
        val store = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("Unreadable store") }
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = error("Unexpected write")
        }
        assertEquals(SettingsLoadResult.Failed("Unreadable store"), DataStoreAlarmSettingsRepository(store).load())
    }

    @Test fun failedWriteIsNotReportedAsSaved() = runBlocking {
        val store = object : DataStore<Preferences> {
            override val data = flowOf(emptyPreferences())
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                transform(emptyPreferences())
                throw IOException("Disk full")
            }
        }
        assertEquals(SettingsWriteResult.Failed("Disk full"), DataStoreAlarmSettingsRepository(store).update { it.copy(sound = false) })
    }

    private suspend fun withStore(block: suspend (AlarmSettingsRepository) -> Unit) {
        val job = Job()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            folder.root.resolve("alarm.preferences_pb")
        }
        try {
            block(DataStoreAlarmSettingsRepository(store))
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test fun delayIsSavedAndDefaultsToFiveSeconds() = runBlocking {
        withStore { repository ->
            assertEquals(5, (repository.load() as SettingsLoadResult.Missing).choices.countdownSeconds)
            repository.update { it.copy(countdownSeconds = 12) }
        }
        withStore { reopened ->
            assertEquals(SettingsLoadResult.Loaded(AlertChoices(true, true, null, countdownSeconds = 12)), reopened.load())
        }
    }

    @Test fun storedDelayOutsideTheRangeFallsBackToTheDefault() = runBlocking {
        withStore { repository -> repository.update { it.copy(countdownSeconds = 500) } }
        withStore { reopened -> assertEquals(5, (reopened.load() as SettingsLoadResult.Loaded).choices.countdownSeconds) }
    }
}
