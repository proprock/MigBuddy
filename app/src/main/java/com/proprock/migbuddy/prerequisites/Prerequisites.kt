package com.proprock.migbuddy.prerequisites

enum class RequiredPermission { ACTIVITY_RECOGNITION, NOTIFICATIONS }

enum class ServicesStatus { AVAILABLE, RECOVERABLE, UNAVAILABLE }

data class PrerequisiteStatus(
    val services: ServicesStatus,
    val missingPermissions: Set<RequiredPermission>,
    /** False when the user blocked the app's notifications or one of its channels. */
    val notificationsVisible: Boolean,
)

fun interface PrerequisiteChecker {
    fun check(): PrerequisiteStatus
}

/** Grants are always re-read from the platform; the response only explains why one may be missing. */
sealed interface PermissionResponse {
    data object Cancelled : PermissionResponse
    data class Answered(val permanentlyDenied: Set<RequiredPermission>) : PermissionResponse
}
