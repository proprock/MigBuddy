package com.proprock.migbuddy.testing

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.AndroidJUnitRunner
import com.proprock.migbuddy.MigBuddyApplication
import com.proprock.migbuddy.prerequisites.AndroidPrerequisiteChecker
import com.proprock.migbuddy.prerequisites.PrerequisiteChecker
import com.proprock.migbuddy.prerequisites.ServicesStatus
import com.proprock.migbuddy.transitions.TransitionClient
import com.proprock.migbuddy.transitions.TransitionSpec
import org.junit.Assume.assumeTrue

/**
 * Scripted stand-in for Google Play services, so the default device suite needs no live service.
 * Results arrive asynchronously on the main thread, as from the real client.
 */
object FakePlayServices {
    private val main = Handler(Looper.getMainLooper())
    @Volatile var registrationFailure: String? = null
    val requests: MutableList<PendingIntent> = java.util.Collections.synchronizedList(mutableListOf())
    val removals: MutableList<PendingIntent> = java.util.Collections.synchronizedList(mutableListOf())

    fun reset() {
        registrationFailure = null
        requests.clear()
        removals.clear()
    }

    val client = object : TransitionClient<PendingIntent> {
        override fun request(transitions: List<TransitionSpec>, target: PendingIntent, done: (Result<Unit>) -> Unit) {
            requests += target
            val failure = registrationFailure
            main.post { done(if (failure == null) Result.success(Unit) else Result.failure(IllegalStateException(failure))) }
        }

        override fun remove(target: PendingIntent, done: (Result<Unit>) -> Unit) {
            removals += target
            main.post { done(Result.success(Unit)) }
        }
    }
}

/** Real permission and notification checks; Play services is reported available. */
class TestMigBuddyApplication : MigBuddyApplication() {
    override fun createTransitionClient(): TransitionClient<PendingIntent> = FakePlayServices.client

    override val prerequisiteChecker: PrerequisiteChecker by lazy {
        val real = AndroidPrerequisiteChecker(this)
        PrerequisiteChecker { real.check().copy(services = ServicesStatus.AVAILABLE) }
    }
}

class MigBuddyTestRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader?, className: String?, context: Context?): Application =
        super.newApplication(cl, TestMigBuddyApplication::class.java.name, context)
}

/** Live Play services tests run only with -Pandroid.testInstrumentationRunnerArguments.liveServices=true. */
fun assumeLiveServices() = assumeTrue(
    "Live Play services test; pass liveServices=true to run it",
    InstrumentationRegistry.getArguments().getString("liveServices") == "true",
)
