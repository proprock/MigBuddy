package com.proprock.migbuddy.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.ui.Alignment
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.proprock.migbuddy.R
import com.proprock.migbuddy.coordinator.SessionView
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.sessionCoordinator
import com.proprock.migbuddy.ui.MigBuddyTheme

/** Debug-only: live session state and the local log. */
class DiagnosticsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val log = DebugDiagnostics.create(this)
        setContent {
            val view by sessionCoordinator.view.collectAsState()
            val entries by log.entries.collectAsState()
            val storageError by log.storageError.collectAsState()
            MigBuddyTheme {
                DiagnosticsScreen(
                    view = view,
                    entries = entries,
                    storageError = storageError,
                    onCopy = {
                        getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText(getString(R.string.diagnostics_title), log.snapshot()))
                    },
                    onClear = log::clear,
                )
            }
        }
    }
}

@Composable
fun DiagnosticsScreen(
    view: SessionView,
    entries: List<String>,
    storageError: String?,
    onCopy: () -> Unit,
    onClear: () -> Unit,
) {
    val state = view.state
    // Surface sets the theme's content color; a bare background left text dark in the dark theme.
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.weight(1f)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.diagnostics_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        "(${state.phaseName()})",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("diagnostics_state"),
                    )
                }
                if (state is SessionState.Monitoring) {
                    Text(
                        stringResource(if (state.vehicleSeen) R.string.diagnostics_waiting_exit else R.string.diagnostics_waiting_walking),
                        modifier = Modifier.testTag("diagnostics_waiting"),
                    )
                }
                storageError?.let {
                    Text(
                        stringResource(R.string.diagnostics_storage_error, it),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("diagnostics_storage_error"),
                    )
                }
                HorizontalDivider()
                LogList(entries, Modifier.weight(1f))
            }
            LogActionPanel(onCopy, onClear)
        }
    }
}

/** Pinned below the log, like the passenger screen's action panel. */
@Composable
private fun LogActionPanel(onCopy: () -> Unit, onClear: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = onCopy,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("copy_logs"),
            ) { Text(stringResource(R.string.diagnostics_copy), style = MaterialTheme.typography.titleMedium) }
            OutlinedButton(
                onClick = onClear,
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
                modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("clear_logs"),
            ) { Text(stringResource(R.string.diagnostics_clear), style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun LogList(entries: List<String>, modifier: Modifier) {
    val list = rememberLazyListState()
    LaunchedEffect(entries.size) { if (entries.isNotEmpty()) list.scrollToItem(entries.lastIndex) }
    if (entries.isEmpty()) {
        Text(stringResource(R.string.diagnostics_log_empty), modifier = modifier.testTag("log_empty"))
        return
    }
    LazyColumn(state = list, modifier = modifier.fillMaxWidth().testTag("log")) {
        items(entries) { entry ->
            Text(
                entry,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
    }
}

private fun SessionState.phaseName(): String = when (this) {
    SessionState.Idle -> "IDLE"
    is SessionState.Countdown -> "COUNTDOWN"
    is SessionState.Registering -> "REGISTERING"
    is SessionState.Monitoring -> "MONITORING"
    is SessionState.Alerting -> "ALERTING"
}
