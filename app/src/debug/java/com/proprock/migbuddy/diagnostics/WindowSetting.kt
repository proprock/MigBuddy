package com.proprock.migbuddy.diagnostics

import android.content.Context
import androidx.core.content.edit
import com.proprock.migbuddy.coordinator.DEFAULT_WINDOW_NANOS
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val MAX_WINDOW_SECONDS = 3_600L
private const val NANOS_PER_SECOND = 1_000_000_000L

sealed interface WindowInput {
    data class Valid(val seconds: Long) : WindowInput
    data object Empty : WindowInput
    data object NotANumber : WindowInput
    data object NotPositive : WindowInput
    data object TooLarge : WindowInput
}

/** Whole seconds, 1 to [MAX_WINDOW_SECONDS]; longer digit strings count as too large, not malformed. */
fun parseWindowSeconds(text: String): WindowInput {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return WindowInput.Empty
    if (!Regex("-?\\d+").matches(trimmed)) return WindowInput.NotANumber
    val seconds = trimmed.toLongOrNull() ?: return if (trimmed.startsWith("-")) WindowInput.NotPositive else WindowInput.TooLarge
    return when {
        seconds <= 0 -> WindowInput.NotPositive
        seconds > MAX_WINDOW_SECONDS -> WindowInput.TooLarge
        else -> WindowInput.Valid(seconds)
    }
}

/**
 * Experimental correlation window for debug builds, kept apart from the release constant.
 * The coordinator reads it once per activation, so a change never affects a running session.
 */
class WindowSetting(context: Context) {
    private val preferences = context.getSharedPreferences("diagnostics_settings", Context.MODE_PRIVATE)
    private val mutableSeconds = MutableStateFlow(preferences.getLong(KEY, DEFAULT_WINDOW_NANOS / NANOS_PER_SECOND))
    val seconds: StateFlow<Long> = mutableSeconds.asStateFlow()

    fun windowNanos(): Long = seconds.value * NANOS_PER_SECOND

    fun set(seconds: Long) {
        require(seconds in 1..MAX_WINDOW_SECONDS)
        preferences.edit { putLong(KEY, seconds) }
        mutableSeconds.value = seconds
    }

    private companion object {
        const val KEY = "window_seconds"
    }
}
