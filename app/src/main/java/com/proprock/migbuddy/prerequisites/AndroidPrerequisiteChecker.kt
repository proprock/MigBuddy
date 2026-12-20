package com.proprock.migbuddy.prerequisites

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability

class AndroidPrerequisiteChecker(context: Context) : PrerequisiteChecker {
    private val context = context.applicationContext

    override fun check() = PrerequisiteStatus(
        services = servicesStatus(),
        missingPermissions = RequiredPermission.entries.filterNot(::isGranted).toSet(),
        notificationsVisible = notificationsVisible(),
    )

    private fun servicesStatus(): ServicesStatus {
        val availability = GoogleApiAvailability.getInstance()
        val code = availability.isGooglePlayServicesAvailable(context)
        return when {
            code == ConnectionResult.SUCCESS -> ServicesStatus.AVAILABLE
            availability.isUserResolvableError(code) -> ServicesStatus.RECOVERABLE
            else -> ServicesStatus.UNAVAILABLE
        }
    }

    private fun isGranted(permission: RequiredPermission): Boolean {
        val name = permission.manifestName ?: return true
        return context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
    }

    private fun notificationsVisible(): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() &&
            manager.notificationChannels.none { it.importance == NotificationManager.IMPORTANCE_NONE }
    }
}

/** Null when this Android version has no such runtime permission. */
val RequiredPermission.manifestName: String?
    get() = when (this) {
        RequiredPermission.ACTIVITY_RECOGNITION -> Manifest.permission.ACTIVITY_RECOGNITION
        RequiredPermission.NOTIFICATIONS ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null
    }
