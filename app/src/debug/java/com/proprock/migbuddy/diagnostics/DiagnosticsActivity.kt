package com.proprock.migbuddy.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.proprock.migbuddy.R
import com.proprock.migbuddy.coordinator.SessionView
import com.proprock.migbuddy.session.SessionState
import com.proprock.migbuddy.sessionCoordinator
import com.proprock.migbuddy.ui.MigBuddyTheme

/** Debug-only: live session state, the experimental window and the local log. */
class DiagnosticsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val log = DebugDiagnostics.create(this)
        val window = DebugDiagnostics.window(this)
        setContent {
            val view by sessionCoordinator.view.collectAsState()
            val entries by log.entries.collectAsState()
            val storageError by log.storageError.collectAsState()
            val seconds by window.seconds.collectAsState()
            MigBuddyTheme {
                DiagnosticsScreen(
                    view = view,
                    windowSeconds = seconds,
                    entries = entries,
                    storageError = storageError,
                    onSaveWindow = window::set,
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
    windowSeconds: Long,
    entries: List<LogEntry>,
    storageError: String?,
    onSaveWindow: (Long) -> Unit,
    onCopy: () -> Unit,
    onClear: () -> Unit,
) {
    val state = view.state
    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.diagnostics_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.diagnostics_state, state.phaseName()), modifier = Modifier.testTag("diagnostics_state"))
        state.activeWindowNanos()?.let { Text(stringResource(R.string.diagnostics_active_window, seconds(it))) }
        if (state is SessionState.Monitoring) {
            val evidence = state.evidence
            Text(
                stringResource(
                    R.string.diagnostics_evidence,
                    evidence.vehicleExitTimes.sorted().joinToString { seconds(it) }.ifEmpty { "-" },
                    evidence.walkingEnterTimes.sorted().joinToString { seconds(it) }.ifEmpty { "-" },
                    evidence.resetAtNanos?.let { seconds(it) } ?: "-",
                ),
                modifier = Modifier.testTag("diagnostics_evidence"),
            )
        }
        WindowEditor(windowSeconds, enabled = state == SessionState.Idle, onSave = onSaveWindow)
        storageError?.let {
            Text(
                stringResource(R.string.diagnostics_storage_error, it),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("diagnostics_storage_error"),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onCopy, modifier = Modifier.testTag("copy_logs")) { Text(stringResource(R.string.diagnostics_copy)) }
            OutlinedButton(onClick = onClear, modifier = Modifier.testTag("clear_logs")) { Text(stringResource(R.string.diagnostics_clear)) }
        }
        HorizontalDivider()
        LogList(entries)
    }
}

@Composable
private fun WindowEditor(windowSeconds: Long, enabled: Boolean, onSave: (Long) -> Unit) {
    var text by rememberSaveable(windowSeconds) { mutableStateOf(windowSeconds.toString()) }
    val input = parseWindowSeconds(text)
    val error = when (input) {
        is WindowInput.Valid -> null
        WindowInput.Empty -> stringResource(R.string.diagnostics_window_empty)
        WindowInput.NotANumber -> stringResource(R.string.diagnostics_window_not_number)
        WindowInput.NotPositive -> stringResource(R.string.diagnostics_window_not_positive)
        WindowInput.TooLarge -> pluralStringResource(R.plurals.diagnostics_window_too_large, MAX_WINDOW_SECONDS.toInt(), MAX_WINDOW_SECONDS)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            enabled = enabled,
            label = { Text(stringResource(R.string.diagnostics_window_label)) },
            isError = error != null,
            supportingText = {
                Text(error ?: if (enabled) stringResource(R.string.diagnostics_window_hint) else stringResource(R.string.diagnostics_window_locked))
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f).testTag("window_input"),
        )
        Button(
            onClick = { (input as? WindowInput.Valid)?.let { onSave(it.seconds) } },
            enabled = enabled && input is WindowInput.Valid && input.seconds != windowSeconds,
            modifier = Modifier.padding(top = 8.dp).testTag("save_window"),
        ) { Text(stringResource(R.string.diagnostics_window_save)) }
    }
}

@Composable
private fun LogList(entries: List<LogEntry>) {
    val list = rememberLazyListState()
    LaunchedEffect(entries.size) { if (entries.isNotEmpty()) list.scrollToItem(entries.lastIndex) }
    if (entries.isEmpty()) {
        Text(stringResource(R.string.diagnostics_log_empty), modifier = Modifier.testTag("log_empty"))
        return
    }
    LazyColumn(state = list, modifier = Modifier.fillMaxWidth().testTag("log")) {
        items(entries) { entry ->
            Text(
                entry.toString(),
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

private fun SessionState.activeWindowNanos(): Long? = when (this) {
    SessionState.Idle -> null
    is SessionState.Countdown -> session.windowNanos
    is SessionState.Registering -> session.windowNanos
    is SessionState.Monitoring -> session.windowNanos
    is SessionState.Alerting -> session.windowNanos
}
