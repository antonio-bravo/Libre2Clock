package com.tonio.libre2clock.data.repository

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tonio.libre2clock.data.model.AlarmSchedule
import com.tonio.libre2clock.data.model.AutoRangeOffsetMode
import com.tonio.libre2clock.data.model.AppRole
import com.tonio.libre2clock.data.model.BolusTimeProfile
import com.tonio.libre2clock.data.model.CapillaryMeasurement
import com.tonio.libre2clock.data.model.DexcomServerRegion
import com.tonio.libre2clock.data.model.FollowedPatient
import com.tonio.libre2clock.data.model.GlucoseMeasurement
import com.tonio.libre2clock.data.model.GlucoseOffsetRange
import com.tonio.libre2clock.data.model.GlucoseUnit
import com.tonio.libre2clock.data.model.GlucoseSourceProvider
import com.tonio.libre2clock.data.model.HistoryBackupPayload
import com.tonio.libre2clock.data.model.InsulinDose
import com.tonio.libre2clock.data.model.SensorLog
import com.tonio.libre2clock.data.model.WatchNotificationMode
import com.tonio.libre2clock.util.TimestampParser
import com.tonio.libre2clock.data.model.EmergencyConfig
import com.tonio.libre2clock.data.model.EmergencyContact
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalTime

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class PreferenceManager(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    // Secretos (tokens, claves de API, contactos SOS): almacén cifrado con respaldo en DataStore
    private val secretStore = SecretStore(context)

    companion object {
        private const val HISTORY_BACKUP_REQUEST_INTERVAL_MS = 24L * 60L * 60L * 1000L
        private const val HISTORY_BACKUP_DIR = "backup"
        private const val HISTORY_BACKUP_FILE = "history_backup.json"
        private const val LOCAL_DOWNLOADS_BACKUP_FILE = "libre2clock_history_backup.json"
        private const val LOCAL_DOWNLOADS_BACKUP_SUBDIR = "Libre2Clock"
        private const val DEFAULT_HISTORY_RETENTION_DAYS = 90
        private const val MIN_HISTORY_RETENTION_DAYS = 30
        private const val MAX_HISTORY_RETENTION_DAYS = 365

        // Nombres de los secretos en el almacén cifrado
        private const val SECRET_AUTH_TOKEN = "auth_token"
        private const val SECRET_NIGHTSCOUT_API_SECRET = "nightscout_api_secret"
        private const val SECRET_EMERGENCY_TELEGRAM_TOKEN = "emergency_telegram_bot_token"
        private const val SECRET_EMERGENCY_WEBHOOK = "emergency_custom_webhook_secret"
        private const val SECRET_EMERGENCY_CONTACTS = "emergency_contacts"
    }

    // --- Keys ---
    private val TOKEN_KEY = stringPreferencesKey("auth_token")
    private val USER_ID_KEY = stringPreferencesKey("user_id")
    private val PATIENT_ID_KEY = stringPreferencesKey("patient_id")
    private val REGION_KEY = stringPreferencesKey("libre_link_up_region")
    private val LIBRE_LINK_UP_EMAIL_KEY = stringPreferencesKey("libre_link_up_email")
    private val GLUCOSE_OFFSET_KEY = intPreferencesKey("glucose_offset")
    private val GLUCOSE_OFFSET_RANGES_KEY = stringPreferencesKey("glucose_offset_ranges")
    private val AUTO_ADJUST_ENABLED_KEY = booleanPreferencesKey("auto_adjust_enabled")
    private val AUTO_RANGE_OFFSETS_ENABLED_KEY = booleanPreferencesKey("auto_range_offsets_enabled")
    private val AUTO_RANGE_OFFSET_MODE_KEY = stringPreferencesKey("auto_range_offset_mode")
    private val CAPILLARY_READINGS_KEY = stringPreferencesKey("capillary_readings")
    private val WATCH_ALERTS_ENABLED_KEY = booleanPreferencesKey("watch_alerts_enabled")
    private val WATCH_NOTIFICATION_MODE_KEY = stringPreferencesKey("watch_notification_mode")
    private val WATCH_ALERT_INTERVAL_MINUTES_KEY = intPreferencesKey("watch_alert_interval_minutes")
    private val WATCH_ALERT_START_MINUTE_KEY = intPreferencesKey("watch_alert_start_minute")
    private val LOW_GLUCOSE_ALARM_ENABLED_KEY = booleanPreferencesKey("low_glucose_alarm_enabled")
    private val HIGH_GLUCOSE_ALARM_ENABLED_KEY = booleanPreferencesKey("high_glucose_alarm_enabled")
    private val LOW_GLUCOSE_THRESHOLD_KEY = intPreferencesKey("low_glucose_threshold")
    private val HIGH_GLUCOSE_THRESHOLD_KEY = intPreferencesKey("high_glucose_threshold")
    private val CUSTOM_GLUCOSE_ALARM_ENABLED_KEY = booleanPreferencesKey("custom_glucose_alarm_enabled")
    private val CUSTOM_GLUCOSE_THRESHOLD_KEY = intPreferencesKey("custom_glucose_threshold")
    private val CUSTOM_GLUCOSE_ALARM_DIRECTION_KEY = stringPreferencesKey("custom_glucose_alarm_direction")
    private val CUSTOM_GLUCOSE_VALUE_TYPE_KEY = stringPreferencesKey("custom_glucose_value_type")
    private val CUSTOM_GLUCOSE_ONLY_ON_CROSSING_KEY = booleanPreferencesKey("custom_glucose_only_on_crossing")
    private val LAST_CUSTOM_GLUCOSE_VALUE_KEY = intPreferencesKey("last_custom_glucose_value")
    private val DEDUCT_IOB_FOR_BOLUS_KEY = booleanPreferencesKey("deduct_iob_for_bolus")
    private val USE_CALIBRATED_FOR_ALARMS_KEY = booleanPreferencesKey("use_calibrated_for_alarms")
    private val HISTORICAL_GLUCOSE_KEY = stringPreferencesKey("historical_glucose_archive")
    private val HISTORY_RETENTION_DAYS_KEY = intPreferencesKey("history_retention_days")
    private val LAST_HISTORY_BACKUP_REQUEST_AT_KEY = longPreferencesKey("last_history_backup_request_at")
    private val IS_DEMO_MODE_KEY = booleanPreferencesKey("is_demo_mode")
    private val ACTIVE_SENSOR_SN_KEY = stringPreferencesKey("active_sensor_sn")
    private val ACTIVE_SENSOR_START_TIME_KEY = longPreferencesKey("active_sensor_start_time")
    private val RAPID_DURATION_MINS_KEY = intPreferencesKey("rapid_duration_mins")
    private val SLOW_DURATION_MINS_KEY = intPreferencesKey("slow_duration_mins")
    private val IC_RULE_CONSTANT_KEY = intPreferencesKey("ic_rule_constant")
    private val ISF_RULE_CONSTANT_KEY = intPreferencesKey("isf_rule_constant")
    private val MANUAL_TDI_KEY = doublePreferencesKey("manual_tdi")
    private val MANUAL_ISF_KEY = doublePreferencesKey("manual_isf")
    private val TDI_CALCULATION_DAYS_KEY = intPreferencesKey("tdi_calculation_days")
    private val TARGET_GLUCOSE_KEY = intPreferencesKey("target_glucose")
    private val BOLUS_TIME_PROFILES_KEY = stringPreferencesKey("bolus_time_profiles_json")
    private val TARGET_GLUCOSE_LOW_KEY = intPreferencesKey("target_glucose_low")
    private val TARGET_GLUCOSE_HIGH_KEY = intPreferencesKey("target_glucose_high")
    private val INSULIN_DOSES_KEY = stringPreferencesKey("insulin_doses")
    private val SENSOR_LOGS_KEY = stringPreferencesKey("sensor_logs")
    private val WATCH_NOTIFICATION_SCHEDULES_KEY = stringPreferencesKey("watch_notification_schedules")
    private val GLUCOSE_ALARM_SCHEDULES_KEY = stringPreferencesKey("glucose_alarm_schedules")
    private val EMERGENCY_ALERTS_ENABLED_KEY = booleanPreferencesKey("emergency_alerts_enabled")
    private val EMERGENCY_GLUCOSE_THRESHOLD_KEY = intPreferencesKey("emergency_glucose_threshold")
    private val EMERGENCY_COOLDOWN_MINUTES_KEY = intPreferencesKey("emergency_cooldown_minutes")
    private val EMERGENCY_INCLUDE_LOCATION_KEY = booleanPreferencesKey("emergency_include_location")
    private val EMERGENCY_USE_CALIBRATED_KEY = booleanPreferencesKey("emergency_use_calibrated")
    private val EMERGENCY_USE_SCHEDULE_KEY = booleanPreferencesKey("emergency_use_schedule")
    private val EMERGENCY_START_TIME_KEY = stringPreferencesKey("emergency_start_time")
    private val EMERGENCY_END_TIME_KEY = stringPreferencesKey("emergency_end_time")
    private val EMERGENCY_TELEGRAM_BOT_TOKEN_KEY = stringPreferencesKey("emergency_telegram_bot_token")
    private val EMERGENCY_CUSTOM_WEBHOOK_URL_KEY = stringPreferencesKey("emergency_custom_webhook_url")
    private val EMERGENCY_CUSTOM_WEBHOOK_SECRET_KEY = stringPreferencesKey("emergency_custom_webhook_secret")
    private val EMERGENCY_CONTACTS_KEY = stringPreferencesKey("emergency_contacts")
    private val LAST_EMERGENCY_ALERT_AT_KEY = longPreferencesKey("last_emergency_alert_at")
    private val BATTERY_LOW_THRESHOLD_KEY = intPreferencesKey("battery_low_threshold")
    private val BATTERY_CRITICAL_THRESHOLD_KEY = intPreferencesKey("battery_critical_threshold")
    private val DISABLE_FAST_REFRESH_ON_SLOW_CHARGE_KEY = booleanPreferencesKey("disable_fast_refresh_on_slow_charge")
    private val SENSOR_DURATION_DAYS_KEY = intPreferencesKey("sensor_duration_days")
    private val IS_CLOUD_SYNC_ENABLED_KEY = booleanPreferencesKey("is_cloud_sync_enabled")
    private val CLOUD_SYNC_LAST_SUCCESS_AT_KEY = longPreferencesKey("cloud_sync_last_success_at")
    private val SETTINGS_UPDATED_AT_KEY = longPreferencesKey("settings_updated_at")
    private val PREDICTIVE_ALARMS_ENABLED_KEY = booleanPreferencesKey("predictive_alarms_enabled")
    private val MIN_SENSOR_SAMPLES_CALIBRATION_KEY = intPreferencesKey("min_sensor_samples_calibration")
    private val GLUCOSE_SOURCE_PROVIDER_KEY = stringPreferencesKey("glucose_source_provider")
    private val DEXCOM_SERVER_REGION_KEY = stringPreferencesKey("dexcom_server_region")
    private val DEXCOM_ACCOUNT_NAME_KEY = stringPreferencesKey("dexcom_account_name")
    private val WIDGET_COMPACT_MODE_KEY = booleanPreferencesKey("widget_compact_mode")
    private val WIDGET_SHOW_INSULIN_KEY = booleanPreferencesKey("widget_show_insulin")
    private val WIDGET_SHOW_RAPID_INSULIN_KEY = booleanPreferencesKey("widget_show_rapid_insulin")
    private val WIDGET_SHOW_SLOW_INSULIN_KEY = booleanPreferencesKey("widget_show_slow_insulin")
    private val WIDGET_SHOW_FS_KEY = booleanPreferencesKey("widget_show_fs")
    private val WIDGET_SHOW_LAST_UPDATE_KEY = booleanPreferencesKey("widget_show_last_update")
    private val WIDGET_BACKGROUND_OPACITY_KEY = intPreferencesKey("widget_background_opacity")
    private val WIDGET_USE_TARGET_COLOR_BG_KEY = booleanPreferencesKey("widget_use_target_color_bg")
    private val WIDGET_INSULIN_DECIMALS_KEY = intPreferencesKey("widget_insulin_decimals")
    private val WIDGET_STALE_INDICATOR_KEY = booleanPreferencesKey("widget_stale_indicator")
    private val WIDGET_DOUBLE_TAP_SPEECH_KEY = booleanPreferencesKey("widget_double_tap_speech")
    private val WIDGET_DOUBLE_TAP_TIMEOUT_MS_KEY = intPreferencesKey("widget_double_tap_timeout_ms")
    private val TTS_ANNOUNCE_ON_TAP_KEY = booleanPreferencesKey("tts_announce_on_tap")
    private val TTS_ANNOUNCE_PERIODIC_KEY = booleanPreferencesKey("tts_announce_periodic")
    private val TTS_ANNOUNCE_ON_ALERT_KEY = booleanPreferencesKey("tts_announce_on_alert")
    private val TTS_FORMAT_DETAILED_KEY = booleanPreferencesKey("tts_format_detailed")
    private val TTS_PERIODIC_INTERVAL_MINS_KEY = intPreferencesKey("tts_periodic_interval_mins")
    private val NIGHTSCOUT_ENABLED_KEY = booleanPreferencesKey("nightscout_enabled")
    private val NIGHTSCOUT_URL_KEY = stringPreferencesKey("nightscout_url")
    private val NIGHTSCOUT_API_SECRET_KEY = stringPreferencesKey("nightscout_api_secret")
    private val NIGHTSCOUT_USE_CALIBRATED_KEY = booleanPreferencesKey("nightscout_use_calibrated")
    private val XDRIP_BROADCAST_ENABLED_KEY = booleanPreferencesKey("xdrip_broadcast_enabled")
    private val HEALTH_CONNECT_ENABLED_KEY = booleanPreferencesKey("health_connect_enabled")
    private val ALARM_SNOOZE_UNTIL_MS_KEY = longPreferencesKey("alarm_snooze_until_ms")
    private val HYPO_15_RULE_ENDS_AT_MS_KEY = longPreferencesKey("hypo_15_rule_ends_at_ms")
    private val GLUCOSE_UNIT_KEY = stringPreferencesKey("glucose_unit")
    private val APP_ROLE_KEY = stringPreferencesKey("app_role")
    private val FOLLOWED_PATIENTS_KEY = stringPreferencesKey("followed_patients")
    private val ACTIVE_FOLLOWED_PATIENT_UID_KEY = stringPreferencesKey("active_followed_patient_uid")

    // --- Flows ---
    val glucoseSourceProvider: Flow<GlucoseSourceProvider> = context.dataStore.data.map { prefs ->
        val raw = prefs[GLUCOSE_SOURCE_PROVIDER_KEY]
        if (!raw.isNullOrBlank()) {
            GlucoseSourceProvider.entries.firstOrNull { it.name == raw } ?: GlucoseSourceProvider.LIBRE_LINK_UP
        } else {
            GlucoseSourceProvider.LIBRE_LINK_UP
        }
    }.distinctUntilChanged()

    val dexcomServerRegion: Flow<DexcomServerRegion> = context.dataStore.data.map { prefs ->
        val raw = prefs[DEXCOM_SERVER_REGION_KEY]
        if (!raw.isNullOrBlank()) {
            DexcomServerRegion.entries.firstOrNull { it.name == raw } ?: DexcomServerRegion.OUS
        } else {
            DexcomServerRegion.OUS
        }
    }.distinctUntilChanged()

    val dexcomAccountName: Flow<String?> = context.dataStore.data.map { it[DEXCOM_ACCOUNT_NAME_KEY] }.distinctUntilChanged()

    val authToken: Flow<String?> = secretStore.flow(SECRET_AUTH_TOKEN, TOKEN_KEY)
    val userId: Flow<String?> = context.dataStore.data.map { it[USER_ID_KEY] }.distinctUntilChanged()
    val patientId: Flow<String?> = context.dataStore.data.map { it[PATIENT_ID_KEY] }.distinctUntilChanged()
    val region: Flow<String?> = context.dataStore.data.map { it[REGION_KEY] }.distinctUntilChanged()
    val libreLinkUpEmail: Flow<String?> = context.dataStore.data.map { it[LIBRE_LINK_UP_EMAIL_KEY] }.distinctUntilChanged()
    val glucoseOffset: Flow<Int> = context.dataStore.data.map { it[GLUCOSE_OFFSET_KEY] ?: 0 }.distinctUntilChanged()
    
    val glucoseOffsetRanges: Flow<List<GlucoseOffsetRange>> = context.dataStore.data
        .map { it[GLUCOSE_OFFSET_RANGES_KEY] }
        .distinctUntilChanged()
        .map { jsonStr ->
            try {
                jsonStr?.let { json.decodeFromString<List<GlucoseOffsetRange>>(it) } ?: getDefaultRanges()
            } catch (e: Exception) { getDefaultRanges() }
        }

    val autoAdjustEnabled: Flow<Boolean> = context.dataStore.data.map { it[AUTO_ADJUST_ENABLED_KEY] ?: false }.distinctUntilChanged()
    val minSensorSamplesForCalibration: Flow<Int> = context.dataStore.data.map { (it[MIN_SENSOR_SAMPLES_CALIBRATION_KEY] ?: 5).coerceIn(1, 10) }.distinctUntilChanged()

    val autoRangeOffsetMode: Flow<AutoRangeOffsetMode> = context.dataStore.data.map { prefs ->
        val persisted = prefs[AUTO_RANGE_OFFSET_MODE_KEY]
        if (!persisted.isNullOrBlank()) {
            val mode = AutoRangeOffsetMode.entries.firstOrNull { it.name == persisted } ?: AutoRangeOffsetMode.OFF
            if (mode == AutoRangeOffsetMode.GLOBAL) AutoRangeOffsetMode.BY_RANGE else mode
        } else {
            if (prefs[AUTO_RANGE_OFFSETS_ENABLED_KEY] == true) AutoRangeOffsetMode.BY_RANGE else AutoRangeOffsetMode.OFF
        }
    }.distinctUntilChanged()

    val autoRangeOffsetsEnabled: Flow<Boolean> = context.dataStore.data.map { prefs ->
        val persisted = prefs[AUTO_RANGE_OFFSET_MODE_KEY]
        if (!persisted.isNullOrBlank()) {
            val mode = AutoRangeOffsetMode.entries.firstOrNull { it.name == persisted } ?: AutoRangeOffsetMode.OFF
            mode != AutoRangeOffsetMode.OFF
        } else {
            prefs[AUTO_RANGE_OFFSETS_ENABLED_KEY] ?: false
        }
    }.distinctUntilChanged()

    val capillaryReadings: Flow<List<CapillaryMeasurement>> = context.dataStore.data
        .map { it[CAPILLARY_READINGS_KEY] }
        .distinctUntilChanged()
        .map { jsonStr ->
            try { jsonStr?.let { json.decodeFromString<List<CapillaryMeasurement>>(it) } ?: emptyList() } catch (e: Exception) { emptyList() }
        }

    val watchAlertsEnabled: Flow<Boolean> = context.dataStore.data.map { it[WATCH_ALERTS_ENABLED_KEY] ?: false }.distinctUntilChanged()
    val predictiveAlarmsEnabled: Flow<Boolean> = context.dataStore.data.map { it[PREDICTIVE_ALARMS_ENABLED_KEY] ?: true }.distinctUntilChanged()

    val watchNotificationMode: Flow<WatchNotificationMode> = context.dataStore.data.map { prefs ->
        val persisted = prefs[WATCH_NOTIFICATION_MODE_KEY]
        if (!persisted.isNullOrBlank()) {
            WatchNotificationMode.entries.firstOrNull { it.name == persisted } ?: WatchNotificationMode.OFF
        } else {
            if (prefs[WATCH_ALERTS_ENABLED_KEY] == true) WatchNotificationMode.PERIODIC_AND_SCHEDULES else WatchNotificationMode.OFF
        }
    }.distinctUntilChanged()

    val watchAlertIntervalMinutes: Flow<Int> = context.dataStore.data.map { (it[WATCH_ALERT_INTERVAL_MINUTES_KEY] ?: 60).coerceIn(5, 180) }.distinctUntilChanged()
    val watchAlertStartMinute: Flow<Int> = context.dataStore.data.map { (it[WATCH_ALERT_START_MINUTE_KEY] ?: 0).coerceIn(0, 59) }.distinctUntilChanged()
    val lowGlucoseAlarmEnabled: Flow<Boolean> = context.dataStore.data.map { it[LOW_GLUCOSE_ALARM_ENABLED_KEY] ?: false }.distinctUntilChanged()
    val highGlucoseAlarmEnabled: Flow<Boolean> = context.dataStore.data.map { it[HIGH_GLUCOSE_ALARM_ENABLED_KEY] ?: false }.distinctUntilChanged()
    val lowGlucoseThreshold: Flow<Int> = context.dataStore.data.map { (it[LOW_GLUCOSE_THRESHOLD_KEY] ?: 70).coerceIn(40, 120) }.distinctUntilChanged()
    val highGlucoseThreshold: Flow<Int> = context.dataStore.data.map { (it[HIGH_GLUCOSE_THRESHOLD_KEY] ?: 180).coerceIn(120, 400) }.distinctUntilChanged()
    val customGlucoseAlarmEnabled: Flow<Boolean> = context.dataStore.data.map { it[CUSTOM_GLUCOSE_ALARM_ENABLED_KEY] ?: false }.distinctUntilChanged()
    val customGlucoseThreshold: Flow<Int> = context.dataStore.data.map { (it[CUSTOM_GLUCOSE_THRESHOLD_KEY] ?: 140).coerceIn(40, 400) }.distinctUntilChanged()
    val customGlucoseAlarmDirection: Flow<String> = context.dataStore.data.map { it[CUSTOM_GLUCOSE_ALARM_DIRECTION_KEY] ?: "ABOVE" }.distinctUntilChanged()
    val customGlucoseValueType: Flow<String> = context.dataStore.data.map { it[CUSTOM_GLUCOSE_VALUE_TYPE_KEY] ?: "CALIBRATED" }.distinctUntilChanged()
    val customGlucoseOnlyOnCrossing: Flow<Boolean> = context.dataStore.data.map { it[CUSTOM_GLUCOSE_ONLY_ON_CROSSING_KEY] ?: true }.distinctUntilChanged()
    val lastCustomGlucoseValue: Flow<Int?> = context.dataStore.data.map { it[LAST_CUSTOM_GLUCOSE_VALUE_KEY] }.distinctUntilChanged()

    val widgetCompactMode: Flow<Boolean> = context.dataStore.data.map { it[WIDGET_COMPACT_MODE_KEY] ?: false }.distinctUntilChanged()
    val widgetShowInsulin: Flow<Boolean> = context.dataStore.data.map { it[WIDGET_SHOW_INSULIN_KEY] ?: true }.distinctUntilChanged()
    val widgetShowRapidInsulin: Flow<Boolean> = context.dataStore.data.map { it[WIDGET_SHOW_RAPID_INSULIN_KEY] ?: true }.distinctUntilChanged()
    val widgetShowSlowInsulin: Flow<Boolean> = context.dataStore.data.map { it[WIDGET_SHOW_SLOW_INSULIN_KEY] ?: true }.distinctUntilChanged()
    val widgetShowFS: Flow<Boolean> = context.dataStore.data.map { it[WIDGET_SHOW_FS_KEY] ?: false }.distinctUntilChanged()
    val widgetShowLastUpdate: Flow<Boolean> = context.dataStore.data.map { it[WIDGET_SHOW_LAST_UPDATE_KEY] ?: true }.distinctUntilChanged()
    val widgetBackgroundOpacity: Flow<Int> = context.dataStore.data.map { (it[WIDGET_BACKGROUND_OPACITY_KEY] ?: 80).coerceIn(0, 100) }.distinctUntilChanged()
    val widgetUseTargetColorBg: Flow<Boolean> = context.dataStore.data.map { it[WIDGET_USE_TARGET_COLOR_BG_KEY] ?: true }.distinctUntilChanged()
    val widgetInsulinDecimals: Flow<Int> = context.dataStore.data.map { (it[WIDGET_INSULIN_DECIMALS_KEY] ?: 2).coerceIn(0, 2) }.distinctUntilChanged()
    val widgetStaleIndicator: Flow<Boolean> = context.dataStore.data.map { it[WIDGET_STALE_INDICATOR_KEY] ?: true }.distinctUntilChanged()
    val widgetDoubleTapSpeech: Flow<Boolean> = context.dataStore.data.map { it[WIDGET_DOUBLE_TAP_SPEECH_KEY] ?: true }.distinctUntilChanged()
    val widgetDoubleTapTimeoutMs: Flow<Int> = context.dataStore.data.map { (it[WIDGET_DOUBLE_TAP_TIMEOUT_MS_KEY] ?: 600).coerceIn(200, 1200) }.distinctUntilChanged()
    val ttsAnnounceOnTap: Flow<Boolean> = context.dataStore.data.map { it[TTS_ANNOUNCE_ON_TAP_KEY] ?: true }.distinctUntilChanged()
    val ttsAnnouncePeriodic: Flow<Boolean> = context.dataStore.data.map { it[TTS_ANNOUNCE_PERIODIC_KEY] ?: false }.distinctUntilChanged()
    val ttsAnnounceOnAlert: Flow<Boolean> = context.dataStore.data.map { it[TTS_ANNOUNCE_ON_ALERT_KEY] ?: true }.distinctUntilChanged()
    val ttsFormatDetailed: Flow<Boolean> = context.dataStore.data.map { it[TTS_FORMAT_DETAILED_KEY] ?: false }.distinctUntilChanged()
    val ttsPeriodicIntervalMins: Flow<Int> = context.dataStore.data.map { (it[TTS_PERIODIC_INTERVAL_MINS_KEY] ?: 15).coerceIn(5, 120) }.distinctUntilChanged()
    val nightscoutEnabled: Flow<Boolean> = context.dataStore.data.map { it[NIGHTSCOUT_ENABLED_KEY] ?: false }.distinctUntilChanged()
    val nightscoutUrl: Flow<String> = context.dataStore.data.map { it[NIGHTSCOUT_URL_KEY] ?: "" }.distinctUntilChanged()
    val nightscoutApiSecret: Flow<String> = secretStore.flow(SECRET_NIGHTSCOUT_API_SECRET, NIGHTSCOUT_API_SECRET_KEY, "").map { it ?: "" }
    val nightscoutUseCalibrated: Flow<Boolean> = context.dataStore.data.map { it[NIGHTSCOUT_USE_CALIBRATED_KEY] ?: true }.distinctUntilChanged()
    val xdripBroadcastEnabled: Flow<Boolean> = context.dataStore.data.map { it[XDRIP_BROADCAST_ENABLED_KEY] ?: false }.distinctUntilChanged()
    val healthConnectEnabled: Flow<Boolean> = context.dataStore.data.map { it[HEALTH_CONNECT_ENABLED_KEY] ?: false }.distinctUntilChanged()
    val alarmSnoozeUntilMs: Flow<Long?> = context.dataStore.data.map { it[ALARM_SNOOZE_UNTIL_MS_KEY] }.distinctUntilChanged()
    val hypo15RuleEndsAtMs: Flow<Long?> = context.dataStore.data.map { it[HYPO_15_RULE_ENDS_AT_MS_KEY] }.distinctUntilChanged()
    val glucoseUnit: Flow<GlucoseUnit> = context.dataStore.data
        .map { prefs ->
            prefs[GLUCOSE_UNIT_KEY]?.let { name ->
                runCatching { GlucoseUnit.valueOf(name) }.getOrNull()
            } ?: GlucoseUnit.MG_DL
        }
        .distinctUntilChanged()
    val deductIobForBolus: Flow<Boolean> = context.dataStore.data.map { it[DEDUCT_IOB_FOR_BOLUS_KEY] ?: false }.distinctUntilChanged()
    val useCalibratedForAlarms: Flow<Boolean> = context.dataStore.data.map { it[USE_CALIBRATED_FOR_ALARMS_KEY] ?: true }.distinctUntilChanged()

    val historicalGlucoseArchive: Flow<List<GlucoseMeasurement>> = context.dataStore.data
        .map { it[HISTORICAL_GLUCOSE_KEY] }
        .distinctUntilChanged()
        .map { jsonStr ->
            try { jsonStr?.let { json.decodeFromString<List<GlucoseMeasurement>>(it) } ?: emptyList() } catch (e: Exception) { emptyList() }
        }

    val historyRetentionDays: Flow<Int> = context.dataStore.data.map { (it[HISTORY_RETENTION_DAYS_KEY] ?: DEFAULT_HISTORY_RETENTION_DAYS).coerceIn(MIN_HISTORY_RETENTION_DAYS, MAX_HISTORY_RETENTION_DAYS) }.distinctUntilChanged()
    val lastHistoryBackupRequestAt: Flow<Long?> = context.dataStore.data.map { it[LAST_HISTORY_BACKUP_REQUEST_AT_KEY] }.distinctUntilChanged()
    val isDemoMode: Flow<Boolean> = context.dataStore.data.map { it[IS_DEMO_MODE_KEY] ?: false }.distinctUntilChanged()
    val activeSensorSerialNumber: Flow<String?> = context.dataStore.data.map { it[ACTIVE_SENSOR_SN_KEY] }.distinctUntilChanged()
    val activeSensorStartTime: Flow<Long?> = context.dataStore.data.map { it[ACTIVE_SENSOR_START_TIME_KEY] }.distinctUntilChanged()
    val rapidDurationMins: Flow<Int> = context.dataStore.data.map { it[RAPID_DURATION_MINS_KEY] ?: 240 }.distinctUntilChanged()
    val slowDurationMins: Flow<Int> = context.dataStore.data.map { it[SLOW_DURATION_MINS_KEY] ?: 1440 }.distinctUntilChanged()
    val icRuleConstant: Flow<Int> = context.dataStore.data.map { it[IC_RULE_CONSTANT_KEY] ?: 450 }.distinctUntilChanged()
    val isfRuleConstant: Flow<Int> = context.dataStore.data.map { it[ISF_RULE_CONSTANT_KEY] ?: 1800 }.distinctUntilChanged()
    val manualTdi: Flow<Double?> = context.dataStore.data.map { it[MANUAL_TDI_KEY] }.distinctUntilChanged()
    val manualIsf: Flow<Double?> = context.dataStore.data.map { it[MANUAL_ISF_KEY] }.distinctUntilChanged()
    val tdiCalculationDays: Flow<Int> = context.dataStore.data.map { (it[TDI_CALCULATION_DAYS_KEY] ?: 30).coerceIn(1, 365) }.distinctUntilChanged()
    val targetGlucose: Flow<Int> = context.dataStore.data.map { it[TARGET_GLUCOSE_KEY] ?: 80 }.distinctUntilChanged()
    val bolusTimeProfiles: Flow<List<BolusTimeProfile>> = context.dataStore.data
        .map { it[BOLUS_TIME_PROFILES_KEY] }
        .distinctUntilChanged()
        .map { jsonStr ->
            try { jsonStr?.let { json.decodeFromString<List<BolusTimeProfile>>(it) } ?: emptyList() } catch (_: Exception) { emptyList() }
        }
    val targetGlucoseLow: Flow<Int> = context.dataStore.data.map { (it[TARGET_GLUCOSE_LOW_KEY] ?: 70).coerceIn(50, 120) }.distinctUntilChanged()
    val targetGlucoseHigh: Flow<Int> = context.dataStore.data.map { (it[TARGET_GLUCOSE_HIGH_KEY] ?: 180).coerceIn(120, 300) }.distinctUntilChanged()

    val insulinDoses: Flow<List<InsulinDose>> = context.dataStore.data
        .map { it[INSULIN_DOSES_KEY] }
        .distinctUntilChanged()
        .map { jsonStr ->
            try { jsonStr?.let { json.decodeFromString<List<InsulinDose>>(it) } ?: emptyList() } catch (e: Exception) { emptyList() }
        }

    val sensorLogs: Flow<List<SensorLog>> = context.dataStore.data
        .map { it[SENSOR_LOGS_KEY] }
        .distinctUntilChanged()
        .map { jsonStr ->
            try { jsonStr?.let { json.decodeFromString<List<SensorLog>>(it) } ?: emptyList() } catch (e: Exception) { emptyList() }
        }

    val watchNotificationSchedules: Flow<List<AlarmSchedule>> = context.dataStore.data
        .map { it[WATCH_NOTIFICATION_SCHEDULES_KEY] }
        .distinctUntilChanged()
        .map { jsonStr ->
            try { jsonStr?.let { json.decodeFromString<List<AlarmSchedule>>(it) } ?: emptyList() } catch (e: Exception) { emptyList() }
        }

    val glucoseAlarmSchedules: Flow<List<AlarmSchedule>> = context.dataStore.data
        .map { it[GLUCOSE_ALARM_SCHEDULES_KEY] }
        .distinctUntilChanged()
        .map { jsonStr ->
            try { jsonStr?.let { json.decodeFromString<List<AlarmSchedule>>(it) } ?: emptyList() } catch (e: Exception) { emptyList() }
        }

    val batteryLowThreshold: Flow<Int> = context.dataStore.data.map { it[BATTERY_LOW_THRESHOLD_KEY] ?: 15 }.distinctUntilChanged()
    val batteryCriticalThreshold: Flow<Int> = context.dataStore.data.map { it[BATTERY_CRITICAL_THRESHOLD_KEY] ?: 5 }.distinctUntilChanged()
    val disableFastRefreshOnSlowCharge: Flow<Boolean> = context.dataStore.data.map { it[DISABLE_FAST_REFRESH_ON_SLOW_CHARGE_KEY] ?: true }.distinctUntilChanged()
    val sensorDurationDays: Flow<Int> = context.dataStore.data.map { it[SENSOR_DURATION_DAYS_KEY] ?: 15 }.distinctUntilChanged()
    val isCloudSyncEnabled: Flow<Boolean> = context.dataStore.data.map { it[IS_CLOUD_SYNC_ENABLED_KEY] ?: false }.distinctUntilChanged()
    val cloudSyncLastSuccessAt: Flow<Long?> = context.dataStore.data.map { it[CLOUD_SYNC_LAST_SUCCESS_AT_KEY] }.distinctUntilChanged()
    val settingsUpdatedAt: Flow<Long?> = context.dataStore.data.map { it[SETTINGS_UPDATED_AT_KEY] }.distinctUntilChanged()

    val appRole: Flow<AppRole> = context.dataStore.data.map { prefs ->
        val raw = prefs[APP_ROLE_KEY]
        if (!raw.isNullOrBlank()) {
            try { AppRole.valueOf(raw) } catch (e: Exception) { AppRole.PATIENT }
        } else {
            AppRole.PATIENT
        }
    }.distinctUntilChanged()

    val isFollowerMode: Flow<Boolean> = appRole.map { it == AppRole.FOLLOWER }.distinctUntilChanged()

    val followedPatients: Flow<List<FollowedPatient>> = context.dataStore.data
        .map { it[FOLLOWED_PATIENTS_KEY] }
        .distinctUntilChanged()
        .map { jsonStr ->
            if (!jsonStr.isNullOrBlank()) {
                try {
                    json.decodeFromString<List<FollowedPatient>>(jsonStr)
                } catch (e: Exception) {
                    emptyList()
                }
            } else {
                emptyList()
            }
        }

    val activeFollowedPatientUid: Flow<String?> = context.dataStore.data
        .map { it[ACTIVE_FOLLOWED_PATIENT_UID_KEY] }
        .distinctUntilChanged()

    val activeFollowedPatient: Flow<FollowedPatient?> = combine(followedPatients, activeFollowedPatientUid) { patients, activeUid ->
        patients.firstOrNull { it.patientUid == activeUid } ?: patients.firstOrNull()
    }.distinctUntilChanged()

    private fun getDefaultRanges() = listOf(
        GlucoseOffsetRange(min = 0, max = 70, offset = 0, percentage = 23),
        GlucoseOffsetRange(min = 70, max = 100, offset = 0, percentage = 21),
        GlucoseOffsetRange(min = 100, max = 140, offset = 0, percentage = 18),
        GlucoseOffsetRange(min = 140, max = 200, offset = 0, percentage = 15),
        GlucoseOffsetRange(min = 200, max = null, offset = 0, percentage = 8)
    )

    private inline fun <reified T> decodeList(prefs: Preferences, key: Preferences.Key<String>): List<T> {
        val jsonStr = prefs[key] ?: return emptyList()
        return try { json.decodeFromString(jsonStr) } catch (e: Exception) { emptyList() }
    }

    val emergencyAlertsEnabled: Flow<Boolean> = context.dataStore.data.map { it[EMERGENCY_ALERTS_ENABLED_KEY] ?: false }.distinctUntilChanged()
    val emergencyGlucoseThreshold: Flow<Int> = context.dataStore.data.map { (it[EMERGENCY_GLUCOSE_THRESHOLD_KEY] ?: 60).coerceIn(30, 100) }.distinctUntilChanged()
    val emergencyCooldownMinutes: Flow<Int> = context.dataStore.data.map { (it[EMERGENCY_COOLDOWN_MINUTES_KEY] ?: 15).coerceIn(5, 120) }.distinctUntilChanged()
    val emergencyIncludeLocation: Flow<Boolean> = context.dataStore.data.map { it[EMERGENCY_INCLUDE_LOCATION_KEY] ?: true }.distinctUntilChanged()
    val emergencyUseCalibratedValue: Flow<Boolean> = context.dataStore.data.map { it[EMERGENCY_USE_CALIBRATED_KEY] ?: true }.distinctUntilChanged()
    val emergencyUseSchedule: Flow<Boolean> = context.dataStore.data.map { it[EMERGENCY_USE_SCHEDULE_KEY] ?: false }.distinctUntilChanged()
    val emergencyStartTime: Flow<String> = context.dataStore.data.map { it[EMERGENCY_START_TIME_KEY] ?: "00:00" }.distinctUntilChanged()
    val emergencyEndTime: Flow<String> = context.dataStore.data.map { it[EMERGENCY_END_TIME_KEY] ?: "23:59" }.distinctUntilChanged()
    val emergencyTelegramBotToken: Flow<String> = secretStore.flow(SECRET_EMERGENCY_TELEGRAM_TOKEN, EMERGENCY_TELEGRAM_BOT_TOKEN_KEY, "").map { it ?: "" }
    val emergencyCustomWebhookUrl: Flow<String> = context.dataStore.data.map { it[EMERGENCY_CUSTOM_WEBHOOK_URL_KEY] ?: "" }.distinctUntilChanged()
    val emergencyCustomWebhookSecret: Flow<String> = secretStore.flow(SECRET_EMERGENCY_WEBHOOK, EMERGENCY_CUSTOM_WEBHOOK_SECRET_KEY, "").map { it ?: "" }
    val lastEmergencyAlertAt: Flow<Long> = context.dataStore.data.map { it[LAST_EMERGENCY_ALERT_AT_KEY] ?: 0L }.distinctUntilChanged()

    val emergencyContacts: Flow<List<EmergencyContact>> = secretStore.flow(SECRET_EMERGENCY_CONTACTS, EMERGENCY_CONTACTS_KEY, "[]")
        .map { raw ->
            try {
                json.decodeFromString<List<EmergencyContact>>(raw ?: "[]")
            } catch (_: Exception) {
                emptyList()
            }
        }.distinctUntilChanged()

    @Suppress("UNCHECKED_CAST")
    val emergencyConfig: Flow<EmergencyConfig> = combine(
        combine<Any, Array<Any>>(
            emergencyAlertsEnabled,
            emergencyGlucoseThreshold,
            emergencyCooldownMinutes,
            emergencyIncludeLocation,
            emergencyUseCalibratedValue,
            emergencyUseSchedule,
            emergencyStartTime,
            emergencyEndTime
        ) { a -> a },
        combine<Any, Array<Any>>(
            emergencyTelegramBotToken,
            emergencyCustomWebhookUrl,
            emergencyContacts,
            emergencyCustomWebhookSecret
        ) { b -> b }
    ) { first8, last4 ->
        EmergencyConfig(
            enabled = first8[0] as Boolean,
            thresholdMgDl = first8[1] as Int,
            cooldownMinutes = first8[2] as Int,
            includeLocation = first8[3] as Boolean,
            useCalibratedValue = first8[4] as Boolean,
            useSchedule = first8[5] as Boolean,
            startTime = first8[6] as String,
            endTime = first8[7] as String,
            telegramBotToken = last4[0] as String,
            customWebhookUrl = last4[1] as String,
            contacts = last4[2] as List<EmergencyContact>,
            customWebhookSecret = last4[3] as String
        )
    }.distinctUntilChanged()

    // --- Guardado (Save) ---
    suspend fun saveGlucoseSourceProvider(provider: GlucoseSourceProvider) {
        context.dataStore.edit { it[GLUCOSE_SOURCE_PROVIDER_KEY] = provider.name }
    }

    suspend fun saveDexcomServerRegion(region: DexcomServerRegion) {
        context.dataStore.edit { it[DEXCOM_SERVER_REGION_KEY] = region.name }
    }

    suspend fun saveDexcomAccountName(accountName: String) {
        context.dataStore.edit { it[DEXCOM_ACCOUNT_NAME_KEY] = accountName }
    }

    suspend fun saveAuth(token: String, userId: String) {
        secretStore.put(SECRET_AUTH_TOKEN, TOKEN_KEY, token)
        context.dataStore.edit { preferences ->
            preferences[USER_ID_KEY] = userId
        }
    }

    suspend fun saveRegion(region: String) {
        context.dataStore.edit { it[REGION_KEY] = region }
    }

    suspend fun getAuthTokenSync(): String? = secretStore.get(SECRET_AUTH_TOKEN, TOKEN_KEY)
    suspend fun getUserIdSync(): String? = context.dataStore.data.first()[USER_ID_KEY]
    suspend fun getRegionSync(): String? = context.dataStore.data.first()[REGION_KEY]

    suspend fun saveLibreLinkUpEmail(email: String) {
        context.dataStore.edit { it[LIBRE_LINK_UP_EMAIL_KEY] = email }
    }

    suspend fun savePatientId(patientId: String) {
        context.dataStore.edit { it[PATIENT_ID_KEY] = patientId }
    }

    suspend fun saveEmergencyAlertsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[EMERGENCY_ALERTS_ENABLED_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveEmergencyGlucoseThreshold(threshold: Int) {
        context.dataStore.edit { it[EMERGENCY_GLUCOSE_THRESHOLD_KEY] = threshold.coerceIn(30, 100) }
        updateBackupPayload()
    }

    suspend fun saveEmergencyCooldownMinutes(minutes: Int) {
        context.dataStore.edit { it[EMERGENCY_COOLDOWN_MINUTES_KEY] = minutes.coerceIn(5, 120) }
        updateBackupPayload()
    }

    suspend fun saveEmergencyIncludeLocation(include: Boolean) {
        context.dataStore.edit { it[EMERGENCY_INCLUDE_LOCATION_KEY] = include }
        updateBackupPayload()
    }

    suspend fun saveEmergencyUseCalibratedValue(useCalibrated: Boolean) {
        context.dataStore.edit { it[EMERGENCY_USE_CALIBRATED_KEY] = useCalibrated }
        updateBackupPayload()
    }

    suspend fun saveEmergencyUseSchedule(useSchedule: Boolean) {
        context.dataStore.edit { it[EMERGENCY_USE_SCHEDULE_KEY] = useSchedule }
        updateBackupPayload()
    }

    suspend fun saveEmergencyStartTime(startTime: String) {
        context.dataStore.edit { it[EMERGENCY_START_TIME_KEY] = startTime }
        updateBackupPayload()
    }

    suspend fun saveEmergencyEndTime(endTime: String) {
        context.dataStore.edit { it[EMERGENCY_END_TIME_KEY] = endTime }
        updateBackupPayload()
    }

    suspend fun saveEmergencyTelegramBotToken(token: String) {
        secretStore.put(SECRET_EMERGENCY_TELEGRAM_TOKEN, EMERGENCY_TELEGRAM_BOT_TOKEN_KEY, token.trim())
        updateBackupPayload()
    }

    suspend fun saveEmergencyCustomWebhookSecret(secret: String) {
        secretStore.put(SECRET_EMERGENCY_WEBHOOK, EMERGENCY_CUSTOM_WEBHOOK_SECRET_KEY, secret.trim())
        updateBackupPayload()
    }

    suspend fun saveEmergencyCustomWebhookUrl(url: String) {
        context.dataStore.edit { it[EMERGENCY_CUSTOM_WEBHOOK_URL_KEY] = url.trim() }
        updateBackupPayload()
    }

    suspend fun saveLastEmergencyAlertAt(timestamp: Long) {
        context.dataStore.edit { it[LAST_EMERGENCY_ALERT_AT_KEY] = timestamp }
    }

    suspend fun saveEmergencyContacts(contacts: List<EmergencyContact>) {
        secretStore.put(SECRET_EMERGENCY_CONTACTS, EMERGENCY_CONTACTS_KEY, json.encodeToString(contacts))
        updateBackupPayload()
    }

    suspend fun saveGlucoseOffset(offset: Int) {
        context.dataStore.edit { it[GLUCOSE_OFFSET_KEY] = offset }
        updateBackupPayload()
    }

    suspend fun saveGlucoseOffsetRanges(ranges: List<GlucoseOffsetRange>) {
        context.dataStore.edit { it[GLUCOSE_OFFSET_RANGES_KEY] = json.encodeToString(ranges) }
        updateBackupPayload()
    }

    suspend fun saveAutoAdjustEnabled(enabled: Boolean) {
        context.dataStore.edit { it[AUTO_ADJUST_ENABLED_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveAutoRangeOffsetsEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[AUTO_RANGE_OFFSETS_ENABLED_KEY] = enabled
            preferences[AUTO_RANGE_OFFSET_MODE_KEY] = if (enabled) AutoRangeOffsetMode.BY_RANGE.name else AutoRangeOffsetMode.OFF.name
        }
        updateBackupPayload()
    }

    suspend fun saveAutoRangeOffsetMode(mode: AutoRangeOffsetMode) {
        context.dataStore.edit { preferences ->
            preferences[AUTO_RANGE_OFFSET_MODE_KEY] = mode.name
            preferences[AUTO_RANGE_OFFSETS_ENABLED_KEY] = mode != AutoRangeOffsetMode.OFF
        }
        updateBackupPayload()
    }

    suspend fun saveMinSensorSamplesForCalibration(samples: Int) {
        context.dataStore.edit { preferences ->
            preferences[MIN_SENSOR_SAMPLES_CALIBRATION_KEY] = samples.coerceIn(1, 10)
        }
        updateBackupPayload()
    }

    suspend fun saveCapillaryReadings(readings: List<CapillaryMeasurement>) {
        context.dataStore.edit { it[CAPILLARY_READINGS_KEY] = json.encodeToString(readings) }
        updateBackupPayload()
        com.tonio.libre2clock.widget.GlucoseWidgetProvider.triggerUpdate(context)
    }

    suspend fun saveWatchAlertsEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[WATCH_ALERTS_ENABLED_KEY] = enabled
            preferences[WATCH_NOTIFICATION_MODE_KEY] = if (enabled) WatchNotificationMode.PERIODIC_AND_SCHEDULES.name else WatchNotificationMode.OFF.name
        }
        updateBackupPayload()
    }

    suspend fun savePredictiveAlarmsEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PREDICTIVE_ALARMS_ENABLED_KEY] = enabled
        }
        updateBackupPayload()
    }

    suspend fun saveWatchNotificationMode(mode: WatchNotificationMode) {
        context.dataStore.edit { preferences ->
            preferences[WATCH_NOTIFICATION_MODE_KEY] = mode.name
            preferences[WATCH_ALERTS_ENABLED_KEY] = mode != WatchNotificationMode.OFF
        }
        updateBackupPayload()
    }

    suspend fun initializeWatchAlertStartMinuteIfMissing() {
        val currentMinute = LocalTime.now().minute
        context.dataStore.edit { preferences ->
            if (preferences[WATCH_ALERT_START_MINUTE_KEY] == null) {
                preferences[WATCH_ALERT_START_MINUTE_KEY] = currentMinute.coerceIn(0, 59)
            }
        }
        updateBackupPayload()
    }

    suspend fun saveWatchAlertIntervalMinutes(minutes: Int) {
        context.dataStore.edit { it[WATCH_ALERT_INTERVAL_MINUTES_KEY] = minutes.coerceIn(5, 180) }
        updateBackupPayload()
    }

    suspend fun saveWatchAlertStartMinute(minute: Int) {
        context.dataStore.edit { it[WATCH_ALERT_START_MINUTE_KEY] = minute.coerceIn(0, 59) }
        updateBackupPayload()
    }

    suspend fun saveLowGlucoseAlarmEnabled(enabled: Boolean) {
        context.dataStore.edit { it[LOW_GLUCOSE_ALARM_ENABLED_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveHighGlucoseAlarmEnabled(enabled: Boolean) {
        context.dataStore.edit { it[HIGH_GLUCOSE_ALARM_ENABLED_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveLowGlucoseThreshold(value: Int) {
        context.dataStore.edit { it[LOW_GLUCOSE_THRESHOLD_KEY] = value.coerceIn(40, 120) }
        updateBackupPayload()
    }

    suspend fun saveHighGlucoseThreshold(value: Int) {
        context.dataStore.edit { it[HIGH_GLUCOSE_THRESHOLD_KEY] = value.coerceIn(120, 400) }
        updateBackupPayload()
    }

    suspend fun saveCustomGlucoseAlarmEnabled(enabled: Boolean) {
        context.dataStore.edit { it[CUSTOM_GLUCOSE_ALARM_ENABLED_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveCustomGlucoseThreshold(value: Int) {
        context.dataStore.edit { it[CUSTOM_GLUCOSE_THRESHOLD_KEY] = value.coerceIn(40, 400) }
        updateBackupPayload()
    }

    suspend fun saveCustomGlucoseAlarmDirection(direction: String) {
        context.dataStore.edit { it[CUSTOM_GLUCOSE_ALARM_DIRECTION_KEY] = if (direction == "BELOW") "BELOW" else "ABOVE" }
        updateBackupPayload()
    }

    suspend fun saveCustomGlucoseValueType(type: String) {
        context.dataStore.edit { it[CUSTOM_GLUCOSE_VALUE_TYPE_KEY] = if (type == "RAW") "RAW" else "CALIBRATED" }
        updateBackupPayload()
    }

    suspend fun saveCustomGlucoseOnlyOnCrossing(enabled: Boolean) {
        context.dataStore.edit { it[CUSTOM_GLUCOSE_ONLY_ON_CROSSING_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveLastCustomGlucoseValue(value: Int?) {
        context.dataStore.edit {
            if (value != null) it[LAST_CUSTOM_GLUCOSE_VALUE_KEY] = value else it.remove(LAST_CUSTOM_GLUCOSE_VALUE_KEY)
        }
    }

    suspend fun saveDeductIobForBolus(enabled: Boolean) {
        context.dataStore.edit { it[DEDUCT_IOB_FOR_BOLUS_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveUseCalibratedForAlarms(enabled: Boolean) {
        context.dataStore.edit { it[USE_CALIBRATED_FOR_ALARMS_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveHistoricalGlucoseArchive(measurements: List<GlucoseMeasurement>) {
        context.dataStore.edit { it[HISTORICAL_GLUCOSE_KEY] = json.encodeToString(measurements) }
        updateBackupPayload()
    }

    suspend fun saveHistoricalGlucoseArchiveSnapshot(measurements: List<GlucoseMeasurement>) {
        context.dataStore.edit { it[HISTORICAL_GLUCOSE_KEY] = json.encodeToString(measurements) }
    }

    suspend fun saveHistoryRetentionDays(days: Int) {
        context.dataStore.edit { it[HISTORY_RETENTION_DAYS_KEY] = days.coerceIn(MIN_HISTORY_RETENTION_DAYS, MAX_HISTORY_RETENTION_DAYS) }
        updateBackupPayload()
    }

    suspend fun saveDemoMode(enabled: Boolean) {
        context.dataStore.edit { it[IS_DEMO_MODE_KEY] = enabled }
    }

    suspend fun saveActiveSensorInfo(sn: String, startTime: Long) {
        context.dataStore.edit { preferences ->
            preferences[ACTIVE_SENSOR_SN_KEY] = sn
            preferences[ACTIVE_SENSOR_START_TIME_KEY] = startTime
        }
    }

    suspend fun clearActiveSensorInfo() {
        context.dataStore.edit { preferences ->
            preferences.remove(ACTIVE_SENSOR_SN_KEY)
            preferences.remove(ACTIVE_SENSOR_START_TIME_KEY)
        }
    }

    suspend fun saveRapidDurationMins(minutes: Int) {
        context.dataStore.edit { it[RAPID_DURATION_MINS_KEY] = minutes.coerceIn(120, 600) }
        updateBackupPayload()
    }

    suspend fun saveSlowDurationMins(minutes: Int) {
        context.dataStore.edit { it[SLOW_DURATION_MINS_KEY] = minutes.coerceIn(600, 2880) }
        updateBackupPayload()
    }

    suspend fun saveIcRuleConstant(constant: Int) {
        context.dataStore.edit { it[IC_RULE_CONSTANT_KEY] = constant.coerceIn(200, 1000) }
        updateBackupPayload()
    }

    suspend fun saveIsfRuleConstant(constant: Int) {
        context.dataStore.edit { it[ISF_RULE_CONSTANT_KEY] = constant.coerceIn(500, 3000) }
        updateBackupPayload()
    }

    suspend fun saveManualTdi(tdi: Double?) {
        val safeTdi = tdi?.takeIf { it.isFinite() && it > 0.0 }
        context.dataStore.edit { preferences ->
            if (safeTdi == null) preferences.remove(MANUAL_TDI_KEY) else preferences[MANUAL_TDI_KEY] = safeTdi
        }
        updateBackupPayload()
    }

    suspend fun saveManualIsf(isf: Double?) {
        val safeIsf = isf?.takeIf { it.isFinite() && it > 0.0 }
        context.dataStore.edit { preferences ->
            if (safeIsf == null) preferences.remove(MANUAL_ISF_KEY) else preferences[MANUAL_ISF_KEY] = safeIsf
        }
        updateBackupPayload()
    }

    suspend fun saveTdiCalculationDays(days: Int) {
        context.dataStore.edit { it[TDI_CALCULATION_DAYS_KEY] = days.coerceIn(1, 365) }
        updateBackupPayload()
    }

    suspend fun saveTargetGlucose(target: Int) {
        context.dataStore.edit { it[TARGET_GLUCOSE_KEY] = target.coerceIn(60, 180) }
        updateBackupPayload()
    }

    suspend fun saveBolusTimeProfiles(profiles: List<BolusTimeProfile>) {
        context.dataStore.edit {
            it[BOLUS_TIME_PROFILES_KEY] = json.encodeToString(profiles)
        }
        updateBackupPayload()
    }

    suspend fun saveTargetGlucoseLow(value: Int) {
        context.dataStore.edit { it[TARGET_GLUCOSE_LOW_KEY] = value.coerceIn(50, 120) }
        updateBackupPayload()
    }

    suspend fun saveTargetGlucoseHigh(value: Int) {
        context.dataStore.edit { it[TARGET_GLUCOSE_HIGH_KEY] = value.coerceIn(120, 300) }
        updateBackupPayload()
    }

    suspend fun saveInsulinDoses(doses: List<InsulinDose>) {
        context.dataStore.edit { it[INSULIN_DOSES_KEY] = json.encodeToString(doses) }
        updateBackupPayload()
        com.tonio.libre2clock.widget.GlucoseWidgetProvider.triggerUpdate(context)
    }

    suspend fun saveSensorLogs(logs: List<SensorLog>) {
        context.dataStore.edit { it[SENSOR_LOGS_KEY] = json.encodeToString(logs) }
        updateBackupPayload()
    }

    suspend fun saveWatchNotificationSchedules(schedules: List<AlarmSchedule>) {
        context.dataStore.edit { it[WATCH_NOTIFICATION_SCHEDULES_KEY] = json.encodeToString(schedules) }
        updateBackupPayload()
    }

    suspend fun saveGlucoseAlarmSchedules(schedules: List<AlarmSchedule>) {
        context.dataStore.edit { it[GLUCOSE_ALARM_SCHEDULES_KEY] = json.encodeToString(schedules) }
        updateBackupPayload()
    }

    suspend fun saveBatteryLowThreshold(threshold: Int) {
        context.dataStore.edit { it[BATTERY_LOW_THRESHOLD_KEY] = threshold.coerceIn(5, 50) }
        updateBackupPayload()
    }

    suspend fun saveBatteryCriticalThreshold(threshold: Int) {
        context.dataStore.edit { it[BATTERY_CRITICAL_THRESHOLD_KEY] = threshold.coerceIn(1, 15) }
        updateBackupPayload()
    }

    suspend fun saveDisableFastRefreshOnSlowCharge(disabled: Boolean) {
        context.dataStore.edit { it[DISABLE_FAST_REFRESH_ON_SLOW_CHARGE_KEY] = disabled }
        updateBackupPayload()
    }

    suspend fun saveSensorDurationDays(days: Int) {
        context.dataStore.edit { it[SENSOR_DURATION_DAYS_KEY] = days.coerceIn(1, 30) }
        updateBackupPayload()
    }

    suspend fun saveWidgetCompactMode(enabled: Boolean) {
        context.dataStore.edit { it[WIDGET_COMPACT_MODE_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveWidgetShowInsulin(enabled: Boolean) {
        context.dataStore.edit { it[WIDGET_SHOW_INSULIN_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveWidgetShowRapidInsulin(enabled: Boolean) {
        context.dataStore.edit { it[WIDGET_SHOW_RAPID_INSULIN_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveWidgetShowSlowInsulin(enabled: Boolean) {
        context.dataStore.edit { it[WIDGET_SHOW_SLOW_INSULIN_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveWidgetShowFS(enabled: Boolean) {
        context.dataStore.edit { it[WIDGET_SHOW_FS_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveWidgetShowLastUpdate(enabled: Boolean) {
        context.dataStore.edit { it[WIDGET_SHOW_LAST_UPDATE_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveWidgetBackgroundOpacity(opacity: Int) {
        context.dataStore.edit { it[WIDGET_BACKGROUND_OPACITY_KEY] = opacity.coerceIn(0, 100) }
        updateBackupPayload()
    }

    suspend fun saveWidgetUseTargetColorBg(enabled: Boolean) {
        context.dataStore.edit { it[WIDGET_USE_TARGET_COLOR_BG_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveWidgetInsulinDecimals(decimals: Int) {
        context.dataStore.edit { it[WIDGET_INSULIN_DECIMALS_KEY] = decimals.coerceIn(0, 2) }
        updateBackupPayload()
    }

    suspend fun saveWidgetStaleIndicator(enabled: Boolean) {
        context.dataStore.edit { it[WIDGET_STALE_INDICATOR_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveWidgetDoubleTapSpeech(enabled: Boolean) {
        context.dataStore.edit { it[WIDGET_DOUBLE_TAP_SPEECH_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveWidgetDoubleTapTimeoutMs(timeoutMs: Int) {
        context.dataStore.edit { it[WIDGET_DOUBLE_TAP_TIMEOUT_MS_KEY] = timeoutMs.coerceIn(200, 1200) }
        updateBackupPayload()
    }

    suspend fun saveTtsAnnounceOnTap(enabled: Boolean) {
        context.dataStore.edit { it[TTS_ANNOUNCE_ON_TAP_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveTtsAnnouncePeriodic(enabled: Boolean) {
        context.dataStore.edit { it[TTS_ANNOUNCE_PERIODIC_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveTtsAnnounceOnAlert(enabled: Boolean) {
        context.dataStore.edit { it[TTS_ANNOUNCE_ON_ALERT_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveTtsFormatDetailed(enabled: Boolean) {
        context.dataStore.edit { it[TTS_FORMAT_DETAILED_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveTtsPeriodicIntervalMins(minutes: Int) {
        context.dataStore.edit { it[TTS_PERIODIC_INTERVAL_MINS_KEY] = minutes.coerceIn(5, 120) }
        updateBackupPayload()
    }

    suspend fun saveNightscoutEnabled(enabled: Boolean) {
        context.dataStore.edit { it[NIGHTSCOUT_ENABLED_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveNightscoutUrl(url: String) {
        context.dataStore.edit { it[NIGHTSCOUT_URL_KEY] = url.trim() }
        updateBackupPayload()
    }

    suspend fun saveNightscoutApiSecret(secret: String) {
        secretStore.put(SECRET_NIGHTSCOUT_API_SECRET, NIGHTSCOUT_API_SECRET_KEY, secret.trim())
        updateBackupPayload()
    }

    suspend fun saveNightscoutUseCalibrated(useCalibrated: Boolean) {
        context.dataStore.edit { it[NIGHTSCOUT_USE_CALIBRATED_KEY] = useCalibrated }
        updateBackupPayload()
    }

    suspend fun saveXdripBroadcastEnabled(enabled: Boolean) {
        context.dataStore.edit { it[XDRIP_BROADCAST_ENABLED_KEY] = enabled }
        updateBackupPayload()
    }

    suspend fun saveHealthConnectEnabled(enabled: Boolean) {
        context.dataStore.edit { it[HEALTH_CONNECT_ENABLED_KEY] = enabled }
    }

    suspend fun saveAlarmSnoozeUntilMs(epochMs: Long?) {
        context.dataStore.edit {
            if (epochMs == null) it.remove(ALARM_SNOOZE_UNTIL_MS_KEY)
            else it[ALARM_SNOOZE_UNTIL_MS_KEY] = epochMs
        }
    }

    suspend fun saveHypo15RuleEndsAtMs(epochMs: Long?) {
        context.dataStore.edit {
            if (epochMs == null) it.remove(HYPO_15_RULE_ENDS_AT_MS_KEY)
            else it[HYPO_15_RULE_ENDS_AT_MS_KEY] = epochMs
        }
    }

    suspend fun saveGlucoseUnit(unit: GlucoseUnit) {
        context.dataStore.edit { it[GLUCOSE_UNIT_KEY] = unit.name }
        updateBackupPayload()
    }

    suspend fun saveCloudSyncEnabled(enabled: Boolean) {
        context.dataStore.edit { it[IS_CLOUD_SYNC_ENABLED_KEY] = enabled }
    }

    suspend fun saveCloudSyncLastSuccessAt(timestamp: Long) {
        context.dataStore.edit { it[CLOUD_SYNC_LAST_SUCCESS_AT_KEY] = timestamp }
    }

    suspend fun saveAppRole(role: AppRole) {
        context.dataStore.edit { it[APP_ROLE_KEY] = role.name }
    }

    suspend fun saveFollowedPatients(patients: List<FollowedPatient>) {
        context.dataStore.edit { it[FOLLOWED_PATIENTS_KEY] = json.encodeToString(patients) }
    }

    suspend fun addFollowedPatient(patient: FollowedPatient) {
        context.dataStore.edit { preferences ->
            val currentList = try {
                preferences[FOLLOWED_PATIENTS_KEY]?.let { json.decodeFromString<List<FollowedPatient>>(it) } ?: emptyList()
            } catch (e: Exception) {
                emptyList()
            }
            val updated = currentList.filterNot { it.patientUid == patient.patientUid } + patient
            preferences[FOLLOWED_PATIENTS_KEY] = json.encodeToString(updated)
            if (preferences[ACTIVE_FOLLOWED_PATIENT_UID_KEY].isNullOrBlank()) {
                preferences[ACTIVE_FOLLOWED_PATIENT_UID_KEY] = patient.patientUid
            }
            preferences[APP_ROLE_KEY] = AppRole.FOLLOWER.name
        }
    }

    suspend fun removeFollowedPatient(patientUid: String) {
        context.dataStore.edit { preferences ->
            val currentList = try {
                preferences[FOLLOWED_PATIENTS_KEY]?.let { json.decodeFromString<List<FollowedPatient>>(it) } ?: emptyList()
            } catch (e: Exception) {
                emptyList()
            }
            val updated = currentList.filterNot { it.patientUid == patientUid }
            preferences[FOLLOWED_PATIENTS_KEY] = json.encodeToString(updated)
            if (preferences[ACTIVE_FOLLOWED_PATIENT_UID_KEY] == patientUid) {
                preferences[ACTIVE_FOLLOWED_PATIENT_UID_KEY] = updated.firstOrNull()?.patientUid ?: ""
            }
            if (updated.isEmpty()) {
                preferences[APP_ROLE_KEY] = AppRole.PATIENT.name
                preferences[INSULIN_DOSES_KEY] = "[]"
                preferences[CAPILLARY_READINGS_KEY] = "[]"
                preferences[SENSOR_LOGS_KEY] = "[]"
            }
        }
    }

    suspend fun clearFollowerData() {
        context.dataStore.edit { preferences ->
            preferences[INSULIN_DOSES_KEY] = "[]"
            preferences[CAPILLARY_READINGS_KEY] = "[]"
            preferences[SENSOR_LOGS_KEY] = "[]"
            preferences[FOLLOWED_PATIENTS_KEY] = "[]"
            preferences.remove(ACTIVE_FOLLOWED_PATIENT_UID_KEY)
            preferences[APP_ROLE_KEY] = AppRole.PATIENT.name
        }
    }

    suspend fun saveActiveFollowedPatientUid(patientUid: String?) {
        context.dataStore.edit { preferences ->
            if (patientUid != null) {
                preferences[ACTIVE_FOLLOWED_PATIENT_UID_KEY] = patientUid
            } else {
                preferences.remove(ACTIVE_FOLLOWED_PATIENT_UID_KEY)
            }
        }
    }

    private val backupScope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private var backupJob: kotlinx.coroutines.Job? = null

    // --- Backup y Restauración ---
    private fun updateBackupPayload(timestamp: Long? = null) {
        backupJob?.cancel()
        backupJob = backupScope.launch {
            kotlinx.coroutines.delay(1500L)
            try {
                context.dataStore.edit { it[SETTINGS_UPDATED_AT_KEY] = timestamp ?: System.currentTimeMillis() }
                // Evita deserializar todo el archivo de glucosa en cada cambio de ajuste
                val payload = getSettingsOnlyPayload()
                saveHistoryBackupPayload(payload)
                requestHistoryCloudBackupIfDue()
            } catch (_: Exception) {
            }
        }
    }

    fun loadHistoryBackupPayload(): HistoryBackupPayload? {
        val file = historyBackupFile()
        if (!file.exists()) return null
        return try { json.decodeFromString<HistoryBackupPayload>(file.readText()) } catch (e: Exception) { null }
    }

    suspend fun requestHistoryCloudBackupIfDue(force: Boolean = false): Boolean {
        if (!historyBackupFile().exists()) return false
        val now = System.currentTimeMillis()
        val lastRequestedAt = lastHistoryBackupRequestAt.first() ?: 0L
        if (!force && now - lastRequestedAt < HISTORY_BACKUP_REQUEST_INTERVAL_MS) return false

        context.dataStore.edit { it[LAST_HISTORY_BACKUP_REQUEST_AT_KEY] = now }
        return true
    }

    suspend fun requestPartialHistoryCloudBackup(
        includeHistoricalGlucose: Boolean,
        includeCapillaryReadings: Boolean,
        includeInsulinDoses: Boolean = true,
        includeSensorLogs: Boolean = true
    ): Boolean {
        val fullPayload = buildCurrentHistoryBackupPayload()
        val payload = fullPayload.copy(
            historicalGlucoseArchive = if (includeHistoricalGlucose) fullPayload.historicalGlucoseArchive else emptyList(),
            capillaryReadings = if (includeCapillaryReadings) fullPayload.capillaryReadings else emptyList(),
            insulinDoses = if (includeInsulinDoses) fullPayload.insulinDoses else emptyList(),
            sensorLogs = if (includeSensorLogs) fullPayload.sensorLogs else emptyList()
        )
        saveHistoryBackupPayload(payload)
        return requestHistoryCloudBackupIfDue(force = true)
    }

    suspend fun exportHistoryBackupToDownloads(): Result<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Result.failure(IllegalStateException("Local export to Downloads requires Android 10 or newer."))
        }

        val payload = buildCurrentHistoryBackupPayload()
        val jsonPayload = json.encodeToString(payload)
        val resolver = context.contentResolver
        val relativePath = Environment.DIRECTORY_DOWNLOADS + "/" + LOCAL_DOWNLOADS_BACKUP_SUBDIR

        deleteExistingDownloadsBackup(relativePath)

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, LOCAL_DOWNLOADS_BACKUP_FILE)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return Result.failure(IOException("Could not create backup file in Downloads."))

        return try {
            resolver.openOutputStream(uri, "w")?.use { it.write(jsonPayload.toByteArray()) }
                ?: throw IOException("Could not open backup file output stream.")

            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            Result.success("Downloads/$LOCAL_DOWNLOADS_BACKUP_SUBDIR/$LOCAL_DOWNLOADS_BACKUP_FILE")
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            Result.failure(e)
        }
    }

    suspend fun restorePartialHistoryFromBackup(
        includeHistoricalGlucose: Boolean,
        includeCapillaryReadings: Boolean,
        includeInsulinDoses: Boolean = true,
        includeSensorLogs: Boolean = true
    ): Boolean {
        val payload = loadHistoryBackupPayload() ?: return false
        val currentPrefs = context.dataStore.data.first()
        
        val restoredHistorical = if (includeHistoricalGlucose) {
            mergeHistoricalMeasurements(decodeList(currentPrefs, HISTORICAL_GLUCOSE_KEY), payload.historicalGlucoseArchive)
        } else {
            decodeList(currentPrefs, HISTORICAL_GLUCOSE_KEY)
        }
        val restoredCapillary = if (includeCapillaryReadings) {
            mergeCapillaryMeasurements(decodeList(currentPrefs, CAPILLARY_READINGS_KEY), payload.capillaryReadings)
        } else {
            decodeList(currentPrefs, CAPILLARY_READINGS_KEY)
        }
        val restoredInsulin = if (includeInsulinDoses) {
            mergeInsulinDoses(decodeList(currentPrefs, INSULIN_DOSES_KEY), payload.insulinDoses)
        } else {
            decodeList(currentPrefs, INSULIN_DOSES_KEY)
        }
        val restoredSensorLogs = if (includeSensorLogs) {
            mergeSensorLogs(decodeList(currentPrefs, SENSOR_LOGS_KEY), payload.sensorLogs)
        } else {
            decodeList(currentPrefs, SENSOR_LOGS_KEY)
        }

        context.dataStore.edit { preferences ->
            preferences[HISTORICAL_GLUCOSE_KEY] = json.encodeToString(restoredHistorical)
            preferences[CAPILLARY_READINGS_KEY] = json.encodeToString(restoredCapillary)
            preferences[INSULIN_DOSES_KEY] = json.encodeToString(restoredInsulin)
            preferences[SENSOR_LOGS_KEY] = json.encodeToString(restoredSensorLogs)
            preferences[WATCH_NOTIFICATION_SCHEDULES_KEY] = json.encodeToString(payload.watchNotificationSchedules)
            preferences[GLUCOSE_ALARM_SCHEDULES_KEY] = json.encodeToString(payload.glucoseAlarmSchedules)
            
            applyPayloadToPreferences(preferences, payload)
        }
        restoreEmergencySecretsFromPayload(payload)
        updateBackupPayload(payload.settingsUpdatedAtMs)
        return true
    }

    suspend fun restoreHistoryBackupFromUri(uri: Uri, isHardReset: Boolean = false): Result<HistoryBackupPayload> {
        return try {
            val payloadText = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: throw IOException("Could not read selected backup file.")

            val payload = json.decodeFromString<HistoryBackupPayload>(payloadText)
            val currentPrefs = if (!isHardReset) context.dataStore.data.first() else null

            val historicalToSave = if (isHardReset) payload.historicalGlucoseArchive else {
                mergeHistoricalMeasurements(decodeList(currentPrefs!!, HISTORICAL_GLUCOSE_KEY), payload.historicalGlucoseArchive)
            }
            val capillaryToSave = if (isHardReset) payload.capillaryReadings else {
                mergeCapillaryMeasurements(decodeList(currentPrefs!!, CAPILLARY_READINGS_KEY), payload.capillaryReadings)
            }
            val insulinToSave = if (isHardReset) payload.insulinDoses else {
                mergeInsulinDoses(decodeList(currentPrefs!!, INSULIN_DOSES_KEY), payload.insulinDoses)
            }
            val sensorLogsToSave = if (isHardReset) payload.sensorLogs else {
                mergeSensorLogs(decodeList(currentPrefs!!, SENSOR_LOGS_KEY), payload.sensorLogs)
            }

            context.dataStore.edit { preferences ->
                if (isHardReset) preferences.clear()
                applyPayloadToPreferences(preferences, payload)
                
                preferences[HISTORICAL_GLUCOSE_KEY] = json.encodeToString(historicalToSave)
                preferences[CAPILLARY_READINGS_KEY] = json.encodeToString(capillaryToSave)
                preferences[INSULIN_DOSES_KEY] = json.encodeToString(insulinToSave)
                preferences[SENSOR_LOGS_KEY] = json.encodeToString(sensorLogsToSave)
                preferences[WATCH_NOTIFICATION_SCHEDULES_KEY] = json.encodeToString(payload.watchNotificationSchedules)
                preferences[GLUCOSE_ALARM_SCHEDULES_KEY] = json.encodeToString(payload.glucoseAlarmSchedules)
            }
            restoreEmergencySecretsFromPayload(payload)
            updateBackupPayload(payload.settingsUpdatedAtMs)
            Result.success(payload)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun clearAuth() {
        secretStore.put(SECRET_AUTH_TOKEN, TOKEN_KEY, null)
        context.dataStore.edit { preferences ->
            preferences.remove(TOKEN_KEY)
            preferences.remove(USER_ID_KEY)
            preferences.remove(PATIENT_ID_KEY)
            preferences.remove(REGION_KEY)
        }
    }

    private fun historyBackupFile(): File {
        val dir = File(context.filesDir, HISTORY_BACKUP_DIR)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, HISTORY_BACKUP_FILE)
    }

    private fun saveHistoryBackupPayload(payload: HistoryBackupPayload) {
        try {
            val target = historyBackupFile()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(json.encodeToString(payload))
            if (!tmp.renameTo(target)) {
                target.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (_: Exception) {
            // Ignore backup file write error to prevent app crash
        }
    }

    suspend fun getCurrentBackupPayload(): HistoryBackupPayload = buildCurrentHistoryBackupPayload()

    // ========================================================================
    // 🚀 OPTIMIZACIÓN CRÍTICA: Construye el payload de settings SIN deserializar 
    // las listas grandes. Esto evita el timeout de 15s causado por parsear 
    // miles de registros de glucosa en memoria.
    // ========================================================================
    suspend fun getSettingsOnlyPayload(): HistoryBackupPayload {
        val prefs = context.dataStore.data.first()
        
        val glucoseOffsetRanges = try {
            prefs[GLUCOSE_OFFSET_RANGES_KEY]?.let { json.decodeFromString<List<GlucoseOffsetRange>>(it) } ?: getDefaultRanges()
        } catch (e: Exception) { getDefaultRanges() }

        val autoRangeOffsetModeStr = prefs[AUTO_RANGE_OFFSET_MODE_KEY]
        val autoRangeOffsetMode = if (!autoRangeOffsetModeStr.isNullOrBlank()) {
            AutoRangeOffsetMode.entries.firstOrNull { it.name == autoRangeOffsetModeStr } ?: AutoRangeOffsetMode.OFF
        } else {
            if (prefs[AUTO_RANGE_OFFSETS_ENABLED_KEY] == true) AutoRangeOffsetMode.BY_RANGE else AutoRangeOffsetMode.OFF
        }

        val watchNotificationModeStr = prefs[WATCH_NOTIFICATION_MODE_KEY]
        val watchNotificationMode = if (!watchNotificationModeStr.isNullOrBlank()) {
            WatchNotificationMode.entries.firstOrNull { it.name == watchNotificationModeStr } ?: WatchNotificationMode.OFF
        } else {
            if (prefs[WATCH_ALERTS_ENABLED_KEY] == true) WatchNotificationMode.PERIODIC_AND_SCHEDULES else WatchNotificationMode.OFF
        }

        return HistoryBackupPayload(
            historicalGlucoseArchive = emptyList(),
            capillaryReadings = emptyList(),
            insulinDoses = emptyList(),
            sensorLogs = emptyList(),
            watchNotificationSchedules = emptyList(),
            glucoseAlarmSchedules = emptyList(),
            
            settingsUpdatedAtMs = prefs[SETTINGS_UPDATED_AT_KEY],
            glucoseOffset = prefs[GLUCOSE_OFFSET_KEY] ?: 0,
            glucoseOffsetRanges = glucoseOffsetRanges,
            autoAdjustEnabled = prefs[AUTO_ADJUST_ENABLED_KEY] ?: false,
            autoRangeOffsetsEnabled = autoRangeOffsetMode != AutoRangeOffsetMode.OFF,
            autoRangeOffsetMode = autoRangeOffsetMode,
            rapidDurationMins = prefs[RAPID_DURATION_MINS_KEY] ?: 240,
            slowDurationMins = prefs[SLOW_DURATION_MINS_KEY] ?: 1440,
            icRuleConstant = prefs[IC_RULE_CONSTANT_KEY] ?: 450,
            isfRuleConstant = prefs[ISF_RULE_CONSTANT_KEY] ?: 1800,
            manualTdi = prefs[MANUAL_TDI_KEY],
            manualIsf = prefs[MANUAL_ISF_KEY],
            tdiCalculationDays = (prefs[TDI_CALCULATION_DAYS_KEY] ?: 30).coerceIn(1, 365),
            targetGlucose = prefs[TARGET_GLUCOSE_KEY] ?: 80,
            bolusTimeProfiles = try {
                prefs[BOLUS_TIME_PROFILES_KEY]?.let { json.decodeFromString<List<BolusTimeProfile>>(it) } ?: emptyList()
            } catch (_: Exception) { emptyList() },
            watchAlertsEnabled = prefs[WATCH_ALERTS_ENABLED_KEY] ?: false,
            watchNotificationMode = watchNotificationMode,
            watchAlertIntervalMinutes = (prefs[WATCH_ALERT_INTERVAL_MINUTES_KEY] ?: 60).coerceIn(5, 180),
            watchAlertStartMinute = (prefs[WATCH_ALERT_START_MINUTE_KEY] ?: 0).coerceIn(0, 59),
            lowGlucoseAlarmEnabled = prefs[LOW_GLUCOSE_ALARM_ENABLED_KEY] ?: false,
            highGlucoseAlarmEnabled = prefs[HIGH_GLUCOSE_ALARM_ENABLED_KEY] ?: false,
            lowGlucoseThreshold = (prefs[LOW_GLUCOSE_THRESHOLD_KEY] ?: 70).coerceIn(40, 120),
            highGlucoseThreshold = (prefs[HIGH_GLUCOSE_THRESHOLD_KEY] ?: 180).coerceIn(120, 400),
            customGlucoseAlarmEnabled = prefs[CUSTOM_GLUCOSE_ALARM_ENABLED_KEY] ?: false,
            customGlucoseThreshold = (prefs[CUSTOM_GLUCOSE_THRESHOLD_KEY] ?: 140).coerceIn(40, 400),
            customGlucoseAlarmDirection = prefs[CUSTOM_GLUCOSE_ALARM_DIRECTION_KEY] ?: "ABOVE",
            customGlucoseValueType = prefs[CUSTOM_GLUCOSE_VALUE_TYPE_KEY] ?: "CALIBRATED",
            customGlucoseOnlyOnCrossing = prefs[CUSTOM_GLUCOSE_ONLY_ON_CROSSING_KEY] ?: true,
            deductIobForBolus = prefs[DEDUCT_IOB_FOR_BOLUS_KEY] ?: false,
            useCalibratedForAlarms = prefs[USE_CALIBRATED_FOR_ALARMS_KEY] ?: true,
            historyRetentionDays = (prefs[HISTORY_RETENTION_DAYS_KEY] ?: DEFAULT_HISTORY_RETENTION_DAYS).coerceIn(MIN_HISTORY_RETENTION_DAYS, MAX_HISTORY_RETENTION_DAYS),
            batteryLowThreshold = prefs[BATTERY_LOW_THRESHOLD_KEY] ?: 15,
            batteryCriticalThreshold = prefs[BATTERY_CRITICAL_THRESHOLD_KEY] ?: 5,
            disableFastRefreshOnSlowCharge = prefs[DISABLE_FAST_REFRESH_ON_SLOW_CHARGE_KEY] ?: true,
            sensorDurationDays = prefs[SENSOR_DURATION_DAYS_KEY] ?: 15,
            emergencyAlertsEnabled = prefs[EMERGENCY_ALERTS_ENABLED_KEY] ?: false,
            emergencyGlucoseThreshold = (prefs[EMERGENCY_GLUCOSE_THRESHOLD_KEY] ?: 60).coerceIn(30, 100),
            emergencyCooldownMinutes = (prefs[EMERGENCY_COOLDOWN_MINUTES_KEY] ?: 15).coerceIn(5, 120),
            emergencyIncludeLocation = prefs[EMERGENCY_INCLUDE_LOCATION_KEY] ?: true,
            emergencyUseCalibratedValue = prefs[EMERGENCY_USE_CALIBRATED_KEY] ?: true,
            emergencyUseSchedule = prefs[EMERGENCY_USE_SCHEDULE_KEY] ?: false,
            emergencyStartTime = prefs[EMERGENCY_START_TIME_KEY] ?: "00:00",
            emergencyEndTime = prefs[EMERGENCY_END_TIME_KEY] ?: "23:59",
            emergencyTelegramBotToken = emergencyTelegramBotToken.first(),
            emergencyContacts = emergencyContacts.first()
        )
    }

    suspend fun getCloudDataPayload(): HistoryBackupPayload {
        val full = buildCurrentHistoryBackupPayload()
        return full.copy(historicalGlucoseArchive = emptyList())
    }

    suspend fun restoreFromPayload(payload: HistoryBackupPayload, isHardReset: Boolean = false): Boolean {
        return try {
            val currentPrefs = if (!isHardReset) context.dataStore.data.first() else null

            val historicalToSave = if (isHardReset) payload.historicalGlucoseArchive else {
                mergeHistoricalMeasurements(decodeList(currentPrefs!!, HISTORICAL_GLUCOSE_KEY), payload.historicalGlucoseArchive)
            }
            val capillaryToSave = if (isHardReset) payload.capillaryReadings else {
                mergeCapillaryMeasurements(decodeList(currentPrefs!!, CAPILLARY_READINGS_KEY), payload.capillaryReadings)
            }
            val insulinToSave = if (isHardReset) payload.insulinDoses else {
                mergeInsulinDoses(decodeList(currentPrefs!!, INSULIN_DOSES_KEY), payload.insulinDoses)
            }
            val sensorLogsToSave = if (isHardReset) payload.sensorLogs else {
                mergeSensorLogs(decodeList(currentPrefs!!, SENSOR_LOGS_KEY), payload.sensorLogs)
            }

            context.dataStore.edit { preferences ->
                if (isHardReset) preferences.clear()
                applyPayloadToPreferences(preferences, payload)
                
                preferences[HISTORICAL_GLUCOSE_KEY] = json.encodeToString(historicalToSave)
                preferences[CAPILLARY_READINGS_KEY] = json.encodeToString(capillaryToSave)
                preferences[INSULIN_DOSES_KEY] = json.encodeToString(insulinToSave)
                preferences[SENSOR_LOGS_KEY] = json.encodeToString(sensorLogsToSave)
                preferences[WATCH_NOTIFICATION_SCHEDULES_KEY] = json.encodeToString(payload.watchNotificationSchedules)
                preferences[GLUCOSE_ALARM_SCHEDULES_KEY] = json.encodeToString(payload.glucoseAlarmSchedules)
            }
            restoreEmergencySecretsFromPayload(payload)
            updateBackupPayload(payload.settingsUpdatedAtMs)
            true
        } catch (e: Exception) {
            false
        }
    }

    private suspend fun buildCurrentHistoryBackupPayload(): HistoryBackupPayload {
        val prefs = context.dataStore.data.first()
        
        val glucoseOffsetRanges = try {
            prefs[GLUCOSE_OFFSET_RANGES_KEY]?.let { json.decodeFromString<List<GlucoseOffsetRange>>(it) } ?: getDefaultRanges()
        } catch (e: Exception) { getDefaultRanges() }

        val autoRangeOffsetModeStr = prefs[AUTO_RANGE_OFFSET_MODE_KEY]
        val autoRangeOffsetMode = if (!autoRangeOffsetModeStr.isNullOrBlank()) {
            AutoRangeOffsetMode.entries.firstOrNull { it.name == autoRangeOffsetModeStr } ?: AutoRangeOffsetMode.OFF
        } else {
            if (prefs[AUTO_RANGE_OFFSETS_ENABLED_KEY] == true) AutoRangeOffsetMode.BY_RANGE else AutoRangeOffsetMode.OFF
        }

        val watchNotificationModeStr = prefs[WATCH_NOTIFICATION_MODE_KEY]
        val watchNotificationMode = if (!watchNotificationModeStr.isNullOrBlank()) {
            WatchNotificationMode.entries.firstOrNull { it.name == watchNotificationModeStr } ?: WatchNotificationMode.OFF
        } else {
            if (prefs[WATCH_ALERTS_ENABLED_KEY] == true) WatchNotificationMode.PERIODIC_AND_SCHEDULES else WatchNotificationMode.OFF
        }

        return HistoryBackupPayload(
            historicalGlucoseArchive = decodeList(prefs, HISTORICAL_GLUCOSE_KEY),
            capillaryReadings = decodeList(prefs, CAPILLARY_READINGS_KEY),
            insulinDoses = decodeList(prefs, INSULIN_DOSES_KEY),
            sensorLogs = decodeList(prefs, SENSOR_LOGS_KEY),
            settingsUpdatedAtMs = prefs[SETTINGS_UPDATED_AT_KEY],
            glucoseOffset = prefs[GLUCOSE_OFFSET_KEY] ?: 0,
            glucoseOffsetRanges = glucoseOffsetRanges,
            autoAdjustEnabled = prefs[AUTO_ADJUST_ENABLED_KEY] ?: false,
            autoRangeOffsetsEnabled = autoRangeOffsetMode != AutoRangeOffsetMode.OFF,
            autoRangeOffsetMode = autoRangeOffsetMode,
            rapidDurationMins = prefs[RAPID_DURATION_MINS_KEY] ?: 240,
            slowDurationMins = prefs[SLOW_DURATION_MINS_KEY] ?: 1440,
            icRuleConstant = prefs[IC_RULE_CONSTANT_KEY] ?: 450,
            isfRuleConstant = prefs[ISF_RULE_CONSTANT_KEY] ?: 1800,
            manualTdi = prefs[MANUAL_TDI_KEY],
            manualIsf = prefs[MANUAL_ISF_KEY],
            targetGlucose = prefs[TARGET_GLUCOSE_KEY] ?: 80,
            bolusTimeProfiles = try {
                prefs[BOLUS_TIME_PROFILES_KEY]?.let { json.decodeFromString<List<BolusTimeProfile>>(it) } ?: emptyList()
            } catch (_: Exception) { emptyList() },
            watchAlertsEnabled = prefs[WATCH_ALERTS_ENABLED_KEY] ?: false,
            watchNotificationMode = watchNotificationMode,
            watchAlertIntervalMinutes = (prefs[WATCH_ALERT_INTERVAL_MINUTES_KEY] ?: 60).coerceIn(5, 180),
            watchAlertStartMinute = (prefs[WATCH_ALERT_START_MINUTE_KEY] ?: 0).coerceIn(0, 59),
            lowGlucoseAlarmEnabled = prefs[LOW_GLUCOSE_ALARM_ENABLED_KEY] ?: false,
            highGlucoseAlarmEnabled = prefs[HIGH_GLUCOSE_ALARM_ENABLED_KEY] ?: false,
            lowGlucoseThreshold = (prefs[LOW_GLUCOSE_THRESHOLD_KEY] ?: 70).coerceIn(40, 120),
            highGlucoseThreshold = (prefs[HIGH_GLUCOSE_THRESHOLD_KEY] ?: 180).coerceIn(120, 400),
            customGlucoseAlarmEnabled = prefs[CUSTOM_GLUCOSE_ALARM_ENABLED_KEY] ?: false,
            customGlucoseThreshold = (prefs[CUSTOM_GLUCOSE_THRESHOLD_KEY] ?: 140).coerceIn(40, 400),
            customGlucoseAlarmDirection = prefs[CUSTOM_GLUCOSE_ALARM_DIRECTION_KEY] ?: "ABOVE",
            customGlucoseValueType = prefs[CUSTOM_GLUCOSE_VALUE_TYPE_KEY] ?: "CALIBRATED",
            customGlucoseOnlyOnCrossing = prefs[CUSTOM_GLUCOSE_ONLY_ON_CROSSING_KEY] ?: true,
            deductIobForBolus = prefs[DEDUCT_IOB_FOR_BOLUS_KEY] ?: false,
            useCalibratedForAlarms = prefs[USE_CALIBRATED_FOR_ALARMS_KEY] ?: true,
            historyRetentionDays = (prefs[HISTORY_RETENTION_DAYS_KEY] ?: DEFAULT_HISTORY_RETENTION_DAYS).coerceIn(MIN_HISTORY_RETENTION_DAYS, MAX_HISTORY_RETENTION_DAYS),
            watchNotificationSchedules = decodeList(prefs, WATCH_NOTIFICATION_SCHEDULES_KEY),
            glucoseAlarmSchedules = decodeList(prefs, GLUCOSE_ALARM_SCHEDULES_KEY),
            batteryLowThreshold = prefs[BATTERY_LOW_THRESHOLD_KEY] ?: 15,
            batteryCriticalThreshold = prefs[BATTERY_CRITICAL_THRESHOLD_KEY] ?: 5,
            disableFastRefreshOnSlowCharge = prefs[DISABLE_FAST_REFRESH_ON_SLOW_CHARGE_KEY] ?: true,
            sensorDurationDays = prefs[SENSOR_DURATION_DAYS_KEY] ?: 15,
            emergencyAlertsEnabled = prefs[EMERGENCY_ALERTS_ENABLED_KEY] ?: false,
            emergencyGlucoseThreshold = (prefs[EMERGENCY_GLUCOSE_THRESHOLD_KEY] ?: 60).coerceIn(30, 100),
            emergencyCooldownMinutes = (prefs[EMERGENCY_COOLDOWN_MINUTES_KEY] ?: 15).coerceIn(5, 120),
            emergencyIncludeLocation = prefs[EMERGENCY_INCLUDE_LOCATION_KEY] ?: true,
            emergencyUseCalibratedValue = prefs[EMERGENCY_USE_CALIBRATED_KEY] ?: true,
            emergencyUseSchedule = prefs[EMERGENCY_USE_SCHEDULE_KEY] ?: false,
            emergencyStartTime = prefs[EMERGENCY_START_TIME_KEY] ?: "00:00",
            emergencyEndTime = prefs[EMERGENCY_END_TIME_KEY] ?: "23:59",
            emergencyTelegramBotToken = emergencyTelegramBotToken.first(),
            emergencyContacts = emergencyContacts.first()
        )
    }

    private fun applyPayloadToPreferences(preferences: androidx.datastore.preferences.core.MutablePreferences, payload: HistoryBackupPayload) {
        payload.glucoseOffset?.let { preferences[GLUCOSE_OFFSET_KEY] = it }
        payload.glucoseOffsetRanges?.let { preferences[GLUCOSE_OFFSET_RANGES_KEY] = json.encodeToString(it) }
        payload.autoAdjustEnabled?.let { preferences[AUTO_ADJUST_ENABLED_KEY] = it }
        payload.autoRangeOffsetsEnabled?.let { preferences[AUTO_RANGE_OFFSETS_ENABLED_KEY] = it }
        payload.autoRangeOffsetMode?.let { preferences[AUTO_RANGE_OFFSET_MODE_KEY] = it.name }
        payload.rapidDurationMins?.let { preferences[RAPID_DURATION_MINS_KEY] = it }
        payload.slowDurationMins?.let { preferences[SLOW_DURATION_MINS_KEY] = it }
        payload.icRuleConstant?.let { preferences[IC_RULE_CONSTANT_KEY] = it }
        payload.isfRuleConstant?.let { preferences[ISF_RULE_CONSTANT_KEY] = it }
        payload.manualTdi?.let { preferences[MANUAL_TDI_KEY] = it }
        payload.manualIsf?.let { preferences[MANUAL_ISF_KEY] = it }
        payload.tdiCalculationDays?.let { preferences[TDI_CALCULATION_DAYS_KEY] = it.coerceIn(1, 365) }
        payload.targetGlucose?.let { preferences[TARGET_GLUCOSE_KEY] = it }
        if (payload.bolusTimeProfiles.isNotEmpty()) {
            preferences[BOLUS_TIME_PROFILES_KEY] = json.encodeToString(payload.bolusTimeProfiles)
        }
        payload.watchAlertsEnabled?.let { preferences[WATCH_ALERTS_ENABLED_KEY] = it }
        payload.watchNotificationMode?.let { preferences[WATCH_NOTIFICATION_MODE_KEY] = it.name }
        payload.watchAlertIntervalMinutes?.let { preferences[WATCH_ALERT_INTERVAL_MINUTES_KEY] = it }
        payload.watchAlertStartMinute?.let { preferences[WATCH_ALERT_START_MINUTE_KEY] = it }
        payload.lowGlucoseAlarmEnabled?.let { preferences[LOW_GLUCOSE_ALARM_ENABLED_KEY] = it }
        payload.highGlucoseAlarmEnabled?.let { preferences[HIGH_GLUCOSE_ALARM_ENABLED_KEY] = it }
        payload.lowGlucoseThreshold?.let { preferences[LOW_GLUCOSE_THRESHOLD_KEY] = it }
        payload.highGlucoseThreshold?.let { preferences[HIGH_GLUCOSE_THRESHOLD_KEY] = it }
        payload.customGlucoseAlarmEnabled?.let { preferences[CUSTOM_GLUCOSE_ALARM_ENABLED_KEY] = it }
        payload.customGlucoseThreshold?.let { preferences[CUSTOM_GLUCOSE_THRESHOLD_KEY] = it }
        payload.customGlucoseAlarmDirection?.let { preferences[CUSTOM_GLUCOSE_ALARM_DIRECTION_KEY] = it }
        payload.customGlucoseValueType?.let { preferences[CUSTOM_GLUCOSE_VALUE_TYPE_KEY] = it }
        payload.customGlucoseOnlyOnCrossing?.let { preferences[CUSTOM_GLUCOSE_ONLY_ON_CROSSING_KEY] = it }
        payload.deductIobForBolus?.let { preferences[DEDUCT_IOB_FOR_BOLUS_KEY] = it }
        payload.useCalibratedForAlarms?.let { preferences[USE_CALIBRATED_FOR_ALARMS_KEY] = it }
        payload.historyRetentionDays?.let { preferences[HISTORY_RETENTION_DAYS_KEY] = it }
        payload.batteryLowThreshold?.let { preferences[BATTERY_LOW_THRESHOLD_KEY] = it }
        payload.batteryCriticalThreshold?.let { preferences[BATTERY_CRITICAL_THRESHOLD_KEY] = it }
        payload.disableFastRefreshOnSlowCharge?.let { preferences[DISABLE_FAST_REFRESH_ON_SLOW_CHARGE_KEY] = it }
        payload.sensorDurationDays?.let { preferences[SENSOR_DURATION_DAYS_KEY] = it }
        payload.emergencyAlertsEnabled?.let { preferences[EMERGENCY_ALERTS_ENABLED_KEY] = it }
        payload.emergencyGlucoseThreshold?.let { preferences[EMERGENCY_GLUCOSE_THRESHOLD_KEY] = it }
        payload.emergencyCooldownMinutes?.let { preferences[EMERGENCY_COOLDOWN_MINUTES_KEY] = it }
        payload.emergencyIncludeLocation?.let { preferences[EMERGENCY_INCLUDE_LOCATION_KEY] = it }
        payload.emergencyUseCalibratedValue?.let { preferences[EMERGENCY_USE_CALIBRATED_KEY] = it }
        payload.emergencyUseSchedule?.let { preferences[EMERGENCY_USE_SCHEDULE_KEY] = it }
        payload.emergencyStartTime?.let { preferences[EMERGENCY_START_TIME_KEY] = it }
        payload.emergencyEndTime?.let { preferences[EMERGENCY_END_TIME_KEY] = it }
        payload.settingsUpdatedAtMs?.let { preferences[SETTINGS_UPDATED_AT_KEY] = it }
    }

    private suspend fun restoreEmergencySecretsFromPayload(payload: HistoryBackupPayload) {
        payload.emergencyTelegramBotToken?.let { token ->
            secretStore.put(SECRET_EMERGENCY_TELEGRAM_TOKEN, EMERGENCY_TELEGRAM_BOT_TOKEN_KEY, token.trim())
        }
        if (payload.emergencyContacts.isNotEmpty()) {
            secretStore.put(SECRET_EMERGENCY_CONTACTS, EMERGENCY_CONTACTS_KEY, json.encodeToString(payload.emergencyContacts))
        }
    }

    private fun deleteExistingDownloadsBackup(relativePath: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val resolver = context.contentResolver
        val selection = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?"
        val selectionArgs = arrayOf(LOCAL_DOWNLOADS_BACKUP_FILE, relativePath)
        
        resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Downloads._ID), selection, selectionArgs, null)?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIndex)
                resolver.delete(android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id), null, null)
            }
        }
    }

    // --- Funciones de Fusión Optimizadas ---
    private fun mergeHistoricalMeasurements(local: List<GlucoseMeasurement>, backup: List<GlucoseMeasurement>): List<GlucoseMeasurement> {
        val mergedMap = LinkedHashMap<String, Pair<Instant?, GlucoseMeasurement>>()
        val processList = { list: List<GlucoseMeasurement> ->
            for (m in list) {
                val instant = TimestampParser.parseMeasurementInstant(m)
                val key = instant?.toEpochMilli()?.toString() ?: m.timestamp
                mergedMap[key] = instant to m
            }
        }
        processList(local)
        processList(backup)

        return mergedMap.values.filter { it.first != null }.sortedByDescending { it.first!!.toEpochMilli() }.map { it.second }
    }

    private fun mergeCapillaryMeasurements(local: List<CapillaryMeasurement>, backup: List<CapillaryMeasurement>): List<CapillaryMeasurement> {
        val mergedMap = local.associateBy { it.id }.toMutableMap()
        
        for (r in backup) {
            val existing = mergedMap[r.id]
            if (existing == null || r.updatedAtMs > existing.updatedAtMs) {
                mergedMap[r.id] = r
            }
        }
        
        return mergedMap.values.sortedByDescending { it.timestamp }
    }

    private fun mergeInsulinDoses(local: List<InsulinDose>, backup: List<InsulinDose>): List<InsulinDose> {
        val mergedMap = local.associateBy { it.id }.toMutableMap()
        
        for (d in backup) {
            val existing = mergedMap[d.id]
            if (existing == null || d.updatedAtMs > existing.updatedAtMs) {
                mergedMap[d.id] = d
            }
        }
        
        return mergedMap.values.sortedByDescending { it.timestamp }
    }

    private fun mergeSensorLogs(local: List<SensorLog>, backup: List<SensorLog>): List<SensorLog> {
        val mergedMap = local.associateBy { it.serialNumber }.toMutableMap()
        
        for (log in backup) {
            val existing = mergedMap[log.serialNumber]
            if (existing == null || log.updatedAtMs > existing.updatedAtMs) {
                mergedMap[log.serialNumber] = log
            }
        }
        
        return mergedMap.values.sortedByDescending { it.startDate }
    }

    private fun parseFlexibleInstant(timestamp: String): Instant? = TimestampParser.parseFlexibleInstant(timestamp)
}