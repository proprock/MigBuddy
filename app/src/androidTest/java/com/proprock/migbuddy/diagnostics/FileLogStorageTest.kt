package com.proprock.migbuddy.diagnostics

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class FileLogStorageTest {
    private val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "log-test")
    private val storage = FileLogStorage(File(dir, "log.txt"))

    @After fun clean() { dir.deleteRecursively() }

    @Test fun appendReplaceAndReadBack() {
        assertEquals(emptyList<String>(), storage.read())
        storage.append("1\tfirst")
        storage.append("2\tsecond")
        assertEquals(listOf("1\tfirst", "2\tsecond"), FileLogStorage(File(dir, "log.txt")).read())
        storage.replace(listOf("2\tsecond"))
        assertEquals(listOf("2\tsecond"), storage.read())
        storage.replace(emptyList())
        assertEquals(emptyList<String>(), storage.read())
    }
}
