package com.proprock.migbuddy.experiment

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.os.PowerManager
import android.util.Log
import com.google.android.gms.location.ActivityTransitionResult

class TransitionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = ActivityTransitionResult.extractResult(intent) ?: return
        val receipt = SystemClock.elapsedRealtimeNanos()
        val interactive = context.getSystemService(PowerManager::class.java).isInteractive
        val locked = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        for (event in result.transitionEvents) {
            record(context, "REAL transition activity=${event.activityType} direction=${event.transitionType} event=${event.elapsedRealTimeNanos} receipt=$receipt cutoff=$cutoffNanos interactive=$interactive locked=$locked")
        }
        val fresh = result.transitionEvents.any { it.elapsedRealTimeNanos >= cutoffNanos }
        if (alertOnNextEvent && fresh && !interactive && locked) {
            alertOnNextEvent = false
            try {
                val mode = if (prearmed) "REAL_PREARMED" else "REAL_CALLBACK"
                val service = Intent(context, ExperimentAlertService::class.java).setAction(mode)
                if (prearmed) context.startService(service) else context.startForegroundService(service)
                record(context, "$mode requested service for fresh locked-screen transition")
            } catch (error: RuntimeException) {
                Log.e(TAG, "REAL callback service start blocked", error)
            }
        }
    }

    companion object {
        var cutoffNanos = Long.MAX_VALUE
        var alertOnNextEvent = false
        var prearmed = false
    }
}
