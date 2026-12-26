package com.tonio.libre2clock.ui.navigation

import android.app.Application
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.tonio.libre2clock.data.repository.GlucoseRepository
import com.tonio.libre2clock.data.repository.PreferenceManager
import com.tonio.libre2clock.di.AppContainer
import com.tonio.libre2clock.service.GlucoseForegroundService
import com.tonio.libre2clock.ui.capillary.CapillaryScreen
import com.tonio.libre2clock.ui.dashboard.DashboardScreen
import com.tonio.libre2clock.ui.dashboard.DashboardViewModel
import com.tonio.libre2clock.ui.insulin.InsulinHubScreen
import com.tonio.libre2clock.ui.insulin.InsulinLogsScreen
import com.tonio.libre2clock.ui.login.LoginScreen
import com.tonio.libre2clock.ui.login.LoginViewModel
import com.tonio.libre2clock.ui.report.ReportScreen
import com.tonio.libre2clock.ui.report.ReportViewModel
import com.tonio.libre2clock.ui.sensor.SensorLogsScreen
import com.tonio.libre2clock.ui.settings.SettingsAdvancedScreen
import com.tonio.libre2clock.ui.settings.SettingsAlertsScreen
import com.tonio.libre2clock.ui.settings.SettingsBatteryScreen
import com.tonio.libre2clock.ui.settings.SettingsCalibrationScreen
import com.tonio.libre2clock.ui.settings.SettingsCloudScreen
import com.tonio.libre2clock.ui.settings.SettingsDataScreen
import com.tonio.libre2clock.ui.settings.SettingsDeviceScreen
import com.tonio.libre2clock.ui.settings.SettingsEmergencyScreen
import com.tonio.libre2clock.ui.settings.SettingsEventLogScreen
import com.tonio.libre2clock.ui.settings.SettingsNightscoutScreen
import com.tonio.libre2clock.ui.settings.SettingsScreen
import com.tonio.libre2clock.ui.settings.SettingsViewModel
import com.tonio.libre2clock.ui.settings.SettingsVoiceScreen
import com.tonio.libre2clock.ui.settings.SettingsWidgetScreen
import com.tonio.libre2clock.ui.strategy.StrategyScreen

