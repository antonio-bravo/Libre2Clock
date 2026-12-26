package com.tonio.libre2clock.ui.settings

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tonio.libre2clock.data.api.LibreService
import com.tonio.libre2clock.data.model.AlarmSchedule
import com.tonio.libre2clock.data.model.AppRole
import com.tonio.libre2clock.data.model.AutoRangeOffsetMode
import com.tonio.libre2clock.data.model.BolusTimeProfile
import com.tonio.libre2clock.data.model.CapillaryMeasurement
import com.tonio.libre2clock.data.model.EmergencyConfig
import com.tonio.libre2clock.data.model.EmergencyContact
import com.tonio.libre2clock.data.model.FollowedPatient
import com.tonio.libre2clock.data.model.FollowerInfo
import com.tonio.libre2clock.data.model.GlucoseMeasurement
import com.tonio.libre2clock.data.model.GlucoseOffsetRange
import com.tonio.libre2clock.data.model.InsulinDose
import com.tonio.libre2clock.data.model.RangeOffsetInsight
import com.tonio.libre2clock.data.model.SensorLog
import com.tonio.libre2clock.data.model.ShareInvite
import com.tonio.libre2clock.data.model.WatchNotificationMode
import com.tonio.libre2clock.data.repository.GlucoseProcessor
import com.tonio.libre2clock.data.repository.GlucoseRepository
import com.tonio.libre2clock.data.repository.PreferenceManager
import com.tonio.libre2clock.data.sync.CloudSyncManager
import com.tonio.libre2clock.data.sync.RemoteConfigManager
import kotlin.math.roundToInt
import com.tonio.libre2clock.di.AppContainer
import com.tonio.libre2clock.R
import com.tonio.libre2clock.util.EmergencyAlertDispatcher
import com.tonio.libre2clock.util.EmergencyLocationManager
import com.tonio.libre2clock.util.LogEvent
import com.tonio.libre2clock.util.SectionPerfTelemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

enum class EmergencyLocationTestMode {
    FULL_PIPELINE,
    CELLULAR_ONLY,
    WIFI_ONLY
}

