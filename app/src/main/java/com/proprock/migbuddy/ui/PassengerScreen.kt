package com.proprock.migbuddy.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.proprock.migbuddy.DebugEntry
import com.proprock.migbuddy.R
import com.proprock.migbuddy.alarms.AlarmCatalogResult
import com.proprock.migbuddy.alarms.AlarmOption
import com.proprock.migbuddy.alarms.AlarmResolution
import com.proprock.migbuddy.session.MAX_COUNTDOWN_SECONDS
import com.proprock.migbuddy.session.MIN_COUNTDOWN_SECONDS
import com.proprock.migbuddy.session.SessionState

@Composable
fun PassengerScreen(
    state: PassengerScreenState,
    onSoundChanged: (Boolean) -> Unit,
    onVibrationChanged: (Boolean) -> Unit,
    onAlarmSelected: (String?) -> Unit,
    onPrimaryAction: () -> Unit,
    onRetry: () -> Unit = {},
    onRecover: (Recovery) -> Unit = {},
    debugEntry: DebugEntry? = null,
    onCountdownChanged: (Int) -> Unit = {},
) {
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("screen_scroll")
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    stringResource(R.string.app_name),
                    modifier = Modifier.fillMaxWidth().semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                HorizontalDivider()
                val delay = state.delaySeconds
                Text(
                    pluralStringResource(R.plurals.introduction, delay, delay),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.testTag("introduction"),
                )
                StatusCard(state.session)
                DashedDivider()
                CountdownStepper(state, onCountdownChanged)
                DashedDivider()
                AlertPreferences(state, onSoundChanged, onVibrationChanged, onAlarmSelected)
                Messages(state, onRetry, onRecover)
                debugEntry?.let {
                    TextButton(onClick = it.open, modifier = Modifier.testTag("open_diagnostics")) { Text(it.label) }
                }
            }
        }
        PrimaryActionPanel(state, onPrimaryAction)
    }
}

