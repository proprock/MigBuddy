package com.proprock.migbuddy.experiment

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.location.ActivityTransitionResult

class TransitionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = ActivityTransitionResult.extractResult(intent) ?: return
        val receipt = SystemClock.elapsedRealtimeNanos()
        for (event in result.transitionEvents) {
            record(context, "REAL transition activity=${event.activityType} direction=${event.transitionType} event=${event.elapsedRealTimeNanos} receipt=$receipt")
        }
        if (result.transitionEvents.isNotEmpty() && alertOnNextEvent) {
            alertOnNextEvent = false
            try {
                val mode = if (prearmed) "REAL_PREARMED" else "REAL_CALLBACK"
                val service = Intent(context, ExperimentAlertService::class.java).setAction(mode)
                if (prearmed) context.startService(service) else context.startForegroundService(service)
                record(context, "$mode requested service")
            } catch (error: RuntimeException) {
                Log.e(TAG, "REAL callback service start blocked", error)
            }
        }
    }

    companion object {
        var alertOnNextEvent = false
        var prearmed = false
    }
}