@Composable
fun NavGraph(
    repository: GlucoseRepository,
    preferenceManager: PreferenceManager,
    isLoggedIn: Boolean
) {
    val context = LocalContext.current
    // OPTIMIZACIÓN: Usamos el contexto de la aplicación para evitar memory leaks en los ViewModels
    val appContext = context.applicationContext as Application

    val backStack = rememberNavBackStack(
        if (isLoggedIn) Destination.Dashboard else Destination.Login
    )

    fun popBackStack() {
        if (backStack.size > 1) {
            backStack.removeAt(backStack.size - 1)
        }
    }

    fun resetToDestination(destination: Destination) {
        backStack.add(destination)
        while (backStack.size > 1) {
            backStack.removeAt(0)
        }
    }

    // Shared ViewModels con Factory explícita, segura y libre de warnings
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
                    return SettingsViewModel(
                        appContext,
                        preferenceManager,
                        repository,
                        AppContainer.provideAuthManager(appContext)
                    ) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class")
            }
        }
    )

    val dashboardViewModel: DashboardViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(DashboardViewModel::class.java)) {
                    return DashboardViewModel(repository, preferenceManager, appContext) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class")
            }
        }
    )

    val loginViewModel: LoginViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(LoginViewModel::class.java)) {
                    return LoginViewModel(repository) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class")
            }
        }
    )

    val reportViewModel: ReportViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(ReportViewModel::class.java)) {
                    return ReportViewModel(repository, preferenceManager, appContext) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class")
            }
        }
    )

    // Reacts to logout and to session-expiry (auth cleared after a 401 from LibreLinkUp).
    LaunchedEffect(Unit) {
        preferenceManager.authToken.collect { token ->
            if (token == null && backStack.lastOrNull() != Destination.Login) {
                GlucoseForegroundService.cancelScheduledPollAlarm(context)
                context.stopService(Intent(context, GlucoseForegroundService::class.java))
                resetToDestination(Destination.Login)
            }
        }
    }

    NavDisplay(
        backStack = backStack,
        onBack = { popBackStack() },
        entryProvider = entryProvider {
            entry<Destination.Login> {
                LoginScreen(
                    viewModel = loginViewModel,
                    onLoginSuccess = {
                        resetToDestination(Destination.Dashboard)
                    }
                )
            }
            entry<Destination.Dashboard> {
                DashboardScreen(
                    viewModel = dashboardViewModel,
                    onNavigateToSettings = { backStack.add(Destination.Settings) },
                    onNavigateToStrategy = { backStack.add(Destination.Strategy) },
                    onNavigateToCapillary = { backStack.add(Destination.Capillary) },
                    onNavigateToSensorLogs = { backStack.add(Destination.SensorLogs) },
                    onNavigateToInsulinHub = { backStack.add(Destination.InsulinHub) },
                    onNavigateToReports = { backStack.add(Destination.Reports) },
                    onNavigateToEventLog = { backStack.add(Destination.SettingsEventLog) },
                    onAddDose = { dose -> dashboardViewModel.addInsulinDose(dose) }
                )
            }
            entry<Destination.Settings> {
                SettingsScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() },
                    onNavigateToAlerts = { backStack.add(Destination.SettingsAlerts) },
                    onNavigateToEmergency = { backStack.add(Destination.SettingsEmergency) },
                    onNavigateToCalibration = { backStack.add(Destination.SettingsCalibration) },
                    onNavigateToBattery = { backStack.add(Destination.SettingsBattery) },
                    onNavigateToDevice = { backStack.add(Destination.SettingsDevice) },
                    onNavigateToWidget = { backStack.add(Destination.SettingsWidget) },
                    onNavigateToVoice = { backStack.add(Destination.SettingsVoice) },
                    onNavigateToNightscout = { backStack.add(Destination.SettingsNightscout) },
                    onNavigateToData = { backStack.add(Destination.SettingsData) },
                    onNavigateToCloud = { backStack.add(Destination.SettingsCloud) },
                    onNavigateToAdvanced = { backStack.add(Destination.SettingsAdvanced) }
                )
            }
            entry<Destination.SettingsWidget> {
                SettingsWidgetScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() }
                )
            }
            entry<Destination.SettingsVoice> {
                SettingsVoiceScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() }
                )
            }
            entry<Destination.SettingsNightscout> {
                SettingsNightscoutScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() }
                )
            }
            entry<Destination.SettingsEmergency> {
                SettingsEmergencyScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() }
                )
            }
            entry<Destination.SettingsBattery> {
                SettingsBatteryScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() }
                )
            }
            entry<Destination.SettingsAlerts> {
                SettingsAlertsScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() },
                    onTestNotification = {
                        val intent = Intent(context, GlucoseForegroundService::class.java).apply {
                            action = "TEST_NOTIFICATION"
                        }
                        context.startService(intent)
                    }
                )
            }
            entry<Destination.SettingsCalibration> {
                SettingsCalibrationScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() }
                )
            }
            entry<Destination.SettingsDevice> {
                SettingsDeviceScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() }
                )
            }
            entry<Destination.SettingsData> {
                SettingsDataScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() },
                    onNavigateToCloud = { backStack.add(Destination.SettingsCloud) }
                )
            }
            entry<Destination.SettingsCloud> {
                SettingsCloudScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() }
                )
            }
            entry<Destination.SettingsAdvanced> {
                SettingsAdvancedScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() },
                    onNavigateToEventLog = { backStack.add(Destination.SettingsEventLog) }
                )
            }
            entry<Destination.SettingsEventLog> {
                SettingsEventLogScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() }
                )
            }
            entry<Destination.Strategy> {
                StrategyScreen(
                    onBack = { popBackStack() }
                )
            }
            entry<Destination.Capillary> {
                CapillaryScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() }
                )
            }
            entry<Destination.SensorLogs> {
                SensorLogsScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() }
                )
            }
            entry<Destination.InsulinHub> {
                InsulinHubScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() },
                    onNavigateToLogs = { backStack.add(Destination.InsulinLogs) }
                )
            }
            entry<Destination.InsulinLogs> {
                InsulinLogsScreen(
                    viewModel = settingsViewModel,
                    onBack = { popBackStack() }
                )
            }
            entry<Destination.Reports> {
                ReportScreen(
                    viewModel = reportViewModel,
                    onBack = { popBackStack() }
                )
            }
        }
    )
}
