package com.proprock.migbuddy

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.proprock.migbuddy.prerequisites.PermissionResponse
import com.proprock.migbuddy.prerequisites.RequiredPermission
import com.proprock.migbuddy.prerequisites.manifestName
import com.proprock.migbuddy.diagnostics.debugEntry
import com.proprock.migbuddy.ui.MigBuddyTheme
import com.proprock.migbuddy.ui.PassengerScreen
import com.proprock.migbuddy.ui.PassengerViewModel
import com.proprock.migbuddy.ui.Recovery
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: PassengerViewModel by viewModels()
    // Play Services brings Fragment 1.1.0. Its result-dispatch defect affects only FragmentActivity subclasses.
    @SuppressLint("InvalidFragmentVersionForActivityResult")
    private val permissionPrompt = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        viewModel.permissionsAnswered(describe(grants))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.state.collectAsState()
            MigBuddyTheme {
                PassengerScreen(
                    state = state,
                    onSoundChanged = viewModel::changeSound,
                    onVibrationChanged = viewModel::changeVibration,
                    onAlarmSelected = viewModel::selectAlarm,
                    onPrimaryAction = viewModel::primaryAction,
                    onCountdownChanged = viewModel::changeCountdown,
                    onRetry = viewModel::load,
                    onRecover = ::recover,
                    debugEntry = debugEntry(this),
                )
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.permissionRequest.collect { permissions ->
                    if (permissions != null) {
                        viewModel.permissionRequestLaunched()
                        permissionPrompt.launch(permissions.mapNotNull { it.manifestName }.toTypedArray())
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshOnReturn()
    }

    /** Android reports an interrupted prompt as an empty result. */
    private fun describe(grants: Map<String, Boolean>): PermissionResponse {
        if (grants.isEmpty()) return PermissionResponse.Cancelled
        val permanentlyDenied = RequiredPermission.entries.filter { permission ->
            val name = permission.manifestName
            name != null && grants[name] == false && !shouldShowRequestPermissionRationale(name)
        }
        return PermissionResponse.Answered(permanentlyDenied.toSet())
    }

    private fun recover(recovery: Recovery) {
        when (recovery) {
            Recovery.APP_SETTINGS -> openAppSettings()
            Recovery.NOTIFICATION_SETTINGS -> try {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            } catch (_: ActivityNotFoundException) {
                openAppSettings()
            }
            Recovery.PLAY_SERVICES -> {
                val availability = GoogleApiAvailability.getInstance()
                val code = availability.isGooglePlayServicesAvailable(this)
                if (code == ConnectionResult.SUCCESS) viewModel.refreshOnReturn()
                else availability.getErrorDialog(this, code, PLAY_SERVICES_REQUEST)?.show()
            }
        }
    }

    private fun openAppSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    private companion object {
        const val PLAY_SERVICES_REQUEST = 1
    }
}
