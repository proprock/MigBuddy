package com.proprock.migbuddy.diagnostics

import com.proprock.migbuddy.session.EventOutcome
import com.proprock.migbuddy.session.TransitionKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executor

/** Entries kept in memory and on disk; the oldest are evicted first. */
const val DIAGNOSTICS_LOG_LIMIT = 2_000

private const val NANOS_PER_MILLI = 1_000_000L
private const val MILLIS_PER_SECOND = 1_000L
private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

/** Private, line-oriented storage. Every call may throw; the log reports the failure. */
interface LogStorage {
    fun read(): List<String>
    fun append(line: String)
    fun replace(lines: List<String>)
}

/**
 * Bounded debug log of short lines, `yyyy-MM-dd HH:mm:ss text`, independent of any screen. A line
 * is stamped with the wall-clock time it was recorded; a transition delivered at least a second
 * late also names its own event time. The stamp is fixed when recorded, so lines kept across a
 * reboot stay correct. Disk work runs in order on [io], so a clear always lands after the appends
 * recorded before it. Nothing is ever uploaded.
 */
class DiagnosticsLog(
    private val storage: LogStorage,
    private val limit: Int = DIAGNOSTICS_LOG_LIMIT,
    private val io: Executor,
    private val wallClockMillis: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : DiagnosticsRecorder {
    private val lock = Any()
    private val mutableEntries = MutableStateFlow<List<String>>(emptyList())
    val entries: StateFlow<List<String>> = mutableEntries.asStateFlow()
    private val mutableError = MutableStateFlow<String?>(null)
    /** The last storage failure, cleared by the next successful disk operation. */
    val storageError: StateFlow<String?> = mutableError.asStateFlow()

    private var clears = 0
    private var linesOnDisk = 0

    init {
        io.execute {
            val loaded = disk { storage.read().filter { it.isNotBlank() } } ?: return@execute
            synchronized(lock) {
                if (clears > 0) return@execute
                linesOnDisk = loaded.size
                mutableEntries.value = (loaded + mutableEntries.value).takeLast(limit)
            }
        }
    }

    override fun record(record: DiagnosticRecord) {
        val now = wallClockMillis()
        val text = describe(record, now, zone).replace('\n', ' ')
        val entry = "${format(now, zone, STAMP)} $text"
        synchronized(lock) { mutableEntries.value = (mutableEntries.value + entry).takeLast(limit) }
        io.execute {
            disk {
                storage.append(entry)
                linesOnDisk++
                if (linesOnDisk > limit * 2) {
                    val kept = synchronized(lock) { mutableEntries.value }
                    storage.replace(kept)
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
}

private fun format(millis: Long, zone: ZoneId, pattern: DateTimeFormatter): String = pattern.format(Instant.ofEpochMilli(millis).atZone(zone))

/** Short English text for one record; [wallMillis] is the wall-clock time matching [DiagnosticRecord.atNanos]. */
fun describe(record: DiagnosticRecord, wallMillis: Long, zone: ZoneId): String = when (val event = record.event) {
    is DiagnosticEvent.Activated -> "Button: pause ${event.countdownSeconds} s, " + methods(event.sound, event.vibration)
    DiagnosticEvent.CountdownCompleted -> "Pause over"
    is DiagnosticEvent.Subscription -> when (event.result) {
        SubscriptionResult.REGISTERED -> "Monitoring started"
        SubscriptionResult.REGISTRATION_FAILED -> "Subscription failed"
        SubscriptionResult.REMOVED -> "Subscription removed"
        SubscriptionResult.REMOVAL_FAILED -> "Subscription removal failed"
    } + (event.reason?.let { ": $it" } ?: "")
    is DiagnosticEvent.Transition -> buildString {
        append("${event.kind.label()}: ${event.outcome.verdict()}")
        val lateMillis = (event.receivedAtNanos - event.eventTimeNanos) / NANOS_PER_MILLI
        if (lateMillis >= MILLIS_PER_SECOND) {
            val eventMillis = wallMillis - (record.atNanos - event.eventTimeNanos) / NANOS_PER_MILLI
            append(" (event ${format(eventMillis, zone, CLOCK)})")
        }
    }
    is DiagnosticEvent.AlarmStarted ->
        "Alarm: " + methods(event.sound, event.vibration) + if (event.failed.isEmpty()) "" else ", failed ${event.failed.joinToString { it.name.lowercase() }}"
    is DiagnosticEvent.Stopped -> "Stop (${event.source.name.lowercase()})"
    is DiagnosticEvent.Error -> "Error ${event.kind}" + (event.reason?.let { ": $it" } ?: "")
    is DiagnosticEvent.Interrupted -> "Interrupted session cleaned up (${event.orphans} subscription(s))"
    is DiagnosticEvent.MalformedDelivery -> "Malformed delivery: ${event.reason}"
}

private fun methods(sound: Boolean, vibration: Boolean): String =
    listOfNotNull("sound".takeIf { sound }, "vibration".takeIf { vibration }).joinToString(", ").ifEmpty { "no alert methods" }

private fun TransitionKind.label(): String = when (this) {
    TransitionKind.VEHICLE_ENTER -> "Vehicle enter"
    TransitionKind.VEHICLE_EXIT -> "Vehicle exit"
    TransitionKind.WALKING_ENTER -> "Walking"
    TransitionKind.OTHER -> "Other activity"
}

private fun EventOutcome.verdict(): String = when (this) {
    EventOutcome.ALERT -> "ALERT"
    EventOutcome.VEHICLE_SEEN -> "waiting for exit"
    EventOutcome.NO_VEHICLE -> "ignored, no vehicle enter seen"
    EventOutcome.BEFORE_MONITORING -> "ignored, before monitoring"
    EventOutcome.AFTER_RECEIPT -> "ignored, event time after receipt"
    EventOutcome.AFTER_ALERT -> "ignored, already alerted"
    EventOutcome.OTHER -> "ignored"
    EventOutcome.STALE_SESSION -> "ignored, old session"
    EventOutcome.NOT_MONITORING -> "ignored, not monitoring"
}
