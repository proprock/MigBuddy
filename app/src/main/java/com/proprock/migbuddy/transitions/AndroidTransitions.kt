package com.proprock.migbuddy.transitions

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.tasks.Task
import com.proprock.migbuddy.session.SessionToken

private const val ACTION_TRANSITIONS = "com.proprock.migbuddy.action.TRANSITIONS"
private const val SESSION_SCHEME = "migbuddy-session"
private const val TAG = "MigBuddyTransitions"

/**
 * The token is carried in the intent data, so each session has its own PendingIntent and the
 * same one can be rebuilt for removal. GMS adds the result extras, which requires mutability.
 */
fun transitionTarget(context: Context, token: SessionToken): PendingIntent {
    val intent = Intent(context, TransitionReceiver::class.java)
        .setAction(ACTION_TRANSITIONS)
        .setData(Uri.fromParts(SESSION_SCHEME, token.value, null))
    val mutability = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
    return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutability)
}

class GmsTransitionClient(context: Context) : TransitionClient<PendingIntent> {
    private val context = context.applicationContext
    private val client = ActivityRecognition.getClient(this.context)

    override fun request(transitions: List<TransitionSpec>, target: PendingIntent, done: (Result<Unit>) -> Unit) {
        if (context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) {
            done(Result.failure(SecurityException("Physical activity permission is not granted")))
            return
        }
        val request = ActivityTransitionRequest(transitions.map {
            ActivityTransition.Builder().setActivityType(it.activityType).setActivityTransition(it.transitionType).build()
        })
        client.requestActivityTransitionUpdates(request, target).deliverTo(done)
    }

    override fun remove(target: PendingIntent, done: (Result<Unit>) -> Unit) {
        try {
            client.removeActivityTransitionUpdates(target).deliverTo(done)
        } catch (revoked: SecurityException) {
            done(Result.failure(revoked))
        }
    }

    private fun Task<Void>.deliverTo(done: (Result<Unit>) -> Unit) {
        addOnSuccessListener { done(Result.success(Unit)) }
        addOnFailureListener { done(Result.failure(it)) }
    }
}

/** Receives a whole delivery and forwards it without blocking; the session owner decides what it means. */
class TransitionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val receivedAt = SystemClock.elapsedRealtimeNanos()
        val token = intent.data?.takeIf { it.scheme == SESSION_SCHEME }?.schemeSpecificPart
        val events = if (ActivityTransitionResult.hasResult(intent)) {
            ActivityTransitionResult.extractResult(intent)?.transitionEvents?.map {
                RawTransition(it.activityType, it.transitionType, it.elapsedRealTimeNanos)
            }
        } else {
            null
        }
        val sink = TransitionReports.sink
        for (report in convertBatch(token, events, receivedAt)) {
            if (sink == null) Log.w(TAG, "No session owner for $report") else sink(report)
        }
    }
}

/** The application's session owner installs the sink; deliveries before that are logged and dropped. */
object TransitionReports {
    @Volatile
    var sink: ((TransitionReport) -> Unit)? = null
}
