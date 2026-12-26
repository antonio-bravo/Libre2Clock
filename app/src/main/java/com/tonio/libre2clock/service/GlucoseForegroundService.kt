package com.tonio.libre2clock.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.tonio.libre2clock.MainActivity
import com.tonio.libre2clock.data.model.AlarmSchedule
import com.tonio.libre2clock.data.model.AutoRangeOffsetMode
import com.tonio.libre2clock.data.model.CapillaryMeasurement
import com.tonio.libre2clock.data.model.GlucoseMeasurement
import com.tonio.libre2clock.data.model.GlucoseOffsetRange
import com.tonio.libre2clock.data.model.WatchNotificationMode
import com.tonio.libre2clock.data.repository.GlucoseProcessor
import com.tonio.libre2clock.data.repository.GlucoseRepository
import com.tonio.libre2clock.data.repository.GlucoseRepositoryImpl
import com.tonio.libre2clock.data.repository.InsulinProcessor
import com.tonio.libre2clock.data.repository.PreferenceManager
import com.tonio.libre2clock.widget.GlucoseWidgetProvider
import com.tonio.libre2clock.di.AppContainer
import com.tonio.libre2clock.util.EventLogManager
import com.tonio.libre2clock.util.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.tonio.libre2clock.util.EmergencyAlertDispatcher
import com.tonio.libre2clock.util.EmergencyLocationManager
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class GlucoseForegroundService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var repository: GlucoseRepository
    private lateinit var repositoryImpl: GlucoseRepositoryImpl
    private lateinit var preferenceManager: PreferenceManager
    private lateinit var eventLogger: EventLogManager
    private lateinit var locationManager: EmergencyLocationManager
    private lateinit var emergencyDispatcher: EmergencyAlertDispatcher
    
    private var syncJob: Job? = null
    private var lastWatchAlertEpochMinute: Long = -1L
    private var lastLowAlarmAtMillis: Long = 0L
    private var lastHighAlarmAtMillis: Long = 0L
    private var lastCustomAlarmAtMillis: Long = 0L
    private var lastPredictiveAlarmAtMillis: Long = 0L
    private var lastForegroundNotificationContent: String? = null
    private var consecutiveFetchFailures: Int = 0
    private var noDataNotificationShown: Boolean = false
    
    // ✅ CORRECCIÓN: Bandera para garantizar que initialize() se llame solo una vez
    private var isRepositoryInitialized = false

    private data class ParsedSchedule(
        val original: AlarmSchedule,
        val start: LocalTime,
        val end: LocalTime
    )

    private data class ServiceConfig(
        val watchAlertsEnabled: Boolean,
        val predictiveAlarmsEnabled: Boolean,
        val watchNotificationMode: WatchNotificationMode,
        val watchAlertIntervalMinutes: Int,
        val watchAlertStartMinute: Int,
        val lowGlucoseAlarmEnabled: Boolean,
        val highGlucoseAlarmEnabled: Boolean,
        val lowGlucoseThreshold: Int,
        val highGlucoseThreshold: Int,
        val customGlucoseAlarmEnabled: Boolean,
        val customGlucoseThreshold: Int,
        val customGlucoseAlarmDirection: String,
        val customGlucoseValueType: String,
        val customGlucoseOnlyOnCrossing: Boolean,
        val lastCustomGlucoseValue: Int?,
        val useCalibratedForAlarms: Boolean,
        val parsedWatchSchedules: List<ParsedSchedule>,
        val parsedAlarmSchedules: List<ParsedSchedule>,
        val batteryLowThreshold: Int,
        val batteryCriticalThreshold: Int,
        val disableFastOnSlowCharge: Boolean,
        val glucoseOffset: Int,
        val glucoseOffsetRanges: List<GlucoseOffsetRange>,
        val autoAdjustEnabled: Boolean,
        val autoRangeOffsetMode: AutoRangeOffsetMode,
        val capillaryReadings: List<CapillaryMeasurement>,
        val activeSensorSn: String? = null
    ) {
        val hasActiveAlerts: Boolean
            get() = watchNotificationMode != WatchNotificationMode.OFF || 
                    lowGlucoseAlarmEnabled || highGlucoseAlarmEnabled || customGlucoseAlarmEnabled ||
                    predictiveAlarmsEnabled ||
                    parsedWatchSchedules.isNotEmpty() || parsedAlarmSchedules.isNotEmpty()
    }

    private lateinit var configState: StateFlow<ServiceConfig>

    companion object {
        const val ACTION_POLL_GLUCOSE = "com.tonio.libre2clock.ACTION_POLL_GLUCOSE"
        const val CHANNEL_ID = "glucose_monitoring_channel"
        const val ALERT_CHANNEL_ID = "glucose_alerts_v2"
        
        const val NOTIFICATION_ID = 1
        const val WATCH_ALERT_NOTIFICATION_ID = 2
        const val GLUCOSE_ALARM_NOTIFICATION_ID = 3
        const val NO_DATA_NOTIFICATION_ID = 5
        const val TEST_NOTIFICATION_ID = 999
        private const val MAX_READING_AGE_MINUTES = 15L
        private const val FETCH_FAILURES_FOR_NO_DATA_ALERT = 3

        fun cancelScheduledPollAlarm(context: Context) {
            val appContext = context.applicationContext
            val alarmManager = appContext.getSystemService(ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(appContext, GlucoseAlarmReceiver::class.java).apply {
                action = ACTION_POLL_GLUCOSE
            }
            val pendingIntent = PendingIntent.getBroadcast(
                appContext,
                0,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            ) ?: return
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }

        /**
         * Evaluates threshold alarms from GlucoseAlarmReceiver's goAsync fallback path
         * when Android restricts starting the foreground service from the background.
         */
        suspend fun evaluateFallbackAlarms(context: Context, measurement: GlucoseMeasurement) {
            val appContext = context.applicationContext
            val pm = AppContainer.providePreferenceManager(appContext)
            val offset = pm.glucoseOffset.first()
            val ranges = pm.glucoseOffsetRanges.first()
            val autoAdjust = pm.autoAdjustEnabled.first()
            val autoMode = pm.autoRangeOffsetMode.first()
            val caps = pm.capillaryReadings.first().filter { !it.isDeleted }
            val logs = pm.sensorLogs.first().filter { !it.isDeleted }
            val activeSn = pm.activeSensorSerialNumber.first()
            val calcCtx = GlucoseProcessor.buildContext(autoMode, ranges, caps, logs, activeSn)
            val processed = GlucoseProcessor.process(
                measurement = measurement,
                manualOffset = offset,
                userRanges = ranges,
                autoAdjustEnabled = autoAdjust,
                autoRangeOffsetMode = autoMode,
                capillaryReadings = caps,
                context = calcCtx,
                activeSensorSn = activeSn
            )
            if (GlucoseProcessor.isMeasurementStale(processed, MAX_READING_AGE_MINUTES)) return

            val useCal = pm.useCalibratedForAlarms.first()
            val valueToCheck = if (useCal) processed.calibratedValue else processed.value
            if (valueToCheck <= 0) return
            val now = System.currentTimeMillis()
            val snoozeUntil = pm.alarmSnoozeUntilMs.first()
            if (com.tonio.libre2clock.util.AlertSnoozeHelper.isAlarmSnoozed(now, snoozeUntil, valueToCheck)) return

            val lowEnabled = pm.lowGlucoseAlarmEnabled.first()
            val lowThreshold = pm.lowGlucoseThreshold.first()
            val highEnabled = pm.highGlucoseAlarmEnabled.first()
            val highThreshold = pm.highGlucoseThreshold.first()
            val isLow = lowEnabled && valueToCheck < lowThreshold
            val isHigh = highEnabled && valueToCheck > highThreshold
            if (!isLow && !isHigh) return

            val unit = pm.glucoseUnit.first()
            val dual = com.tonio.libre2clock.util.GlucoseUnitConverter.formatDualValue(processed.value, processed.calibratedValue, unit)
            val unitLabel = com.tonio.libre2clock.util.GlucoseUnitConverter.unitLabel(unit)
            val trend = GlucoseProcessor.getTrendArrowSymbol(processed.trendArrow)
            val alarmText = if (isLow) "Low glucose alarm" else "High glucose alarm"
            val nm = appContext.getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val notification = NotificationCompat.Builder(appContext, ALERT_CHANNEL_ID)
                .setContentTitle("$dual $unitLabel  $trend")
                .setContentText(alarmText)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(
                    NotificationCompat.Builder(appContext, ALERT_CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.stat_notify_sync)
                        .setContentTitle(appContext.getString(com.tonio.libre2clock.R.string.notification_public_title))
                        .setContentText(appContext.getString(com.tonio.libre2clock.R.string.notification_public_text))
                        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                        .build()
                )
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setAutoCancel(true)
                .build()
            nm.notify(GLUCOSE_ALARM_NOTIFICATION_ID, notification)
        }
        
        const val TEST_ALERT_TIMEOUT_MS = 15 * 60 * 1000L
        const val WATCH_ALERT_TIMEOUT_MS = 10 * 60 * 1000L
        const val GLUCOSE_ALARM_COOLDOWN_MS = 15 * 60 * 1000L
        const val LOW_GLUCOSE_THRESHOLD = 70
        const val HIGH_GLUCOSE_THRESHOLD = 180

        fun scheduleNextPollAlarm(context: Context, delayMs: Long) {
            val appContext = context.applicationContext
            val alarmManager = appContext.getSystemService(ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(appContext, GlucoseAlarmReceiver::class.java).apply {
                action = ACTION_POLL_GLUCOSE
            }
            val pendingIntent = PendingIntent.getBroadcast(
                appContext,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val triggerAtMillis = System.currentTimeMillis() + delayMs

            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            } catch (_: SecurityException) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        preferenceManager = AppContainer.providePreferenceManager(applicationContext)
        repositoryImpl = AppContainer.provideGlucoseRepository(applicationContext)
        eventLogger = AppContainer.provideEventLogManager(applicationContext)
        locationManager = EmergencyLocationManager(applicationContext)
        emergencyDispatcher = EmergencyAlertDispatcher(applicationContext)
        repository = repositoryImpl
        
        // ✅ CORRECCIÓN: Se eliminó repositoryImpl.initialize() de aquí porque no es un contexto suspend
        
        createNotificationChannel()
        initializeConfigState()
    }

    private fun initializeConfigState() {
        val alertConfigFlow = combine(
            combine(
                preferenceManager.watchAlertsEnabled,
                preferenceManager.watchNotificationMode,
                preferenceManager.watchAlertIntervalMinutes,
                preferenceManager.watchAlertStartMinute
            ) { enabled, mode, interval, startMinute ->
                AlertConfigPart1(enabled, mode, interval, startMinute)
            },
            combine(
                combine(
                    preferenceManager.lowGlucoseAlarmEnabled,
                    preferenceManager.highGlucoseAlarmEnabled,
                    preferenceManager.lowGlucoseThreshold,
                    preferenceManager.highGlucoseThreshold
                ) { low, high, lowTh, highTh ->
                    AlertConfigPart2(low, high, lowTh, highTh)
                },
                combine(
                    combine(
                        preferenceManager.customGlucoseAlarmEnabled,
                        preferenceManager.customGlucoseThreshold,
                        preferenceManager.customGlucoseAlarmDirection
                    ) { customOn, customTh, customDir ->
                        Triple(customOn, customTh, customDir)
                    },
                    combine(
                        preferenceManager.customGlucoseValueType,
                        preferenceManager.customGlucoseOnlyOnCrossing,
                        preferenceManager.lastCustomGlucoseValue
                    ) { customType, customCrossing, lastVal ->
                        Triple(customType, customCrossing, lastVal)
                    }
                ) { c1, c2 ->
                    AlertConfigPart3(c1.first, c1.second, c1.third, c2.first, c2.second, c2.third)
                },
                combine(
                    preferenceManager.useCalibratedForAlarms,
                    preferenceManager.predictiveAlarmsEnabled
                ) { cal, predictive ->
                    Pair(cal, predictive)
                }
            ) { part2, part3, part4 ->
                AlertConfigParts(part2, part3, part4.first, part4.second)
            }
        ) { part1, parts ->
            AlertConfig(
                enabled = part1.enabled,
                predictive = parts.predictive,
                mode = part1.mode,
                interval = part1.interval,
                startMinute = part1.startMinute,
                lowEnabled = parts.p2.low,
                highEnabled = parts.p2.high,
                lowThreshold = parts.p2.lowThreshold,
                highThreshold = parts.p2.highThreshold,
                customEnabled = parts.p3.customEnabled,
                customThreshold = parts.p3.customThreshold,
                customDirection = parts.p3.customDirection,
                customValueType = parts.p3.customValueType,
                customOnlyOnCrossing = parts.p3.customOnlyOnCrossing,
                lastCustomValue = parts.p3.lastCustomValue,
                useCalibrated = parts.cal
            )
        }

        val scheduleConfigFlow = combine(
            preferenceManager.watchNotificationSchedules,
            preferenceManager.glucoseAlarmSchedules
        ) { watch, alarm -> 
            ScheduleConfig(parseSchedules(watch), parseSchedules(alarm)) 
        }

        val batteryConfigFlow = combine(
            preferenceManager.batteryLowThreshold,
            preferenceManager.batteryCriticalThreshold,
            preferenceManager.disableFastRefreshOnSlowCharge
        ) { low, crit, disable -> 
            BatteryConfig(low, crit, disable) 
        }

        val glucoseConfigFlow = combine(
            combine(
                preferenceManager.glucoseOffset,
                preferenceManager.glucoseOffsetRanges,
                preferenceManager.autoAdjustEnabled
            ) { offset, ranges, autoAdjust -> Triple(offset, ranges, autoAdjust) },
            combine(
                preferenceManager.autoRangeOffsetMode,
                preferenceManager.capillaryReadings,
                preferenceManager.activeSensorSerialNumber
            ) { autoMode, capillaries, activeSn -> Triple(autoMode, capillaries, activeSn) }
        ) { part1, part2 ->
            GlucoseConfig(
                offset = part1.first,
                ranges = part1.second,
                autoAdjust = part1.third,
                autoMode = part2.first,
                capillaries = part2.second,
                activeSensorSn = part2.third
            )
        }

        configState = combine(
            alertConfigFlow, scheduleConfigFlow, batteryConfigFlow, glucoseConfigFlow
        ) { alert, schedule, battery, glucose ->
            ServiceConfig(
                watchAlertsEnabled = alert.enabled,
                predictiveAlarmsEnabled = alert.predictive,
                watchNotificationMode = alert.mode,
                watchAlertIntervalMinutes = alert.interval.coerceIn(5, 180),
                watchAlertStartMinute = alert.startMinute.coerceIn(0, 59),
                lowGlucoseAlarmEnabled = alert.lowEnabled,
                highGlucoseAlarmEnabled = alert.highEnabled,
                lowGlucoseThreshold = alert.lowThreshold,
                highGlucoseThreshold = alert.highThreshold,
                customGlucoseAlarmEnabled = alert.customEnabled,
                customGlucoseThreshold = alert.customThreshold,
                customGlucoseAlarmDirection = alert.customDirection,
                customGlucoseValueType = alert.customValueType,
                customGlucoseOnlyOnCrossing = alert.customOnlyOnCrossing,
                lastCustomGlucoseValue = alert.lastCustomValue,
                useCalibratedForAlarms = alert.useCalibrated,
                parsedWatchSchedules = schedule.watch,
                parsedAlarmSchedules = schedule.alarm,
                batteryLowThreshold = battery.low,
                batteryCriticalThreshold = battery.critical,
                disableFastOnSlowCharge = battery.disableFast,
                glucoseOffset = glucose.offset,
                glucoseOffsetRanges = glucose.ranges,
                autoAdjustEnabled = glucose.autoAdjust,
                autoRangeOffsetMode = glucose.autoMode,
                capillaryReadings = glucose.capillaries,
                activeSensorSn = glucose.activeSensorSn
            )
        }.stateIn(serviceScope, SharingStarted.Eagerly, ServiceConfig(
            watchAlertsEnabled = false, predictiveAlarmsEnabled = true, watchNotificationMode = WatchNotificationMode.OFF,
            watchAlertIntervalMinutes = 60, watchAlertStartMinute = 0, lowGlucoseAlarmEnabled = false,
            highGlucoseAlarmEnabled = false, lowGlucoseThreshold = 70, highGlucoseThreshold = 180,
            customGlucoseAlarmEnabled = false, customGlucoseThreshold = 140, customGlucoseAlarmDirection = "ABOVE",
            customGlucoseValueType = "CALIBRATED", customGlucoseOnlyOnCrossing = true, lastCustomGlucoseValue = null,
            useCalibratedForAlarms = true, parsedWatchSchedules = emptyList(),
            parsedAlarmSchedules = emptyList(), batteryLowThreshold = 15, batteryCriticalThreshold = 5,
            disableFastOnSlowCharge = true, glucoseOffset = 0, glucoseOffsetRanges = emptyList(),
            autoAdjustEnabled = false, autoRangeOffsetMode = AutoRangeOffsetMode.OFF, capillaryReadings = emptyList()
        ))
    }

    private fun parseSchedules(schedules: List<AlarmSchedule>): List<ParsedSchedule> {
        return schedules.filter { it.isEnabled }.mapNotNull { schedule ->
            try {
                ParsedSchedule(
                    original = schedule,
                    start = LocalTime.parse(schedule.startTime),
                    end = LocalTime.parse(schedule.endTime)
                )
            } catch (e: Exception) {
                null
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "TEST_NOTIFICATION") {
            triggerTestNotification()
            return START_NOT_STICKY
        }

        val notification = createNotification("Monitorizando glucosa...")
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        
        val isPollAction = intent?.action == ACTION_POLL_GLUCOSE
        triggerSinglePoll(isFirstPoll = !isPollAction)

        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        eventLogger.log(
            LogLevel.WARNING,
            "ServiceSync",
            "Foreground service timeout reached for type $fgsType. Stopping service safely to avoid crash."
        )
        stopSelf(startId)
    }

    private fun triggerSinglePoll(isFirstPoll: Boolean) {
        syncJob?.cancel()
        syncJob = serviceScope.launch {
            var pollingIntervalMs = 60_000L
            try {
                // ✅ CORRECCIÓN: Inicialización segura dentro del contexto suspend, ejecutada solo una vez
                if (!isRepositoryInitialized) {
                    repositoryImpl.initialize()
                    isRepositoryInitialized = true
                }
                
                val config = configState.value
                val fetchResult = repository.fetchLatestGlucose()
                val measurement = fetchResult.getOrNull()
                
                if (measurement != null) {
                    consecutiveFetchFailures = 0
                    if (noDataNotificationShown) {
                        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                        nm.cancel(NO_DATA_NOTIFICATION_ID)
                        noDataNotificationShown = false
                    }
                    val processed = processMeasurement(measurement, config)
                    val isStale = GlucoseProcessor.isMeasurementStale(processed, MAX_READING_AGE_MINUTES)
                    updateNotification(processed)
                    maybeSendWatchAlert(processed, config)
                    // No evaluar alarmas clínicas, predictiva ni SOS con lecturas antiguas (> 15 min)
                    if (!isStale) {
                        maybeSendGlucoseAlarms(processed, config)
                        maybeSendPredictiveHypoAlert(processed, config)
                        maybeSendEmergencySosAlert(processed)
                    }
                    maybeVoiceAnnounce(processed, config)
                    maybeSyncNightscout(processed)
                    maybeSyncHealthConnect(processed)
                    maybeSyncCloudLive(processed)
                    maybeBroadcastXdrip(processed)
                } else {
                    consecutiveFetchFailures++
                    fetchResult.exceptionOrNull()?.let { error ->
                        eventLogger.log(LogLevel.WARNING, "ServiceSync", "Fetch failed ($consecutiveFetchFailures): ${error.message}")
                    }
                    if (consecutiveFetchFailures >= FETCH_FAILURES_FOR_NO_DATA_ALERT && !noDataNotificationShown) {
                        sendNoDataNotification()
                        noDataNotificationShown = true
                    }
                    GlucoseWidgetProvider.triggerUpdate(this@GlucoseForegroundService)
                }

                val batteryState = getDetailedBatteryStatus(config)
                pollingIntervalMs = calculatePollingInterval(isFirstPoll, batteryState, config)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                eventLogger.log(LogLevel.ERROR, "ServiceSync", "Unexpected poll error: ${e.javaClass.simpleName}: ${e.message}")
                pollingIntervalMs = 60_000L
            } finally {
                // Garantiza que la cadena de alarmas nunca se rompa por una excepción en el sondeo
                scheduleNextAlarm(pollingIntervalMs)
            }
        }
    }

    private fun scheduleNextAlarm(delayMs: Long) {
        scheduleNextPollAlarm(this, delayMs)
    }

    private fun calculatePollingInterval(firstPoll: Boolean, batteryState: BatteryState, config: ServiceConfig): Long {
        return when {
            firstPoll -> 60_000L
            batteryState == BatteryState.CRITICAL -> 900_000L
            batteryState == BatteryState.LOW && config.hasActiveAlerts -> 300_000L
            batteryState == BatteryState.LOW -> 900_000L
            batteryState == BatteryState.SLOW_CHARGING && config.disableFastOnSlowCharge -> 300_000L
            config.hasActiveAlerts -> 60_000L
            else -> 300_000L
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    private fun createNotificationChannel() {
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        val channel = NotificationChannel(CHANNEL_ID, "Glucose Monitoring", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows current glucose readings"
        }
        notificationManager.createNotificationChannel(channel)

        val alertChannel = NotificationChannel(ALERT_CHANNEL_ID, "Glucose Alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Notifications for glucose tests and alerts"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 500, 200, 500)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        notificationManager.createNotificationChannel(alertChannel)
    }

    private fun createNotification(content: String): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Libre2Clock")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersionOf(CHANNEL_ID))
            .build()
    }

    /**
     * Versión pública (pantalla de bloqueo) de una notificación: nunca incluye el valor de glucosa.
     */
    private fun publicVersionOf(channelId: String): Notification =
        NotificationCompat.Builder(this, channelId)
            .setContentTitle(getString(com.tonio.libre2clock.R.string.notification_public_title))
            .setContentText(getString(com.tonio.libre2clock.R.string.notification_public_text))
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .build()

    @Volatile
    private var currentGlucoseUnit: com.tonio.libre2clock.data.model.GlucoseUnit = com.tonio.libre2clock.data.model.GlucoseUnit.MG_DL

    private fun updateNotification(measurement: GlucoseMeasurement) {
        val trendStr = GlucoseProcessor.getTrendArrowSymbol(measurement.trendArrow)
        val dualValue = com.tonio.libre2clock.util.GlucoseUnitConverter.formatDualValue(measurement.value, measurement.calibratedValue, currentGlucoseUnit)
        val unitLabel = com.tonio.libre2clock.util.GlucoseUnitConverter.unitLabel(currentGlucoseUnit)
        val content = "$dualValue $unitLabel $trendStr"
        
        // Notify widget to update explicitly regardless of content change
        GlucoseWidgetProvider.triggerUpdate(this)
        
        if (content == lastForegroundNotificationContent) return
        
        lastForegroundNotificationContent = content
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIFICATION_ID, createNotification(content))
    }

    private fun getDetailedBatteryStatus(config: ServiceConfig): BatteryState {
        val batteryIntent = ContextCompat.registerReceiver(
            this,
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        ) ?: return BatteryState.NORMAL
        
        val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugType = batteryIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)

        if (level < 0 || scale <= 0) return BatteryState.NORMAL
        val batteryPercent = (level * 100) / scale

        return when {
            batteryPercent <= config.batteryCriticalThreshold -> BatteryState.CRITICAL
            batteryPercent <= config.batteryLowThreshold -> BatteryState.LOW
            status == BatteryManager.BATTERY_STATUS_CHARGING && plugType == BatteryManager.BATTERY_PLUGGED_USB -> BatteryState.SLOW_CHARGING
            else -> BatteryState.NORMAL
        }
    }

    private enum class BatteryState { NORMAL, LOW, CRITICAL, SLOW_CHARGING }

    private fun processMeasurement(measurement: GlucoseMeasurement, config: ServiceConfig): GlucoseMeasurement {
        return GlucoseProcessor.process(
            measurement = measurement,
            manualOffset = config.glucoseOffset,
            userRanges = config.glucoseOffsetRanges,
            autoAdjustEnabled = config.autoAdjustEnabled,
            autoRangeOffsetMode = config.autoRangeOffsetMode,
            capillaryReadings = config.capillaryReadings,
            activeSensorSn = config.activeSensorSn
        )
    }

    private fun triggerTestNotification() {
        serviceScope.launch {
            val fetchResult = repository.fetchLatestGlucose()
            val measurement = fetchResult.getOrNull()
                ?: repository.currentGlucose.first()
                ?: repository.historicalGlucose.first().firstOrNull()
            
            val fetchErrorMessage = fetchResult.exceptionOrNull()?.message?.trim()?.takeIf { it.isNotEmpty() }
            val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

            val notification = if (measurement != null) {
                val config = configState.value
                val processed = processMeasurement(measurement, config)
                val plainTitle = buildWatchPlainTitle(processed)
                val dualValue = GlucoseProcessor.formatDualValue(processed.value, processed.calibratedValue)
                val styledTitle = buildWatchStyledTitle(plainTitle, dualValue)

                NotificationCompat.Builder(this@GlucoseForegroundService, ALERT_CHANNEL_ID)
                    .setContentTitle(styledTitle)
                    .setContentText(plainTitle)
                    .setSmallIcon(android.R.drawable.stat_notify_sync)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setPublicVersion(publicVersionOf(ALERT_CHANNEL_ID))
                    .setDefaults(NotificationCompat.DEFAULT_ALL)
                    .setStyle(NotificationCompat.BigTextStyle().setBigContentTitle(styledTitle).bigText(styledTitle))
                    .setVibrate(longArrayOf(0, 500, 200, 500))
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setTimeoutAfter(TEST_ALERT_TIMEOUT_MS)
                    .build()
            } else {
                NotificationCompat.Builder(this@GlucoseForegroundService, ALERT_CHANNEL_ID)
                    .setContentTitle("No glucose data")
                    .setContentText(fetchErrorMessage ?: "No se pudo obtener lectura actual")
                    .setSmallIcon(android.R.drawable.stat_notify_sync)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setPublicVersion(publicVersionOf(ALERT_CHANNEL_ID))
                    .setDefaults(NotificationCompat.DEFAULT_ALL)
                    .setVibrate(longArrayOf(0, 500, 200, 500))
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setTimeoutAfter(TEST_ALERT_TIMEOUT_MS)
                    .build()
            }

            notificationManager.notify(TEST_NOTIFICATION_ID, notification)
        }
    }

    private fun maybeVoiceAnnounce(measurement: GlucoseMeasurement, config: ServiceConfig) {
        serviceScope.launch {
            try {
                val ttsPeriodic = preferenceManager.ttsAnnouncePeriodic.first()
                val ttsAlerts = preferenceManager.ttsAnnounceOnAlert.first()
                val ttsDetailed = preferenceManager.ttsFormatDetailed.first()

                val isAlert = measurement.trendArrow == 1 || measurement.trendArrow == 5 ||
                    measurement.calibratedValue < config.lowGlucoseThreshold ||
                    measurement.calibratedValue > config.highGlucoseThreshold

                if (ttsPeriodic || (ttsAlerts && isAlert)) {
                    val insulinDoses = preferenceManager.insulinDoses.first()
                    val activeDoses = insulinDoses.filter { !it.isDeleted }
                    val rapidDoses = activeDoses.filter { it.type == com.tonio.libre2clock.data.model.InsulinType.RAPID }
                    val slowDoses = activeDoses.filter { it.type == com.tonio.libre2clock.data.model.InsulinType.SLOW }
                    val rapidIob = com.tonio.libre2clock.data.repository.InsulinProcessor.calculateTotalIOB(rapidDoses)
                    val slowIob = com.tonio.libre2clock.data.repository.InsulinProcessor.calculateTotalIOB(slowDoses)

                    val unit = preferenceManager.glucoseUnit.first()
                    currentGlucoseUnit = unit
                    val voiceManager = com.tonio.libre2clock.util.GlucoseVoiceManager.getInstance(applicationContext)
                    voiceManager.speakGlucose(measurement, rapidIob, slowIob, isDetailed = ttsDetailed, glucoseUnit = unit)
                }
            } catch (e: Exception) {
                // Ignore TTS failures in background
            }
        }
    }

    private fun maybeSyncNightscout(measurement: GlucoseMeasurement) {
        serviceScope.launch {
            try {
                val enabled = preferenceManager.nightscoutEnabled.first()
                if (!enabled) return@launch

                val url = preferenceManager.nightscoutUrl.first()
                val secret = preferenceManager.nightscoutApiSecret.first()
                val useCal = preferenceManager.nightscoutUseCalibrated.first()

                if (url.isNotBlank()) {
                    com.tonio.libre2clock.util.NightscoutManager.uploadGlucose(
                        nightscoutUrl = url,
                        apiSecret = secret,
                        measurement = measurement,
                        useCalibrated = useCal
                    )
                }
            } catch (e: Exception) {
                eventLogger.log(LogLevel.WARNING, "NightscoutSync", "Upload failed: ${e.message}")
            }
        }
    }

    private fun maybeSyncHealthConnect(measurement: GlucoseMeasurement) {
        serviceScope.launch {
            try {
                val enabled = preferenceManager.healthConnectEnabled.first()
                if (!enabled) return@launch
                if (!com.tonio.libre2clock.util.HealthConnectManager.hasAllPermissions(applicationContext)) return@launch

                val useCal = preferenceManager.nightscoutUseCalibrated.first()
                com.tonio.libre2clock.util.HealthConnectManager.syncGlucoseReadings(
                    context = applicationContext,
                    measurements = listOf(measurement),
                    useCalibrated = useCal
                )
            } catch (e: Exception) {
                eventLogger.log(LogLevel.WARNING, "HealthConnectSync", "Sync failed: ${e.message}")
            }
        }
    }

    private fun maybeSyncCloudLive(measurement: GlucoseMeasurement) {
        serviceScope.launch {
            try {
                AppContainer.provideCloudSyncManager(applicationContext)
                    .pushLatestGlucoseIfDue(measurement)
            } catch (e: Exception) {
                eventLogger.log(LogLevel.WARNING, "CloudLiveSync", "Live upload skipped: ${e.message}")
            }
        }
    }

    private fun maybeBroadcastXdrip(measurement: GlucoseMeasurement) {
        serviceScope.launch {
            try {
                val enabled = preferenceManager.xdripBroadcastEnabled.first()
                if (!enabled) return@launch

                val useCal = preferenceManager.nightscoutUseCalibrated.first()
                com.tonio.libre2clock.util.XDripBroadcastManager.sendBroadcast(
                    context = applicationContext,
                    measurement = measurement,
                    useCalibrated = useCal
                )
            } catch (e: Exception) {
                eventLogger.log(LogLevel.WARNING, "XDripBroadcast", "Broadcast failed: ${e.message}")
            }
        }
    }

    private fun maybeSendEmergencySosAlert(measurement: GlucoseMeasurement) {
        serviceScope.launch {
            try {
                val emergencyConfig = preferenceManager.emergencyConfig.first()
                if (!emergencyConfig.enabled || emergencyConfig.contacts.isEmpty()) return@launch

                // Comprobar horario si está activado
                if (emergencyConfig.useSchedule) {
                    val nowTime = LocalTime.now()
                    val startTime = try { LocalTime.parse(emergencyConfig.startTime) } catch (_: Exception) { LocalTime.MIN }
                    val endTime = try { LocalTime.parse(emergencyConfig.endTime) } catch (_: Exception) { LocalTime.MAX }
                    val isWithinSchedule = if (startTime <= endTime) {
                        nowTime >= startTime && nowTime <= endTime
                    } else {
                        nowTime >= startTime || nowTime <= endTime
                    }
                    if (!isWithinSchedule) return@launch
                }

                val glucoseValue = if (emergencyConfig.useCalibratedValue) measurement.calibratedValue else measurement.value
                if (glucoseValue <= emergencyConfig.thresholdMgDl) {
                    val now = System.currentTimeMillis()
                    val lastAlertAt = preferenceManager.lastEmergencyAlertAt.first()
                    val cooldownMs = emergencyConfig.cooldownMinutes * 60 * 1000L

                    if (now - lastAlertAt >= cooldownMs) {
                        preferenceManager.saveLastEmergencyAlertAt(now)

                        val location = if (emergencyConfig.includeLocation) {
                            locationManager.getCurrentLocation()
                        } else null

                        val dispatchedCount = emergencyDispatcher.dispatchSosAlert(
                            glucoseMgDl = glucoseValue,
                            location = location,
                            config = emergencyConfig
                        )

                        eventLogger.log(
                            LogLevel.WARNING,
                            "EmergencySOS",
                            // Sin el valor de glucosa: el log de eventos no debe acumular datos de salud
                            "Alerta SOS despachada (${if (emergencyConfig.useCalibratedValue) "Calibrada" else "Raw"}) a $dispatchedCount envíos de contactos."
                        )
                    }
                }
            } catch (e: Exception) {
                eventLogger.log(
                    LogLevel.ERROR,
                    "EmergencySOS",
                    "Error al enviar Alerta SOS: ${e.message}"
                )
            }
        }
    }

    private suspend fun maybeSendWatchAlert(measurement: GlucoseMeasurement, config: ServiceConfig) {
        if (!config.watchAlertsEnabled || config.watchNotificationMode == WatchNotificationMode.OFF) return
        
        val nowMillis = System.currentTimeMillis()
        val epochMinute = nowMillis / 60_000L
        if (epochMinute == lastWatchAlertEpochMinute) return
        
        val nowLocal = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault())

        val periodicTrigger = isTriggerMinute(nowLocal, config.watchAlertIntervalMinutes, config.watchAlertStartMinute)

        val scheduleTrigger = config.parsedWatchSchedules.any { schedule ->
            isCurrentTimeInSchedule(schedule, nowLocal) && 
            isTriggerMinute(nowLocal, schedule.original.intervalMinutes ?: config.watchAlertIntervalMinutes, schedule.original.startMinute ?: config.watchAlertStartMinute)
        }
        
        val shouldTrigger = when (config.watchNotificationMode) {
            WatchNotificationMode.OFF -> false
            WatchNotificationMode.PERIODIC_ONLY -> periodicTrigger
            WatchNotificationMode.SCHEDULES_ONLY -> scheduleTrigger
            WatchNotificationMode.PERIODIC_AND_SCHEDULES -> {
                if (config.parsedWatchSchedules.isEmpty()) periodicTrigger else periodicTrigger || scheduleTrigger
            }
        }

        if (shouldTrigger) {
            sendWatchAlertNotification(measurement)
            lastWatchAlertEpochMinute = epochMinute
        }
    }

    private fun isTriggerMinute(nowLocal: ZonedDateTime, interval: Int, startMinute: Int): Boolean {
        val minuteOfDay = (nowLocal.hour * 60) + nowLocal.minute
        val offsetFromStart = (minuteOfDay - startMinute).mod(24 * 60)
        return offsetFromStart % interval.coerceAtLeast(1) == 0
    }

    private fun sendWatchAlertNotification(measurement: GlucoseMeasurement) {
        val dualValue = GlucoseProcessor.formatDualValue(measurement.value, measurement.calibratedValue)
        val plainTitle = buildWatchPlainTitle(measurement)
        val styledTitle = buildWatchStyledTitle(plainTitle, dualValue)
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        val notification = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setContentTitle(styledTitle)
            .setContentText(plainTitle)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersionOf(ALERT_CHANNEL_ID))
            .setStyle(NotificationCompat.BigTextStyle().setBigContentTitle(styledTitle).bigText(styledTitle))
            .setOngoing(false)
            .setAutoCancel(false)
            .setTimeoutAfter(WATCH_ALERT_TIMEOUT_MS)
            .build()

        notificationManager.notify(WATCH_ALERT_NOTIFICATION_ID, notification)
    }

    private suspend fun maybeSendGlucoseAlarms(measurement: GlucoseMeasurement, config: ServiceConfig) {
        if (!isWithinAnyActiveSchedule(config.parsedAlarmSchedules)) return
        
        val now = System.currentTimeMillis()
        val valueToCheck = if (config.useCalibratedForAlarms) measurement.calibratedValue else measurement.value
        val snoozeUntil = preferenceManager.alarmSnoozeUntilMs.first()
        if (com.tonio.libre2clock.util.AlertSnoozeHelper.isAlarmSnoozed(now, snoozeUntil, valueToCheck)) {
            return
        }

        if (config.lowGlucoseAlarmEnabled && valueToCheck < config.lowGlucoseThreshold) {
            if (now - lastLowAlarmAtMillis >= GLUCOSE_ALARM_COOLDOWN_MS) {
                sendThresholdAlarmNotification(measurement, isLow = true)
                lastLowAlarmAtMillis = now
            }
        }

        if (config.highGlucoseAlarmEnabled && valueToCheck > config.highGlucoseThreshold) {
            if (now - lastHighAlarmAtMillis >= GLUCOSE_ALARM_COOLDOWN_MS) {
                sendThresholdAlarmNotification(measurement, isLow = false)
                lastHighAlarmAtMillis = now
            }
        }

        if (config.customGlucoseAlarmEnabled) {
            val customValue = if (config.customGlucoseValueType == "RAW") measurement.value else measurement.calibratedValue
            val prevValue = config.lastCustomGlucoseValue

            val isCrossed = if (config.customGlucoseAlarmDirection == "BELOW") {
                if (prevValue != null) {
                    prevValue >= config.customGlucoseThreshold && customValue < config.customGlucoseThreshold
                } else {
                    customValue < config.customGlucoseThreshold
                }
            } else {
                if (prevValue != null) {
                    prevValue <= config.customGlucoseThreshold && customValue > config.customGlucoseThreshold
                } else {
                    customValue > config.customGlucoseThreshold
                }
            }

            val isLevelTriggered = if (config.customGlucoseAlarmDirection == "BELOW") {
                customValue < config.customGlucoseThreshold
            } else {
                customValue > config.customGlucoseThreshold
            }

            val shouldNotify = if (config.customGlucoseOnlyOnCrossing) {
                isCrossed
            } else {
                isLevelTriggered && (now - lastCustomAlarmAtMillis >= GLUCOSE_ALARM_COOLDOWN_MS)
            }

            if (shouldNotify) {
                sendCustomAlarmNotification(measurement, config, isCrossing = config.customGlucoseOnlyOnCrossing)
                lastCustomAlarmAtMillis = now
            }

            if (prevValue != customValue) {
                serviceScope.launch {
                    preferenceManager.saveLastCustomGlucoseValue(customValue)
                }
            }
        }
    }

    private fun sendThresholdAlarmNotification(measurement: GlucoseMeasurement, isLow: Boolean) {
        val plainTitle = buildWatchPlainTitle(measurement)
        val dualValue = GlucoseProcessor.formatDualValue(measurement.value, measurement.calibratedValue)
        val styledTitle = buildWatchStyledTitle(plainTitle, dualValue)
        val alarmText = if (isLow) "Low glucose alarm" else "High glucose alarm"
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        val snoozeIntent = PendingIntent.getBroadcast(
            this,
            901,
            Intent(this, GlucoseAlarmReceiver::class.java).apply {
                action = GlucoseAlarmReceiver.ACTION_SNOOZE_ALARM
                putExtra(GlucoseAlarmReceiver.EXTRA_SNOOZE_MINUTES, 30)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setContentTitle(styledTitle)
            .setContentText(alarmText)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersionOf(ALERT_CHANNEL_ID))
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setStyle(NotificationCompat.BigTextStyle().setBigContentTitle(styledTitle).bigText("$alarmText\n$plainTitle"))
            .setVibrate(longArrayOf(0, 500, 200, 500))
            .setOngoing(false)
            .setAutoCancel(true)
            .setTimeoutAfter(TEST_ALERT_TIMEOUT_MS)
            .addAction(0, getString(com.tonio.libre2clock.R.string.alarm_action_snooze_30m), snoozeIntent)

        if (isLow) {
            val hypo15Intent = PendingIntent.getBroadcast(
                this,
                902,
                Intent(this, GlucoseAlarmReceiver::class.java).apply {
                    action = GlucoseAlarmReceiver.ACTION_START_HYPO_15_RULE
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, getString(com.tonio.libre2clock.R.string.alarm_action_hypo_15_rule), hypo15Intent)
        }

        notificationManager.notify(GLUCOSE_ALARM_NOTIFICATION_ID, builder.build())
    }

    private fun sendCustomAlarmNotification(measurement: GlucoseMeasurement, config: ServiceConfig, isCrossing: Boolean = false) {
        val plainTitle = buildWatchPlainTitle(measurement)
        val dualValue = GlucoseProcessor.formatDualValue(measurement.value, measurement.calibratedValue)
        val styledTitle = buildWatchStyledTitle(plainTitle, dualValue)
        val dirSymbol = if (config.customGlucoseAlarmDirection == "BELOW") "<" else ">"
        val typeLabel = if (config.customGlucoseValueType == "RAW") "Raw" else "Calibrado"
        val prefix = if (isCrossing) "⚠️ Línea cruzada" else "Alarma Personalizada"
        val alarmText = "$prefix ($typeLabel $dirSymbol ${config.customGlucoseThreshold} mg/dL)"
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        val snoozeIntent = PendingIntent.getBroadcast(
            this,
            901,
            Intent(this, GlucoseAlarmReceiver::class.java).apply {
                action = GlucoseAlarmReceiver.ACTION_SNOOZE_ALARM
                putExtra(GlucoseAlarmReceiver.EXTRA_SNOOZE_MINUTES, 30)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setContentTitle(styledTitle)
            .setContentText(alarmText)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersionOf(ALERT_CHANNEL_ID))
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setStyle(NotificationCompat.BigTextStyle().setBigContentTitle(styledTitle).bigText("$alarmText\n$plainTitle"))
            .setVibrate(longArrayOf(0, 500, 200, 500))
            .setOngoing(false)
            .setAutoCancel(true)
            .setTimeoutAfter(TEST_ALERT_TIMEOUT_MS)
            .addAction(0, getString(com.tonio.libre2clock.R.string.alarm_action_snooze_30m), snoozeIntent)

        val isLowCustom = config.customGlucoseAlarmDirection == "BELOW"
        if (isLowCustom) {
            val hypo15Intent = PendingIntent.getBroadcast(
                this,
                902,
                Intent(this, GlucoseAlarmReceiver::class.java).apply {
                    action = GlucoseAlarmReceiver.ACTION_START_HYPO_15_RULE
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, getString(com.tonio.libre2clock.R.string.alarm_action_hypo_15_rule), hypo15Intent)
        }

        notificationManager.notify(GLUCOSE_ALARM_NOTIFICATION_ID, builder.build())
    }

    private suspend fun maybeSendPredictiveHypoAlert(measurement: GlucoseMeasurement, config: ServiceConfig) {
        if (!config.predictiveAlarmsEnabled) return
        if (!isWithinAnyActiveSchedule(config.parsedAlarmSchedules)) return

        val now = System.currentTimeMillis()
        if (now - lastPredictiveAlarmAtMillis < GLUCOSE_ALARM_COOLDOWN_MS) return

        val valueToCheck = if (config.useCalibratedForAlarms) measurement.calibratedValue else measurement.value

        val doses = preferenceManager.insulinDoses.first().filter { !it.isDeleted }
        val manualIsf = preferenceManager.manualIsf.first()
        val isfRuleC = preferenceManager.isfRuleConstant.first()
        val manualTdi = preferenceManager.manualTdi.first()
        val tdiDays = preferenceManager.tdiCalculationDays.first()
        val profiles = preferenceManager.bolusTimeProfiles.first()
        val calculatedTdi = InsulinProcessor.calculateAverageDaily(doses, tdiDays)
        val tdi = manualTdi ?: calculatedTdi
        val resolved = InsulinProcessor.resolveBolusParams(
            tdi = tdi,
            icConstant = 450,
            isfConstant = isfRuleC,
            manualIsf = manualIsf,
            defaultTargetGlucose = 100,
            profiles = profiles
        )

        val risk = InsulinProcessor.calculatePredictiveHypoRisk(
            currentGlucose = valueToCheck,
            trendArrow = measurement.trendArrow ?: 3,
            doses = doses,
            isf = resolved.isf,
            hypoThreshold = LOW_GLUCOSE_THRESHOLD
        )

        if (risk.isRisk) {
            sendPredictiveAlarmNotification(risk.minutesUntilHypo, risk.projectedValue)
            lastPredictiveAlarmAtMillis = now
        }
    }

    private fun sendNoDataNotification() {
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val notification = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setContentTitle(getString(com.tonio.libre2clock.R.string.notification_no_data_title))
            .setContentText(getString(com.tonio.libre2clock.R.string.notification_no_data_text))
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersionOf(ALERT_CHANNEL_ID))
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
        notificationManager.notify(NO_DATA_NOTIFICATION_ID, notification)
    }

    private fun sendPredictiveAlarmNotification(minutes: Int, projectedVal: Int) {
        val titleText = "⚠️ Riesgo Hipoglucemia en ${minutes}m"
        val contentText = "Atención: Proyección $projectedVal mg/dL en $minutes min"
        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        val notification = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setContentTitle(titleText)
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersionOf(ALERT_CHANNEL_ID))
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setStyle(NotificationCompat.BigTextStyle().setBigContentTitle(titleText).bigText(contentText))
            .setVibrate(longArrayOf(0, 500, 200, 500))
            .setOngoing(false)
            .setAutoCancel(true)
            .setTimeoutAfter(WATCH_ALERT_TIMEOUT_MS)
            .build()

        notificationManager.notify(GLUCOSE_ALARM_NOTIFICATION_ID, notification)
    }

    private fun buildWatchPlainTitle(measurement: GlucoseMeasurement): String {
        val trendStr = GlucoseProcessor.getTrendArrowSymbol(measurement.trendArrow)
        val dualValue = com.tonio.libre2clock.util.GlucoseUnitConverter.formatDualValue(measurement.value, measurement.calibratedValue, currentGlucoseUnit)
        val unitLabel = com.tonio.libre2clock.util.GlucoseUnitConverter.unitLabel(currentGlucoseUnit)
        return "$dualValue $unitLabel  $trendStr"
    }

    private fun buildWatchStyledTitle(title: String, dualValue: String): CharSequence {
        return SpannableString(title).apply {
            val dualValueLength = dualValue.length
            if (dualValueLength > 0 && dualValueLength <= title.length) {
                setSpan(RelativeSizeSpan(1.5f), 0, dualValueLength, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StyleSpan(Typeface.BOLD), 0, dualValueLength, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    private fun isWithinAnyActiveSchedule(schedules: List<ParsedSchedule>): Boolean {
        if (schedules.isEmpty()) return true
        val now = ZonedDateTime.now(ZoneId.systemDefault())
        return schedules.any { isCurrentTimeInSchedule(it, now) }
    }

    private fun isCurrentTimeInSchedule(schedule: ParsedSchedule, now: ZonedDateTime): Boolean {
        val dayOfWeek = now.dayOfWeek.value
        if (dayOfWeek !in schedule.original.daysOfWeek) return false

        val currentTime = now.toLocalTime()
        return if (schedule.start.isBefore(schedule.end)) {
            currentTime >= schedule.start && currentTime < schedule.end
        } else {
            currentTime >= schedule.start || currentTime < schedule.end
        }
    }

    private data class AlertConfigPart1(val enabled: Boolean, val mode: WatchNotificationMode, val interval: Int, val startMinute: Int)
    private data class AlertConfigPart2(val low: Boolean, val high: Boolean, val lowThreshold: Int, val highThreshold: Int)
    private data class AlertConfigPart3(
        val customEnabled: Boolean,
        val customThreshold: Int,
        val customDirection: String,
        val customValueType: String,
        val customOnlyOnCrossing: Boolean,
        val lastCustomValue: Int?
    )
    private data class AlertConfigParts(val p2: AlertConfigPart2, val p3: AlertConfigPart3, val cal: Boolean, val predictive: Boolean)
    private data class AlertConfig(
        val enabled: Boolean,
        val predictive: Boolean,
        val mode: WatchNotificationMode,
        val interval: Int,
        val startMinute: Int,
        val lowEnabled: Boolean,
        val highEnabled: Boolean,
        val lowThreshold: Int,
        val highThreshold: Int,
        val customEnabled: Boolean,
        val customThreshold: Int,
        val customDirection: String,
        val customValueType: String,
        val customOnlyOnCrossing: Boolean,
        val lastCustomValue: Int?,
        val useCalibrated: Boolean
    )
    private data class ScheduleConfig(val watch: List<ParsedSchedule>, val alarm: List<ParsedSchedule>)
    private data class BatteryConfig(val low: Int, val critical: Int, val disableFast: Boolean)
    private data class GlucoseConfig(val offset: Int, val ranges: List<GlucoseOffsetRange>, val autoAdjust: Boolean, val autoMode: AutoRangeOffsetMode, val capillaries: List<CapillaryMeasurement>, val activeSensorSn: String? = null)
}