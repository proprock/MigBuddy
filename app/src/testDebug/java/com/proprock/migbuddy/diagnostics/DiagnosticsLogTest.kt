package com.proprock.migbuddy.diagnostics

import com.proprock.migbuddy.session.EventOutcome
import com.proprock.migbuddy.session.TransitionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Executor

private const val SECOND = 1_000_000_000L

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

    private fun record(n: Int) = DiagnosticRecord(n * SECOND, DiagnosticEvent.Interrupted(n))
    private fun DiagnosticsLog.texts() = entries.value.map { it.text }

    @Test fun exceedingTheLimitEvictsOldestFirst() {
        val log = DiagnosticsLog(storage, limit = 3, io = direct)
        (1..5).forEach { log.record(record(it)) }
        assertEquals(listOf(3L, 4L, 5L).map { it * SECOND }, log.entries.value.map { it.atNanos })
        assertEquals(3, DiagnosticsLog(storage, limit = 3, io = direct).entries.value.size)
    }

    @Test fun reopeningRestoresEntriesInRecordingOrder() {
        val log = DiagnosticsLog(storage, limit = 10, io = direct)
        // A delayed batch is recorded after newer records; its original event time stays in the text.
        log.record(record(5))
        log.record(DiagnosticRecord(6 * SECOND, transition(eventSeconds = 2, receivedSeconds = 6)))
        val reopened = DiagnosticsLog(storage, limit = 10, io = direct)
        assertEquals(log.texts(), reopened.texts())
        assertEquals(listOf(5 * SECOND, 6 * SECOND), reopened.entries.value.map { it.atNanos })
        assertTrue(reopened.texts()[1].contains("event 2.000 s"))
    }

    @Test fun clearRemovesMemoryAndStorageAndStaysClearedAfterReopen() {
        val log = DiagnosticsLog(storage, limit = 10, io = direct)
        log.record(record(1))
        log.clear()
        assertTrue(log.entries.value.isEmpty())
        assertTrue(DiagnosticsLog(storage, limit = 10, io = direct).entries.value.isEmpty())
    }

    @Test fun recordsArrivingAroundClearKeepOnlyLaterOnes() {
        val io = QueuedExecutor()
        storage.lines += "0\tLoaded earlier"
        val log = DiagnosticsLog(storage, limit = 10, io = io)
        io.runAll()
        log.record(record(1))
        log.clear()
        log.record(record(2))
        assertEquals(listOf(2 * SECOND), log.entries.value.map { it.atNanos })
        io.runAll()
        assertEquals(listOf(2 * SECOND), DiagnosticsLog(storage, limit = 10, io = direct).entries.value.map { it.atNanos })
    }

    @Test fun storageFailureKeepsRecordingInMemoryAndIsVisible() {
        val log = DiagnosticsLog(storage, limit = 10, io = direct)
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
        val log = DiagnosticsLog(storage, limit = 10, io = direct)
        assertTrue(log.entries.value.isEmpty())
        assertEquals("disk full", log.storageError.value)
    }

    @Test fun malformedStoredLinesAreSkipped() {
        storage.lines += listOf("garbage", "7\tKept")
        assertEquals(listOf("Kept"), DiagnosticsLog(storage, limit = 10, io = direct).texts())
    }

    @Test fun transitionTextKeepsDelayAndPairDifferenceApart() {
        val text = describe(transition(eventSeconds = 12, receivedSeconds = 40, pair = 10))
        assertEquals("Transition WALKING_ENTER event 12.000 s received 40.000 s delay 28.000 s [2/2] MATCHED pair 10.000 s", text)
    }

    private fun transition(eventSeconds: Long, receivedSeconds: Long, pair: Long? = null) = DiagnosticEvent.Transition(
        kind = TransitionKind.WALKING_ENTER,
        eventTimeNanos = eventSeconds * SECOND,
        receivedAtNanos = receivedSeconds * SECOND,
        deliveryDelayNanos = (receivedSeconds - eventSeconds) * SECOND,
        batchIndex = 1,
        batchSize = 2,
        outcome = if (pair == null) EventOutcome.STORED else EventOutcome.MATCHED,
        pairDifferenceNanos = pair?.let { it * SECOND },
    )
}
