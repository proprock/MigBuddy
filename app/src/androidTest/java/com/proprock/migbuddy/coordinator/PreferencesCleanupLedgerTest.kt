package com.proprock.migbuddy.coordinator

import androidx.test.platform.app.InstrumentationRegistry
import com.proprock.migbuddy.session.SessionToken
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class PreferencesCleanupLedgerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @After fun clear() = PreferencesCleanupLedger(context).save(emptySet())

    @Test fun tokensSurviveANewInstanceAndCanBeCleared() {
        val tokens = setOf(SessionToken("a"), SessionToken("b"))
        PreferencesCleanupLedger(context).save(tokens)
        assertEquals(tokens, PreferencesCleanupLedger(context).load())
        PreferencesCleanupLedger(context).save(emptySet())
        assertEquals(emptySet<SessionToken>(), PreferencesCleanupLedger(context).load())
    }
}
