package com.proprock.migbuddy.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.Executor

/** Entries kept in memory and on disk; the oldest are evicted first. */
const val DIAGNOSTICS_LOG_LIMIT = 2_000

/** One formatted record; [atNanos] is the monotonic time it was recorded. */
data class LogEntry(val atNanos: Long, val text: String) {
    override fun toString() = "${seconds(atNanos)} $text"
}

/** Private, line-oriented storage. Every call may throw; the log reports the failure. */
interface LogStorage {
    fun read(): List<String>
    fun append(line: String)
    fun replace(lines: List<String>)
}

/**
 * Bounded debug log, independent of any screen. Records are kept in recording order; delayed
 * batches keep their original event times in the text. Disk work runs in order on [io], so a
 * clear always lands after the appends recorded before it. Nothing is ever uploaded.
 */
class DiagnosticsLog(
    private val storage: LogStorage,
    private val limit: Int = DIAGNOSTICS_LOG_LIMIT,
    private val io: Executor,
) : DiagnosticsRecorder {
    private val lock = Any()
    private val mutableEntries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = mutableEntries.asStateFlow()
    private val mutableError = MutableStateFlow<String?>(null)
    /** The last storage failure, cleared by the next successful disk operation. */
    val storageError: StateFlow<String?> = mutableError.asStateFlow()

    private var clears = 0
    private var linesOnDisk = 0

    init {
        io.execute {
            val loaded = disk { storage.read().mapNotNull(::parse) } ?: return@execute
            synchronized(lock) {
                if (clears > 0) return@execute
                linesOnDisk = loaded.size
                mutableEntries.value = (loaded + mutableEntries.value).takeLast(limit)
            }
        }
    }

    override fun record(record: DiagnosticRecord) {
        val entry = LogEntry(record.atNanos, describe(record.event).replace('\t', ' ').replace('\n', ' '))
        synchronized(lock) { mutableEntries.value = (mutableEntries.value + entry).takeLast(limit) }
        io.execute {
            disk {
                storage.append("${entry.atNanos}\t${entry.text}")
                linesOnDisk++
                if (linesOnDisk > limit * 2) {
                    val kept = synchronized(lock) { mutableEntries.value }
                    storage.replace(kept.map { "${it.atNanos}\t${it.text}" })
                    linesOnDisk = kept.size
                }
            }
        }
    }

    /** Copy is taken only on explicit request. */
    fun snapshot(): String = entries.value.joinToString("\n")

    fun clear() {
        synchronized(lock) {
            clears++
            mutableEntries.value = emptyList()
        }
        io.execute {
            disk {
                storage.replace(emptyList())
                linesOnDisk = 0
            }
        }
    }

    private fun <T> disk(work: () -> T): T? = try {
        work().also { mutableError.value = null }
    } catch (failure: Exception) {
        mutableError.value = failure.message ?: failure.javaClass.simpleName
        null
    }

    private fun parse(line: String): LogEntry? {
        val tab = line.indexOf('\t')
        if (tab <= 0) return null
        val at = line.substring(0, tab).toLongOrNull() ?: return null
        return LogEntry(at, line.substring(tab + 1))
    }
}

internal fun seconds(nanos: Long): String = String.format(Locale.ROOT, "%.3f s", nanos / 1_000_000_000.0)

/** Human-readable text for one event; times are elapsed monotonic seconds. */
fun describe(event: DiagnosticEvent): String = when (event) {
    is DiagnosticEvent.Activated ->
        "Activated countdown ${event.countdownSeconds} s window ${seconds(event.windowNanos)} sound=${event.sound} vibration=${event.vibration}"
    is DiagnosticEvent.StateChanged -> "State ${event.from} -> ${event.to}"
    DiagnosticEvent.CountdownCompleted -> "Countdown completed"
    is DiagnosticEvent.Subscription -> "Subscription ${event.result}" + (event.reason?.let { ": $it" } ?: "")
    is DiagnosticEvent.Transition -> buildString {
        append("Transition ${event.kind} event ${seconds(event.eventTimeNanos)} received ${seconds(event.receivedAtNanos)}")
        append(" delay ${seconds(event.deliveryDelayNanos)} [${event.batchIndex + 1}/${event.batchSize}] ${event.outcome}")
        event.pairDifferenceNanos?.let { append(" pair ${seconds(it)}") }
    }
    is DiagnosticEvent.Matched ->
        "Matched exit ${seconds(event.vehicleExitNanos)} walking ${seconds(event.walkingEnterNanos)} pair ${seconds(event.pairDifferenceNanos)}"
    is DiagnosticEvent.AlarmStarted ->
        "Alarm started sound=${event.sound} vibration=${event.vibration}" + if (event.failed.isEmpty()) "" else " failed=${event.failed}"
    is DiagnosticEvent.Stopped -> "Stopped from ${event.source}"
    is DiagnosticEvent.Error -> "Error ${event.kind}" + (event.reason?.let { ": $it" } ?: "")
    is DiagnosticEvent.Interrupted -> "Interrupted session cleaned up (${event.orphans} subscription(s))"
    is DiagnosticEvent.MalformedDelivery -> "Malformed delivery: ${event.reason}"
}
