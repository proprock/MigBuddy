package com.proprock.migbuddy.diagnostics

import android.content.Context
import com.proprock.migbuddy.DebugEntry
import com.proprock.migbuddy.coordinator.DEFAULT_WINDOW_NANOS

@Suppress("UNUSED_PARAMETER")
fun buildDiagnostics(context: Context): DiagnosticsRecorder = DiagnosticsRecorder.None

/** Release builds always use the production window. */
@Suppress("UNUSED_PARAMETER")
fun buildWindowSource(context: Context): () -> Long = { DEFAULT_WINDOW_NANOS }

@Suppress("UNUSED_PARAMETER")
fun debugEntry(context: Context): DebugEntry? = null
