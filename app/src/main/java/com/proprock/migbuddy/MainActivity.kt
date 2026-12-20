package com.proprock.migbuddy

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.proprock.migbuddy.ui.MigBuddyTheme
import com.proprock.migbuddy.ui.PassengerScreen
import com.proprock.migbuddy.ui.PassengerViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: PassengerViewModel by viewModels()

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
                    onRetry = viewModel::load,
                )
            }
        }
    }
}
