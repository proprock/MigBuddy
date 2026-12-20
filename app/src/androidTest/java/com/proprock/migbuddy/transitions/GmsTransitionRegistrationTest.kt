package com.proprock.migbuddy.transitions

import android.Manifest
import androidx.test.platform.app.InstrumentationRegistry
import com.proprock.migbuddy.session.SessionToken
import com.proprock.migbuddy.testing.assumeLiveServices
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test

/** Talks to the real Google Play services; needs a device or emulator with Play services. */
class GmsTransitionRegistrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val reports = LinkedBlockingQueue<TransitionReport>()

    @Before fun grantPermission() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.ACTIVITY_RECOGNITION)
    }

    @Test fun sessionTargetIsStableAndUnique() {
        val token = SessionToken("stable")
        assertEquals(transitionTarget(context, token), transitionTarget(context, token))
        assertNotEquals(transitionTarget(context, token), transitionTarget(context, SessionToken("other")))
    }

    @Test fun registersAndRemovesTheSessionSubscription() {
        assumeLiveServices()
        val token = SessionToken(UUID.randomUUID().toString())
        val registrar = TransitionRegistrar(GmsTransitionClient(context), { transitionTarget(context, it) }, reports::add)
        instrumentation.runOnMainSync { registrar.register(token) }
        assertEquals(TransitionReport.Registered(token), next())
        instrumentation.runOnMainSync { registrar.unregister(token) }
        assertEquals(TransitionReport.Removed(token), next())
    }

    private fun next(): TransitionReport? = reports.poll(30, TimeUnit.SECONDS)
}
