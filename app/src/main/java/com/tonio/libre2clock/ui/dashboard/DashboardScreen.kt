package com.tonio.libre2clock.ui.dashboard

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.core.net.toUri
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import com.tonio.libre2clock.ui.components.PatientSelectorDropdown
import com.tonio.libre2clock.ui.components.ShareDialog
import com.tonio.libre2clock.ui.icons.PictureAsPdf
import com.tonio.libre2clock.ui.icons.Speed
import com.tonio.libre2clock.ui.icons.TrendingUp
import com.tonio.libre2clock.ui.icons.ContentCopy
import com.tonio.libre2clock.ui.icons.History
import com.tonio.libre2clock.ui.icons.WaterDrop
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlin.math.roundToInt
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tonio.libre2clock.R
import com.tonio.libre2clock.data.model.BolusTimeProfile
import com.tonio.libre2clock.data.model.CapillaryMeasurement
import com.tonio.libre2clock.data.model.GlucoseMeasurement
import com.tonio.libre2clock.data.model.InsulinDose
import com.tonio.libre2clock.data.model.InsulinType
import com.tonio.libre2clock.data.model.SensorStatus
import com.tonio.libre2clock.data.repository.GlucoseProcessor
import com.tonio.libre2clock.util.CompressionLowEvent
import com.tonio.libre2clock.util.SensorErrorSummary
import com.tonio.libre2clock.util.SensorQualityTier
import com.tonio.libre2clock.data.repository.InsulinProcessor
import com.tonio.libre2clock.ui.insulin.InsulinDoseDialog
import com.tonio.libre2clock.ui.components.DateHourMinuteInput
import com.tonio.libre2clock.util.TimestampParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// OPTIMIZACIÓN: Constantes de nivel superior para evitar recreación en cada recomposición
private val SyncDateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
private val ColorPagerActive = Color(0xFF0B57D0)
private val ColorPagerInactive = Color(0xFFD6DCE5)
private val ColorTirGreen = Color(0xFF10B981)
private val ColorTbrRed = Color(0xFFEF4444)
private val ColorTarAmber = Color(0xFFF59E0B)
private val TrendColors = arrayOf(Color.Gray, Color.Red, Color.Red, Color.Gray, Color.Green, Color.Green, Color.Gray)

private fun openBatteryOptimizationSettings(context: android.content.Context) {
    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = "package:${context.packageName}".toUri()
            }
            context.startActivity(fallback)
        } catch (_: Exception) {
        }
    }
}

private fun areAlarmsDeliverable(context: android.content.Context): Boolean {
    val nmCompat = androidx.core.app.NotificationManagerCompat.from(context)
    if (!nmCompat.areNotificationsEnabled()) return false
    val nm = context.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
    val channel = nm?.getNotificationChannel(com.tonio.libre2clock.service.GlucoseForegroundService.ALERT_CHANNEL_ID)
    return channel == null || channel.importance != android.app.NotificationManager.IMPORTANCE_NONE
}

