package com.proprock.migbuddy.experiment

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.DetectedActivity

internal const val TAG = "MigBuddyWD002"

class ExperimentActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply { text = "WD-002 debug-only platform experiment" }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 96, 32, 32)
            addView(status)
        }
        listOf(
            "Grant test permissions" to { requestPermissions(requiredPermissions(), 1) },
            "Arm real transitions" to { register(false) },
            "Arm with session service" to { register(true) },
            "Controlled alert in 15 seconds" to { startControlledAlert() },
            "Stop and unregister" to { stopExperiment() },
        ).forEach { (label, action) ->
            layout.addView(Button(this).apply { text = label; setOnClickListener { action() } })
        }
        setContentView(layout)
        if (!hasPermissions()) requestPermissions(requiredPermissions(), 1)
    }

    private fun requiredPermissions(): Array<String> = buildList {
        add(Manifest.permission.ACTIVITY_RECOGNITION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    private fun hasPermissions() = requiredPermissions().all {
        checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    private fun canNotify() = getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    private fun register(prearmed: Boolean) {
        if (!hasPermissions() || !canNotify()) { status.text = "Grant test permissions and enable notifications first"; return }
        val availability = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this)
        Log.i(TAG, "Play Services availability=$availability")
        if (availability != 0) { status.text = "Play Services unavailable: $availability"; return }
        val request = ActivityTransitionRequest(listOf(
            transition(DetectedActivity.IN_VEHICLE, ActivityTransition.ACTIVITY_TRANSITION_EXIT),
            transition(DetectedActivity.WALKING, ActivityTransition.ACTIVITY_TRANSITION_ENTER),
            transition(DetectedActivity.IN_VEHICLE, ActivityTransition.ACTIVITY_TRANSITION_ENTER),
        ))
        if (prearmed) {
            startForegroundService(Intent(this, ExperimentAlertService::class.java).setAction("ARM_SESSION"))
        }
        try {
            ActivityRecognition.getClient(this).requestActivityTransitionUpdates(request, callback(this))
            .addOnSuccessListener {
                TransitionReceiver.cutoffNanos = SystemClock.elapsedRealtimeNanos()
                TransitionReceiver.alertOnNextEvent = true
                TransitionReceiver.prearmed = prearmed
                status.text = "Registered. Lock the screen before walking."
                record(this, "REAL registration success sessionService=$prearmed cutoff=${TransitionReceiver.cutoffNanos}")
            }.addOnFailureListener {
                status.text = "Registration failed: ${it.message}"
                if (prearmed) stopService(Intent(this, ExperimentAlertService::class.java))
                Log.e(TAG, "REAL registration failure", it)
            }
        } catch (error: SecurityException) {
            if (prearmed) stopService(Intent(this, ExperimentAlertService::class.java))
            status.text = "Registration permission denied"
            Log.e(TAG, "REAL registration permission denied", error)
        }
    }

    private fun startControlledAlert() {
        if (!hasPermissions() || !canNotify()) { status.text = "Grant test permissions and enable notifications first"; return }
        status.text = "CONTROLLED alert scheduled in 15 seconds; lock the screen now"
        startForegroundService(Intent(this, ExperimentAlertService::class.java).setAction("CONTROLLED"))
    }

    private fun stopExperiment() {
        stopService(Intent(this, ExperimentAlertService::class.java))
        unregister(this)
        status.text = "Stop requested"
    }
}

private fun transition(activity: Int, direction: Int): ActivityTransition =
    ActivityTransition.Builder().setActivityType(activity).setActivityTransition(direction).build()

internal fun callback(context: Context): PendingIntent = PendingIntent.getBroadcast(
    context, 2, Intent(context, TransitionReceiver::class.java).setAction("com.proprock.migbuddy.WD002_TRANSITION"),
    PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
)

internal fun record(context: Context, message: String) {
    Log.i(TAG, message)
    context.openFileOutput("wd002.log", Context.MODE_APPEND).bufferedWriter().use {
        it.appendLine("${android.os.SystemClock.elapsedRealtime()} $message")
    }
}

internal fun unregister(context: Context) {
    TransitionReceiver.alertOnNextEvent = false
    val pending = callback(context)
    try {
        ActivityRecognition.getClient(context).removeActivityTransitionUpdates(pending)
            .addOnSuccessListener { pending.cancel(); record(context, "REAL unregistration success") }
            .addOnFailureListener { Log.e(TAG, "REAL unregistration failure", it) }
    } catch (error: SecurityException) {
        pending.cancel()
        Log.e(TAG, "REAL unregistration permission denied", error)
    }
}
