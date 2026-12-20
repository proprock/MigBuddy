package com.proprock.migbuddy.transitions

import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.DetectedActivity
import com.proprock.migbuddy.session.SessionToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitionRegistrarTest {
    private class FakeClient : TransitionClient<String> {
        val requests = mutableListOf<Pair<List<TransitionSpec>, String>>()
        val removals = mutableListOf<String>()
        val pendingRequests = mutableListOf<(Result<Unit>) -> Unit>()
        val pendingRemovals = mutableListOf<(Result<Unit>) -> Unit>()
        override fun request(transitions: List<TransitionSpec>, target: String, done: (Result<Unit>) -> Unit) {
            requests += transitions to target
            pendingRequests += done
        }
        override fun remove(target: String, done: (Result<Unit>) -> Unit) {
            removals += target
            pendingRemovals += done
        }
    }

    private val token = SessionToken("one")
    private val client = FakeClient()
    private val reports = mutableListOf<TransitionReport>()
    private val registrar = TransitionRegistrar(client, { "target:${it.value}" }, reports::add)

    @Test fun subscribesToExactlyTheThreeRequiredTransitions() {
        registrar.register(token)
        val (transitions, target) = client.requests.single()
        assertEquals(
            listOf(
                TransitionSpec(DetectedActivity.IN_VEHICLE, ActivityTransition.ACTIVITY_TRANSITION_EXIT),
                TransitionSpec(DetectedActivity.WALKING, ActivityTransition.ACTIVITY_TRANSITION_ENTER),
                TransitionSpec(DetectedActivity.IN_VEHICLE, ActivityTransition.ACTIVITY_TRANSITION_ENTER),
            ),
            transitions,
        )
        assertEquals("target:one", target)
        assertTrue("success is reported only by the client callback", reports.isEmpty())
    }

    @Test fun reportsRegistrationSuccessAsynchronously() {
        registrar.register(token)
        client.pendingRequests.single()(Result.success(Unit))
        assertEquals(listOf(TransitionReport.Registered(token)), reports)
    }

    @Test fun reportsRegistrationFailureWithCause() {
        registrar.register(token)
        client.pendingRequests.single()(Result.failure(IllegalStateException("API unavailable")))
        assertEquals(listOf(TransitionReport.RegistrationFailed(token, "API unavailable")), reports)
    }

    @Test fun removalUsesTheRegistrationIdentity() {
        registrar.register(token)
        client.pendingRequests.single()(Result.success(Unit))
        registrar.unregister(token)
        assertEquals(client.requests.single().second, client.removals.single())
        client.pendingRemovals.single()(Result.success(Unit))
        assertEquals(TransitionReport.Removed(token), reports.last())
    }

    @Test fun removalAfterProcessRecreationDerivesTheSameIdentity() {
        val recreated = TransitionRegistrar(client, { "target:${it.value}" }, reports::add)
        recreated.unregister(token)
        assertEquals(listOf("target:one"), client.removals)
    }

    @Test fun repeatedRemovalIsRequestedOnce() {
        registrar.register(token)
        client.pendingRequests.single()(Result.success(Unit))
        registrar.unregister(token)
        registrar.unregister(token)
        client.pendingRemovals.single()(Result.success(Unit))
        registrar.unregister(token)
        assertEquals(1, client.removals.size)
        assertEquals(1, reports.count { it is TransitionReport.Removed })
    }

    @Test fun lateRegistrationAfterRemovalCanBeRemovedAgain() {
        registrar.register(token)
        registrar.unregister(token)
        client.pendingRemovals.single()(Result.success(Unit))
        client.pendingRequests.single()(Result.success(Unit))
        registrar.unregister(token)
        assertEquals(2, client.removals.size)
    }

    @Test fun cleanupFailureIsReportedAndCanBeRetried() {
        registrar.register(token)
        client.pendingRequests.single()(Result.success(Unit))
        registrar.unregister(token)
        client.pendingRemovals.single()(Result.failure(RuntimeException("binder died")))
        assertEquals(TransitionReport.RemovalFailed(token, "binder died"), reports.last())
        registrar.unregister(token)
        assertEquals(2, client.removals.size)
    }

    @Test fun failedRegistrationHasNothingToRemove() {
        registrar.register(token)
        client.pendingRequests.single()(Result.failure(IllegalStateException("API unavailable")))
        registrar.unregister(token)
        assertTrue(client.removals.isEmpty())
        assertEquals(listOf(TransitionReport.RegistrationFailed(token, "API unavailable")), reports)
    }

    @Test fun clientExceptionsAreReportedInsteadOfThrown() {
        val throwing = object : TransitionClient<String> {
            override fun request(transitions: List<TransitionSpec>, target: String, done: (Result<Unit>) -> Unit) =
                throw SecurityException("permission revoked")
            override fun remove(target: String, done: (Result<Unit>) -> Unit) = throw SecurityException("permission revoked")
        }
        val local = TransitionRegistrar(throwing, { it.value }, reports::add)
        val other = SessionToken("two")
        local.register(token)
        local.unregister(other)
        assertEquals(
            listOf(TransitionReport.RegistrationFailed(token, "permission revoked"), TransitionReport.RemovalFailed(other, "permission revoked")),
            reports,
        )
    }
}
