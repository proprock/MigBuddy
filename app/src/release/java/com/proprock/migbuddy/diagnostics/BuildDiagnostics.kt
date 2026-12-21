package com.proprock.migbuddy.diagnostics

import android.content.Context
import com.proprock.migbuddy.DebugEntry

@Suppress("UNUSED_PARAMETER")
fun buildDiagnostics(context: Context): DiagnosticsRecorder = DiagnosticsRecorder.None

@Suppress("UNUSED_PARAMETER")
fun debugEntry(context: Context): DebugEntry? = null
