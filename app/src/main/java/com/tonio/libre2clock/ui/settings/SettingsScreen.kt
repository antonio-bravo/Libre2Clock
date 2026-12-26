package com.tonio.libre2clock.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tonio.libre2clock.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onNavigateToAlerts: () -> Unit,
    onNavigateToEmergency: () -> Unit,
    onNavigateToCalibration: () -> Unit,
    onNavigateToBattery: () -> Unit,
    onNavigateToDevice: () -> Unit,
    onNavigateToWidget: () -> Unit,
    onNavigateToVoice: () -> Unit,
    onNavigateToNightscout: () -> Unit,
    onNavigateToData: () -> Unit,
    onNavigateToCloud: () -> Unit,
    onNavigateToAdvanced: () -> Unit
) {
    val context = LocalContext.current
    val sectionPerfStats by viewModel.sectionPerfStats.collectAsStateWithLifecycle()
    val libreLinkUpEmail by viewModel.libreLinkUpEmail.collectAsStateWithLifecycle()
    val isRefreshingToken by viewModel.isRefreshingToken.collectAsStateWithLifecycle()
    val appUpdateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val lowAlarmEnabled by viewModel.lowGlucoseAlarmEnabled.collectAsStateWithLifecycle()
    val highAlarmEnabled by viewModel.highGlucoseAlarmEnabled.collectAsStateWithLifecycle()
    val lowThresh by viewModel.lowGlucoseThreshold.collectAsStateWithLifecycle()
    val highThresh by viewModel.highGlucoseThreshold.collectAsStateWithLifecycle()
    val glucoseOffset by viewModel.glucoseOffset.collectAsStateWithLifecycle()
    val autoRangeOffsetMode by viewModel.autoRangeOffsetMode.collectAsStateWithLifecycle()
    val isCloudSyncEnabled by viewModel.isCloudSyncEnabled.collectAsStateWithLifecycle()
    val firebaseUser by viewModel.firebaseUser.collectAsStateWithLifecycle()
    val glucoseUnit by viewModel.glucoseUnit.collectAsStateWithLifecycle()

    var showLogoutConfirmDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var manualCheckRequested by remember { mutableStateOf(false) }

    val upToDateToastText = (appUpdateState as? com.tonio.libre2clock.util.AppUpdateState.UpToDate)?.let {
        stringResource(R.string.update_toast_up_to_date, it.currentVersion)
    }

    LaunchedEffect(appUpdateState, manualCheckRequested, upToDateToastText) {
        if (!manualCheckRequested) return@LaunchedEffect
        when (appUpdateState) {
            is com.tonio.libre2clock.util.AppUpdateState.UpToDate -> {
                manualCheckRequested = false
                if (upToDateToastText != null) {
                    Toast.makeText(context, upToDateToastText, Toast.LENGTH_SHORT).show()
                }
            }
            is com.tonio.libre2clock.util.AppUpdateState.UpdateAvailable,
            is com.tonio.libre2clock.util.AppUpdateState.ReadyToInstall,
            is com.tonio.libre2clock.util.AppUpdateState.Error -> {
                manualCheckRequested = false
                showUpdateDialog = true
            }
            else -> Unit
        }
    }

    // OPTIMIZACIÓN: Memoizar las búsquedas para evitar ejecutarlas en cada recomposición
    val dashboardEnterStats = remember(sectionPerfStats) { 
        sectionPerfStats.find { it.section == "dashboard_screen_enter" } 
    }
    val historicalStats = remember(sectionPerfStats) { 
        sectionPerfStats.find { it.section == "historical_metrics_v2" } 
    }
    val calibrationStats = remember(sectionPerfStats) { 
        sectionPerfStats.find { it.section == "settings_range_insights_v1" } 
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        // OPTIMIZACIÓN: Usar spacedBy elimina la necesidad de Spacers manuales entre items
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // OPTIMIZACIÓN: Cada sección es un 'item' independiente con 'key' para aislar recomposiciones
            item(key = "account_header") {
                Spacer(modifier = Modifier.height(8.dp))
                AccountHeaderSection(
                    email = libreLinkUpEmail,
                    isRefreshingToken = isRefreshingToken,
                    onRefreshToken = {
                        viewModel.refreshToken { _, message ->
                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }

            item(key = "alerts") {
                val uLabel = com.tonio.libre2clock.util.GlucoseUnitConverter.unitLabel(glucoseUnit)
                val alertsSummary = if (lowAlarmEnabled || highAlarmEnabled) {
                    if (glucoseUnit == com.tonio.libre2clock.data.model.GlucoseUnit.MG_DL) {
                        stringResource(R.string.settings_summary_alerts_on, lowThresh, highThresh)
                    } else {
                        "<${com.tonio.libre2clock.util.GlucoseUnitConverter.formatValue(lowThresh, glucoseUnit)} / >${com.tonio.libre2clock.util.GlucoseUnitConverter.formatValue(highThresh, glucoseUnit)} $uLabel"
                    }
                } else {
                    stringResource(R.string.settings_summary_alerts_off)
                }
                SettingsCategoryItem(
                    title = stringResource(R.string.settings_watch_notifications),
                    description = "${stringResource(R.string.settings_watch_notifications_desc)} · $alertsSummary",
                    icon = Icons.Default.Notifications,
                    onClick = onNavigateToAlerts
                )
            }

            item(key = "emergency") {
                SettingsCategoryItem(
                    title = stringResource(R.string.settings_emergency_title),
                    description = stringResource(R.string.settings_emergency_desc),
                    icon = Icons.Default.Share,
                    onClick = onNavigateToEmergency
                )
            }

            item(key = "calibration") {
                val uLabel = com.tonio.libre2clock.util.GlucoseUnitConverter.unitLabel(glucoseUnit)
                val offsetStr = com.tonio.libre2clock.util.GlucoseUnitConverter.formatSignedDelta(glucoseOffset, glucoseUnit)
                val calSummary = if (glucoseUnit == com.tonio.libre2clock.data.model.GlucoseUnit.MG_DL) {
                    stringResource(R.string.settings_summary_calibration, offsetStr, autoRangeOffsetMode.name)
                } else {
                    "Offset: $offsetStr $uLabel · Auto: ${autoRangeOffsetMode.name}"
                }
                SettingsCategoryItem(
                    title = stringResource(R.string.settings_range_based_offsets),
                    description = calSummary,
                    icon = Icons.Default.Settings,
                    perfStats = calibrationStats,
                    onClick = onNavigateToCalibration
                )
            }

            item(key = "battery") {
                SettingsCategoryItem(
                    title = stringResource(R.string.settings_battery_optimization),
                    description = stringResource(R.string.settings_battery_optimization_desc),
                    icon = Icons.Default.Warning,
                    onClick = onNavigateToBattery
                )
            }

            item(key = "device") {
                SettingsCategoryItem(
                    title = stringResource(R.string.settings_device_title),
                    description = stringResource(R.string.settings_device_desc),
                    icon = Icons.Default.Phone,
                    onClick = onNavigateToDevice
                )
            }

            item(key = "widget") {
                SettingsCategoryItem(
                    title = stringResource(R.string.settings_widget_title),
                    description = stringResource(R.string.settings_widget_desc),
                    icon = Icons.Default.Build,
                    onClick = onNavigateToWidget
                )
            }

            item(key = "voice") {
                SettingsCategoryItem(
                    title = stringResource(R.string.settings_voice_title),
                    description = stringResource(R.string.settings_voice_desc),
                    icon = Icons.Default.Notifications,
                    onClick = onNavigateToVoice
                )
            }

            item(key = "nightscout") {
                SettingsCategoryItem(
                    title = stringResource(R.string.settings_nightscout_title),
                    description = stringResource(R.string.settings_nightscout_desc),
                    icon = Icons.Default.Share,
                    onClick = onNavigateToNightscout
                )
            }

            item(key = "data") {
                SettingsCategoryItem(
                    title = stringResource(R.string.settings_history_backup),
                    description = stringResource(R.string.settings_history_backup_desc),
                    icon = Icons.Default.Star,
                    perfStats = historicalStats,
                    onClick = onNavigateToData
                )
            }

            item(key = "cloud") {
                val cloudSummary = if (isCloudSyncEnabled && firebaseUser != null) {
                    stringResource(
                        R.string.settings_summary_cloud_on,
                        firebaseUser?.email ?: firebaseUser?.uid?.take(8) ?: "OK"
                    )
                } else {
                    stringResource(R.string.settings_summary_cloud_off)
                }
                SettingsCategoryItem(
                    title = stringResource(R.string.settings_cloud_sync_title),
                    description = cloudSummary,
                    icon = Icons.Default.Email,
                    onClick = onNavigateToCloud
                )
            }

            item(key = "advanced") {
                SettingsCategoryItem(
                    title = stringResource(R.string.settings_perf_title),
                    description = stringResource(R.string.settings_perf_desc),
                    icon = Icons.Default.Settings,
                    perfStats = dashboardEnterStats,
                    onClick = onNavigateToAdvanced
                )
            }

            item(key = "app_update") {
                val buildTypeLabel = if (com.tonio.libre2clock.BuildConfig.DEBUG) "Debug" else "Release"
                val updateDescription = when (val st = appUpdateState) {
                    is com.tonio.libre2clock.util.AppUpdateState.Idle -> stringResource(
                        R.string.update_settings_desc_idle,
                        com.tonio.libre2clock.BuildConfig.VERSION_NAME,
                        buildTypeLabel
                    )
                    is com.tonio.libre2clock.util.AppUpdateState.Checking -> stringResource(
                        R.string.update_settings_desc_checking
                    )
                    is com.tonio.libre2clock.util.AppUpdateState.UpToDate -> stringResource(
                        R.string.update_settings_desc_up_to_date,
                        st.currentVersion
                    )
                    is com.tonio.libre2clock.util.AppUpdateState.UpdateAvailable -> stringResource(
                        R.string.update_settings_desc_available,
                        st.release.versionName
                    )
                    is com.tonio.libre2clock.util.AppUpdateState.Downloading -> stringResource(
                        R.string.update_settings_desc_downloading
                    )
                    is com.tonio.libre2clock.util.AppUpdateState.ReadyToInstall -> stringResource(
                        R.string.update_settings_desc_ready,
                        st.release.versionName
                    )
                    is com.tonio.libre2clock.util.AppUpdateState.Error -> stringResource(
                        R.string.update_settings_desc_error
                    )
                }
                val hasNewUpdate = appUpdateState is com.tonio.libre2clock.util.AppUpdateState.UpdateAvailable ||
                    appUpdateState is com.tonio.libre2clock.util.AppUpdateState.Downloading ||
                    appUpdateState is com.tonio.libre2clock.util.AppUpdateState.ReadyToInstall

                ElevatedCard(
                    onClick = {
                        when (appUpdateState) {
                            is com.tonio.libre2clock.util.AppUpdateState.UpdateAvailable,
                            is com.tonio.libre2clock.util.AppUpdateState.Downloading,
                            is com.tonio.libre2clock.util.AppUpdateState.ReadyToInstall -> {
                                showUpdateDialog = true
                            }
                            is com.tonio.libre2clock.util.AppUpdateState.Checking -> Unit
                            else -> {
                                manualCheckRequested = true
                                viewModel.checkForUpdates(force = true)
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = if (hasNewUpdate) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .padding(16.dp)
                            .fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (hasNewUpdate) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (appUpdateState is com.tonio.libre2clock.util.AppUpdateState.Checking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = null,
                                        tint = if (hasNewUpdate) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        }
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.update_settings_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = updateDescription,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hasNewUpdate) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        if (hasNewUpdate) {
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = stringResource(R.string.update_badge_new),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            item(key = "logout_section") {
                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(16.dp))

                OutlinedButton(
                    onClick = { showLogoutConfirmDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_logout))
                }
                
                Spacer(modifier = Modifier.height(32.dp))
            }

            item(key = "app_version") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(
                            R.string.app_version,
                            com.tonio.libre2clock.BuildConfig.VERSION_NAME,
                            com.tonio.libre2clock.BuildConfig.VERSION_CODE
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                }
            }
        }
    }

    if (showLogoutConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirmDialog = false },
            title = { Text(stringResource(R.string.settings_logout)) },
            text = { Text(stringResource(R.string.settings_logout_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    showLogoutConfirmDialog = false
                    viewModel.logout()
                }) {
                    Text(stringResource(R.string.settings_logout))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirmDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    if (showUpdateDialog) {
        com.tonio.libre2clock.ui.components.AppUpdateDialog(
            updateState = appUpdateState,
            updateManager = viewModel.appUpdateManager,
            onDismiss = { showUpdateDialog = false }
        )
    }
}

// --- Componente Extraído para Aislar Recomposiciones ---

@Composable
private fun AccountHeaderSection(
    email: String?,
    isRefreshingToken: Boolean,
    onRefreshToken: () -> Unit
) {
    SettingsSection(title = stringResource(R.string.settings_llu_account_header)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = email ?: stringResource(R.string.settings_confirm),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                    )
                    Text(
                        text = stringResource(R.string.settings_llu_account_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onRefreshToken,
                enabled = !isRefreshingToken,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isRefreshingToken) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.auth_refreshing_session))
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.auth_refresh_session_btn))
                }
            }
        }
    }
}
