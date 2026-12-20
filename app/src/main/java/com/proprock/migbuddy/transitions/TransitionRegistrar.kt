package com.proprock.migbuddy.transitions

import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.DetectedActivity
import com.proprock.migbuddy.coordinator.TransitionPort
import com.proprock.migbuddy.session.SessionInput
import com.proprock.migbuddy.session.SessionToken

data class TransitionSpec(val activityType: Int, val transitionType: Int)

/** The three subscriptions required by SPEC §2.3, in a fixed order. */
val REQUIRED_TRANSITIONS = listOf(
    TransitionSpec(DetectedActivity.IN_VEHICLE, ActivityTransition.ACTIVITY_TRANSITION_EXIT),
    TransitionSpec(DetectedActivity.WALKING, ActivityTransition.ACTIVITY_TRANSITION_ENTER),
    TransitionSpec(DetectedActivity.IN_VEHICLE, ActivityTransition.ACTIVITY_TRANSITION_ENTER),
)

/** Platform boundary. [T] identifies a subscription; on Android it is the session's PendingIntent. */
interface TransitionClient<T> {
    fun request(transitions: List<TransitionSpec>, target: T, done: (Result<Unit>) -> Unit)
    fun remove(target: T, done: (Result<Unit>) -> Unit)
}

sealed interface TransitionReport {
    data class Registered(val token: SessionToken) : TransitionReport
    data class RegistrationFailed(val token: SessionToken, val reason: String) : TransitionReport
    data class Removed(val token: SessionToken) : TransitionReport
    data class RemovalFailed(val token: SessionToken, val reason: String) : TransitionReport
    data class Batch(val input: SessionInput.Transitions) : TransitionReport
    /** [token] is null when the delivery does not identify its session. */
    data class Malformed(val token: SessionToken?, val reason: String) : TransitionReport
}

/**
 * Registers and removes one subscription per session. Must be used from a single thread, and
 * [targetFor] must return an equal identity for the same token, even after process recreation.
 */
class TransitionRegistrar<T>(
    private val client: TransitionClient<T>,
    private val targetFor: (SessionToken) -> T,
    private val report: (TransitionReport) -> Unit,
) : TransitionPort {
    private enum class Status { REQUESTING, FAILED, ACTIVE, REMOVING, REMOVED }

    private val statuses = mutableMapOf<SessionToken, Status>()

    override fun register(token: SessionToken) {
        statuses[token] = Status.REQUESTING
        call({ client.request(REQUIRED_TRANSITIONS, targetFor(token), it) }) { result ->
            result.onSuccess {
                // A success after removal means a subscription may exist again and needs removal.
                statuses[token] = Status.ACTIVE
                report(TransitionReport.Registered(token))
            }.onFailure {
                // A failed request created no subscription, so a later removal has nothing to do.
                if (statuses[token] == Status.REQUESTING) statuses[token] = Status.FAILED
                report(TransitionReport.RegistrationFailed(token, it.reason()))
            }
        }
    }

    /** No-op while a removal is pending, after it succeeded or after registration failed; retried after a removal failure. */
    override fun unregister(token: SessionToken) {
        val status = statuses[token]
        if (status == Status.REMOVING || status == Status.REMOVED || status == Status.FAILED) return
        statuses[token] = Status.REMOVING
        call({ client.remove(targetFor(token), it) }) { result ->
            result.onSuccess {
                if (statuses[token] == Status.REMOVING) statuses[token] = Status.REMOVED
                report(TransitionReport.Removed(token))
            }.onFailure {
                if (statuses[token] == Status.REMOVING) statuses.remove(token)
                report(TransitionReport.RemovalFailed(token, it.reason()))
            }
        }
    }

    private fun call(start: ((Result<Unit>) -> Unit) -> Unit, done: (Result<Unit>) -> Unit) {
        try {
            start(done)
        } catch (failure: RuntimeException) {
            done(Result.failure(failure))
        }
    }
}

private fun Throwable.reason() = message ?: javaClass.simpleName
