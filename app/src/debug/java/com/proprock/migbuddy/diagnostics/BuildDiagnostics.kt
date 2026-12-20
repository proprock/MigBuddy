package com.proprock.migbuddy.diagnostics

import android.content.Context
import android.content.Intent
import android.util.Log
import com.proprock.migbuddy.DebugEntry
import com.proprock.migbuddy.R
import java.io.File
import java.util.concurrent.Executors

/** Private app storage; never shared or uploaded. */
class FileLogStorage(private val file: File) : LogStorage {
    override fun read(): List<String> = if (file.exists()) file.readLines() else emptyList()

    override fun append(line: String) {
        file.parentFile?.mkdirs()
        file.appendText(line + "\n")
    }

    override fun replace(lines: List<String>) {
        file.parentFile?.mkdirs()
        val next = File(file.parentFile, file.name + ".tmp")
        next.writeText(lines.joinToString("") { it + "\n" })
        if (!next.renameTo(file)) throw java.io.IOException("Could not replace ${file.name}")
    }
}

/** Created once per process by the application; the Diagnostics screen reads the same log. */
object DebugDiagnostics {
    @Volatile var log: DiagnosticsLog? = null
        private set
    @Volatile var window: WindowSetting? = null
        private set

    fun window(context: Context): WindowSetting = window ?: synchronized(this) {
        window ?: WindowSetting(context.applicationContext).also { window = it }
    }

    fun create(context: Context): DiagnosticsLog = log ?: synchronized(this) {
        log ?: DiagnosticsLog(
            FileLogStorage(File(context.filesDir, "diagnostics/log.txt")),
            io = Executors.newSingleThreadExecutor { Thread(it, "MigBuddyDiagnostics") },
        ).also { log = it }
    }
}

/** Debug builds keep a bounded local log and mirror records to Logcat. */
fun buildDiagnostics(context: Context): DiagnosticsRecorder {
    val log = DebugDiagnostics.create(context)
    return DiagnosticsRecorder { record ->
        log.record(record)
        Log.d("MigBuddyDiagnostics", describe(record.event))
    }
}

fun buildWindowSource(context: Context): () -> Long {
    val setting = DebugDiagnostics.window(context)
    return setting::windowNanos
}

fun debugEntry(context: Context): DebugEntry =
    DebugEntry(context.getString(R.string.diagnostics_title)) {
        context.startActivity(Intent(context, DiagnosticsActivity::class.java))
    }
