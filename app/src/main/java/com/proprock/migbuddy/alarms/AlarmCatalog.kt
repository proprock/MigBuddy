package com.proprock.migbuddy.alarms

import com.proprock.migbuddy.session.AlertChoices

/** Null reference identifies the system default alarm; its title is supplied by the UI. */
data class AlarmOption(val reference: String?, val title: String?, val available: Boolean = true)

sealed interface AlarmCatalogResult {
    data class Loaded(val options: List<AlarmOption>) : AlarmCatalogResult
    data class Failed(val reason: String) : AlarmCatalogResult
}

fun interface AlarmCatalog {
    suspend fun load(): AlarmCatalogResult
}

sealed interface AlarmResolution {
    data class Available(val option: AlarmOption) : AlarmResolution
    data object SoundDisabled : AlarmResolution
    data class MissingSelection(val reference: String) : AlarmResolution
    /** The system default is chosen but unreadable, for example before media scanning finishes. */
    data object DefaultUnavailable : AlarmResolution
    data object NoUsableSound : AlarmResolution
    data class CatalogFailed(val reason: String) : AlarmResolution
}

fun resolveAlarm(choices: AlertChoices, result: AlarmCatalogResult): AlarmResolution {
    if (!choices.sound) return AlarmResolution.SoundDisabled
    return when (result) {
        is AlarmCatalogResult.Failed -> AlarmResolution.CatalogFailed(result.reason)
        is AlarmCatalogResult.Loaded -> {
            val available = result.options.filter { it.available }
            val selected = available.find { it.reference == choices.soundReference }
            when {
                selected != null -> AlarmResolution.Available(selected)
                available.isEmpty() -> AlarmResolution.NoUsableSound
                else -> choices.soundReference?.let { AlarmResolution.MissingSelection(it) }
                    ?: AlarmResolution.DefaultUnavailable
            }
        }
    }
}
