package com.proprock.migbuddy.alarms

import android.media.RingtoneManager
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.proprock.migbuddy.settings.DataStoreAlarmSettingsRepository
import com.proprock.migbuddy.settings.SettingsLoadResult
import com.proprock.migbuddy.settings.SettingsWriteResult
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidAlarmCatalogTest {
    @Test fun availablePhoneAlarmMatchesSystemCatalogAndSurvivesReopeningLocalStore() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = AndroidAlarmCatalog(context)
        val options = (catalog.load() as AlarmCatalogResult.Loaded).options
        assertNotNull(options.firstOrNull { it.reference == null })
        val chosen = options.first { it.reference != null && it.available }
        val system = RingtoneManager(context).apply { setType(RingtoneManager.TYPE_ALARM) }
        val titles = mutableMapOf<String, String?>()
        system.cursor.use { cursor ->
            while (cursor.moveToNext()) {
                val uri = system.getRingtoneUri(cursor.position) ?: continue
                titles[uri.toString()] = cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX)
            }
        }
        assertEquals(titles[chosen.reference], chosen.title)
        val file = File(context.cacheDir, "catalog-${UUID.randomUUID()}.preferences_pb")
        try {
            withStore(file) { repository ->
                val saved = repository.update { it.copy(soundReference = chosen.reference) }
                assertTrue(saved is SettingsWriteResult.Saved)
            }
            withStore(file) { repository ->
                val settings = (repository.load() as SettingsLoadResult.Loaded).choices
                val reopened = catalog.load()
                assertEquals(chosen.reference, settings.soundReference)
                assertEquals(AlarmResolution.Available(chosen), resolveAlarm(settings, reopened))
            }
        } finally {
            file.delete()
        }
    }

    private suspend fun withStore(file: File, action: suspend (DataStoreAlarmSettingsRepository) -> Unit) {
        val job = Job()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        try {
            action(DataStoreAlarmSettingsRepository(store))
        } finally {
            job.cancelAndJoin()
        }
    }
}