private fun openNotificationSettings(context: android.content.Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = "package:${context.packageName}".toUri()
            }
            context.startActivity(fallback)
        } catch (_: Exception) {
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onNavigateToSettings: () -> Unit,
    onNavigateToStrategy: () -> Unit,
    onNavigateToCapillary: () -> Unit,
    onNavigateToSensorLogs: () -> Unit,
    onNavigateToInsulinHub: () -> Unit,
    onNavigateToReports: () -> Unit,
    onNavigateToEventLog: () -> Unit,
    onAddDose: (InsulinDose) -> Unit
) {
    val currentGlucose by viewModel.currentGlucose.collectAsStateWithLifecycle()
    val sensorStatus by viewModel.sensorStatus.collectAsStateWithLifecycle()
    val graphData by viewModel.graphData.collectAsStateWithLifecycle()
    val insulinDoses by viewModel.insulinDoses.collectAsStateWithLifecycle()
    val manualTdi by viewModel.manualTdi.collectAsStateWithLifecycle()
    val manualIsf by viewModel.manualIsf.collectAsStateWithLifecycle()
    val isfRuleConstant by viewModel.isfRuleConstant.collectAsStateWithLifecycle()
    val tdiCalculationDays by viewModel.tdiCalculationDays.collectAsStateWithLifecycle()
    val rapidDuration by viewModel.rapidDurationMinutes.collectAsStateWithLifecycle()
    val slowDuration by viewModel.slowDurationMinutes.collectAsStateWithLifecycle()
    val isDemoMode by viewModel.isDemoMode.collectAsStateWithLifecycle()
    val isHistoryRefreshing by viewModel.isHistoryRefreshing.collectAsStateWithLifecycle()
    val dashboardMetrics by viewModel.dashboardMetrics.collectAsStateWithLifecycle()
    val graphWindowDays by viewModel.graphWindowDays.collectAsStateWithLifecycle()
    val currentSensorError by viewModel.currentSensorError.collectAsStateWithLifecycle()
    val recentCompressionLows by viewModel.recentCompressionLows.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val icRuleConstant by viewModel.icRuleConstant.collectAsStateWithLifecycle()
    val targetGlucose by viewModel.targetGlucose.collectAsStateWithLifecycle()
    val targetGlucoseLow by viewModel.targetGlucoseLow.collectAsStateWithLifecycle()
    val targetGlucoseHigh by viewModel.targetGlucoseHigh.collectAsStateWithLifecycle()
    val bolusTimeProfiles by viewModel.bolusTimeProfiles.collectAsStateWithLifecycle()
    val alarmSnoozeUntilMs by viewModel.alarmSnoozeUntilMs.collectAsStateWithLifecycle()
    val hypo15RuleEndsAtMs by viewModel.hypo15RuleEndsAtMs.collectAsStateWithLifecycle()
    val lowGlucoseThreshold by viewModel.lowGlucoseThreshold.collectAsStateWithLifecycle()
    val glucoseUnit by viewModel.glucoseUnit.collectAsStateWithLifecycle()
    val deductIobForBolus by viewModel.deductIobForBolus.collectAsStateWithLifecycle()
    val predictedPoints by viewModel.predictedGlucose.collectAsStateWithLifecycle()
    val isBatteryOptimized by viewModel.isBatteryOptimized.collectAsStateWithLifecycle()

    val isFollowerMode by viewModel.isFollowerMode.collectAsStateWithLifecycle()
    val followedPatients by viewModel.followedPatients.collectAsStateWithLifecycle()
    val activeFollowedPatientUid by viewModel.activeFollowedPatientUid.collectAsStateWithLifecycle()
    val followersList by viewModel.followersList.collectAsStateWithLifecycle()
    val appUpdateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
    var showShareDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var updateBannerDismissed by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.checkBatteryOptimization()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val screenEnterAtMs = remember { System.currentTimeMillis() }
    var enterTimingRecorded by remember { mutableStateOf(false) }
    
    LaunchedEffect(graphData, dashboardMetrics) {
        if (!enterTimingRecorded && graphData.isNotEmpty()) {
            enterTimingRecorded = true
            com.tonio.libre2clock.util.SectionPerfTelemetry.record(
                section = "dashboard_screen_enter",
                durationMs = System.currentTimeMillis() - screenEnterAtMs,
                cacheHit = true
            )
        }
    }

    var showCapillaryDialog by remember { mutableStateOf(false) }
    var capillaryValueText by remember { mutableStateOf("") }
    var capillaryDate by remember { mutableStateOf(LocalDate.now()) }
    var capillaryHour by remember { mutableStateOf("") }
    var capillaryMinute by remember { mutableStateOf("") }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (isFollowerMode) {
                                    stringResource(R.string.drawer_header_follower)
                                } else {
                                    stringResource(R.string.drawer_header_patient)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                com.tonio.libre2clock.data.model.GlucoseUnit.entries.forEach { unit ->
                                    val isSelected = glucoseUnit == unit
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = { viewModel.updateGlucoseUnit(unit) },
                                        leadingIcon = if (isSelected) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        label = {
                                            Text(
                                                text = com.tonio.libre2clock.util.GlucoseUnitConverter.unitLabel(unit),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        modifier = Modifier.height(32.dp)
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                    Text(
                        text = stringResource(R.string.drawer_section_daily),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.menu_insulin_hub)) },
                        selected = false,
                        onClick = { scope.launch { drawerState.close() }; onNavigateToInsulinHub() },
                        icon = { Icon(Icons.Default.Favorite, contentDescription = null) },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.menu_capillary)) },
                        selected = false,
                        onClick = { scope.launch { drawerState.close() }; onNavigateToCapillary() },
                        icon = { Icon(Icons.Filled.WaterDrop, contentDescription = null) },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.menu_sensor_logs)) },
                        selected = false,
                        onClick = { scope.launch { drawerState.close() }; onNavigateToSensorLogs() },
                        icon = { Icon(Icons.Filled.Speed, contentDescription = null) },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                    Text(
                        text = stringResource(R.string.drawer_section_analysis),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.menu_reports)) },
                        selected = false,
                        onClick = { scope.launch { drawerState.close() }; onNavigateToReports() },
                        icon = { Icon(Icons.Filled.PictureAsPdf, contentDescription = null) },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.menu_strategies)) },
                        selected = false,
                        onClick = { scope.launch { drawerState.close() }; onNavigateToStrategy() },
                        icon = { Icon(Icons.Filled.TrendingUp, contentDescription = null) },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.event_log_title)) },
                        selected = false,
                        onClick = { scope.launch { drawerState.close() }; onNavigateToEventLog() },
                        icon = { Icon(Icons.Filled.History, contentDescription = null) },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                    Text(
                        text = stringResource(R.string.drawer_section_sharing),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.share_drawer_menu)) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            showShareDialog = true
                        },
                        icon = { Icon(Icons.Default.Share, contentDescription = null) },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )

                    if (isFollowerMode && followedPatients.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        Text(
                            text = stringResource(R.string.share_followed_patients_header),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                        followedPatients.forEach { patient ->
                            val isSelected = patient.patientUid == activeFollowedPatientUid
                            NavigationDrawerItem(
                                label = {
                                    Text(
                                        text = if (isSelected) "🟢 ${patient.label}" else patient.label,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                selected = isSelected,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    viewModel.selectActiveFollowedPatient(patient.patientUid)
                                },
                                icon = { Icon(Icons.Default.Person, contentDescription = null) },
                                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                            )
                        }
                        NavigationDrawerItem(
                            label = { Text(stringResource(R.string.share_add_patient)) },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                showShareDialog = true
                            },
                            icon = { Icon(Icons.Default.Add, contentDescription = null) },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                        )
                        NavigationDrawerItem(
                            label = { Text(stringResource(R.string.share_exit_follower_mode)) },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                viewModel.switchRoleToPatient()
                            },
                            icon = { Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null) },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.menu_settings)) },
                        selected = false,
                        onClick = { scope.launch { drawerState.close() }; onNavigateToSettings() },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.dashboard_title)) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Menu")
                        }
                    },
                    actions = {
                        if (!isFollowerMode) {
                            IconButton(onClick = {
                                capillaryValueText = ""
                                val now = LocalTime.now()
                                capillaryDate = LocalDate.now()
                                capillaryHour = now.hour.toString().padStart(2, '0')
                                capillaryMinute = now.minute.toString().padStart(2, '0')
                                showCapillaryDialog = true
                            }) {
                                Icon(
                                    imageVector = Icons.Filled.WaterDrop,
                                    contentDescription = stringResource(R.string.add_capillary_reading),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(onClick = viewModel::refresh) {
                            Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = true,
                        onClick = {},
                        icon = { Icon(Icons.Default.Home, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_dashboard)) }
                    )
                    NavigationBarItem(
                        selected = false,
                        onClick = onNavigateToInsulinHub,
                        icon = { Icon(Icons.Default.Favorite, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_insulin)) }
                    )
                    NavigationBarItem(
                        selected = false,
                        onClick = onNavigateToCapillary,
                        icon = { Icon(Icons.Filled.WaterDrop, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_capillary)) }
                    )
                    NavigationBarItem(
                        selected = false,
                        onClick = onNavigateToReports,
                        icon = { Icon(Icons.Filled.PictureAsPdf, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_reports)) }
                    )
                }
            }
        ) { innerPadding ->
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (isFollowerMode) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PatientSelectorDropdown(
                                    followedPatients = followedPatients,
                                    activePatientUid = activeFollowedPatientUid,
                                    onSelectPatient = viewModel::selectActiveFollowedPatient
                                )
                                Surface(
                                    shape = MaterialTheme.shapes.extraSmall,
                                    color = MaterialTheme.colorScheme.primary
                                ) {
                                    Text(
                                        "Solo Lectura",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                if (!areAlarmsDeliverable(context)) {
                    item(key = "notifications_disabled_warning") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            onClick = { openNotificationSettings(context) }
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.notifications_disabled_warning_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = stringResource(R.string.notifications_disabled_warning_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }
                }
                if (isBatteryOptimized) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            onClick = {
                                openBatteryOptimizationSettings(context)
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.battery_optimization_warning_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = stringResource(R.string.battery_optimization_warning_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }
                }
                val updateVersionBanner = when (val st = appUpdateState) {
                    is com.tonio.libre2clock.util.AppUpdateState.UpdateAvailable -> st.release.versionName
                    is com.tonio.libre2clock.util.AppUpdateState.Downloading -> st.release.versionName
                    is com.tonio.libre2clock.util.AppUpdateState.ReadyToInstall -> st.release.versionName
                    else -> null
                }
                if (updateVersionBanner != null && !updateBannerDismissed) {
                    item(key = "app_update_banner") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                            onClick = { showUpdateDialog = true }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.update_banner_title, updateVersionBanner),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.update_banner_desc,
                                            com.tonio.libre2clock.BuildConfig.VERSION_NAME
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                TextButton(onClick = { showUpdateDialog = true }) {
                                    Text(stringResource(R.string.update_banner_action))
                                }
                                IconButton(onClick = { updateBannerDismissed = true }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                    }
                }
                // Asistente Regla 15/15 y estado Snooze de alarmas
                item(key = "hypo15_and_snooze") {
                    var timerNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
                    val isHypo15Active = hypo15RuleEndsAtMs != null && hypo15RuleEndsAtMs!! > timerNowMs
                    val isSnoozeActive = alarmSnoozeUntilMs != null && alarmSnoozeUntilMs!! > timerNowMs
                    val currentVal = currentGlucose?.let { if (it.calibratedValue > 0) it.calibratedValue else it.value } ?: 0
                    val isCurrentlyLow = currentVal in 1 until lowGlucoseThreshold

                    LaunchedEffect(hypo15RuleEndsAtMs, alarmSnoozeUntilMs) {
                        while (true) {
                            val now = System.currentTimeMillis()
                            timerNowMs = now
                            val active15 = hypo15RuleEndsAtMs?.let { it > now } == true
                            val activeSnooze = alarmSnoozeUntilMs?.let { it > now } == true
                            if (!active15 && !activeSnooze) break
                            delay(if (active15) 1000L else 15_000L)
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isHypo15Active) {
                            val remainingSec = com.tonio.libre2clock.util.AlertSnoozeHelper.getRemainingSeconds(timerNowMs, hypo15RuleEndsAtMs)
                            val mins = (remainingSec / 60).toInt()
                            val secs = (remainingSec % 60).toInt()
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.hypo_15_card_title),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = stringResource(R.string.hypo_15_card_countdown, mins, secs),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    TextButton(onClick = viewModel::cancelHypo15Rule) {
                                        Text(stringResource(R.string.emergency_btn_cancel))
                                    }
                                }
                            }
                        } else if (isCurrentlyLow) {
                            Button(
                                onClick = viewModel::startHypo15Rule,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text(stringResource(R.string.hypo_15_start_button))
                            }
                        }

                        if (isSnoozeActive) {
                            val untilTimeStr = remember(alarmSnoozeUntilMs) {
                                val inst = Instant.ofEpochMilli(alarmSnoozeUntilMs ?: 0L)
                                DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()).format(inst)
                            }
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = stringResource(R.string.alarm_snoozed_banner, untilTimeStr),
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = viewModel::clearSnooze) {
                                        Text(stringResource(R.string.alarm_resume_button))
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                GlucoseCard(
                    measurement = currentGlucose,
                    metrics = dashboardMetrics,
                    targetLow = targetGlucoseLow,
                    targetHigh = targetGlucoseHigh,
                    glucoseUnit = glucoseUnit,
                    onTapGlucoseCard = { viewModel.speakCurrentGlucoseIfTapEnabled() }
                )
            }
                item {
                    SensorHealthCard(
                        status = sensorStatus,
                        errorSummary = currentSensorError,
                        compressionLows = recentCompressionLows,
                        isRefreshing = isRefreshing,
                        isDemoMode = isDemoMode,
                        glucoseUnit = glucoseUnit,
                        onRefresh = viewModel::refresh
                    )
                }
                item {
                    InsulinHealthCard(
                        doses = insulinDoses,
                        onAddDose = onAddDose,
                        onNavigateToHub = onNavigateToInsulinHub,
                        manualTdi = manualTdi,
                        manualIsf = manualIsf,
                        isfRuleConstant = isfRuleConstant,
                        icRuleConstant = icRuleConstant,
                        targetGlucose = targetGlucose,
                        currentGlucose = currentGlucose,
                        glucoseUnit = glucoseUnit,
                        rapidDuration = rapidDuration,
                        slowDuration = slowDuration,
                        deductIobForBolus = deductIobForBolus,
                        onDeductIobChange = viewModel::updateDeductIobForBolus,
                        fallbackGlucose = graphData.lastOrNull(),
                        tdiCalculationDays = tdiCalculationDays,
                        bolusTimeProfiles = bolusTimeProfiles
                    )
                }
                item {
                    DashboardSlidesCard(
                        metrics = dashboardMetrics,
                        isRefreshing = isHistoryRefreshing,
                        onRefresh = viewModel::refreshHistoryWindow
                    )
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = stringResource(R.string.trend_graph), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        var showGraphMenu by remember { mutableStateOf(false) }
                        Box {
                            TextButton(
                                onClick = { showGraphMenu = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text(
                                    text = "${graphWindowDays}d",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            DropdownMenu(expanded = showGraphMenu, onDismissRequest = { showGraphMenu = false }) {
                                listOf(1, 2, 7, 14, 30, 90).forEach { days ->
                                    DropdownMenuItem(
                                        text = { Text(pluralStringResource(R.plurals.days_format, days, days)) },
                                        onClick = { viewModel.setGraphWindow(days); showGraphMenu = false }
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    InteractiveTrendGraph(
                        measurements = graphData,
                        predictedPoints = predictedPoints,
                        targetLow = targetGlucoseLow,
                        targetHigh = targetGlucoseHigh,
                        glucoseUnit = glucoseUnit,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            }
        }
    }

    if (showCapillaryDialog) {
        var associatedSensorReading by remember { mutableStateOf<GlucoseMeasurement?>(null) }
        LaunchedEffect(capillaryDate, capillaryHour, capillaryMinute, showCapillaryDialog) {
            if (showCapillaryDialog) {
                val h = capillaryHour.toIntOrNull() ?: 0
                val m = capillaryMinute.toIntOrNull() ?: 0
                associatedSensorReading = viewModel.getSensorReadingForTime(capillaryDate, h, m)
            }
        }

        AlertDialog(
            onDismissRequest = { showCapillaryDialog = false },
            title = { Text(stringResource(R.string.save_capillary_reading)) },
            text = {
                val uLabel = com.tonio.libre2clock.util.GlucoseUnitConverter.unitLabel(glucoseUnit)
                Column {
                    OutlinedTextField(
                        value = capillaryValueText,
                        onValueChange = { capillaryValueText = it },
                        label = { Text("${stringResource(R.string.capillary_value_label)} ($uLabel)") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    DateHourMinuteInput(
                        date = capillaryDate,
                        onDateChange = { capillaryDate = it },
                        hour = capillaryHour,
                        onHourChange = { capillaryHour = it },
                        minute = capillaryMinute,
                        onMinuteChange = { capillaryMinute = it },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    val sensorMeasurement = associatedSensorReading ?: currentGlucose
                    val sensorValue = sensorMeasurement?.value
                    OutlinedTextField(
                        value = sensorValue?.let {
                            "${com.tonio.libre2clock.util.GlucoseUnitConverter.formatValue(it, glucoseUnit)} $uLabel"
                        } ?: stringResource(R.string.no_sensor_data),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.capillary_current_sensor)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val rawNum = capillaryValueText.replace(',', '.').toDoubleOrNull() ?: return@TextButton
                    val value = if (glucoseUnit == com.tonio.libre2clock.data.model.GlucoseUnit.MMOL_L) {
                        com.tonio.libre2clock.util.GlucoseUnitConverter.mmolToMgDl(rawNum)
                    } else {
                        rawNum.roundToInt()
                    }
                    if (value <= 0) return@TextButton
                    val sensorMeasurement = associatedSensorReading ?: currentGlucose
                    val sensorValue = sensorMeasurement?.value
                    val delta = sensorValue?.let { value - it }
                    val hour = capillaryHour.toIntOrNull() ?: 0
                    val minute = capillaryMinute.toIntOrNull() ?: 0
                    val timestamp = String.format(
                        Locale.US,
                        "%s %02d:%02d",
                        capillaryDate.format(DateTimeFormatter.ISO_LOCAL_DATE),
                        hour,
                        minute
                    )
                    viewModel.addCapillaryReading(
                        CapillaryMeasurement(
                            value = value,
                            timestamp = timestamp,
                            sensorValue = sensorValue,
                            delta = delta
                        )
                    )
                    showCapillaryDialog = false
                }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCapillaryDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    if (showShareDialog) {
        ShareDialog(
            onDismissRequest = { showShareDialog = false },
            followersList = followersList,
            followedPatients = followedPatients,
            activePatientUid = activeFollowedPatientUid,
            onGenerateInvite = viewModel::generateShareInvite,
            onRedeemInvite = viewModel::redeemShareInvite,
            onRevokeFollower = viewModel::revokeFollower,
            onSelectPatient = viewModel::selectActiveFollowedPatient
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

@Composable
fun InsulinHealthCard(
    doses: List<InsulinDose>,
    onAddDose: (InsulinDose) -> Unit,
    onNavigateToHub: () -> Unit,
    manualTdi: Double?,
    manualIsf: Double?,
    isfRuleConstant: Int,
    icRuleConstant: Int,
    targetGlucose: Int,
    currentGlucose: GlucoseMeasurement?,
    rapidDuration: Int = 240,
    slowDuration: Int = 1440,
    deductIobForBolus: Boolean = false,
    onDeductIobChange: ((Boolean) -> Unit)? = null,
    fallbackGlucose: GlucoseMeasurement? = null,
    tdiCalculationDays: Int = 30,
    bolusTimeProfiles: List<BolusTimeProfile> = emptyList(),
    glucoseUnit: com.tonio.libre2clock.data.model.GlucoseUnit = com.tonio.libre2clock.data.model.GlucoseUnit.MG_DL
) {
    val pagerState = rememberPagerState(pageCount = { 3 })
    val today = LocalDate.now()
    val yesterday = today.minusDays(1)

    var nowTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(60_000)
            nowTick = System.currentTimeMillis()
        }
    }

    val totalToday = remember(doses, today) { InsulinProcessor.calculateDailyTotal(doses, today) }
    val todayRapid = remember(doses, today) { InsulinProcessor.calculateDailyTotal(doses, today, InsulinType.RAPID) }
    val todaySlow = remember(doses, today) { InsulinProcessor.calculateDailyTotal(doses, today, InsulinType.SLOW) }

    val calculatedTdi = remember(doses, tdiCalculationDays) { InsulinProcessor.calculateAverageDaily(doses, tdiCalculationDays) }
    val tdi = manualTdi ?: calculatedTdi
    val resolvedBolusParams = remember(tdi, icRuleConstant, isfRuleConstant, manualIsf, targetGlucose, bolusTimeProfiles, nowTick) {
        InsulinProcessor.resolveBolusParams(
            tdi = tdi,
            icConstant = icRuleConstant,
            isfConstant = isfRuleConstant,
            manualIsf = manualIsf,
            defaultTargetGlucose = targetGlucose,
            profiles = bolusTimeProfiles
        )
    }
    val currentIsf = resolvedBolusParams.isf
    val effectiveTargetGlucose = resolvedBolusParams.targetGlucose
    val effectiveIcRatioOverride = resolvedBolusParams.icRatio.takeIf { it > 0.0 }

    val formattedIsf = remember(currentIsf, glucoseUnit) {
        if (currentIsf > 0.0) {
            if (glucoseUnit == com.tonio.libre2clock.data.model.GlucoseUnit.MMOL_L) {
                com.tonio.libre2clock.util.GlucoseUnitConverter.formatDouble(currentIsf, glucoseUnit, 1, 0)
            } else if (currentIsf % 1.0 == 0.0) {
                String.format(Locale.US, "%.0f", currentIsf)
            } else {
                String.format(Locale.US, "%.1f", currentIsf)
            }
        } else {
            "--"
        }
    }

    val yesterdaySplit = remember(doses) { InsulinProcessor.calculateDailyTotalSplit(doses, yesterday) }
    
    val rapidDoses = remember(doses) { doses.filter { it.type == InsulinType.RAPID } }
    val slowDoses = remember(doses) { doses.filter { it.type == InsulinType.SLOW } }
    
    val totalIOB = remember(doses, nowTick) { InsulinProcessor.calculateTotalIOB(doses) }
    val rapidIOB = remember(rapidDoses, nowTick) { InsulinProcessor.calculateTotalIOB(rapidDoses) }
    val slowIOB = remember(slowDoses, nowTick) { InsulinProcessor.calculateTotalIOB(slowDoses) }

    val effectiveGlucose = remember(currentGlucose, fallbackGlucose) {
        currentGlucose?.takeIf { (if (it.value > 0) it.value else (if (it.valueInMgPerDl > 0) it.valueInMgPerDl else it.calibratedValue)) > 0 }
            ?: fallbackGlucose?.takeIf { (if (it.value > 0) it.value else (if (it.valueInMgPerDl > 0) it.valueInMgPerDl else it.calibratedValue)) > 0 }
    }

    val predictedGlucoseText = remember(effectiveGlucose, rapidIOB, currentIsf, glucoseUnit) {
        val rawVal = effectiveGlucose?.let {
            if (it.value > 0) it.value
            else if (it.valueInMgPerDl > 0) it.valueInMgPerDl
            else it.calibratedValue
        } ?: 0

        val calVal = effectiveGlucose?.let {
            if (it.calibratedValue > 0) it.calibratedValue else rawVal
        } ?: rawVal

        if (rawVal > 0 && currentIsf > 0.0) {
            val drop = rapidIOB * currentIsf
            val predRaw = maxOf(0, (rawVal - drop).roundToInt())
            val predCal = maxOf(0, (calVal - drop).roundToInt())
            if (glucoseUnit == com.tonio.libre2clock.data.model.GlucoseUnit.MMOL_L) {
                com.tonio.libre2clock.util.GlucoseUnitConverter.formatDualValue(predRaw, predCal, glucoseUnit)
            } else {
                GlucoseProcessor.formatPredictedDualValue((rawVal - drop).roundToInt(), (calVal - drop).roundToInt())
            }
        } else {
            "--"
        }
    }
    
    val weekAvg = remember(doses) { InsulinProcessor.calculateAverageDailySplit(doses, 7) }
    val twoWeeksAvg = remember(doses) { InsulinProcessor.calculateAverageDailySplit(doses, 14) }
    val monthAvg = remember(doses) { InsulinProcessor.calculateAverageDailySplit(doses, 30) }
    val threeMonthsAvg = remember(doses) { InsulinProcessor.calculateAverageDailySplit(doses, 90) }

    val yesterdayIsf = remember(yesterdaySplit, isfRuleConstant, manualIsf) {
        InsulinProcessor.calculateISF(yesterdaySplit.total, isfRuleConstant, manualIsf)
    }
    val weekIsf = remember(weekAvg, isfRuleConstant, manualIsf) {
        InsulinProcessor.calculateISF(weekAvg.total, isfRuleConstant, manualIsf)
    }
    val twoWeeksIsf = remember(twoWeeksAvg, isfRuleConstant, manualIsf) {
        InsulinProcessor.calculateISF(twoWeeksAvg.total, isfRuleConstant, manualIsf)
    }
    val monthIsf = remember(monthAvg, isfRuleConstant, manualIsf) {
        InsulinProcessor.calculateISF(monthAvg.total, isfRuleConstant, manualIsf)
    }
    val threeMonthsIsf = remember(threeMonthsAvg, isfRuleConstant, manualIsf) {
        InsulinProcessor.calculateISF(threeMonthsAvg.total, isfRuleConstant, manualIsf)
    }

    val formatFsVal = { fs: Double ->
        if (fs > 0.0) {
            if (fs % 1.0 == 0.0) String.format(Locale.US, "%.0f", fs) else String.format(Locale.US, "%.2f", fs)
        } else "--"
    }

    var isBasalExpiringSoon by remember { mutableStateOf(false) }
    LaunchedEffect(doses) {
        isBasalExpiringSoon = withContext(Dispatchers.Default) {
            InsulinProcessor.isBasalExpiringSoon(doses)
        }
    }

    val (suggestedUnitsRaw, suggestedUnitsCal) = remember(currentGlucose, tdi, currentIsf, effectiveTargetGlucose, effectiveIcRatioOverride, isBasalExpiringSoon, rapidIOB, deductIobForBolus) {
        val freshGlucose = currentGlucose?.takeIf { !GlucoseProcessor.isMeasurementStale(it) }
        val rawG = freshGlucose?.let { if (it.value > 0) it.value else (if (it.valueInMgPerDl > 0) it.valueInMgPerDl else null) }
        val calG = freshGlucose?.let { if (it.calibratedValue > 0) it.calibratedValue else rawG }

        val rawUnits = rawG?.let {
            InsulinProcessor.getSuggestedBolusDetailed(
                carbs = 0.0,
                currentGlucose = it,
                targetGlucose = effectiveTargetGlucose,
                tdi = tdi,
                icConstant = icRuleConstant,
                isf = currentIsf,
                isBasalExpiringSoon = isBasalExpiringSoon,
                iob = rapidIOB,
                deductIob = deductIobForBolus,
                icRatioOverride = effectiveIcRatioOverride
            ).takeIf { b -> b.hasValidParams }?.total
        }
        val calUnits = calG?.let {
            InsulinProcessor.getSuggestedBolusDetailed(
                carbs = 0.0,
                currentGlucose = it,
                targetGlucose = effectiveTargetGlucose,
                tdi = tdi,
                icConstant = icRuleConstant,
                isf = currentIsf,
                isBasalExpiringSoon = isBasalExpiringSoon,
                iob = rapidIOB,
                deductIob = deductIobForBolus,
                icRatioOverride = effectiveIcRatioOverride
            ).takeIf { b -> b.hasValidParams }?.total
        }
        rawUnits to calUnits
    }

    var showAddDialog by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(text = stringResource(R.string.insulin_info), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = stringResource(R.string.insulin_header_breakdown, totalToday, todayRapid, todaySlow, formattedIsf),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Row {
                    IconButton(onClick = onNavigateToHub) {
                        Icon(Icons.Default.History, contentDescription = "Hub", tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
                    }
                    IconButton(onClick = { showAddDialog = true }) {
                        Icon(Icons.Default.AddCircle, contentDescription = "Add Dose", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(12.dp))

            HorizontalPager(state = pagerState, modifier = Modifier.height(85.dp)) { page ->
                when (page) {
                    0 -> Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = predictedGlucoseText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(text = stringResource(R.string.insulin_active_rapid), style = MaterialTheme.typography.labelSmall)
                            Text(text = String.format(Locale.US, "%.2f U", rapidIOB), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        VerticalDivider(modifier = Modifier.height(40.dp).padding(horizontal = 8.dp))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = stringResource(R.string.insulin_active_slow), style = MaterialTheme.typography.labelSmall)
                            Text(text = String.format(Locale.US, "%.2f U", slowIOB), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        }
                        VerticalDivider(modifier = Modifier.height(40.dp).padding(horizontal = 8.dp))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = stringResource(R.string.total_iob), style = MaterialTheme.typography.labelSmall)
                            Text(text = String.format(Locale.US, "%.2f U", totalIOB), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = stringResource(R.string.dash_fs_label, formattedIsf) + if (manualIsf != null) " (M)" else " (C)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    1 -> Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = String.format(Locale.US, "%.1f U", yesterdaySplit.total), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(text = String.format(Locale.US, "%.1fR/%.1fS", yesterdaySplit.rapid, yesterdaySplit.slow), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
                            Text(text = stringResource(R.string.insulin_yesterday), style = MaterialTheme.typography.labelSmall)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = String.format(Locale.US, "%.1f U", weekAvg.total), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(text = String.format(Locale.US, "%.1fR/%.1fS", weekAvg.rapid, weekAvg.slow), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
                            Text(text = stringResource(R.string.insulin_7d_avg), style = MaterialTheme.typography.labelSmall)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = String.format(Locale.US, "%.1f U", monthAvg.total), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(text = String.format(Locale.US, "%.1fR/%.1fS", monthAvg.rapid, monthAvg.slow), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
                            Text(text = stringResource(R.string.insulin_30d_avg), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    2 -> Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.dash_fs_history_title),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(text = formatFsVal(yesterdayIsf), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(text = stringResource(R.string.dash_fs_yesterday), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(text = formatFsVal(weekIsf), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(text = stringResource(R.string.dash_fs_7d), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(text = formatFsVal(twoWeeksIsf), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(text = stringResource(R.string.dash_fs_14d), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(text = formatFsVal(monthIsf), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(text = stringResource(R.string.dash_fs_30d), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(text = formatFsVal(threeMonthsIsf), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(text = stringResource(R.string.dash_fs_90d), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            
            Row(Modifier.fillMaxWidth().height(12.dp), horizontalArrangement = Arrangement.Center) {
                repeat(3) { iteration ->
                    val color = if (pagerState.currentPage == iteration) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    Box(
                        modifier = Modifier
                            .padding(2.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(color)
                            .size(6.dp)
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        InsulinDoseDialog(
            rapidDuration = rapidDuration,
            slowDuration = slowDuration,
            suggestedUnits = suggestedUnitsRaw,
            suggestedUnitsCal = suggestedUnitsCal,
            isf = currentIsf,
            tdi = tdi,
            icConstant = icRuleConstant,
            targetGlucose = effectiveTargetGlucose,
            icRatioOverride = effectiveIcRatioOverride,
            currentGlucose = currentGlucose,
            isBasalExpiringSoon = isBasalExpiringSoon,
            rapidIOB = rapidIOB,
            deductIobForBolus = deductIobForBolus,
            onDeductIobChange = onDeductIobChange,
            glucoseUnit = glucoseUnit,
            onDismiss = { showAddDialog = false },
            onConfirm = { dose ->
                try {
                    onAddDose(dose)
                } catch (_: Exception) {
                }
                showAddDialog = false
            }
        )
    }
}

@Composable
fun SensorHealthCard(
    status: SensorStatus?,
    errorSummary: SensorErrorSummary?,
    compressionLows: List<CompressionLowEvent> = emptyList(),
    isRefreshing: Boolean,
    isDemoMode: Boolean,
    glucoseUnit: com.tonio.libre2clock.data.model.GlucoseUnit = com.tonio.libre2clock.data.model.GlucoseUnit.MG_DL,
    onRefresh: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isDemoMode) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.sensor_health),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isDemoMode) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    if (isDemoMode) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(color = MaterialTheme.colorScheme.error, shape = RoundedCornerShape(4.dp)) {
                            Text(
                                text = stringResource(R.string.demo_mode),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onError,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                
                Row {
                    IconButton(onClick = onRefresh, modifier = Modifier.size(24.dp), enabled = !isRefreshing) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = if (isDemoMode) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.refresh),
                                modifier = Modifier.size(18.dp),
                                tint = if (isDemoMode) MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                            )
                        }
                    }
                    if (status != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        val copySensorInfoMsg = stringResource(R.string.copy_sensor_info)
                        IconButton(
                            onClick = {
                                val text = buildString {
                                    append("Sensor SN: ").appendLine(status.serialNumber)
                                    appendLine(status.startDate)
                                    appendLine(status.expiryDate)
                                    append("Remaining: ").append(status.daysRemaining)
                                }
                                scope.launch {
                                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Sensor Info", text)))
                                }
                                Toast.makeText(context, copySensorInfoMsg, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "Copy sensor info",
                                modifier = Modifier.size(18.dp),
                                tint = if (isDemoMode) MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (status != null) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = status.daysRemaining,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isDemoMode) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = status.startDate,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isDemoMode) MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f),
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "SN: ${status.serialNumber}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isDemoMode) MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.5f),
                            textAlign = TextAlign.End
                        )
                    }
                    Text(
                        text = status.expiryDate,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isDemoMode) MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                    )

                    if (errorSummary != null) {
                        var showMardHelp by remember { mutableStateOf(false) }
                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 4.dp),
                            color = (if (isDemoMode) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer).copy(alpha = 0.2f)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showMardHelp = true }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.sensor_error_summary_row,
                                    errorSummary.samples,
                                    errorSummary.mardPct,
                                    errorSummary.avgSignedDeviationPct
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isDemoMode) MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.9f) else MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f),
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = stringResource(R.string.sensor_mard_bias_help_title),
                                modifier = Modifier.size(14.dp),
                                tint = (if (isDemoMode) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer).copy(alpha = 0.7f)
                            )
                        }
                        if (showMardHelp) {
                            com.tonio.libre2clock.ui.components.SensorQualityHelpDialog(
                                onDismiss = { showMardHelp = false }
                            )
                        }
                        if (errorSummary.samples >= 2) {
                            val qualityRes = when (errorSummary.qualityTier) {
                                SensorQualityTier.EXCELLENT -> R.string.sensor_quality_excellent
                                SensorQualityTier.ACCEPTABLE -> R.string.sensor_quality_acceptable
                                SensorQualityTier.DEGRADED -> R.string.sensor_quality_degraded
                            }
                            Text(
                                text = stringResource(qualityRes),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (errorSummary.qualityTier == SensorQualityTier.DEGRADED) {
                                    MaterialTheme.colorScheme.error
                                } else if (isDemoMode) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    if (compressionLows.isNotEmpty()) {
                        val latestNadir = compressionLows.last().nadirMgDl
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (glucoseUnit == com.tonio.libre2clock.data.model.GlucoseUnit.MG_DL) {
                                stringResource(R.string.sensor_compression_low_alert, compressionLows.size, latestNadir)
                            } else {
                                "⚠ ${compressionLows.size} (${com.tonio.libre2clock.util.GlucoseUnitConverter.formatValue(latestNadir, glucoseUnit)} ${com.tonio.libre2clock.util.GlucoseUnitConverter.unitLabel(glucoseUnit)})"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.no_sensor_data),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isDemoMode) MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                )
            }
        }
    }
}

private enum class GlucoseRangeCategory { LOW, IN_RANGE, HIGH }

@Composable
private fun GlucoseCard(
    measurement: GlucoseMeasurement?,
    metrics: DashboardMetrics,
    targetLow: Int = 70,
    targetHigh: Int = 180,
    glucoseUnit: com.tonio.libre2clock.data.model.GlucoseUnit = com.tonio.libre2clock.data.model.GlucoseUnit.MG_DL,
    onTapGlucoseCard: () -> Unit = {}
) {
    val measurementInstant = remember(measurement) {
        measurement?.let { m -> TimestampParser.parseMeasurementInstant(m) }
    }
    
    var currentTime by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(60_000)
            currentTime = Instant.now()
        }
    }

    val isStale = measurementInstant?.let { instant ->
        java.time.Duration.between(instant, currentTime).toMinutes() > 15
    } ?: false

    val lastSyncText = remember(measurementInstant) {
        measurementInstant?.let { instant ->
            SyncDateFormatter.format(instant)
        } ?: "------ --:--:--"
    }

    val evalVal = measurement?.calibratedValue ?: measurement?.value ?: 100
    val category = remember(evalVal, targetLow, targetHigh) {
        when {
            evalVal < targetLow -> GlucoseRangeCategory.LOW
            evalVal > targetHigh -> GlucoseRangeCategory.HIGH
            else -> GlucoseRangeCategory.IN_RANGE
        }
    }

    val cardBgColor = when {
        isStale -> MaterialTheme.colorScheme.surfaceVariant
        category == GlucoseRangeCategory.LOW -> Color(0xFFC83B34) // Bright Red
        category == GlucoseRangeCategory.HIGH -> Color(0xFFE89940) // Bright Vivid Orange
        else -> Color(0xFF9DCA44) // Bright Light Green
    }

    val cardContentColor = when {
        isStale -> MaterialTheme.colorScheme.onSurfaceVariant
        category == GlucoseRangeCategory.IN_RANGE -> Color.Black // Black text on green
        else -> Color.White // White text on red and orange
    }

    Card(
        modifier = Modifier.fillMaxWidth().height(230.dp),
        colors = CardDefaults.cardColors(containerColor = cardBgColor),
        shape = RoundedCornerShape(20.dp),
        onClick = onTapGlucoseCard
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                CornerMetric(
                    title = stringResource(R.string.estimated_hba1c_90d),
                    primary = metrics.estimatedA1c.primary,
                    secondary = metrics.estimatedA1c.secondary,
                    contentColor = cardContentColor,
                    isStale = isStale,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                CornerMetric(
                    title = stringResource(R.string.avg_glucose),
                    primary = metrics.todayAvg.primary,
                    secondary = metrics.todayAvg.secondary,
                    contentColor = cardContentColor,
                    alignEnd = true,
                    isStale = isStale,
                    modifier = Modifier.weight(1f)
                )
            }

            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (measurement != null) {
                    if (isStale) {
                        Surface(
                            color = MaterialTheme.colorScheme.error,
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.padding(bottom = 6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.signal_lost_stale),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onError,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    } else {
                        val statusText = when (category) {
                            GlucoseRangeCategory.LOW -> "⚠️ " + stringResource(R.string.glucose_status_low)
                            GlucoseRangeCategory.HIGH -> "⚠️ " + stringResource(R.string.glucose_status_high)
                            GlucoseRangeCategory.IN_RANGE -> "" //"✓ " + stringResource(R.string.glucose_status_in_range)
                        }
                        Surface(
                            color = Color.Transparent, //cardContentColor.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.padding(bottom = 4.dp)
                        ) {
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = cardContentColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val displayValue = remember(measurement, glucoseUnit) {
                            val rawVal = measurement.value
                            if (rawVal < 40) "LO"
                            else if (rawVal > 500) "HI"
                            else com.tonio.libre2clock.util.GlucoseUnitConverter.formatDualValue(measurement.value, measurement.calibratedValue, glucoseUnit)
                        }
                        
                        AnimatedContent(
                            targetState = displayValue,
                            transitionSpec = {
                                if (targetState.substringBefore("(") > initialState.substringBefore("(")) {
                                    (slideInVertically { height -> height } + fadeIn()).togetherWith(slideOutVertically { height -> -height } + fadeOut())
                                } else {
                                    (slideInVertically { height -> -height } + fadeIn()).togetherWith(slideOutVertically { height -> height } + fadeOut())
                                }.using(SizeTransform(clip = false))
                            },
                            label = "glucose_animation"
                        ) { targetText ->
                            Text(
                                text = targetText,
                                style = MaterialTheme.typography.displayLarge.copy(
                                    fontSize = if (targetText.length > 7) 48.sp else if (targetText.length > 5) 56.sp else 72.sp,
                                    fontWeight = FontWeight.Black
                                ),
                                color = if (isStale) cardContentColor.copy(alpha = 0.5f) else cardContentColor
                            )
                        }
                        
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = com.tonio.libre2clock.util.GlucoseUnitConverter.unitLabel(glucoseUnit),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isStale) cardContentColor.copy(alpha = 0.5f) else cardContentColor
                            )
                            if (!isStale) TrendIcon(measurement.trendArrow, tint = cardContentColor)
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.last_sync, lastSyncText),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = (if (isStale) cardContentColor.copy(alpha = 0.5f) else cardContentColor).copy(alpha = 0.95f)
                    )
                } else {
                    CircularProgressIndicator(color = cardContentColor)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.fetching_data),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = cardContentColor
                    )
                }
            }
        }
    }
}

@Composable
private fun CornerMetric(
    title: String,
    primary: String,
    secondary: String,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = false,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    isStale: Boolean = false
) {
    val finalColor = if (isStale) MaterialTheme.colorScheme.onSurfaceVariant else contentColor

    Column(modifier = modifier, horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = finalColor.copy(alpha = 0.85f)
        )
        AnimatedContent(targetState = primary, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "corner_primary_anim") { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.Black),
                color = finalColor
            )
        }
        if (secondary.isNotEmpty()) {
            AnimatedContent(targetState = secondary, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "corner_secondary_anim") { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    color = finalColor.copy(alpha = 0.9f)
                )
            }
        }
    }
}

@Composable
private fun DashboardSlidesCard(
    metrics: DashboardMetrics,
    isRefreshing: Boolean,
    onRefresh: () -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { 5 })
    val pageTitle = when (pagerState.currentPage) {
        0 -> stringResource(R.string.avg_glucose)
        1 -> stringResource(R.string.avg_glucose_last_month)
        2 -> stringResource(R.string.hypos_last_month)
        3 -> stringResource(R.string.cv_variability_slide_title)
        else -> stringResource(R.string.tir_tbr_slide_title)
    }

    Card(
        modifier = Modifier.fillMaxWidth().wrapContentHeight(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().wrapContentHeight().padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = pageTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(5) { index ->
                            val active = index == pagerState.currentPage
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(
                                        color = if (active) ColorPagerActive else ColorPagerInactive,
                                        shape = RoundedCornerShape(50)
                                    )
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(onClick = onRefresh, enabled = !isRefreshing) {
                        if (isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(imageVector = Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh_historical_data))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth().wrapContentHeight()
            ) { page ->
                when (page) {
                    0 -> MetricsRow(
                        first = metrics.yesterdayAvg,
                        second = metrics.weekAvg,
                        third = metrics.monthAvg,
                        firstLabel = stringResource(R.string.yesterday),
                        secondLabel = stringResource(R.string.week),
                        thirdLabel = stringResource(R.string.month)
                    )
                    1 -> FourItemMetricsLayout(
                        first = metrics.breakfastMonthAvg,
                        second = metrics.lunchMonthAvg,
                        third = metrics.dinnerMonthAvg,
                        fourth = metrics.nightMonthAvg,
                        firstLabel = stringResource(R.string.breakfast),
                        secondLabel = stringResource(R.string.lunch),
                        thirdLabel = stringResource(R.string.dinner),
                        fourthLabel = stringResource(R.string.night)
                    )
                    2 -> FourItemHyposLayout(
                        first = metrics.breakfastHypos,
                        second = metrics.lunchHypos,
                        third = metrics.dinnerHypos,
                        fourth = metrics.nightHypos,
                        firstLabel = stringResource(R.string.breakfast),
                        secondLabel = stringResource(R.string.lunch),
                        thirdLabel = stringResource(R.string.dinner),
                        fourthLabel = stringResource(R.string.night)
                    )
                    3 -> FourItemMetricsLayout(
                        first = metrics.cv7d,
                        second = metrics.cv14d,
                        third = metrics.cv30d,
                        fourth = metrics.cv90d,
                        firstLabel = stringResource(R.string.period_7d),
                        secondLabel = stringResource(R.string.period_14d),
                        thirdLabel = stringResource(R.string.period_30d),
                        fourthLabel = stringResource(R.string.period_90d)
                    )
                    else -> TirTbrTarSlideLayout(
                        first = metrics.tirTbr7d,
                        second = metrics.tirTbr14d,
                        third = metrics.tirTbr30d,
                        fourth = metrics.tirTbr90d,
                        firstLabel = stringResource(R.string.period_7d),
                        secondLabel = stringResource(R.string.period_14d),
                        thirdLabel = stringResource(R.string.period_30d),
                        fourthLabel = stringResource(R.string.period_90d)
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricsRow(
    first: DisplayMetric,
    second: DisplayMetric,
    third: DisplayMetric,
    firstLabel: String,
    secondLabel: String,
    thirdLabel: String
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MetricCell(metric = first, label = firstLabel, modifier = Modifier.weight(1f))
        MetricCell(metric = second, label = secondLabel, modifier = Modifier.weight(1f))
        MetricCell(metric = third, label = thirdLabel, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun TirTbrTarSlideLayout(
    first: DisplayMetric, firstLabel: String,
    second: DisplayMetric, secondLabel: String,
    third: DisplayMetric, thirdLabel: String,
    fourth: DisplayMetric, fourthLabel: String
) {
    Column(modifier = Modifier.fillMaxWidth().wrapContentHeight().padding(vertical = 2.dp)) {
        // Clinical consensus target legend
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TargetLegendDot(color = ColorTirGreen, label = "TIR >70%")
            TargetLegendDot(color = ColorTbrRed, label = "TBR <5%")
            TargetLegendDot(color = ColorTarAmber, label = "TAR <25%")
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TirTbrTarCell(metric = first, label = firstLabel, modifier = Modifier.weight(1f))
            TirTbrTarCell(metric = second, label = secondLabel, modifier = Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TirTbrTarCell(metric = third, label = thirdLabel, modifier = Modifier.weight(1f))
            TirTbrTarCell(metric = fourth, label = fourthLabel, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun TargetLegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(RoundedCornerShape(50))
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
        )
    }
}

private fun parseTirTbrTar(text: String): Triple<Float, Float, Float>? {
    val nums = Regex("""(\d+(?:\.\d+)?)%""").findAll(text).mapNotNull { it.groupValues[1].toFloatOrNull() }.toList()
    return if (nums.size >= 3) Triple(nums[0], nums[1], nums[2]) else null
}

@Composable
private fun TirTbrTarCell(metric: DisplayMetric, label: String, modifier: Modifier = Modifier) {
    val rawTriple = remember(metric.primary) { parseTirTbrTar(metric.primary) }
    val calTriple = remember(metric.secondary) { parseTirTbrTar(metric.secondary) }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
            )
            Spacer(modifier = Modifier.height(5.dp))

            if (rawTriple != null) {
                val (tir, tbr, tar) = rawTriple
                val barTriple = calTriple ?: rawTriple
                val total = (barTriple.first + barTriple.second + barTriple.third).coerceAtLeast(1f)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                ) {
                    if (barTriple.second > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight((barTriple.second / total).coerceAtLeast(0.02f))
                                .background(ColorTbrRed)
                        )
                    }
                    if (barTriple.first > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight((barTriple.first / total).coerceAtLeast(0.02f))
                                .background(ColorTirGreen)
                        )
                    }
                    if (barTriple.third > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight((barTriple.third / total).coerceAtLeast(0.02f))
                                .background(ColorTarAmber)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${tir.roundToInt()}%",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Black),
                        color = ColorTirGreen
                    )
                    Text(
                        text = "${tbr.roundToInt()}%",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Black),
                        color = ColorTbrRed
                    )
                    Text(
                        text = "${tar.roundToInt()}%",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Black),
                        color = ColorTarAmber
                    )
                }

                if (calTriple != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Cal: ${calTriple.first.roundToInt()}% / ${calTriple.second.roundToInt()}% / ${calTriple.third.roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Text(
                    text = metric.primary,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, fontWeight = FontWeight.Black),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun FourItemMetricsLayout(
    first: DisplayMetric, firstLabel: String,
    second: DisplayMetric, secondLabel: String,
    third: DisplayMetric, thirdLabel: String,
    fourth: DisplayMetric, fourthLabel: String
) {
    Column(modifier = Modifier.fillMaxWidth().wrapContentHeight().padding(vertical = 4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricCell(metric = first, label = firstLabel, modifier = Modifier.weight(1f))
            MetricCell(metric = second, label = secondLabel, modifier = Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricCell(metric = third, label = thirdLabel, modifier = Modifier.weight(1f))
            MetricCell(metric = fourth, label = fourthLabel, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun FourItemHyposLayout(
    first: CountMetric, firstLabel: String,
    second: CountMetric, secondLabel: String,
    third: CountMetric, thirdLabel: String,
    fourth: CountMetric, fourthLabel: String
) {
    Column(modifier = Modifier.fillMaxWidth().wrapContentHeight().padding(vertical = 4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HypoCell(metric = first, label = firstLabel, modifier = Modifier.weight(1f))
            HypoCell(metric = second, label = secondLabel, modifier = Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HypoCell(metric = third, label = thirdLabel, modifier = Modifier.weight(1f))
            HypoCell(metric = fourth, label = fourthLabel, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun MetricCell(metric: DisplayMetric, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        AnimatedContent(targetState = metric.primary, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "metric_primary_anim") { text ->
            Text(text = text, style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, fontWeight = FontWeight.Black), textAlign = TextAlign.Center)
        }
        if (metric.secondary.isNotEmpty()) {
            AnimatedContent(targetState = metric.secondary, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "metric_secondary_anim") { text ->
                Text(text = text, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f), textAlign = TextAlign.Center)
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f))
    }
}

@Composable
private fun HypoCell(metric: CountMetric, label: String, modifier: Modifier = Modifier) {
    val rawCount = metric.count - metric.offset
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        AnimatedContent(targetState = rawCount.toString(), transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "hypo_raw_anim") { text ->
            Text(text = text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        AnimatedContent(targetState = "(${metric.count})", transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "hypo_offset_anim") { text ->
            Text(text = text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), textAlign = TextAlign.Center)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
    }
}

@Composable
fun TrendIcon(trend: Int?, fontSize: TextUnit = 36.sp, tint: Color? = null) {
    val symbol = GlucoseProcessor.getTrendArrowSymbol(trend)
    val colorIndex = trend?.coerceIn(0, 6) ?: 0
    val color = tint ?: TrendColors[colorIndex]
    Text(
        text = symbol,
        color = color,
        fontSize = fontSize,
        fontWeight = FontWeight.ExtraBold
    )
}