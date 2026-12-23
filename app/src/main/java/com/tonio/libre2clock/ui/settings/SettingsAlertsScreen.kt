package com.tonio.libre2clock.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tonio.libre2clock.R
import com.tonio.libre2clock.data.model.AlarmSchedule
import com.tonio.libre2clock.data.model.WatchNotificationMode
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsAlertsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onTestNotification: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val testNotificationSentMessage = stringResource(R.string.settings_watch_test_sent)

    // Estados recopilados de forma limpia
    val watchNotificationMode by viewModel.watchNotificationMode.collectAsStateWithLifecycle()
    val periodicEnabled = watchNotificationMode == WatchNotificationMode.PERIODIC_ONLY ||
        watchNotificationMode == WatchNotificationMode.PERIODIC_AND_SCHEDULES
    val watchAlertIntervalMinutes by viewModel.watchAlertIntervalMinutes.collectAsStateWithLifecycle()
    val watchSchedules by viewModel.watchNotificationSchedules.collectAsStateWithLifecycle()
    val alarmSchedules by viewModel.glucoseAlarmSchedules.collectAsStateWithLifecycle()
    val lowGlucoseAlarmEnabled by viewModel.lowGlucoseAlarmEnabled.collectAsStateWithLifecycle()
    val highGlucoseAlarmEnabled by viewModel.highGlucoseAlarmEnabled.collectAsStateWithLifecycle()
    val lowGlucoseThreshold by viewModel.lowGlucoseThreshold.collectAsStateWithLifecycle()
    val highGlucoseThreshold by viewModel.highGlucoseThreshold.collectAsStateWithLifecycle()
    val customGlucoseAlarmEnabled by viewModel.customGlucoseAlarmEnabled.collectAsStateWithLifecycle()
    val customGlucoseThreshold by viewModel.customGlucoseThreshold.collectAsStateWithLifecycle()
    val customGlucoseAlarmDirection by viewModel.customGlucoseAlarmDirection.collectAsStateWithLifecycle()
    val customGlucoseValueType by viewModel.customGlucoseValueType.collectAsStateWithLifecycle()
    val customGlucoseOnlyOnCrossing by viewModel.customGlucoseOnlyOnCrossing.collectAsStateWithLifecycle()
    val useCalibratedForAlarms by viewModel.useCalibratedForAlarms.collectAsStateWithLifecycle()
    val predictiveAlarmsEnabled by viewModel.predictiveAlarmsEnabled.collectAsStateWithLifecycle()
    val glucoseUnit by viewModel.glucoseUnit.collectAsStateWithLifecycle()

    var editingWatchSchedule by remember { mutableStateOf<AlarmSchedule?>(null) }
    var editingAlarmSchedule by remember { mutableStateOf<AlarmSchedule?>(null) }
    var showAddWatchSchedule by remember { mutableStateOf(false) }
    var showAddAlarmSchedule by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(stringResource(R.string.settings_watch_notifications)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
                SecondaryTabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text(stringResource(R.string.settings_tab_watch), fontWeight = FontWeight.Bold) },
                        icon = { Icon(Icons.Default.Notifications, contentDescription = null) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text(stringResource(R.string.settings_tab_alarms), fontWeight = FontWeight.Bold) },
                        icon = { Icon(Icons.Default.Notifications, contentDescription = null) }
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (selectedTab == 0) {
                // --- PESTAÑA 1: NOTIFICACIONES AL RELOJ ---
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        WatchPeriodicCard(
                            enabled = periodicEnabled,
                            intervalMinutes = watchAlertIntervalMinutes,
                            onEnabledChange = viewModel::updateWatchPeriodicEnabled,
                            onIntervalChange = viewModel::updateWatchAlertIntervalMinutes
                        )
                    }

                    item {
                        WatchSchedulesCard(
                            schedules = watchSchedules,
                            onAddSchedule = { showAddWatchSchedule = true },
                            onEditSchedule = { editingWatchSchedule = it },
                            onDeleteSchedule = viewModel::removeWatchSchedule,
                            onToggleSchedule = { schedule, enabled ->
                                viewModel.updateWatchSchedule(schedule.copy(isEnabled = enabled))
                            }
                        )
                    }

                    item {
                        Button(
                            onClick = {
                                onTestNotification()
                                scope.launch {
                                    snackbarHostState.showSnackbar(testNotificationSentMessage)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_test_notification))
                        }
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            } else {
                // --- PESTAÑA 2: ALARMAS DE GLUCOSA ---
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        GlucoseAlarmsCard(
                            lowEnabled = lowGlucoseAlarmEnabled,
                            highEnabled = highGlucoseAlarmEnabled,
                            lowThreshold = lowGlucoseThreshold,
                            highThreshold = highGlucoseThreshold,
                            useCalibrated = useCalibratedForAlarms,
                            predictiveEnabled = predictiveAlarmsEnabled,
                            glucoseUnit = glucoseUnit,
                            onLowChange = viewModel::updateLowGlucoseAlarmEnabled,
                            onHighChange = viewModel::updateHighGlucoseAlarmEnabled,
                            onLowThresholdChange = viewModel::updateLowGlucoseThreshold,
                            onHighThresholdChange = viewModel::updateHighGlucoseThreshold,
                            onCalibratedChange = viewModel::updateUseCalibratedForAlarms,
                            onPredictiveChange = viewModel::updatePredictiveAlarmsEnabled
                        )
                    }

                    item {
                        CustomAlarmCard(
                            enabled = customGlucoseAlarmEnabled,
                            threshold = customGlucoseThreshold,
                            direction = customGlucoseAlarmDirection,
                            valueType = customGlucoseValueType,
                            onlyOnCrossing = customGlucoseOnlyOnCrossing,
                            glucoseUnit = glucoseUnit,
                            onEnabledChange = viewModel::updateCustomGlucoseAlarmEnabled,
                            onThresholdChange = viewModel::updateCustomGlucoseThreshold,
                            onDirectionChange = viewModel::updateCustomGlucoseAlarmDirection,
                            onValueTypeChange = viewModel::updateCustomGlucoseValueType,
                            onOnlyOnCrossingChange = viewModel::updateCustomGlucoseOnlyOnCrossing
                        )
                    }

                    item {
                        SettingsSection(title = stringResource(R.string.settings_alarm_active_schedules)) {
                            Text(
                                text = stringResource(R.string.settings_schedules_global_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    items(
                        items = alarmSchedules,
                        key = { schedule -> "${schedule.id}_${schedule.startTime}_${schedule.daysOfWeek.hashCode()}" }
                    ) { schedule ->
                        ScheduleItem(
                            schedule = schedule,
                            onDelete = { viewModel.removeAlarmSchedule(schedule) },
                            onEdit = { editingAlarmSchedule = schedule },
                            onToggle = { viewModel.updateAlarmSchedule(schedule.copy(isEnabled = it)) }
                        )
                    }

                    item {
                        OutlinedButton(
                            onClick = { showAddAlarmSchedule = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_add_alarm_schedule))
                        }
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }
    }

    // Diálogos de adición y edición
    if (showAddWatchSchedule) {
        ScheduleDialog(
            isWatchSchedule = true,
            onDismiss = { showAddWatchSchedule = false },
            onConfirm = { viewModel.addWatchSchedule(it); showAddWatchSchedule = false }
        )
    }

    editingWatchSchedule?.let { schedule ->
        ScheduleDialog(
            isWatchSchedule = true,
            initialSchedule = schedule,
            onDismiss = { editingWatchSchedule = null },
            onConfirm = { viewModel.updateWatchSchedule(it); editingWatchSchedule = null }
        )
    }

    if (showAddAlarmSchedule) {
        ScheduleDialog(
            isWatchSchedule = false,
            onDismiss = { showAddAlarmSchedule = false },
            onConfirm = { viewModel.addAlarmSchedule(it); showAddAlarmSchedule = false }
        )
    }

    editingAlarmSchedule?.let { schedule ->
        ScheduleDialog(
            isWatchSchedule = false,
            initialSchedule = schedule,
            onDismiss = { editingAlarmSchedule = null },
            onConfirm = { viewModel.updateAlarmSchedule(it); editingAlarmSchedule = null }
        )
    }
}

@Composable
private fun WatchPeriodicCard(
    enabled: Boolean,
    intervalMinutes: Int,
    onEnabledChange: (Boolean) -> Unit,
    onIntervalChange: (Int) -> Unit
) {
    SettingsSection(title = stringResource(R.string.settings_watch_periodic_title)) {
        ToggleItemWithSubtitle(
            title = stringResource(R.string.settings_watch_periodic_enable),
            subtitle = stringResource(R.string.settings_watch_periodic_desc),
            checked = enabled,
            onCheckedChange = onEnabledChange
        )

        if (enabled) {
            HorizontalDivider(thickness = 0.5.dp)

            Column {
                Text(
                    text = stringResource(R.string.settings_watch_quick_presets),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val presets = listOf(5, 10, 15, 30, 60)
                    presets.forEach { preset ->
                        FilterChip(
                            selected = intervalMinutes == preset,
                            onClick = { onIntervalChange(preset) },
                            label = { Text("$preset min") },
                            leadingIcon = if (intervalMinutes == preset) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null
                        )
                    }
                }
            }

            NumericSettingField(
                value = intervalMinutes,
                onValueChange = onIntervalChange,
                label = stringResource(R.string.settings_watch_interval_label),
                min = 5,
                max = 180
            )
        }
    }
}

@Composable
private fun WatchSchedulesCard(
    schedules: List<AlarmSchedule>,
    onAddSchedule: () -> Unit,
    onEditSchedule: (AlarmSchedule) -> Unit,
    onDeleteSchedule: (AlarmSchedule) -> Unit,
    onToggleSchedule: (AlarmSchedule, Boolean) -> Unit
) {
    SettingsSection(title = stringResource(R.string.settings_watch_schedules_title)) {
        Text(
            text = stringResource(R.string.settings_watch_schedules_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        schedules.forEach { schedule ->
            ScheduleItem(
                schedule = schedule,
                onDelete = { onDeleteSchedule(schedule) },
                onEdit = { onEditSchedule(schedule) },
                onToggle = { onToggleSchedule(schedule, it) }
            )
        }

        OutlinedButton(
            onClick = onAddSchedule,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.settings_add_watch_schedule))
        }
    }
}

@Composable
private fun GlucoseAlarmsCard(
    lowEnabled: Boolean,
    highEnabled: Boolean,
    lowThreshold: Int,
    highThreshold: Int,
    useCalibrated: Boolean,
    predictiveEnabled: Boolean,
    glucoseUnit: com.tonio.libre2clock.data.model.GlucoseUnit = com.tonio.libre2clock.data.model.GlucoseUnit.MG_DL,
    onLowChange: (Boolean) -> Unit,
    onHighChange: (Boolean) -> Unit,
    onLowThresholdChange: (Int) -> Unit,
    onHighThresholdChange: (Int) -> Unit,
    onCalibratedChange: (Boolean) -> Unit,
    onPredictiveChange: (Boolean) -> Unit
) {
    SettingsSection(title = stringResource(R.string.settings_glucose_alarms)) {
        Text(
            text = stringResource(R.string.settings_glucose_alarms_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(16.dp))

        ToggleItem(R.string.settings_low_glucose_alarm_label, lowEnabled, onLowChange)
        if (lowEnabled) {
            Spacer(modifier = Modifier.height(8.dp))
            NumericSettingField(
                value = lowThreshold,
                onValueChange = onLowThresholdChange,
                label = stringResource(R.string.settings_low_threshold_label),
                min = 40,
                max = 120,
                glucoseUnit = glucoseUnit
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        ToggleItem(R.string.settings_high_glucose_alarm_label, highEnabled, onHighChange)
        if (highEnabled) {
            Spacer(modifier = Modifier.height(8.dp))
            NumericSettingField(
                value = highThreshold,
                onValueChange = onHighThresholdChange,
                label = stringResource(R.string.settings_high_threshold_label),
                min = 120,
                max = 400,
                glucoseUnit = glucoseUnit
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        ToggleItem(R.string.settings_use_calibrated_alarms, useCalibrated, onCalibratedChange)
        Spacer(modifier = Modifier.height(16.dp))
        HorizontalDivider(thickness = 0.5.dp)
        Spacer(modifier = Modifier.height(16.dp))

        ToggleItemWithSubtitle(
            title = stringResource(R.string.settings_predictive_alarms),
            subtitle = stringResource(R.string.settings_predictive_alarms_subtitle),
            checked = predictiveEnabled,
            onCheckedChange = onPredictiveChange
        )
    }
}

@Composable
private fun CustomAlarmCard(
    enabled: Boolean,
    threshold: Int,
    direction: String,
    valueType: String,
    onlyOnCrossing: Boolean,
    glucoseUnit: com.tonio.libre2clock.data.model.GlucoseUnit = com.tonio.libre2clock.data.model.GlucoseUnit.MG_DL,
    onEnabledChange: (Boolean) -> Unit,
    onThresholdChange: (Int) -> Unit,
    onDirectionChange: (String) -> Unit,
    onValueTypeChange: (String) -> Unit,
    onOnlyOnCrossingChange: (Boolean) -> Unit
) {
    SettingsSection(title = stringResource(R.string.settings_custom_alarm_title)) {
        Text(
            text = stringResource(R.string.settings_custom_alarm_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(16.dp))

        ToggleItem(R.string.settings_custom_alarm_enable, enabled, onEnabledChange)

        if (enabled) {
            Spacer(modifier = Modifier.height(16.dp))

            NumericSettingField(
                value = threshold,
                onValueChange = onThresholdChange,
                label = stringResource(R.string.settings_custom_threshold_label),
                min = 40,
                max = 400,
                glucoseUnit = glucoseUnit
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.settings_custom_direction_label),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = direction == "ABOVE",
                    onClick = { onDirectionChange("ABOVE") },
                    label = { Text(stringResource(R.string.settings_custom_direction_above)) },
                    leadingIcon = if (direction == "ABOVE") {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null
                )
                FilterChip(
                    selected = direction == "BELOW",
                    onClick = { onDirectionChange("BELOW") },
                    label = { Text(stringResource(R.string.settings_custom_direction_below)) },
                    leadingIcon = if (direction == "BELOW") {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.settings_custom_value_type_label),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = valueType == "CALIBRATED",
                    onClick = { onValueTypeChange("CALIBRATED") },
                    label = { Text(stringResource(R.string.settings_custom_value_type_calibrated)) },
                    leadingIcon = if (valueType == "CALIBRATED") {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null
                )
                FilterChip(
                    selected = valueType == "RAW",
                    onClick = { onValueTypeChange("RAW") },
                    label = { Text(stringResource(R.string.settings_custom_value_type_raw)) },
                    leadingIcon = if (valueType == "RAW") {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(thickness = 0.5.dp)
            Spacer(modifier = Modifier.height(16.dp))

            ToggleItemWithSubtitle(
                title = stringResource(R.string.settings_custom_only_on_crossing),
                subtitle = stringResource(R.string.settings_custom_only_on_crossing_desc),
                checked = onlyOnCrossing,
                onCheckedChange = onOnlyOnCrossingChange
            )
        }
    }
}

@Composable
private fun ToggleItemWithSubtitle(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun NumericSettingField(
    value: Int,
    onValueChange: (Int) -> Unit,
    label: String,
    min: Int,
    max: Int,
    glucoseUnit: com.tonio.libre2clock.data.model.GlucoseUnit = com.tonio.libre2clock.data.model.GlucoseUnit.MG_DL
) {
    var textValue by remember { mutableStateOf(value.toString()) }

    LaunchedEffect(value) {
        if (textValue != value.toString()) {
            textValue = value.toString()
        }
    }

    val parsedInt = textValue.toIntOrNull()
    val showMmolHint = glucoseUnit == com.tonio.libre2clock.data.model.GlucoseUnit.MMOL_L && parsedInt != null

    OutlinedTextField(
        value = textValue,
        onValueChange = { newText ->
            val digitsOnly = newText.filter { it.isDigit() }
            textValue = digitsOnly

            val intValue = digitsOnly.toIntOrNull()
            if (intValue != null && intValue in min..max) {
                onValueChange(intValue)
            }
        },
        label = { Text(label) },
        supportingText = if (showMmolHint) {
            { Text("≈ ${com.tonio.libre2clock.util.GlucoseUnitConverter.formatValue(parsedInt, glucoseUnit)} ${com.tonio.libre2clock.util.GlucoseUnitConverter.unitLabel(glucoseUnit)}") }
        } else null,
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = textValue.toIntOrNull()?.let { it < min || it > max } == true && textValue.isNotEmpty()
    )
}

@Composable
private fun ToggleItem(labelRes: Int, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(labelRes),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
