package com.proprock.migbuddy.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.proprock.migbuddy.session.AlertChoices
import com.proprock.migbuddy.session.DEFAULT_COUNTDOWN_SECONDS
import com.proprock.migbuddy.session.MAX_COUNTDOWN_SECONDS
import com.proprock.migbuddy.session.MIN_COUNTDOWN_SECONDS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

sealed interface SettingsLoadResult {
    data class Missing(val choices: AlertChoices) : SettingsLoadResult
    data class Loaded(val choices: AlertChoices) : SettingsLoadResult
    data class Failed(val reason: String) : SettingsLoadResult
}

sealed interface SettingsWriteResult {
    data class Saved(val choices: AlertChoices) : SettingsWriteResult
    data class Failed(val reason: String) : SettingsWriteResult
}

/** The caller displays a loading state while a read or update is pending. */
interface AlarmSettingsRepository {
    suspend fun load(): SettingsLoadResult
    suspend fun update(transform: (AlertChoices) -> AlertChoices): SettingsWriteResult
}

private val Context.alarmPreferences by preferencesDataStore(name = "alarm_settings")

fun alarmSettingsRepository(context: Context): AlarmSettingsRepository =
    DataStoreAlarmSettingsRepository(context.applicationContext.alarmPreferences)

class DataStoreAlarmSettingsRepository(private val store: DataStore<Preferences>) : AlarmSettingsRepository {
    override suspend fun load(): SettingsLoadResult = try {
        val preferences = store.data.first()
        val choices = preferences.toChoices()
        if (SOUND in preferences || VIBRATION in preferences || SOUND_REFERENCE in preferences || COUNTDOWN in preferences) {
            SettingsLoadResult.Loaded(choices)
        } else {
            SettingsLoadResult.Missing(choices)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        SettingsLoadResult.Failed(failure.message ?: failure.javaClass.simpleName)
    }

    override suspend fun update(transform: (AlertChoices) -> AlertChoices): SettingsWriteResult = try {
        val saved = store.edit { preferences ->
            val updated = transform(preferences.toChoices())
            preferences[SOUND] = updated.sound
            preferences[VIBRATION] = updated.vibration
            preferences[COUNTDOWN] = updated.countdownSeconds
            val reference = updated.soundReference
            if (reference == null) {
                preferences.remove(SOUND_REFERENCE)
            } else {
                preferences[SOUND_REFERENCE] = reference
            }
        }
        SettingsWriteResult.Saved(saved.toChoices())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        SettingsWriteResult.Failed(failure.message ?: failure.javaClass.simpleName)
    }

    private fun Preferences.toChoices() = AlertChoices(
        sound = this[SOUND] ?: true,
        vibration = this[VIBRATION] ?: true,
        soundReference = this[SOUND_REFERENCE],
        // A value written by a future or corrupted build falls back to the default.
        countdownSeconds = this[COUNTDOWN]?.takeIf { it in MIN_COUNTDOWN_SECONDS..MAX_COUNTDOWN_SECONDS }
            ?: DEFAULT_COUNTDOWN_SECONDS,
    )

    private companion object {
        val SOUND = booleanPreferencesKey("sound_enabled")
        val VIBRATION = booleanPreferencesKey("vibration_enabled")
        val SOUND_REFERENCE = stringPreferencesKey("sound_reference")
        val COUNTDOWN = intPreferencesKey("countdown_seconds")
    }
}