@Composable
private fun StatusCard(session: SessionState) {
    val colors = MaterialTheme.colorScheme
    val indicator = when (session) {
        SessionState.Idle -> colors.outline
        is SessionState.Countdown, is SessionState.Registering -> colors.tertiary
        is SessionState.Monitoring, is SessionState.Alerting -> colors.primary
    }
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, shadowElevation = 2.dp) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).background(indicator, CircleShape))
            Text(
                stringResource(statusText(session)),
                modifier = Modifier.padding(start = 12.dp).testTag("status").semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun AlertPreferences(
    state: PassengerScreenState,
    onSoundChanged: (Boolean) -> Unit,
    onVibrationChanged: (Boolean) -> Unit,
    onAlarmSelected: (String?) -> Unit,
) {
    val settings = state.choices
    AlarmCheckbox("vibration", stringResource(R.string.vibration), settings?.vibration == true, state.preferencesEnabled, onVibrationChanged)
    AlarmCheckbox("sound_alarm", stringResource(R.string.sound_alarm), settings?.sound == true, state.preferencesEnabled, onSoundChanged)
    AlarmSelector(state, onAlarmSelected)
}

@Composable
private fun Messages(state: PassengerScreenState, onRetry: () -> Unit, onRecover: (Recovery) -> Unit) {
    val settings = state.choices
    val notice = state.notice
    if (settings == null && notice != PassengerNotice.SETTINGS_READ_FAILED) {
        Text(stringResource(R.string.loading_settings), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (settings != null && !settings.sound && !settings.vibration) {
        ErrorText(R.string.enable_alert_method)
    }
    when (state.alarmResolution) {
        is AlarmResolution.MissingSelection -> ErrorText(R.string.alarm_missing)
        AlarmResolution.DefaultUnavailable -> ErrorText(R.string.default_alarm_unavailable)
        AlarmResolution.NoUsableSound -> ErrorText(R.string.no_usable_alarm)
        is AlarmResolution.CatalogFailed -> ErrorText(R.string.catalog_failed)
        else -> Unit
    }
    if (notice != null) ErrorText(when (notice) {
        PassengerNotice.SETTINGS_READ_FAILED -> R.string.settings_read_failed
        PassengerNotice.SETTINGS_WRITE_FAILED -> R.string.settings_write_failed
        PassengerNotice.REGISTRATION_FAILED -> R.string.registration_failed
        PassengerNotice.SESSION_FAILED -> R.string.session_failed
        PassengerNotice.MONITORING_INTERRUPTED -> R.string.monitoring_interrupted
        PassengerNotice.ALERT_SOUND_FAILED -> R.string.alert_sound_failed
        PassengerNotice.ALERT_VIBRATION_FAILED -> R.string.alert_vibration_failed
        PassengerNotice.ALERT_FAILED -> R.string.alert_failed
        PassengerNotice.PERMISSION_REQUEST_CANCELLED -> R.string.permission_request_cancelled
        PassengerNotice.ACTIVITY_DENIED -> R.string.activity_denied
        PassengerNotice.ACTIVITY_BLOCKED -> R.string.activity_blocked
        PassengerNotice.NOTIFICATIONS_DENIED -> R.string.notifications_denied
        PassengerNotice.NOTIFICATIONS_BLOCKED -> R.string.notifications_blocked
        PassengerNotice.SERVICES_RECOVERABLE -> R.string.services_recoverable
        PassengerNotice.SERVICES_UNAVAILABLE -> R.string.services_unavailable
    })
    if (state.cleanupFailed) ErrorText(R.string.cleanup_failed)
    notice?.recovery?.let { recovery ->
        SecondaryButton(if (recovery == Recovery.PLAY_SERVICES) R.string.fix_play_services else R.string.open_settings) {
            onRecover(recovery)
        }
    }
    if (state.session == SessionState.Idle && !state.busy &&
        (notice == PassengerNotice.SETTINGS_READ_FAILED || state.catalog is AlarmCatalogResult.Failed ||
            state.alarmResolution == AlarmResolution.DefaultUnavailable)) {
        SecondaryButton(R.string.retry, onRetry)
    }
}

@Composable
private fun SecondaryButton(label: Int, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
    ) { Text(stringResource(label)) }
}

/** Stays outside the scrolling content so activation and Stop are always visible. */
@Composable
private fun PrimaryActionPanel(state: PassengerScreenState, onPrimaryAction: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        shadowElevation = 8.dp,
    ) {
        Button(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(16.dp).fillMaxWidth().heightIn(min = 52.dp).testTag("primary_action"),
            enabled = state.session != SessionState.Idle || state.canActivate,
            shape = MaterialTheme.shapes.medium,
            onClick = onPrimaryAction,
        ) {
            Text(
                when (val session = state.session) {
                    SessionState.Idle -> stringResource(R.string.watch_my_back)
                    is SessionState.Countdown -> pluralStringResource(R.plurals.countdown_button, session.remainingSeconds, session.remainingSeconds)
                    else -> stringResource(R.string.stop)
                },
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DashedDivider() {
    val color = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(1.dp)) {
        val dash = 4.dp.toPx()
        drawLine(
            color,
            start = Offset(0f, center.y),
            end = Offset(size.width, center.y),
            strokeWidth = size.height,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)),
        )
    }
}

private fun statusText(session: SessionState): Int = when (session) {
    SessionState.Idle -> R.string.status_idle
    is SessionState.Countdown -> R.string.status_countdown
    is SessionState.Registering -> R.string.status_registering
    is SessionState.Monitoring -> R.string.status_monitoring
    is SessionState.Alerting -> R.string.status_alerting
}

/** MigAppka-style stepper: round minus and plus buttons around a large number of seconds. */
@Composable
private fun CountdownStepper(state: PassengerScreenState, onChange: (Int) -> Unit) {
    val seconds = state.delaySeconds
    val enabled = state.preferencesEnabled
    val spoken = pluralStringResource(R.plurals.countdown_value, seconds, seconds)
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(R.string.countdown_label),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            RoundStepButton(
                plus = false,
                enabled = enabled && seconds > MIN_COUNTDOWN_SECONDS,
                description = stringResource(R.string.countdown_decrease),
                tag = "countdown_decrease",
            ) { onChange(-1) }
            Text(
                seconds.toString(),
                modifier = Modifier.widthIn(min = 72.dp).testTag("countdown_value")
                    .semantics { contentDescription = spoken; liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            RoundStepButton(
                plus = true,
                enabled = enabled && seconds < MAX_COUNTDOWN_SECONDS,
                description = stringResource(R.string.countdown_increase),
                tag = "countdown_increase",
            ) { onChange(+1) }
        }
    }
}

@Composable
private fun RoundStepButton(plus: Boolean, enabled: Boolean, description: String, tag: String, onClick: () -> Unit) {
    val color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        border = BorderStroke(2.dp, color),
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier.size(56.dp).testTag(tag).semantics { contentDescription = description },
    ) {
        Canvas(Modifier.size(20.dp)) {
            val stroke = 3.dp.toPx()
            drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), stroke, StrokeCap.Round)
            if (plus) drawLine(color, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), stroke, StrokeCap.Round)
        }
    }
}