class SettingsViewModel(
    application: Application,
    private val preferenceManager: PreferenceManager,
    private val repository: GlucoseRepository,
    private val authManager: com.tonio.libre2clock.data.sync.AuthManager
) : AndroidViewModel(application) {

    private val appContext: Context = getApplication()
    private val credentialStore = com.tonio.libre2clock.data.repository.SecureCredentialStore(appContext)
    
    private val sharingStrategy = SharingStarted.WhileSubscribed(5000)
    
    private fun <T> Flow<T>.stateInDefault(defaultValue: T): StateFlow<T> = 
        stateIn(viewModelScope, sharingStrategy, defaultValue)

    private val eventLogManager = AppContainer.provideEventLogManager(appContext)
    private val cloudSyncManager = AppContainer.provideCloudSyncManager(appContext)
    private val settingsCache = SettingsSectionCacheRepository(appContext)
    val appUpdateManager = AppContainer.provideAppUpdateManager(appContext)
    val appUpdateState = appUpdateManager.state

    fun checkForUpdates(force: Boolean = true) {
        appUpdateManager.checkForUpdates(force = force)
    }

    private val _backupStatusMessage = MutableStateFlow<String?>(null)
    val backupStatusMessage = _backupStatusMessage.asStateFlow()

    private val _isSigningInWithGoogle = MutableStateFlow(false)
    val isSigningInWithGoogle: StateFlow<Boolean> = _isSigningInWithGoogle.asStateFlow()

    private val _apiDebugOutput = MutableStateFlow<String?>(null)
    val apiDebugOutput: StateFlow<String?> = _apiDebugOutput.asStateFlow()

    private val _isApiDebugLoading = MutableStateFlow(false)
    val isApiDebugLoading: StateFlow<Boolean> = _isApiDebugLoading.asStateFlow()

    val cloudSyncDebugOutput: StateFlow<String?> = cloudSyncManager.cloudSyncDebugOutput

    private val _isCloudSyncDebugLoading = MutableStateFlow(false)
    val isCloudSyncDebugLoading: StateFlow<Boolean> = _isCloudSyncDebugLoading.asStateFlow()

    private val _isRefreshingToken = MutableStateFlow(false)
    val isRefreshingToken: StateFlow<Boolean> = _isRefreshingToken.asStateFlow()

    val eventLogs: StateFlow<List<LogEvent>> = eventLogManager.events
    private val _sectionPerfStats = MutableStateFlow<List<SectionPerfTelemetry.Snapshot>>(emptyList())
    val sectionPerfStats: StateFlow<List<SectionPerfTelemetry.Snapshot>> = _sectionPerfStats.asStateFlow()

    // --- StateFlows optimizados ---
    val firebaseUser = authManager.user.stateInDefault(null)
    val isWhitelistedUser: StateFlow<Boolean> = authManager.user
        .map { user ->
            if (user == null) false
            else RemoteConfigManager.getInstance().isEmailWhitelisted(user.email)
        }
        .stateInDefault(false)
    val isWhitelistActive: StateFlow<Boolean> = authManager.user
        .map { RemoteConfigManager.getInstance().isWhitelistActive() }
        .stateInDefault(false)
    val patientId = preferenceManager.patientId.stateInDefault(null)
    val libreLinkUpEmail = preferenceManager.libreLinkUpEmail.stateInDefault(null)
    val isCloudSyncEnabled = preferenceManager.isCloudSyncEnabled.stateInDefault(false)
    val cloudSyncLastSuccessAt = preferenceManager.cloudSyncLastSuccessAt.stateInDefault(null)
    val settingsUpdatedAt = preferenceManager.settingsUpdatedAt.stateInDefault(null)
    val glucoseOffset = preferenceManager.glucoseOffset.stateInDefault(0)
    val glucoseOffsetRanges = preferenceManager.glucoseOffsetRanges.stateInDefault(emptyList())
    val autoAdjustEnabled = preferenceManager.autoAdjustEnabled.stateInDefault(false)
    val autoRangeOffsetMode = preferenceManager.autoRangeOffsetMode.stateInDefault(AutoRangeOffsetMode.OFF)
    val minSensorSamplesForCalibration = preferenceManager.minSensorSamplesForCalibration.stateInDefault(5)

    val isUnifiedSmartCalibrationEnabled: StateFlow<Boolean> = combine(
        autoAdjustEnabled,
        autoRangeOffsetMode
    ) { autoAdjust, autoMode ->
        autoAdjust || autoMode != AutoRangeOffsetMode.OFF
    }.distinctUntilChanged().stateIn(viewModelScope, sharingStrategy, false)
    
    // OPTIMIZACIÓN: Filtramos los borrados a nivel de ViewModel para que toda la UI los ignore
    val capillaryReadings = preferenceManager.capillaryReadings
        .map { list -> list.filter { !it.isDeleted } }
        .distinctUntilChanged()
        .stateInDefault(emptyList())
        
    val watchAlertsEnabled = preferenceManager.watchAlertsEnabled.stateInDefault(false)
    val predictiveAlarmsEnabled = preferenceManager.predictiveAlarmsEnabled.stateInDefault(true)
    val watchNotificationMode = preferenceManager.watchNotificationMode.stateInDefault(WatchNotificationMode.OFF)
    val watchAlertIntervalMinutes = preferenceManager.watchAlertIntervalMinutes.stateInDefault(60)
    val watchAlertStartMinute = preferenceManager.watchAlertStartMinute.stateInDefault(0)
    val lowGlucoseAlarmEnabled = preferenceManager.lowGlucoseAlarmEnabled.stateInDefault(false)
    val highGlucoseAlarmEnabled = preferenceManager.highGlucoseAlarmEnabled.stateInDefault(false)
    val lowGlucoseThreshold = preferenceManager.lowGlucoseThreshold.stateInDefault(70)
    val highGlucoseThreshold = preferenceManager.highGlucoseThreshold.stateInDefault(180)
    val customGlucoseAlarmEnabled = preferenceManager.customGlucoseAlarmEnabled.stateInDefault(false)
    val customGlucoseThreshold = preferenceManager.customGlucoseThreshold.stateInDefault(140)
    val customGlucoseAlarmDirection = preferenceManager.customGlucoseAlarmDirection.stateInDefault("ABOVE")
    val customGlucoseValueType = preferenceManager.customGlucoseValueType.stateInDefault("CALIBRATED")
    val customGlucoseOnlyOnCrossing = preferenceManager.customGlucoseOnlyOnCrossing.stateInDefault(true)
    val deductIobForBolus = preferenceManager.deductIobForBolus.stateInDefault(false)
    val useCalibratedForAlarms = preferenceManager.useCalibratedForAlarms.stateInDefault(true)
    val lastHistoryBackupRequestAt = preferenceManager.lastHistoryBackupRequestAt.stateInDefault(null)
    val historyRetentionDays = preferenceManager.historyRetentionDays.stateInDefault(90)
    val isDemoMode = preferenceManager.isDemoMode.stateInDefault(false)
    val rapidDurationMins = preferenceManager.rapidDurationMins.stateInDefault(240)
    val slowDurationMins = preferenceManager.slowDurationMins.stateInDefault(1440)
    val icRuleConstant = preferenceManager.icRuleConstant.stateInDefault(450)
    val isfRuleConstant = preferenceManager.isfRuleConstant.stateInDefault(1800)
    val manualTdi = preferenceManager.manualTdi.stateInDefault(null)
    val manualIsf = preferenceManager.manualIsf.stateInDefault(null)
    val tdiCalculationDays = preferenceManager.tdiCalculationDays.stateInDefault(30)
    val targetGlucose = preferenceManager.targetGlucose.stateInDefault(100)
    val targetGlucoseLow = preferenceManager.targetGlucoseLow.stateInDefault(70)
    val targetGlucoseHigh = preferenceManager.targetGlucoseHigh.stateInDefault(180)
    val bolusTimeProfiles = preferenceManager.bolusTimeProfiles.stateInDefault(emptyList())
    
    val insulinDoses = preferenceManager.insulinDoses
        .map { list -> list.filter { !it.isDeleted } }
        .distinctUntilChanged()
        .stateInDefault(emptyList())
        
    val sensorLogs = preferenceManager.sensorLogs
        .map { list -> list.filter { !it.isDeleted } }
        .distinctUntilChanged()
        .stateInDefault(emptyList())
        
    val activeSensorSerialNumber = preferenceManager.activeSensorSerialNumber.stateInDefault(null)
    val watchNotificationSchedules = preferenceManager.watchNotificationSchedules.stateInDefault(emptyList())
    val glucoseAlarmSchedules = preferenceManager.glucoseAlarmSchedules.stateInDefault(emptyList())
    val batteryLowThreshold = preferenceManager.batteryLowThreshold.stateInDefault(15)
    val emergencyConfig: StateFlow<EmergencyConfig> = preferenceManager.emergencyConfig.stateInDefault(EmergencyConfig())
    val batteryCriticalThreshold = preferenceManager.batteryCriticalThreshold.stateInDefault(5)
    val disableFastRefreshOnSlowCharge = preferenceManager.disableFastRefreshOnSlowCharge.stateInDefault(true)
    val sensorDurationDays = preferenceManager.sensorDurationDays.stateInDefault(15)
    val glucoseUnit = preferenceManager.glucoseUnit.stateInDefault(com.tonio.libre2clock.data.model.GlucoseUnit.MG_DL)

    fun updateGlucoseUnit(unit: com.tonio.libre2clock.data.model.GlucoseUnit) = launchSave {
        preferenceManager.saveGlucoseUnit(unit)
    }

    val widgetCompactMode = preferenceManager.widgetCompactMode.stateInDefault(false)
    val widgetShowInsulin = preferenceManager.widgetShowInsulin.stateInDefault(true)
    val widgetShowRapidInsulin = preferenceManager.widgetShowRapidInsulin.stateInDefault(true)
    val widgetShowSlowInsulin = preferenceManager.widgetShowSlowInsulin.stateInDefault(true)
    val widgetShowFS = preferenceManager.widgetShowFS.stateInDefault(false)
    val widgetShowLastUpdate = preferenceManager.widgetShowLastUpdate.stateInDefault(true)
    val widgetBackgroundOpacity = preferenceManager.widgetBackgroundOpacity.stateInDefault(80)
    val widgetUseTargetColorBg = preferenceManager.widgetUseTargetColorBg.stateInDefault(true)
    val widgetInsulinDecimals = preferenceManager.widgetInsulinDecimals.stateInDefault(2)
    val widgetStaleIndicator = preferenceManager.widgetStaleIndicator.stateInDefault(true)
    val widgetDoubleTapSpeech = preferenceManager.widgetDoubleTapSpeech.stateInDefault(true)
    val widgetDoubleTapTimeoutMs = preferenceManager.widgetDoubleTapTimeoutMs.stateInDefault(600)

    val ttsAnnounceOnTap = preferenceManager.ttsAnnounceOnTap.stateInDefault(true)
    val ttsAnnouncePeriodic = preferenceManager.ttsAnnouncePeriodic.stateInDefault(false)
    val ttsAnnounceOnAlert = preferenceManager.ttsAnnounceOnAlert.stateInDefault(true)
    val ttsFormatDetailed = preferenceManager.ttsFormatDetailed.stateInDefault(false)
    val ttsPeriodicIntervalMins = preferenceManager.ttsPeriodicIntervalMins.stateInDefault(15)

    val nightscoutEnabled = preferenceManager.nightscoutEnabled.stateInDefault(false)
    val nightscoutUrl = preferenceManager.nightscoutUrl.stateInDefault("")
    val nightscoutApiSecret = preferenceManager.nightscoutApiSecret.stateInDefault("")
    val nightscoutUseCalibrated = preferenceManager.nightscoutUseCalibrated.stateInDefault(true)
    val xdripBroadcastEnabled = preferenceManager.xdripBroadcastEnabled.stateInDefault(false)

    val appRole = preferenceManager.appRole.stateInDefault(AppRole.PATIENT)
    val isFollowerMode = preferenceManager.isFollowerMode.stateInDefault(false)
    val followedPatients = preferenceManager.followedPatients.stateInDefault(emptyList())
    val activeFollowedPatientUid = preferenceManager.activeFollowedPatientUid.stateInDefault(null)
    val activeFollowedPatient = preferenceManager.activeFollowedPatient.stateInDefault(null)
    val followersList = cloudSyncManager.getFollowers().stateInDefault(emptyList())

    private val _isTestingNightscout = MutableStateFlow(false)
    val isTestingNightscout: StateFlow<Boolean> = _isTestingNightscout.asStateFlow()

    // MEJORA: Usamos 'this.capillaryReadings' (que ya está filtrado) en lugar del raw de preferenceManager
    val currentGlucose: StateFlow<GlucoseMeasurement?> = combine(
        combine(
            repository.currentGlucose,
            preferenceManager.glucoseOffset,
            preferenceManager.glucoseOffsetRanges,
            preferenceManager.autoAdjustEnabled,
            preferenceManager.autoRangeOffsetMode
        ) { current, manualOffset, ranges, autoAdjust, autoRangeMode ->
            CurrentGlucoseInputs(current, manualOffset, ranges, autoAdjust, autoRangeMode)
        },
        this.capillaryReadings,
        this.sensorLogs,
        preferenceManager.activeSensorSerialNumber
    ) { inputs, capillaries, logs, activeSn ->
        inputs.current?.let {
            val activeLogs = logs.filter { log -> !log.isDeleted }
            val calcContext = GlucoseProcessor.buildContext(
                autoRangeOffsetMode = inputs.autoRangeMode,
                userRanges = inputs.ranges,
                capillaryReadings = capillaries,
                sensorLogs = activeLogs,
                activeSensorSn = activeSn
            )
            GlucoseProcessor.process(
                measurement = it,
                manualOffset = inputs.manualOffset,
                userRanges = inputs.ranges,
                autoAdjustEnabled = inputs.autoAdjust,
                autoRangeOffsetMode = inputs.autoRangeMode,
                capillaryReadings = capillaries,
                context = calcContext,
                activeSensorSn = activeSn
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, sharingStrategy, null)

    private data class RangeInsightsInput(
        val ranges: List<GlucoseOffsetRange>,
        val capillaries: List<CapillaryMeasurement>,
        val activeSensorSn: String?,
        val retentionDays: Int,
        val minSensorSamples: Int
    )

    private data class RangePoint(
        val sensor: Int,
        val capillary: Int,
        val sensorSn: String?
    )

    val rangeOffsetInsights: StateFlow<List<RangeOffsetInsight>> = combine(
        preferenceManager.glucoseOffsetRanges,
        this.capillaryReadings,
        preferenceManager.activeSensorSerialNumber,
        preferenceManager.historyRetentionDays,
        preferenceManager.minSensorSamplesForCalibration
    ) { ranges, capillaries, activeSensorSn, retentionDays, minSamples ->
        RangeInsightsInput(ranges, capillaries, activeSensorSn, retentionDays, minSamples)
    }.map { (ranges, capillaries, activeSensorSn, retentionDays, minSamples) ->
        val signature = SettingsSectionCacheRepository.buildRangeInsightsSignature(ranges, capillaries, activeSensorSn) + ";min=$minSamples"
        settingsCache.getOrComputeRangeInsights(
            signature = signature,
            retentionDays = retentionDays
        ) {
            ranges.mapNotNull { range ->
                val estimate = GlucoseProcessor.estimateOffsetsForRange(range, capillaries, activeSensorSn, minSamples) ?: return@mapNotNull null
                
                val points = capillaries.mapNotNull { reading ->
                    val sensor = reading.sensorValue ?: return@mapNotNull null
                    if (sensor == 0) return@mapNotNull null
                    if (sensor < range.min) return@mapNotNull null
                    if (range.max != null && sensor >= range.max) return@mapNotNull null
                    RangePoint(sensor, reading.value, reading.sensorSerialNumber)
                }
                
                if (points.isEmpty()) return@mapNotNull null

                var sumSensor = 0.0
                var sumCapillary = 0.0
                var sumAbsDiff = 0.0
                var sumCurrentDevPct = 0.0
                var sumSignedRawBias = 0.0
                var sumSignedCalError = 0.0
                var sumSuggestedMae = 0.0
                var sumSuggestedDev = 0.0

                var currentSensorSignedRawBias = 0.0
                var currentSensorCount = 0
                
                val count = points.size.toDouble()
                val calibOffset = range.offset
                val calibPct = range.percentage / 100.0
                val estOffset = estimate.offset
                val estPct = estimate.percentage / 100.0

                for (pt in points) {
                    val s = pt.sensor.toDouble()
                    val c = pt.capillary.toDouble()
                    
                    sumSensor += s
                    sumCapillary += c
                    val absDiff = abs(s - c)
                    sumAbsDiff += absDiff

                    if (c > 0 && s > 0) {
                        sumCurrentDevPct += (absDiff / c) * 100.0
                        sumSignedRawBias += ((c - s) / s) * 100.0

                        if (activeSensorSn != null && pt.sensorSn == activeSensorSn) {
                            currentSensorSignedRawBias += ((c - s) / s) * 100.0
                            currentSensorCount++
                        }
                        
                        val calibrated = s + calibOffset + (s * calibPct)
                        sumSignedCalError += ((calibrated - c) / c) * 100.0

                        val predicted = s + estOffset + (s * estPct)
                        val predAbsDiff = abs(predicted - c)
                        sumSuggestedMae += predAbsDiff
                        sumSuggestedDev += (predAbsDiff / c) * 100.0
                    }
                }

                val currentSensorRawDev = if (currentSensorCount > 0) currentSensorSignedRawBias / currentSensorCount else null

                RangeOffsetInsight(
                    min = range.min,
                    max = range.max,
                    sampleCount = estimate.sampleCount,
                    suggestedOffset = estimate.offset,
                    suggestedPercentage = estimate.percentage,
                    currentMae = sumAbsDiff / count,
                    suggestedMae = sumSuggestedMae / count,
                    currentDeviationPct = sumCurrentDevPct / count,
                    suggestedDeviationPct = sumSuggestedDev / count,
                    avgSensorValue = sumSensor / count,
                    avgCapillaryValue = sumCapillary / count,
                    signedCalibratedDeviationPct = sumSignedCalError / count,
                    signedRawDeviationPct = sumSignedRawBias / count,
                    currentSensorRawDeviationPct = currentSensorRawDev,
                    currentSensorSampleCount = currentSensorCount,
                    isSensorSpecific = estimate.isSensorSpecific
                )
            }.sortedBy { it.min }
        }
    }.distinctUntilChanged().stateIn(viewModelScope, sharingStrategy, emptyList())

    // --- Acciones de Guardado ---
    fun updateOffset(offset: Int) = launchSave { preferenceManager.saveGlucoseOffset(offset) }
    fun updateAutoAdjustEnabled(enabled: Boolean) = launchSave { preferenceManager.saveAutoAdjustEnabled(enabled) }
    fun updateAutoRangeOffsetMode(mode: AutoRangeOffsetMode) = launchSave { preferenceManager.saveAutoRangeOffsetMode(mode) }
    fun updateMinSensorSamplesForCalibration(samples: Int) = launchSave { preferenceManager.saveMinSensorSamplesForCalibration(samples) }
    fun toggleUnifiedSmartCalibration(enabled: Boolean) = launchSave {
        if (enabled) {
            preferenceManager.saveAutoRangeOffsetMode(AutoRangeOffsetMode.BY_RANGE)
            preferenceManager.saveAutoAdjustEnabled(true)
        } else {
            preferenceManager.saveAutoRangeOffsetMode(AutoRangeOffsetMode.OFF)
            preferenceManager.saveAutoAdjustEnabled(false)
        }
    }
    fun updateWatchAlertIntervalMinutes(minutes: Int) = launchSave { preferenceManager.saveWatchAlertIntervalMinutes(minutes) }
    fun updateWatchAlertStartMinute(minute: Int) = launchSave { preferenceManager.saveWatchAlertStartMinute(minute) }
    fun updateLowGlucoseAlarmEnabled(enabled: Boolean) = launchSave { preferenceManager.saveLowGlucoseAlarmEnabled(enabled) }
    fun updateHighGlucoseAlarmEnabled(enabled: Boolean) = launchSave { preferenceManager.saveHighGlucoseAlarmEnabled(enabled) }
    fun updateLowGlucoseThreshold(value: Int) = launchSave { preferenceManager.saveLowGlucoseThreshold(value) }
    fun updateHighGlucoseThreshold(value: Int) = launchSave { preferenceManager.saveHighGlucoseThreshold(value) }
    fun updateCustomGlucoseAlarmEnabled(enabled: Boolean) = launchSave { preferenceManager.saveCustomGlucoseAlarmEnabled(enabled) }
    fun updateCustomGlucoseThreshold(value: Int) = launchSave { preferenceManager.saveCustomGlucoseThreshold(value) }
    fun updateCustomGlucoseAlarmDirection(direction: String) = launchSave { preferenceManager.saveCustomGlucoseAlarmDirection(direction) }
    fun updateCustomGlucoseValueType(type: String) = launchSave { preferenceManager.saveCustomGlucoseValueType(type) }
    fun updateCustomGlucoseOnlyOnCrossing(enabled: Boolean) = launchSave { preferenceManager.saveCustomGlucoseOnlyOnCrossing(enabled) }
    fun updateDeductIobForBolus(enabled: Boolean) = launchSave { preferenceManager.saveDeductIobForBolus(enabled) }
    fun updateUseCalibratedForAlarms(enabled: Boolean) = launchSave { preferenceManager.saveUseCalibratedForAlarms(enabled) }
    fun updateRapidDuration(minutes: Int) = launchSave { preferenceManager.saveRapidDurationMins(minutes) }
    fun updateSlowDuration(minutes: Int) = launchSave { preferenceManager.saveSlowDurationMins(minutes) }
    fun updateIcRuleConstant(constant: Int) = launchSave { preferenceManager.saveIcRuleConstant(constant) }
    fun updateIsfRuleConstant(constant: Int) = launchSave { preferenceManager.saveIsfRuleConstant(constant) }
    fun updateManualTdi(tdi: Double?) = launchSave { preferenceManager.saveManualTdi(tdi) }
    fun updateManualIsf(isf: Double?) = launchSave { preferenceManager.saveManualIsf(isf) }
    fun updateTdiCalculationDays(days: Int) = launchSave { preferenceManager.saveTdiCalculationDays(days) }
    fun updateTargetGlucose(target: Int) = launchSave { preferenceManager.saveTargetGlucose(target) }
    fun saveBolusTimeProfiles(profiles: List<BolusTimeProfile>) = launchSave {
        preferenceManager.saveBolusTimeProfiles(profiles)
    }
    fun addOrUpdateBolusTimeProfile(profile: BolusTimeProfile) = launchSave {
        val current = bolusTimeProfiles.value.toMutableList()
        val idx = current.indexOfFirst { it.id == profile.id }
        if (idx >= 0) current[idx] = profile else current.add(profile)
        preferenceManager.saveBolusTimeProfiles(current)
    }
    fun deleteBolusTimeProfile(profileId: String) = launchSave {
        preferenceManager.saveBolusTimeProfiles(bolusTimeProfiles.value.filterNot { it.id == profileId })
    }
    fun updateTargetGlucoseLow(value: Int) = launchSave { preferenceManager.saveTargetGlucoseLow(value) }
    fun updateTargetGlucoseHigh(value: Int) = launchSave { preferenceManager.saveTargetGlucoseHigh(value) }
    fun updateBatteryLowThreshold(threshold: Int) = launchSave { preferenceManager.saveBatteryLowThreshold(threshold) }
    fun updateBatteryCriticalThreshold(threshold: Int) = launchSave { preferenceManager.saveBatteryCriticalThreshold(threshold) }
    fun updateDisableFastRefreshOnSlowCharge(disabled: Boolean) = launchSave { preferenceManager.saveDisableFastRefreshOnSlowCharge(disabled) }
    fun updateSensorDurationDays(days: Int) = launchSave { preferenceManager.saveSensorDurationDays(days) }

    private fun launchSave(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    fun updateWatchAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) preferenceManager.initializeWatchAlertStartMinuteIfMissing()
            preferenceManager.saveWatchAlertsEnabled(enabled)
        }
    }

    fun updatePredictiveAlarmsEnabled(enabled: Boolean) {
        launchSave { preferenceManager.savePredictiveAlarmsEnabled(enabled) }
    }

    fun updateWatchNotificationMode(mode: WatchNotificationMode) {
        viewModelScope.launch {
            if (mode != WatchNotificationMode.OFF) preferenceManager.initializeWatchAlertStartMinuteIfMissing()
            preferenceManager.saveWatchNotificationMode(mode)
        }
    }

    fun updateWatchPeriodicEnabled(enabled: Boolean) {
        val current = watchNotificationMode.value
        val schedulesEnabled = current == WatchNotificationMode.SCHEDULES_ONLY || current == WatchNotificationMode.PERIODIC_AND_SCHEDULES
        updateWatchModeFromFlags(periodic = enabled, schedules = schedulesEnabled)
    }

    private fun updateWatchModeFromFlags(periodic: Boolean, schedules: Boolean) {
        val mode = when {
            periodic && schedules -> WatchNotificationMode.PERIODIC_AND_SCHEDULES
            periodic -> WatchNotificationMode.PERIODIC_ONLY
            schedules -> WatchNotificationMode.SCHEDULES_ONLY
            else -> WatchNotificationMode.OFF
        }
        updateWatchNotificationMode(mode)
    }

    private fun syncWatchSchedulesMode(schedules: List<AlarmSchedule>) {
        val current = watchNotificationMode.value
        val periodicEnabled = current == WatchNotificationMode.PERIODIC_ONLY || current == WatchNotificationMode.PERIODIC_AND_SCHEDULES
        updateWatchModeFromFlags(periodic = periodicEnabled, schedules = schedules.any { it.isEnabled })
    }

    fun updateDemoMode(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) repository.enableDemoMode() else repository.disableDemoMode()
        }
    }

    // MEJORA: Limpia elementos borrados antes de guardar para evitar que el DataStore crezca infinitamente
    fun addCapillaryReading(reading: CapillaryMeasurement) {
        viewModelScope.launch {
            val activeSerial = activeSensorSerialNumber.value
            
            val activeReadings = preferenceManager.capillaryReadings.first()
                .filter { !it.isDeleted }
                .toMutableList()
            
            val withSensor = reading.copy(
                sensorSerialNumber = reading.sensorSerialNumber ?: activeSerial,
                updatedAtMs = System.currentTimeMillis() // <-- AÑADIDO
            )
            activeReadings.add(withSensor)
            activeReadings.sortByDescending { it.timestamp }
            preferenceManager.saveCapillaryReadings(activeReadings)
        }
    }

    suspend fun getSensorReadingForTime(date: LocalDate, hour: Int, minute: Int): GlucoseMeasurement? {
        val zone = ZoneId.systemDefault()
        val localDateTime = LocalDateTime.of(date, LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59)))
        val targetEpochMs = localDateTime.atZone(zone).toInstant().toEpochMilli()
        return repository.findSensorReadingForTimestamp(targetEpochMs)
    }

    // CORRECTO: Usa la lista completa (.first()) para encontrar el elemento y marcarlo como borrado
    fun removeCapillaryReading(reading: CapillaryMeasurement) {
        viewModelScope.launch {
            val allReadings = preferenceManager.capillaryReadings.first().toMutableList()
            val index = allReadings.indexOfFirst { it.id == reading.id }
            if (index != -1) {
                allReadings[index] = reading.copy(isDeleted = true, updatedAtMs = System.currentTimeMillis())
                preferenceManager.saveCapillaryReadings(allReadings)
            }
        }
    }

    fun requestHistoryBackupNow() {
        viewModelScope.launch {
            val requested = preferenceManager.requestHistoryCloudBackupIfDue(force = true)
            _backupStatusMessage.value = if (requested) "Google backup requested." else "No Google backup request was sent."
        }
    }

    fun updateHistoryRetentionDays(days: Int) {
        viewModelScope.launch {
            preferenceManager.saveHistoryRetentionDays(days)
            refreshSectionPerfStats()
        }
    }

    fun setEmergencyAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferenceManager.saveEmergencyAlertsEnabled(enabled) }
    }

    fun setEmergencyGlucoseThreshold(threshold: Int) {
        viewModelScope.launch { preferenceManager.saveEmergencyGlucoseThreshold(threshold) }
    }

    fun setEmergencyCooldownMinutes(minutes: Int) {
        viewModelScope.launch { preferenceManager.saveEmergencyCooldownMinutes(minutes) }
    }

    fun setEmergencyIncludeLocation(include: Boolean) {
        viewModelScope.launch { preferenceManager.saveEmergencyIncludeLocation(include) }
    }

    fun setEmergencyUseCalibratedValue(useCalibrated: Boolean) {
        viewModelScope.launch { preferenceManager.saveEmergencyUseCalibratedValue(useCalibrated) }
    }

    fun setEmergencyUseSchedule(useSchedule: Boolean) {
        viewModelScope.launch { preferenceManager.saveEmergencyUseSchedule(useSchedule) }
    }

    fun setEmergencyStartTime(startTime: String) {
        viewModelScope.launch { preferenceManager.saveEmergencyStartTime(startTime) }
    }

    fun setEmergencyEndTime(endTime: String) {
        viewModelScope.launch { preferenceManager.saveEmergencyEndTime(endTime) }
    }

    fun setEmergencyTelegramBotToken(token: String) {
        viewModelScope.launch { preferenceManager.saveEmergencyTelegramBotToken(token) }
    }

    fun setEmergencyCustomWebhookUrl(url: String) {
        viewModelScope.launch { preferenceManager.saveEmergencyCustomWebhookUrl(url) }
    }

    fun setEmergencyCustomWebhookSecret(secret: String) {
        viewModelScope.launch { preferenceManager.saveEmergencyCustomWebhookSecret(secret) }
    }

    fun saveEmergencyContact(contact: EmergencyContact) {
        viewModelScope.launch {
            val current = preferenceManager.emergencyConfig.first().contacts.toMutableList()
            val index = current.indexOfFirst { it.id == contact.id }
            if (index >= 0) {
                current[index] = contact
            } else {
                current.add(contact)
            }
            preferenceManager.saveEmergencyContacts(current)
        }
    }

    fun deleteEmergencyContact(contactId: String) {
        viewModelScope.launch {
            val current = preferenceManager.emergencyConfig.first().contacts.filter { it.id != contactId }
            preferenceManager.saveEmergencyContacts(current)
        }
    }

    fun testEmergencyAlert(
        testMode: EmergencyLocationTestMode = EmergencyLocationTestMode.FULL_PIPELINE,
        onResult: (String) -> Unit
    ) {
        viewModelScope.launch {
            val config = preferenceManager.emergencyConfig.first()
            val locationManager = EmergencyLocationManager(appContext)
            val dispatcher = EmergencyAlertDispatcher(appContext)

            val location = if (config.includeLocation) {
                when (testMode) {
                    EmergencyLocationTestMode.FULL_PIPELINE -> locationManager.getCurrentLocation(timeoutMillis = 11000L)
                    EmergencyLocationTestMode.CELLULAR_ONLY -> locationManager.getFreshCellularLocation(timeoutMillis = 5000L)
                    EmergencyLocationTestMode.WIFI_ONLY -> locationManager.getFreshWifiLocation(timeoutMillis = 5000L)
                }
            } else null

            val testGlucose = config.thresholdMgDl
            val dispatchedCount = dispatcher.dispatchSosAlert(
                glucoseMgDl = testGlucose,
                location = location,
                config = config,
                launchWhatsAppDirectly = true
            )

            val locationInfo = if (location != null) {
                appContext.getString(
                    R.string.emergency_test_location_success,
                    location.provider,
                    location.accuracy.toInt()
                )
            } else if (config.includeLocation) {
                appContext.getString(
                    R.string.emergency_test_location_failed,
                    when (testMode) {
                        EmergencyLocationTestMode.CELLULAR_ONLY -> appContext.getString(R.string.emergency_test_mode_cellular)
                        EmergencyLocationTestMode.WIFI_ONLY -> appContext.getString(R.string.emergency_test_mode_wifi)
                        else -> appContext.getString(R.string.emergency_test_mode_gps_net)
                    }
                )
            } else ""

            val baseResult = if (dispatchedCount > 0) {
                appContext.resources.getQuantityString(R.plurals.emergency_test_sent, dispatchedCount, dispatchedCount)
            } else if (config.contacts.isEmpty()) {
                appContext.getString(R.string.emergency_test_no_contacts)
            } else {
                appContext.getString(R.string.emergency_test_local_notification)
            }

            onResult(if (locationInfo.isNotBlank()) "$baseResult\n$locationInfo" else baseResult)
        }
    }

    fun refreshSectionPerfStats() {
        _sectionPerfStats.value = SectionPerfTelemetry.snapshot()
    }

    fun recomputeAllCache() {
        viewModelScope.launch {
            settingsCache.clearAllCache()
            repository.clearCache()
            refreshSectionPerfStats()
            _backupStatusMessage.value = "Cache cleared. Metrics will be recomputed."
        }
    }

    fun resetSectionPerfStats() {
        SectionPerfTelemetry.reset()
        _sectionPerfStats.value = emptyList()
    }

    fun requestPartialHistoryBackup(
        includeHistoricalGlucose: Boolean,
        includeCapillaryReadings: Boolean,
        includeInsulinDoses: Boolean = true,
        includeSensorLogs: Boolean = true
    ) {
        viewModelScope.launch {
            val requested = preferenceManager.requestPartialHistoryCloudBackup(
                includeHistoricalGlucose, includeCapillaryReadings, includeInsulinDoses, includeSensorLogs
            )
            _backupStatusMessage.value = if (requested) "Partial Google backup requested." else "Partial Google backup request failed."
        }
    }

    fun restorePartialHistoryFromBackup(
        includeHistoricalGlucose: Boolean,
        includeCapillaryReadings: Boolean,
        includeInsulinDoses: Boolean = true,
        includeSensorLogs: Boolean = true
    ) {
        viewModelScope.launch {
            val restored = preferenceManager.restorePartialHistoryFromBackup(
                includeHistoricalGlucose, includeCapillaryReadings, includeInsulinDoses, includeSensorLogs
            )
            if (restored) {
                settingsCache.clearAllCache()
                repository.syncLocalArchiveFromPreferences()
            }
            _backupStatusMessage.value = if (restored) "Partial restore completed." else "Partial restore failed or no backup data was found."
        }
    }

    fun exportLocalBackupToDownloads() {
        viewModelScope.launch {
            val result = preferenceManager.exportHistoryBackupToDownloads()
            _backupStatusMessage.value = result.fold(
                onSuccess = { path -> "Local backup exported to $path" },
                onFailure = { error -> error.message ?: "Local backup export failed." }
            )
        }
    }

    fun restoreLocalBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            val result = preferenceManager.restoreHistoryBackupFromUri(uri)
            if (result.isSuccess) {
                settingsCache.clearAllCache()
                repository.syncLocalArchiveFromPreferences()
            }
            _backupStatusMessage.value = result.fold(
                onSuccess = { appContext.getString(R.string.restore_success_merge) },
                onFailure = { error -> error.message ?: appContext.getString(R.string.restore_failed) }
            )
        }
    }

    fun clearBackupStatusMessage() {
        _backupStatusMessage.value = null
    }

    fun updateCloudSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferenceManager.saveCloudSyncEnabled(enabled)
            if (enabled) cloudSyncManager.triggerManualSync()
        }
    }

    fun triggerCloudSync() {
        viewModelScope.launch {
            cloudSyncManager.triggerManualSync()
            _backupStatusMessage.value = "Manual sync triggered."
        }
    }

    fun pullCloudSettings(onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            val user = authManager.user.value
            val patientId = preferenceManager.patientId.first() 
            
            if (user != null && patientId != null) {
                Log.d("SettingsViewModel", "Iniciando force pull para user: ${user.uid}, patient: $patientId")
                cloudSyncManager.pullSettingsOnly(user.uid, patientId, onComplete)
            } else {
                Log.w("SettingsViewModel", "No se puede hacer pull: User o PatientId es nulo")
                onComplete(false)
            }
        }
    }

    fun runCloudSyncDiagnostic() {
        viewModelScope.launch {
            _isCloudSyncDebugLoading.value = true
            cloudSyncManager.runDiagnostic()
            _isCloudSyncDebugLoading.value = false
        }
    }

    fun clearCloudSyncDebugOutput() {
        cloudSyncManager.clearDebugOutput()
    }

    // --- Métodos de Compartir Datos y Modo Seguidor ---

    fun generateShareInvite(label: String, expiresAtMs: Long?, multiUse: Boolean, onResult: (Result<ShareInvite>) -> Unit) {
        viewModelScope.launch {
            val result = cloudSyncManager.generateShareInvite(label, expiresAtMs, multiUse)
            onResult(result)
        }
    }

    fun redeemShareInvite(code: String, customLabel: String?, onResult: (Result<FollowedPatient>) -> Unit) {
        viewModelScope.launch {
            val result = cloudSyncManager.redeemShareInvite(code, customLabel)
            onResult(result)
        }
    }

    fun revokeFollower(followerUid: String, onResult: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            val result = cloudSyncManager.revokeFollower(followerUid)
            onResult(result)
        }
    }

    fun selectActiveFollowedPatient(patientUid: String) {
        viewModelScope.launch {
            preferenceManager.saveActiveFollowedPatientUid(patientUid)
        }
    }

    fun removeFollowedPatient(patientUid: String) {
        viewModelScope.launch {
            preferenceManager.removeFollowedPatient(patientUid)
        }
    }

    fun switchRoleToPatient() {
        viewModelScope.launch {
            preferenceManager.saveAppRole(AppRole.PATIENT)
        }
    }

    fun formatLogTimestamp(timestamp: Long): String = eventLogManager.formatTimestamp(timestamp)

    fun clearEventLogs() {
        viewModelScope.launch { eventLogManager.clear() }
    }

    fun resetCloudData(onComplete: (Boolean) -> Unit) {
        val user = authManager.user.value
        viewModelScope.launch {
            val currentPatientId = patientId.value
            if (user != null && currentPatientId != null) {
                cloudSyncManager.resetCloudData(user.uid, currentPatientId, onComplete)
            } else {
                onComplete(false)
            }
        }
    }

    private fun getWebClientId(): String {
        return try {
            appContext.getString(R.string.default_web_client_id).ifBlank {
                "172410610607-nbpqb5f16vr1ets2v7oh43do23ogo50k.apps.googleusercontent.com"
            }
        } catch (_: Exception) {
            "172410610607-nbpqb5f16vr1ets2v7oh43do23ogo50k.apps.googleusercontent.com"
        }
    }

    fun signInWithGoogle(context: Context) {
        if (_isSigningInWithGoogle.value) return
        viewModelScope.launch {
            _isSigningInWithGoogle.value = true
            try {
                val webClientId = getWebClientId()
                cloudSyncManager.log("Iniciando sesión con Google... WebClientID: $webClientId")
                val result = authManager.signInWithGoogle(context, webClientId)
                val status = result.fold(
                    onSuccess = {
                        val successMsg = "Inicio de sesión con Google correcto."
                        cloudSyncManager.log(successMsg)
                        eventLogManager.log(com.tonio.libre2clock.util.LogLevel.INFO, "GoogleAuth", successMsg)
                        successMsg
                    },
                    onFailure = { err ->
                        val errMsg = "Error al iniciar sesión con Google: ${err.localizedMessage ?: err.message ?: "Desconocido"}"
                        cloudSyncManager.log(errMsg)
                        eventLogManager.log(com.tonio.libre2clock.util.LogLevel.ERROR, "GoogleAuth", errMsg, err.stackTraceToString())
                        errMsg
                    }
                )
                _backupStatusMessage.value = status
            } catch (e: Exception) {
                val errMsg = "Error al iniciar sesión con Google: ${e.localizedMessage ?: e.message}"
                _backupStatusMessage.value = errMsg
                cloudSyncManager.log(errMsg)
                eventLogManager.log(com.tonio.libre2clock.util.LogLevel.ERROR, "GoogleAuth", errMsg, e.stackTraceToString())
            } finally {
                _isSigningInWithGoogle.value = false
            }
        }
    }

    fun signOutFromGoogle() {
        viewModelScope.launch {
            authManager.signOut()
            _backupStatusMessage.value = "Signed out."
            eventLogManager.log(com.tonio.libre2clock.util.LogLevel.INFO, "GoogleAuth", "Cerró sesión de Google")
        }
    }

    fun restoreLocalBackup(uri: Uri, isHardReset: Boolean) {
        viewModelScope.launch {
            val result = preferenceManager.restoreHistoryBackupFromUri(uri, isHardReset)
            if (result.isSuccess) {
                settingsCache.clearAllCache()
                repository.syncLocalArchiveFromPreferences()
            }
            _backupStatusMessage.value = result.fold(
                onSuccess = { if (isHardReset) appContext.getString(R.string.restore_success_hard) else appContext.getString(R.string.restore_success_merge) },
                onFailure = { it.message ?: appContext.getString(R.string.restore_failed) }
            )
        }
    }

    init {
        refreshSectionPerfStats()
    }

    fun clearApiDebugOutput() {
        _apiDebugOutput.value = null
    }

    fun logout() {
        viewModelScope.launch { repository.logout() }
    }

    fun runDirectApiDiagnostic() {
        viewModelScope.launch {
            _isApiDebugLoading.value = true
            _apiDebugOutput.value = null
            try {
                val activeProvider = preferenceManager.glucoseSourceProvider.first()
                val startedAt = Instant.now().toString()
                val report = if (activeProvider == com.tonio.libre2clock.data.model.GlucoseSourceProvider.DEXCOM_SHARE) {
                    buildString {
                        appendLine("=== Dexcom Share API Diagnostic ===")
                        appendLine("Started at: $startedAt")

                        val region = preferenceManager.dexcomServerRegion.first()
                        val creds = credentialStore.getDexcomCredentials()
                        val accountName = creds?.first ?: preferenceManager.dexcomAccountName.first() ?: ""
                        val password = creds?.second ?: ""

                        appendLine("Region: ${region.displayName}")
                        appendLine("Account name: ${if (accountName.isNotBlank()) accountName else "<none>"}")
                        appendLine("Has password: ${password.isNotBlank()}")

                        if (accountName.isBlank() || password.isBlank()) {
                            appendLine("\nResult: FAIL\nReason: Credenciales de Dexcom no encontradas.")
                            return@buildString
                        }

                        appendLine("\nPrueba de autenticación Dexcom Share...")
                        val authResult = com.tonio.libre2clock.data.api.DexcomService.login(accountName, password, region)
                        if (authResult.isFailure) {
                            appendLine("Result: FAIL\nReason: ${authResult.exceptionOrNull()?.message}")
                            return@buildString
                        }

                        val sid = authResult.getOrNull()
                        appendLine("Auth Status: OK (sessionId: ${sid?.take(8)}...)")

                        appendLine("\nObteniendo lecturas recientes de glucosa...")
                        val readingsRes = com.tonio.libre2clock.data.api.DexcomService.fetchReadings(accountName, password)
                        if (readingsRes.isFailure) {
                            appendLine("Result: FAIL\nReason: ${readingsRes.exceptionOrNull()?.message}")
                            return@buildString
                        }

                        val readings = readingsRes.getOrNull() ?: emptyList()
                        appendLine("Readings count: ${readings.size}")

                        val latest = readings.lastOrNull()
                        if (latest != null) {
                            appendLine("\nÚltima lectura Dexcom:")
                            appendLine("Valor: ${latest.value} mg/dL")
                            appendLine("Flecha tendencia: ${latest.trendArrow}")
                            appendLine("Timestamp: ${latest.timestamp}")
                            appendLine("Epoch seconds: ${latest.epochSeconds}")
                            appendLine("Result: OK")
                        } else {
                            appendLine("Result: FAIL\nReason: Dexcom no devolvió lecturas de glucosa.")
                        }
                    }
                } else {
                    buildString {
                        appendLine("=== LibreLinkUp API Diagnostic ===")
                        appendLine("Started at: $startedAt")

                        val token = preferenceManager.authToken.first()
                        val userId = preferenceManager.userId.first()
                        val storedPatientId = preferenceManager.patientId.first()
                        val demoEnabled = preferenceManager.isDemoMode.first()

                        appendLine("Demo mode: $demoEnabled")
                        appendLine("Has token: ${!token.isNullOrBlank()}")
                        appendLine("Has userId: ${!userId.isNullOrBlank()}")
                        appendLine("Stored patientId: ${storedPatientId ?: "<none>"}")

                        if (token.isNullOrBlank() || userId.isNullOrBlank()) {
                            appendLine("\nResult: FAIL\nReason: Missing credentials. Please login again.")
                            return@buildString
                        }

                        LibreService.setAuth(token, userId)
                        val connectionsResponse = LibreService.api.getConnections()
                        val connections = connectionsResponse.data ?: emptyList()
                        val firstConnectionPatientId = connections.firstOrNull()?.patientId

                        appendLine("\nGET /llu/connections")
                        appendLine("status: ${connectionsResponse.status}")
                        appendLine("connectionsCount: ${connections.size}")
                        appendLine("firstConnectionPatientId: ${firstConnectionPatientId ?: "<none>"}")

                        val patientId = storedPatientId ?: firstConnectionPatientId
                        if (patientId.isNullOrBlank()) {
                            appendLine("\nResult: FAIL\nReason: No patientId available.\nRaw connections: $connectionsResponse")
                            return@buildString
                        }

                        val graphResponse = LibreService.api.getGlucoseGraph(patientId)
                        val measurement = graphResponse.data?.connection?.glucoseMeasurement
                        val graphData = graphResponse.data?.graphData ?: emptyList()
                        val latestFromGraph = graphData.lastOrNull()

                        appendLine("\nGET /llu/connections/{patientId}/graph")
                        appendLine("patientId used: $patientId")
                        appendLine("status: ${graphResponse.status}")
                        appendLine("graphDataCount: ${graphData.size}")
                        appendLine("\nconnection.glucoseMeasurement: ${measurement ?: "<null>"}")
                        appendLine("latest graphData item: ${latestFromGraph ?: "<null>"}")

                        val effective = measurement ?: latestFromGraph
                        appendLine("\neffective value used by app:")
                        if (effective != null) {
                            appendLine("Value: ${effective.value}")
                            appendLine("ValueInMgPerDl: ${effective.valueInMgPerDl}")
                            appendLine("TrendArrow: ${effective.trendArrow}")
                            appendLine("FactoryTimestamp: ${effective.factoryTimestamp}")
                            appendLine("Timestamp: ${effective.timestamp}")
                            appendLine("Result: OK")
                        } else {
                            appendLine("<null>\nResult: FAIL\nReason: API returned no glucoseMeasurement and empty graphData.")
                        }
                    }
                }
                _apiDebugOutput.value = report
            } catch (e: Exception) {
                _apiDebugOutput.value = "Diagnostic failed: ${e.message}"
            } finally {
                _isApiDebugLoading.value = false
            }
        }
    }

    fun addRange(range: GlucoseOffsetRange) {
        viewModelScope.launch {
            val currentRanges = glucoseOffsetRanges.value.toMutableList().apply { 
                add(range)
                sortBy { it.min } 
            }
            preferenceManager.saveGlucoseOffsetRanges(currentRanges)
        }
    }

    fun addDefaultRange() {
        viewModelScope.launch {
            val currentRanges = glucoseOffsetRanges.value.toMutableList().apply { 
                add(GlucoseOffsetRange(0, 0, 0))
                sortBy { it.min } 
            }
            preferenceManager.saveGlucoseOffsetRanges(currentRanges)
        }
    }

    fun removeRange(range: GlucoseOffsetRange) {
        viewModelScope.launch {
            val currentRanges = glucoseOffsetRanges.value.toMutableList().apply { remove(range) }
            preferenceManager.saveGlucoseOffsetRanges(currentRanges)
        }
    }

    fun updateRange(oldRange: GlucoseOffsetRange, newRange: GlucoseOffsetRange) {
        viewModelScope.launch {
            val currentRanges = glucoseOffsetRanges.value.toMutableList()
            val index = currentRanges.indexOf(oldRange)
            if (index != -1) {
                currentRanges[index] = newRange
                currentRanges.sortBy { it.min }
                preferenceManager.saveGlucoseOffsetRanges(currentRanges)
            }
        }
    }

    fun applySuggestedRangeOffsets(minSamples: Int = 2) {
        viewModelScope.launch {
            val insightsByKey = rangeOffsetInsights.value
                .filter { it.sampleCount >= minSamples }
                .associateBy { insightKey(it.min, it.max) }

            val updated = glucoseOffsetRanges.value.map { range ->
                insightsByKey[insightKey(range.min, range.max)]?.let { insight ->
                    range.copy(offset = insight.suggestedOffset, percentage = insight.suggestedPercentage.roundToInt())
                } ?: range
            }
            preferenceManager.saveGlucoseOffsetRanges(updated)
        }
    }

    private fun insightKey(min: Int, max: Int?): String = "$min:${max ?: "inf"}"

    private data class CurrentGlucoseInputs(
        val current: GlucoseMeasurement?,
        val manualOffset: Int,
        val ranges: List<GlucoseOffsetRange>,
        val autoAdjust: Boolean,
        val autoRangeMode: AutoRangeOffsetMode
    )

    // --- Funciones de Insulina y Sensores ---
    
    // MEJORA: Limpia elementos borrados antes de guardar
    fun addInsulinDose(dose: InsulinDose) {
        viewModelScope.launch {
            val allDoses = preferenceManager.insulinDoses.first().toMutableList()
            val index = allDoses.indexOfFirst { it.id == dose.id }
            val updatedDose = dose.copy(updatedAtMs = System.currentTimeMillis())
            if (index != -1) {
                allDoses[index] = updatedDose
            } else {
                allDoses.add(updatedDose)
            }
            allDoses.sortByDescending { it.timestamp }
            preferenceManager.saveInsulinDoses(allDoses)
            sendWidgetUpdateBroadcast()
        }
    }

    fun removeInsulinDose(dose: InsulinDose) {
        viewModelScope.launch {
            val allDoses = preferenceManager.insulinDoses.first().toMutableList()
            val index = allDoses.indexOfFirst { it.id == dose.id }
            if (index != -1) {
                allDoses[index] = dose.copy(isDeleted = true, updatedAtMs = System.currentTimeMillis())
                preferenceManager.saveInsulinDoses(allDoses)
                sendWidgetUpdateBroadcast()
            }
        }
    }

    fun updateInsulinDose(oldDose: InsulinDose, newDose: InsulinDose) {
        viewModelScope.launch {
            val allDoses = preferenceManager.insulinDoses.first().toMutableList()
            val targetId = oldDose.id
            val index = allDoses.indexOfFirst { it.id == targetId }
            val updatedDose = newDose.copy(
                id = targetId,
                isDeleted = false,
                updatedAtMs = System.currentTimeMillis()
            )
            if (index != -1) {
                allDoses[index] = updatedDose
            } else {
                allDoses.add(updatedDose)
            }
            allDoses.sortByDescending { it.timestamp }
            preferenceManager.saveInsulinDoses(allDoses)
            sendWidgetUpdateBroadcast()
        }
    }

    fun updateSensorLog(log: SensorLog) {
        viewModelScope.launch {
            val allLogs = preferenceManager.sensorLogs.first().toMutableList()
            val index = allLogs.indexOfFirst { it.serialNumber == log.serialNumber }
            if (index != -1) {
                allLogs[index] = log.copy(updatedAtMs = System.currentTimeMillis())
                preferenceManager.saveSensorLogs(allLogs)
            }
        }
    }

    fun removeSensorLog(log: SensorLog) {
        viewModelScope.launch {
            val allLogs = preferenceManager.sensorLogs.first().toMutableList()
            val index = allLogs.indexOfFirst { it.serialNumber == log.serialNumber }
            if (index != -1) {
                allLogs[index] = log.copy(isDeleted = true, updatedAtMs = System.currentTimeMillis())
                preferenceManager.saveSensorLogs(allLogs)
            }
        }
    }

    fun addWatchSchedule(schedule: AlarmSchedule) {
        viewModelScope.launch {
            val current = watchNotificationSchedules.value.toMutableList().apply { add(schedule) }
            preferenceManager.saveWatchNotificationSchedules(current)
            syncWatchSchedulesMode(current)
        }
    }

    fun updateWatchSchedule(schedule: AlarmSchedule) {
        viewModelScope.launch {
            val current = watchNotificationSchedules.value.toMutableList()
            val index = current.indexOfFirst { it.id == schedule.id }
            if (index != -1) {
                current[index] = schedule
                preferenceManager.saveWatchNotificationSchedules(current)
                syncWatchSchedulesMode(current)
            }
        }
    }

    fun removeWatchSchedule(schedule: AlarmSchedule) {
        viewModelScope.launch {
            val current = watchNotificationSchedules.value.toMutableList().apply { removeIf { it.id == schedule.id } }
            preferenceManager.saveWatchNotificationSchedules(current)
            syncWatchSchedulesMode(current)
        }
    }

    fun addAlarmSchedule(schedule: AlarmSchedule) {
        viewModelScope.launch {
            val current = glucoseAlarmSchedules.value.toMutableList().apply { add(schedule) }
            preferenceManager.saveGlucoseAlarmSchedules(current)
        }
    }

    fun updateAlarmSchedule(schedule: AlarmSchedule) {
        viewModelScope.launch {
            val current = glucoseAlarmSchedules.value.toMutableList()
            val index = current.indexOfFirst { it.id == schedule.id }
            if (index != -1) {
                current[index] = schedule
                preferenceManager.saveGlucoseAlarmSchedules(current)
            }
        }
    }

    fun removeAlarmSchedule(schedule: AlarmSchedule) {
        viewModelScope.launch {
            val current = glucoseAlarmSchedules.value.toMutableList().apply { removeIf { it.id == schedule.id } }
            preferenceManager.saveGlucoseAlarmSchedules(current)
        }
    }

    private fun sendWidgetUpdateBroadcast() {
        val intent = Intent("com.tonio.libre2clock.ACTION_UPDATE_WIDGET")
        intent.setPackage(appContext.packageName)
        appContext.sendBroadcast(intent)
    }

    fun setWidgetCompactMode(enabled: Boolean) {
        viewModelScope.launch {
            preferenceManager.saveWidgetCompactMode(enabled)
            sendWidgetUpdateBroadcast()
        }
    }

    fun setWidgetShowInsulin(enabled: Boolean) {
        viewModelScope.launch {
            preferenceManager.saveWidgetShowInsulin(enabled)
            sendWidgetUpdateBroadcast()
        }
    }

    fun setWidgetShowRapidInsulin(enabled: Boolean) {
        viewModelScope.launch {
            preferenceManager.saveWidgetShowRapidInsulin(enabled)
            sendWidgetUpdateBroadcast()
        }
    }

    fun setWidgetShowSlowInsulin(enabled: Boolean) {
        viewModelScope.launch {
            preferenceManager.saveWidgetShowSlowInsulin(enabled)
            sendWidgetUpdateBroadcast()
        }
    }

    fun setWidgetShowFS(enabled: Boolean) {
        viewModelScope.launch {
            preferenceManager.saveWidgetShowFS(enabled)
            sendWidgetUpdateBroadcast()
        }
    }

    fun setWidgetShowLastUpdate(enabled: Boolean) {
        viewModelScope.launch {
            preferenceManager.saveWidgetShowLastUpdate(enabled)
            sendWidgetUpdateBroadcast()
        }
    }

    fun setWidgetBackgroundOpacity(opacity: Int) {
        viewModelScope.launch {
            preferenceManager.saveWidgetBackgroundOpacity(opacity)
            sendWidgetUpdateBroadcast()
        }
    }

    fun setWidgetUseTargetColorBg(enabled: Boolean) {
        viewModelScope.launch {
            preferenceManager.saveWidgetUseTargetColorBg(enabled)
            sendWidgetUpdateBroadcast()
        }
    }

    fun setWidgetInsulinDecimals(decimals: Int) {
        viewModelScope.launch {
            preferenceManager.saveWidgetInsulinDecimals(decimals)
            sendWidgetUpdateBroadcast()
        }
    }

    fun setWidgetStaleIndicator(enabled: Boolean) {
        viewModelScope.launch {
            preferenceManager.saveWidgetStaleIndicator(enabled)
            sendWidgetUpdateBroadcast()
        }
    }

    fun setWidgetDoubleTapSpeech(enabled: Boolean) {
        viewModelScope.launch {
            preferenceManager.saveWidgetDoubleTapSpeech(enabled)
            sendWidgetUpdateBroadcast()
        }
    }

    fun setWidgetDoubleTapTimeoutMs(timeoutMs: Int) {
        viewModelScope.launch {
            preferenceManager.saveWidgetDoubleTapTimeoutMs(timeoutMs)
            sendWidgetUpdateBroadcast()
        }
    }

    fun setTtsAnnounceOnTap(enabled: Boolean) {
        viewModelScope.launch { preferenceManager.saveTtsAnnounceOnTap(enabled) }
    }

    fun setTtsAnnouncePeriodic(enabled: Boolean) {
        viewModelScope.launch { preferenceManager.saveTtsAnnouncePeriodic(enabled) }
    }

    fun setTtsAnnounceOnAlert(enabled: Boolean) {
        viewModelScope.launch { preferenceManager.saveTtsAnnounceOnAlert(enabled) }
    }

    fun setTtsFormatDetailed(enabled: Boolean) {
        viewModelScope.launch { preferenceManager.saveTtsFormatDetailed(enabled) }
    }

    fun setTtsPeriodicIntervalMins(minutes: Int) {
        viewModelScope.launch { preferenceManager.saveTtsPeriodicIntervalMins(minutes) }
    }

    fun testVoiceAnnouncement() {
        val testMeasurement = GlucoseMeasurement(
            value = 110,
            calibratedValue = 110,
            trendArrow = 3,
            timestamp = System.currentTimeMillis().toString(),
            factoryTimestamp = System.currentTimeMillis().toString()
        )
        val voiceManager = com.tonio.libre2clock.util.GlucoseVoiceManager.getInstance(appContext)
        voiceManager.speakGlucose(testMeasurement, rapidIob = 1.5, slowIob = 12.0, isDetailed = ttsFormatDetailed.value)
    }

    fun speakCurrentGlucoseIfTapEnabled() {
        viewModelScope.launch {
            if (ttsAnnounceOnTap.value) {
                val current = currentGlucose.value ?: return@launch
                val rapidDoses = insulinDoses.value.filter { it.type == com.tonio.libre2clock.data.model.InsulinType.RAPID }
                val slowDoses = insulinDoses.value.filter { it.type == com.tonio.libre2clock.data.model.InsulinType.SLOW }
                val rapidIob = com.tonio.libre2clock.data.repository.InsulinProcessor.calculateTotalIOB(rapidDoses)
                val slowIob = com.tonio.libre2clock.data.repository.InsulinProcessor.calculateTotalIOB(slowDoses)
                val voiceManager = com.tonio.libre2clock.util.GlucoseVoiceManager.getInstance(appContext)
                voiceManager.speakGlucose(current, rapidIob, slowIob, isDetailed = ttsFormatDetailed.value)
            }
        }
    }

    fun refreshToken(onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            _isRefreshingToken.value = true
            try {
                val provider = preferenceManager.glucoseSourceProvider.first()
                if (provider == com.tonio.libre2clock.data.model.GlucoseSourceProvider.DEXCOM_SHARE) {
                    val dexcomCreds = credentialStore.getDexcomCredentials()
                    if (dexcomCreds == null) {
                        val msg = appContext.getString(R.string.auth_refresh_no_creds)
                        onResult(false, msg)
                        return@launch
                    }
                    val (accountName, password) = dexcomCreds
                    val region = preferenceManager.dexcomServerRegion.first()
                    val result = com.tonio.libre2clock.data.api.DexcomService.login(accountName, password, region)
                    if (result.isSuccess) {
                        repository.fetchLatestGlucose()
                        sendWidgetUpdateBroadcast()
                        val msg = appContext.getString(R.string.auth_refresh_success)
                        onResult(true, msg)
                    } else {
                        val errorMsg = result.exceptionOrNull()?.localizedMessage ?: "Dexcom auth error"
                        val msg = appContext.getString(R.string.auth_refresh_error, errorMsg)
                        onResult(false, msg)
                    }
                } else {
                    // LibreLinkUp
                    val creds = credentialStore.getCredentials()
                    if (creds == null) {
                        val msg = appContext.getString(R.string.auth_refresh_no_creds)
                        onResult(false, msg)
                        return@launch
                    }
                    val (email, password) = creds
                    val reauthResult = com.tonio.libre2clock.data.api.LibreService.performSilentReauth(email, password)
                    if (reauthResult.isSuccess) {
                        val loginData = reauthResult.getOrNull()
                        val newToken = loginData?.authTicket?.token
                        val newUserId = loginData?.user?.id
                        if (!newToken.isNullOrBlank() && !newUserId.isNullOrBlank()) {
                            preferenceManager.saveAuth(newToken, newUserId)
                            repository.fetchLatestGlucose()
                            sendWidgetUpdateBroadcast()
                            val msg = appContext.getString(R.string.auth_refresh_success)
                            onResult(true, msg)
                        } else {
                            val msg = appContext.getString(R.string.auth_refresh_error, "Token de respuesta vacío")
                            onResult(false, msg)
                        }
                    } else {
                        val errorMsg = reauthResult.exceptionOrNull()?.localizedMessage ?: "Error de re-autenticación"
                        val msg = appContext.getString(R.string.auth_refresh_error, errorMsg)
                        onResult(false, msg)
                    }
                }
            } catch (e: Exception) {
                val msg = appContext.getString(R.string.auth_refresh_error, e.localizedMessage ?: "Error desconocido")
                onResult(false, msg)
            } finally {
                _isRefreshingToken.value = false
            }
        }
    }

    fun setNightscoutEnabled(enabled: Boolean) = viewModelScope.launch { preferenceManager.saveNightscoutEnabled(enabled) }
    fun setNightscoutUrl(url: String) = viewModelScope.launch { preferenceManager.saveNightscoutUrl(url) }
    fun setNightscoutApiSecret(secret: String) = viewModelScope.launch { preferenceManager.saveNightscoutApiSecret(secret) }
    fun setNightscoutUseCalibrated(useCalibrated: Boolean) = viewModelScope.launch { preferenceManager.saveNightscoutUseCalibrated(useCalibrated) }
    fun setXdripBroadcastEnabled(enabled: Boolean) = viewModelScope.launch { preferenceManager.saveXdripBroadcastEnabled(enabled) }

    val healthConnectEnabled: StateFlow<Boolean> = preferenceManager.healthConnectEnabled.stateInDefault(false)
    private val _hasHealthConnectPermissions = MutableStateFlow(false)
    val hasHealthConnectPermissions: StateFlow<Boolean> = _hasHealthConnectPermissions.asStateFlow()
    private val _healthConnectSteps24h = MutableStateFlow<Long?>(null)
    val healthConnectSteps24h: StateFlow<Long?> = _healthConnectSteps24h.asStateFlow()

    fun setHealthConnectEnabled(enabled: Boolean) = viewModelScope.launch {
        preferenceManager.saveHealthConnectEnabled(enabled)
    }

    fun refreshHealthConnectStatus() {
        viewModelScope.launch {
            val hasPerms = com.tonio.libre2clock.util.HealthConnectManager.hasAllPermissions(appContext)
            _hasHealthConnectPermissions.value = hasPerms
            if (hasPerms) {
                _healthConnectSteps24h.value = com.tonio.libre2clock.util.HealthConnectManager.readRecentSteps(appContext).getOrNull()
            } else {
                _healthConnectSteps24h.value = null
            }
        }
    }

    fun syncToHealthConnectNow(onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            _isTestingNightscout.value = true
            try {
                val hasPerms = com.tonio.libre2clock.util.HealthConnectManager.hasAllPermissions(appContext)
                _hasHealthConnectPermissions.value = hasPerms
                if (!hasPerms) {
                    onResult(false, appContext.getString(R.string.health_connect_permissions_missing))
                    return@launch
                }
                val history = repository.historicalGlucose.first().take(500)
                val useCal = nightscoutUseCalibrated.value
                val gRes = com.tonio.libre2clock.util.HealthConnectManager.syncGlucoseReadings(appContext, history, useCal)
                val cRes = com.tonio.libre2clock.util.HealthConnectManager.syncCarbsFromDoses(appContext, insulinDoses.value)
                _healthConnectSteps24h.value = com.tonio.libre2clock.util.HealthConnectManager.readRecentSteps(appContext).getOrNull()

                val total = (gRes.getOrDefault(0)) + (cRes.getOrDefault(0))
                if (gRes.isSuccess && cRes.isSuccess) {
                    onResult(true, appContext.resources.getQuantityString(R.plurals.health_connect_sync_success, total, total))
                } else {
                    val err = gRes.exceptionOrNull()?.localizedMessage ?: cRes.exceptionOrNull()?.localizedMessage ?: "Error"
                    onResult(false, err)
                }
            } finally {
                _isTestingNightscout.value = false
            }
        }
    }

    fun testNightscoutConnection(onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            _isTestingNightscout.value = true
            try {
                val url = nightscoutUrl.value
                val secret = nightscoutApiSecret.value
                val useCal = nightscoutUseCalibrated.value
                val current = currentGlucose.value ?: GlucoseMeasurement(
                    value = 110,
                    calibratedValue = 110,
                    trendArrow = 3,
                    timestamp = System.currentTimeMillis().toString(),
                    factoryTimestamp = System.currentTimeMillis().toString()
                )

                val result = com.tonio.libre2clock.util.NightscoutManager.uploadGlucose(
                    nightscoutUrl = url,
                    apiSecret = secret,
                    measurement = current,
                    useCalibrated = useCal
                )

                if (result.isSuccess) {
                    onResult(true, result.getOrDefault("Conexión con Nightscout exitosa"))
                } else {
                    val err = result.exceptionOrNull()?.localizedMessage ?: "Error de conexión"
                    onResult(false, err)
                }
            } catch (e: Exception) {
                onResult(false, "Error: ${e.localizedMessage}")
            } finally {
                _isTestingNightscout.value = false
            }
        }
    }

    fun syncNightscoutTreatments(onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            _isTestingNightscout.value = true
            try {
                val url = nightscoutUrl.value
                val secret = nightscoutApiSecret.value
                val doses = insulinDoses.value
                val caps = capillaryReadings.value
                val sensors = sensorLogs.value

                val result = com.tonio.libre2clock.util.NightscoutManager.uploadTreatmentsBatch(
                    nightscoutUrl = url,
                    apiSecret = secret,
                    doses = doses,
                    capillaries = caps,
                    sensorLogs = sensors
                )

                result.fold(
                    onSuccess = { count ->
                        onResult(true, appContext.resources.getQuantityString(R.plurals.nightscout_sync_treatments_success, count, count))
                    },
                    onFailure = { err ->
                        onResult(false, err.localizedMessage ?: "Error")
                    }
                )
            } catch (e: Exception) {
                onResult(false, "Error: ${e.localizedMessage}")
            } finally {
                _isTestingNightscout.value = false
            }
        }
    }
}