package com.proprock.migbuddy

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import com.proprock.migbuddy.alerts.AlertController
import com.proprock.migbuddy.alerts.AndroidSoundOutput
import com.proprock.migbuddy.alerts.AndroidVibrationOutput
import com.proprock.migbuddy.coordinator.AndroidSessionService
import com.proprock.migbuddy.coordinator.HandlerScheduler
import com.proprock.migbuddy.coordinator.PreferencesCleanupLedger
import com.proprock.migbuddy.coordinator.SessionCoordinator
import com.proprock.migbuddy.notifications.SessionNotifier
import com.proprock.migbuddy.session.MonotonicClock
import com.proprock.migbuddy.transitions.GmsTransitionClient
import com.proprock.migbuddy.transitions.TransitionRegistrar
import com.proprock.migbuddy.transitions.TransitionReports
import com.proprock.migbuddy.transitions.transitionTarget

private const val TAG = "MigBuddySession"

class MigBuddyApplication : Application() {
    lateinit var coordinator: SessionCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        val main = Handler(mainLooper)
        val registrar = TransitionRegistrar(GmsTransitionClient(this), { transitionTarget(this, it) }) { report ->
            // Detailed, timestamped diagnostics replace this line in WD-018.
            Log.i(TAG, "Subscription ${report::class.simpleName}")
            coordinator.onTransitionReport(report)
        }
        coordinator = SessionCoordinator(
            clock = MonotonicClock { SystemClock.elapsedRealtimeNanos() },
            scheduler = HandlerScheduler(main),
            transitions = registrar,
            service = AndroidSessionService(this),
            outputs = AlertController(AndroidSoundOutput(this), AndroidVibrationOutput(this)),
            notifications = SessionNotifier(this),
            ledger = PreferencesCleanupLedger(this),
        )
        // Receivers run on the main thread, but posting keeps every input on the same ordered path.
        TransitionReports.sink = { report -> main.post { coordinator.onTransitionReport(report) } }
        // Runs before any receiver or Stop action is delivered to this new process.
        coordinator.reconcile()
    }
}

val Context.sessionCoordinator: SessionCoordinator
    get() = (applicationContext as MigBuddyApplication).coordinator