@Composable
private fun AlarmCheckbox(tag: String, label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Text(text = label, modifier = Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun AlarmSelector(state: PassengerScreenState, onAlarmSelected: (String?) -> Unit) {
    val options = (state.catalog as? AlarmCatalogResult.Loaded)?.options.orEmpty()
    val settings = state.choices
    val selected = options.firstOrNull { it.reference == settings?.soundReference }
    val enabled = state.preferencesEnabled && settings?.sound == true && options.any { it.available }
    val selectedLabel = when {
        selected != null -> optionLabel(selected, options)
        settings?.soundReference == null -> stringResource(R.string.system_default_alarm)
        else -> stringResource(R.string.unavailable_alarm)
    }
    val description = stringResource(R.string.alarm_selector_description, selectedLabel)
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("alarm_selector")
                .semantics { contentDescription = description; role = Role.DropdownList },
            enabled = enabled,
            shape = MaterialTheme.shapes.large,
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            border = BorderStroke(1.dp, if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
            contentPadding = PaddingValues(16.dp),
            onClick = { expanded = true },
        ) {
            Text(selectedLabel, modifier = Modifier.weight(1f))
            DropdownArrow()
        }
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            for (option in options) {
                DropdownMenuItem(
                    text = { Text(optionLabel(option, options)) },
                    enabled = option.available,
                    onClick = {
                        expanded = false
                        onAlarmSelected(option.reference)
                    },
                )
            }
        }
    }
}

@Composable
private fun DropdownArrow() {
    val color = LocalContentColor.current
    Canvas(Modifier.padding(start = 12.dp).size(width = 14.dp, height = 8.dp)) {
        val stroke = 2.dp.toPx()
        val tip = Offset(center.x, size.height - stroke / 2)
        drawLine(color, Offset(stroke / 2, stroke / 2), tip, stroke, StrokeCap.Round)
        drawLine(color, Offset(size.width - stroke / 2, stroke / 2), tip, stroke, StrokeCap.Round)
    }
}

@Composable
private fun optionLabel(option: AlarmOption, options: List<AlarmOption>): String {
    val title = option.title ?: stringResource(R.string.system_default_alarm)
    val duplicates = options.filter { it.title == option.title }
    return if (duplicates.size > 1) stringResource(R.string.duplicate_alarm_title, title, duplicates.indexOf(option) + 1) else title
}

@Composable
private fun ErrorText(resource: Int) {
    Text(stringResource(resource), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}
