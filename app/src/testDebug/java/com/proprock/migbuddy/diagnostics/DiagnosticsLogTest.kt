package com.proprock.migbuddy.diagnostics

import com.proprock.migbuddy.session.EventOutcome
import com.proprock.migbuddy.session.TransitionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.ZoneOffset
import java.util.concurrent.Executor

private const val SECOND = 1_000_000_000L
/** 2026-12-21 14:05:03 UTC. */
private const val WALL = 1_797_861_903_000L

class DiagnosticsLogTest {
    private class FakeStorage : LogStorage {
        val lines = mutableListOf<String>()
        var failing = false
        override fun read(): List<String> { check(); return lines.toList() }
        override fun append(line: String) { check(); lines += line }
        override fun replace(lines: List<String>) { check(); this.lines.clear(); this.lines += lines }
        private fun check() { if (failing) throw IOException("disk full") }
    }

    /** Runs disk work only when the test says so, like a background thread that has not caught up. */
    private class QueuedExecutor : Executor {
        private val tasks = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { tasks += command }
        fun runAll() { while (tasks.isNotEmpty()) tasks.removeFirst().run() }
    }

    private val storage = FakeStorage()
    private val direct = Executor { it.run() }
    private var wall = WALL

    private fun log(limit: Int = 10, io: Executor = direct) =
        DiagnosticsLog(storage, limit = limit, io = io, wallClockMillis = { wall }, zone = ZoneOffset.UTC)
    private fun record(n: Int) = DiagnosticRecord(n * SECOND, DiagnosticEvent.Interrupted(n))
    private fun line(n: Int) = "2026-12-21 14:05:03 Interrupted session cleaned up ($n subscription(s))"

    @Test fun exceedingTheLimitEvictsOldestFirst() {
        val log = log(limit = 3)
        (1..5).forEach { log.record(record(it)) }
        assertEquals(listOf(line(3), line(4), line(5)), log.entries.value)
        assertEquals(3, log(limit = 3).entries.value.size)
    }

    @Test fun linesAreStampedWithTheWallClockAtRecording() {
        val log = log()
        log.record(DiagnosticRecord(5 * SECOND, DiagnosticEvent.Activated(sound = true, vibration = false, countdownSeconds = 5)))
        wall += 5_000
        log.record(DiagnosticRecord(10 * SECOND, DiagnosticEvent.CountdownCompleted))
        assertEquals(listOf("2026-12-21 14:05:03 Button: pause 5 s, sound", "2026-12-21 14:05:08 Pause over"), log.entries.value)
    }

    @Test fun reopeningRestoresTheSameLines() {
        val log = log()
        log.record(record(5))
        log.record(DiagnosticRecord(40 * SECOND, transition(eventSeconds = 12, receivedSeconds = 40)))
        assertEquals(log.entries.value, log().entries.value)
    }

    @Test fun lateTransitionNamesItsOwnEventTime() {
        val text = describe(DiagnosticRecord(40 * SECOND, transition(eventSeconds = 12, receivedSeconds = 40)), WALL, ZoneOffset.UTC)
        assertEquals("Walking: ALERT (event 14:04:35)", text)
    }

    @Test fun promptTransitionHasOnlyItsVerdict() {
        val event = transition(eventSeconds = 12, receivedSeconds = 12, kind = TransitionKind.VEHICLE_ENTER, outcome = EventOutcome.VEHICLE_SEEN)
        assertEquals("Vehicle enter: waiting for exit", describe(DiagnosticRecord(12 * SECOND, event), WALL, ZoneOffset.UTC))
    }

    @Test fun ignoredExitNamesItsReason() {
        val event = transition(eventSeconds = 12, receivedSeconds = 12, kind = TransitionKind.VEHICLE_EXIT, outcome = EventOutcome.NO_VEHICLE)
        assertEquals("Vehicle exit: ignored, no vehicle enter seen", describe(DiagnosticRecord(12 * SECOND, event), WALL, ZoneOffset.UTC))
    }

    @Test fun clearRemovesMemoryAndStorageAndStaysClearedAfterReopen() {
        val log = log()
        log.record(record(1))
        log.clear()
        assertTrue(log.entries.value.isEmpty())
        assertTrue(log().entries.value.isEmpty())
    }

    @Test fun recordsArrivingAroundClearKeepOnlyLaterOnes() {
        val io = QueuedExecutor()
        storage.lines += "2026-12-20 10:00:00 Loaded earlier"
        val log = log(io = io)
        io.runAll()
        log.record(record(1))
        log.clear()
        log.record(record(2))
        assertEquals(listOf(line(2)), log.entries.value)
        io.runAll()
        assertEquals(listOf(line(2)), log().entries.value)
    }

    @Test fun storageFailureKeepsRecordingInMemoryAndIsVisible() {
        val log = log()
        assertNull(log.storageError.value)
        storage.failing = true
        log.record(record(1))
        assertEquals(1, log.entries.value.size)
        assertEquals("disk full", log.storageError.value)
        storage.failing = false
        log.record(record(2))
        assertNull(log.storageError.value)
    }

    @Test fun unreadableStorageStartsEmptyAndExplains() {
        storage.lines += "garbage"
        storage.failing = true
        val log = log()
        assertTrue(log.entries.value.isEmpty())
        assertEquals("disk full", log.storageError.value)
    }

    private fun transition(
        eventSeconds: Long,
        receivedSeconds: Long,
        kind: TransitionKind = TransitionKind.WALKING_ENTER,
        outcome: EventOutcome = EventOutcome.ALERT,
    ) = DiagnosticEvent.Transition(kind, eventSeconds * SECOND, receivedSeconds * SECOND, outcome)
}
