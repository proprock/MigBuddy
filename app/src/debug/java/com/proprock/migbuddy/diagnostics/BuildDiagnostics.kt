package com.proprock.migbuddy.diagnostics

import android.content.Context
import android.util.Log

/** Debug builds write each record to Logcat; WD-019 adds a bounded local log. */
@Suppress("UNUSED_PARAMETER")
fun buildDiagnostics(context: Context): DiagnosticsRecorder = DiagnosticsRecorder { Log.d("MigBuddyDiagnostics", it.toString()) }
