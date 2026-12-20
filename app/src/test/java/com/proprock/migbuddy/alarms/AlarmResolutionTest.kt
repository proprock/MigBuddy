package com.proprock.migbuddy.alarms

import com.proprock.migbuddy.session.AlertChoices
import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmResolutionTest {
    private val default = AlarmOption(null, null)
    private val chime = AlarmOption("content://alarms/1", "Chime")
    private val duplicateTitle = AlarmOption("content://alarms/2", "Chime")
    private val catalog = AlarmCatalogResult.Loaded(listOf(default, chime, duplicateTitle))

    @Test fun resolvesDuplicateTitlesUsingStableReference() {
        assertEquals(AlarmResolution.Available(duplicateTitle), resolveAlarm(AlertChoices(true, true, duplicateTitle.reference), catalog))
    }

    @Test fun resolvesSystemDefault() {
        assertEquals(AlarmResolution.Available(default), resolveAlarm(AlertChoices(true, false, null), catalog))
    }

    @Test fun removedSelectionRequiresExplicitChoiceEvenWhenVibrationEnabled() {
        val choices = AlertChoices(true, true, "content://alarms/removed")
        assertEquals(AlarmResolution.MissingSelection("content://alarms/removed"), resolveAlarm(choices, catalog))
    }

    @Test fun unreadableDefaultIsNotReportedAsRemovedSelection() {
        val result = AlarmCatalogResult.Loaded(listOf(default.copy(available = false), chime))
        assertEquals(AlarmResolution.DefaultUnavailable, resolveAlarm(AlertChoices(true, true, null), result))
    }

    @Test fun unavailableCatalogHasNoUsableAlarm() {
        val result = AlarmCatalogResult.Loaded(listOf(default.copy(available = false)))
        assertEquals(AlarmResolution.NoUsableSound, resolveAlarm(AlertChoices(true, false, null), result))
    }

    @Test fun catalogFailureRemainsDistinct() {
        assertEquals(AlarmResolution.CatalogFailed("permission denied"), resolveAlarm(AlertChoices(true, true, null), AlarmCatalogResult.Failed("permission denied")))
    }

    @Test fun disabledSoundDoesNotRequireCatalog() {
        val choices = AlertChoices(false, true, "content://alarms/removed")
        assertEquals(AlarmResolution.SoundDisabled, resolveAlarm(choices, AlarmCatalogResult.Failed("permission denied")))
    }
}
