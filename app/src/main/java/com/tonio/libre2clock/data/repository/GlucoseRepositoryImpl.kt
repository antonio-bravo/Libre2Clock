package com.tonio.libre2clock.data.repository

import android.content.Context
import com.tonio.libre2clock.data.api.LibreService
import com.tonio.libre2clock.data.local.GlucoseHistoryDatabaseHelper
import com.tonio.libre2clock.data.model.ActiveSensorInfo
import com.tonio.libre2clock.data.model.GlucoseMeasurement
import com.tonio.libre2clock.data.model.LoginRequest
import com.tonio.libre2clock.data.model.SensorLog
import com.tonio.libre2clock.util.TimestampParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*
import kotlin.math.abs

class GlucoseRepositoryImpl(
    context: Context,
    private val preferenceManager: PreferenceManager
) : GlucoseRepository {

    private val appContext = context.applicationContext
    private val historyDb = com.tonio.libre2clock.di.AppContainer.provideHistoryDbHelper(appContext)
    private val historyMutex = Mutex()
    private val credentialStore = SecureCredentialStore(appContext)
    private val historicalState = MutableStateFlow<List<GlucoseMeasurement>>(emptyList())
    private val _dataVersion = MutableStateFlow(0L)
    override val dataVersion: Flow<Long> = _dataVersion.asStateFlow()

    private val historicalWindowCache: MutableMap<String, List<GlucoseMeasurement>> =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, List<GlucoseMeasurement>>(16, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<GlucoseMeasurement>>): Boolean {
                    return size > MAX_WINDOW_CACHE_ENTRIES
                }
            }
        )

    override val currentGlucose: Flow<GlucoseMeasurement?> = historicalState
        .map { it.firstOrNull() }

    override val historicalGlucose: StateFlow<List<GlucoseMeasurement>> = historicalState.asStateFlow()

    override val activeSensorInfo: Flow<ActiveSensorInfo?> = combine(
        preferenceManager.activeSensorSerialNumber,
        preferenceManager.activeSensorStartTime
    ) { sn, start ->
        if (sn != null && start != null) ActiveSensorInfo(sn, start) else null
    }

    override val isDemoMode: Flow<Boolean> = preferenceManager.isDemoMode
    override val selectedProvider: Flow<com.tonio.libre2clock.data.model.GlucoseSourceProvider> = preferenceManager.glucoseSourceProvider

    private var patientId: String? = null
    private var lastSnapshotMirrorEpochMs: Long = 0L

    override suspend fun enableDemoMode() {
        preferenceManager.saveDemoMode(true)
    }

    override suspend fun disableDemoMode() {
        preferenceManager.saveDemoMode(false)
    }

    override suspend fun clearCache() {
        historicalWindowCache.clear()
        _dataVersion.value++
    }

    override suspend fun login(email: String, password: String): Result<Unit> {
        return try {
            var response = LibreService.api.login(LoginRequest(email, password))
            var data = response.data

            // Handle regional redirect
            if (data?.redirect == true && data.region != null) {
                LibreService.updateRegion(data.region)
                response = LibreService.api.login(LoginRequest(email, password))
                data = response.data
            }

            val token = data?.authTicket?.token
            val userId = data?.user?.id
            if (response.status == 0 && !token.isNullOrEmpty() && !userId.isNullOrEmpty()) {
                LibreService.setAuth(token, userId)
                preferenceManager.saveGlucoseSourceProvider(com.tonio.libre2clock.data.model.GlucoseSourceProvider.LIBRE_LINK_UP)
                preferenceManager.saveAuth(token, userId)
                preferenceManager.saveLibreLinkUpEmail(email)
                preferenceManager.saveDemoMode(false)
                preferenceManager.clearActiveSensorInfo()
                credentialStore.saveCredentials(email, password)
                Result.success(Unit)
            } else {
                Result.failure(Exception("Login failed with status ${response.status}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun loginDexcom(
        accountName: String,
        password: String,
        region: com.tonio.libre2clock.data.model.DexcomServerRegion
    ): Result<Unit> {
        return try {
            val res = com.tonio.libre2clock.data.api.DexcomService.login(accountName, password, region)
            if (res.isSuccess) {
                preferenceManager.saveGlucoseSourceProvider(com.tonio.libre2clock.data.model.GlucoseSourceProvider.DEXCOM_SHARE)
                preferenceManager.saveDexcomServerRegion(region)
                preferenceManager.saveDexcomAccountName(accountName)
                preferenceManager.saveDemoMode(false)
                credentialStore.saveDexcomCredentials(accountName, password)
                Result.success(Unit)
            } else {
                Result.failure(res.exceptionOrNull() ?: Exception("Dexcom login failed"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun fetchLatestGlucose(): Result<GlucoseMeasurement> {
        return fetchLatestGlucoseInternal(persistArchive = true)
    }

    override suspend fun logout() {
        patientId = null
        LibreService.clearAuth()
        com.tonio.libre2clock.data.api.DexcomService.clearSession()
        preferenceManager.clearAuth()
        credentialStore.clearCredentials()
        credentialStore.clearDexcomCredentials()
    }

    override suspend fun refreshHistoricalGlucoseWindow(): Result<GlucoseMeasurement> {
        return fetchLatestGlucoseInternal(persistArchive = true)
    }

    override suspend fun getHistoricalGlucoseWindow(startEpochMs: Long, endEpochMs: Long, maxItems: Int): List<GlucoseMeasurement> {
        val key = "${startEpochMs / WINDOW_CACHE_BUCKET_MS}:${endEpochMs / WINDOW_CACHE_BUCKET_MS}:$maxItems"
        historicalWindowCache[key]?.let { return it }

        val window = withContext(Dispatchers.IO) {
            historyDb.readWindowNewestFirst(startEpochMs, endEpochMs, maxItems)
        }

        return Collections.unmodifiableList(window.toList()).also { historicalWindowCache[key] = it }
    }

    override suspend fun findSensorReadingForTimestamp(targetEpochMs: Long): GlucoseMeasurement? {
        val maxWindowMs = 15 * 60 * 1000L
        return withContext(Dispatchers.IO) {
            val start = targetEpochMs - maxWindowMs
            val end = targetEpochMs + maxWindowMs
            val window = historyDb.readWindowNewestFirst(start, end, maxItems = 200)
            findClosestMeasurement(window, targetEpochMs, maxDiffMs = maxWindowMs)
        }
    }

    private fun findClosestMeasurement(
        measurements: List<GlucoseMeasurement>,
        targetEpochMs: Long,
        maxDiffMs: Long = 15 * 60 * 1000L
    ): GlucoseMeasurement? {
        if (measurements.isEmpty()) return null
        var best: GlucoseMeasurement? = null
        var minDiff = Long.MAX_VALUE
        for (m in measurements) {
            val instant = parseMeasurementInstant(m)
            val mEpoch = instant?.toEpochMilli() ?: (m.epochSeconds?.times(1000L) ?: 0L)
            if (mEpoch == 0L) continue
            val diff = abs(mEpoch - targetEpochMs)
            if (diff <= maxDiffMs && diff < minDiff) {
                minDiff = diff
                best = m
            }
        }
        return best
    }

    override suspend fun syncLocalArchiveFromPreferences() {
        val snapshot = preferenceManager.historicalGlucoseArchive.first()
        if (snapshot.isEmpty()) {
            historicalState.value = withContext(Dispatchers.IO) { 
                historyDb.removeDuplicates()
                historyDb.readAllNewestFirst() 
            }
            return
        }

        withContext(Dispatchers.IO) {
            val merged = mergeAndPruneHistory(
                existing = historyDb.readAllNewestFirst(),
                incoming = snapshot
            )
            historyDb.replaceAll(merged)
            historyDb.removeDuplicates()
            historicalWindowCache.clear()
            historicalState.value = merged
            _dataVersion.value++
        }
    }

    private suspend fun fetchLatestGlucoseInternal(persistArchive: Boolean): Result<GlucoseMeasurement> {
        val demoEnabled = preferenceManager.isDemoMode.first()
        if (demoEnabled) {
            val now = Instant.now()
            val formatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
            
            val demoValue = (100..180).random()
            val measurement = GlucoseMeasurement(
                factoryTimestamp = now.toString(),
                timestamp = formatter.format(now.atZone(ZoneId.systemDefault())),
                type = 1,
                valueInMgPerDl = demoValue,
                trendArrow = (1..5).random(),
                measurementColor = 1,
                value = demoValue
            )
            
            val mergedHistory = historyMutex.withLock {
                val merged = mergeAndPruneHistory(
                    existing = withContext(Dispatchers.IO) { historyDb.readAllNewestFirst() },
                    incoming = listOf(measurement)
                )
                if (persistArchive) {
                    persistIncremental(listOf(measurement), merged)
                }
                merged
            }
            
            return Result.success(measurement)
        }

        val activeProvider = preferenceManager.glucoseSourceProvider.first()
        if (activeProvider == com.tonio.libre2clock.data.model.GlucoseSourceProvider.DEXCOM_SHARE) {
            return fetchDexcomGlucoseInternal(persistArchive)
        }

        return try {
            if (patientId == null) {
                patientId = preferenceManager.patientId.first()
            }
            
            if (patientId == null) {
                val connectionsResponse = LibreService.api.getConnections()
                val id = connectionsResponse.data?.firstOrNull()?.patientId
                if (id != null) {
                    patientId = id
                    preferenceManager.savePatientId(id)
                }
            }

            val id = patientId ?: return Result.failure(Exception("No patient found"))
            var response = LibreService.api.getGlucoseGraph(id)
            
            if (response.data?.connection == null) {
                // Patient ID may be invalid or stale; try refreshing patient connections
                val connectionsResponse = LibreService.api.getConnections()
                val refreshedPatientId = connectionsResponse.data?.firstOrNull()?.patientId
                if (!refreshedPatientId.isNullOrBlank() && refreshedPatientId != id) {
                    patientId = refreshedPatientId
                    preferenceManager.savePatientId(refreshedPatientId)
                    response = LibreService.api.getGlucoseGraph(refreshedPatientId)
                }
            }

            val measurement = response.data?.connection?.glucoseMeasurement
            val activeSensors = response.data?.activeSensors
            val connectionSensor = response.data?.connection?.sensor
            
            // Try picking the newest sensor from activeSensors, fallback to connection sensor
            val sensor = activeSensors?.mapNotNull { it.sensor }?.maxByOrNull { it.activationTimestamp ?: 0L }
                ?: connectionSensor
            
            if (sensor != null) {
                val serialNumber = sensor.serialNumber
                val actTimestamp = sensor.activationTimestamp ?: 0L
                if (!serialNumber.isNullOrEmpty()) {
                    val activationTime = if (actTimestamp > 10_000_000_000L) 
                        actTimestamp / 1000 
                    else 
                        actTimestamp
                        
                    preferenceManager.saveActiveSensorInfo(serialNumber, activationTime)
                    autoLogSensor(serialNumber, activationTime)
                }
            }

            val historicalMeasurements = response.data?.graphData ?: emptyList()
            val incomingList = if (measurement != null) {
                historicalMeasurements + measurement
            } else {
                historicalMeasurements
            }

            if (incomingList.isEmpty() && response.data?.connection == null) {
                return Result.failure(Exception("LibreLinkUp returned no connection or glucose data (status=${response.status})"))
            }

            val mergedHistory = historyMutex.withLock {
                val currentHistory = withContext(Dispatchers.IO) { historyDb.readAllNewestFirst() }
                val merged = mergeAndPruneHistory(
                    existing = currentHistory,
                    incoming = incomingList
                )
                if (persistArchive) {
                    persistIncremental(incomingList, merged)
                }
                merged
            }

            // REPARACIÓN MAESTRA DE CONMUTACIÓN DE FLUJO:
            // Aseguramos que si la UI lee `currentGlucose` (que toma `.firstOrNull()` de `historicalState`), 
            // este objeto contenga un `epochSeconds` perfectamente calculado y poblado. Si el servidor de Abbott 
            // devuelve un objeto `measurement` puro (que suele venir sin epochSeconds poblado de origen en su red),
            // lo extraemos directamente desde la lista ya procesada y validada `mergedHistory` para mantener la sincronía.
            val resultMeasurement = mergedHistory.firstOrNull { 
                val instant = parseMeasurementInstant(it)
                val targetInstant = measurement?.let { m -> parseMeasurementInstant(m) }
                instant != null && instant == targetInstant
            } ?: measurement ?: mergedHistory.firstOrNull()

            if (resultMeasurement != null) {
                Result.success(resultMeasurement)
            } else {
                Result.failure(Exception("No glucose data found in response"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun fetchDexcomGlucoseInternal(persistArchive: Boolean): Result<GlucoseMeasurement> {
        return try {
            val dexcomCreds = credentialStore.getDexcomCredentials()
            val accountName = dexcomCreds?.first ?: preferenceManager.dexcomAccountName.first()
            val password = dexcomCreds?.second

            val result = com.tonio.libre2clock.data.api.DexcomService.fetchReadings(accountName, password)
            if (result.isFailure) {
                return Result.failure(result.exceptionOrNull() ?: Exception("Failed to fetch Dexcom glucose"))
            }

            val incomingList = result.getOrNull() ?: emptyList()
            val measurement = incomingList.lastOrNull()

            if (incomingList.isEmpty()) {
                return Result.failure(Exception("Dexcom returned no glucose readings"))
            }

            val mergedHistory = historyMutex.withLock {
                val currentHistory = withContext(Dispatchers.IO) { historyDb.readAllNewestFirst() }
                val merged = mergeAndPruneHistory(
                    existing = currentHistory,
                    incoming = incomingList
                )
                if (persistArchive) {
                    persistIncremental(incomingList, merged)
                }
                merged
            }

            val resultMeasurement = mergedHistory.firstOrNull { 
                val instant = parseMeasurementInstant(it)
                val targetInstant = measurement?.let { m -> parseMeasurementInstant(m) }
                instant != null && instant == targetInstant
            } ?: measurement ?: mergedHistory.firstOrNull()

            if (resultMeasurement != null) {
                Result.success(resultMeasurement)
            } else {
                Result.failure(Exception("No glucose data found in Dexcom response"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun initialize() {
        val logManager = com.tonio.libre2clock.di.AppContainer.provideEventLogManager(appContext)
        LibreService.ensureInitialized(preferenceManager, credentialStore, logManager)
        com.tonio.libre2clock.data.api.DexcomService.ensureInitialized(preferenceManager, credentialStore, logManager)
        initializeLocalHistoryIfNeeded()

        preferenceManager.requestHistoryCloudBackupIfDue()

        // Ensure current active sensor from preferences is in the logs
        val sn = preferenceManager.activeSensorSerialNumber.first()
        val start = preferenceManager.activeSensorStartTime.first()
        if (sn != null && start != null) {
            autoLogSensor(sn, start)
        }
    }

    private suspend fun initializeLocalHistoryIfNeeded() {
        val dbHistory = withContext(Dispatchers.IO) { 
            historyDb.removeDuplicates()
            historyDb.readAllNewestFirst() 
        }
        if (dbHistory.isNotEmpty()) {
            historicalState.value = dbHistory
            return
        }

        val snapshot = preferenceManager.historicalGlucoseArchive.first()
        if (snapshot.isNotEmpty()) {
            val merged = mergeAndPruneHistory(emptyList(), snapshot)
            withContext(Dispatchers.IO) { 
                historyDb.replaceAll(merged) 
                historyDb.removeDuplicates()
            }
            historicalState.value = merged
            return
        }

        historicalState.value = emptyList()
    }

    private suspend fun autoLogSensor(sn: String, activationEpochSeconds: Long) {
        val currentLogs = preferenceManager.sensorLogs.first().toMutableList()
        if (currentLogs.any { it.serialNumber == sn }) return

        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
            .withZone(ZoneId.systemDefault())
        val start = formatter.format(Instant.ofEpochSecond(activationEpochSeconds))
        val sensorDuration = preferenceManager.sensorDurationDays.first()
        val expiry = formatter.format(Instant.ofEpochSecond(activationEpochSeconds + (sensorDuration.toLong() * 24 * 60 * 60)))

        val newLog = SensorLog(
            serialNumber = sn,
            startDate = start,
            expiryDate = expiry
        )
        currentLogs.add(newLog)
        currentLogs.sortByDescending { it.startDate }
        preferenceManager.saveSensorLogs(currentLogs)
    }

    private suspend fun mergeAndPruneHistory(
        existing: List<GlucoseMeasurement>,
        incoming: List<GlucoseMeasurement>
    ): List<GlucoseMeasurement> = withContext(Dispatchers.Default) {
        val mergedMap = LinkedHashMap<String, GlucoseMeasurement>()
        (existing + incoming).forEach { m ->
            val instant = parseMeasurementInstant(m)
            val key = if (instant != null) {
                "${instant.toEpochMilli()}-${m.value}"
            } else {
                "${m.timestamp}-${m.value}"
            }
            mergedMap[key] = m
        }

        val retentionDays = preferenceManager.historyRetentionDays.first().toLong()
        val cutoff = Instant.now().minusSeconds(retentionDays * 24L * 60L * 60L)
        
        mergedMap.values
            .mapNotNull { m ->
                parseMeasurementInstant(m)?.let { instant -> 
                    // Populate epochSeconds to avoid redundant parsing in UI/Statistics
                    instant to m.copy(epochSeconds = instant.epochSecond)
                }
            }
            .filter { (instant, _) -> !instant.isBefore(cutoff) }
            .sortedByDescending { it.first } // Newest first
            .map { it.second }
    }

    private suspend fun persistIncremental(
        incoming: List<GlucoseMeasurement>,
        mergedHistory: List<GlucoseMeasurement>
    ) {
        val retentionDays = preferenceManager.historyRetentionDays.first().toLong()
        val cutoffMs = System.currentTimeMillis() - retentionDays * 24L * 60L * 60L * 1000L
        val normalizedIncoming = incoming.mapNotNull { m ->
            val instant = parseMeasurementInstant(m) ?: return@mapNotNull null
            if (instant.toEpochMilli() < cutoffMs) return@mapNotNull null
            m.copy(epochSeconds = instant.epochSecond)
        }
        withContext(Dispatchers.IO) {
            if (normalizedIncoming.isNotEmpty()) {
                historyDb.upsertAll(normalizedIncoming)
            }
            historyDb.pruneOlderThan(cutoffMs)
        }
        historicalWindowCache.clear()
        historicalState.value = mergedHistory
        _dataVersion.value++
        mirrorSnapshotIfNeeded(mergedHistory)
    }

    private suspend fun mirrorSnapshotIfNeeded(history: List<GlucoseMeasurement>) {
        val now = System.currentTimeMillis()
        val shouldMirror =
            now - lastSnapshotMirrorEpochMs >= SNAPSHOT_MIRROR_INTERVAL_MS || history.size <= 24
        if (!shouldMirror) return

        preferenceManager.saveHistoricalGlucoseArchiveSnapshot(history)
        lastSnapshotMirrorEpochMs = now
    }

    private fun parseMeasurementInstant(measurement: GlucoseMeasurement): Instant? {
        return parseFlexibleInstant(measurement.timestamp)
            ?: parseFlexibleInstant(measurement.factoryTimestamp)
    }

    private fun parseFlexibleInstant(timestamp: String, zoneId: ZoneId = ZoneId.systemDefault()): Instant? {
        // Si el timestamp contiene una 'Z' o un offset de zona, lo parseamos estrictamente como UTC.
        // Si es una fecha local plana, le inyectamos la zona horaria del sistema para evitar desfases de horas.
        val cleaned = timestamp.trim()
        if (cleaned.contains("Z") || cleaned.contains("+") || (cleaned.contains("-") && cleaned.indexOf("-") != cleaned.lastIndexOf("-") && cleaned.contains(":"))) {
            return TimestampParser.parseFlexibleInstant(cleaned, ZoneId.of("UTC"))
        }
        return TimestampParser.parseFlexibleInstant(cleaned, zoneId)
    }

    companion object {
        private const val SNAPSHOT_MIRROR_INTERVAL_MS = 15L * 60L * 1000L
        private const val WINDOW_CACHE_BUCKET_MS = 60_000L
        private const val MAX_WINDOW_CACHE_ENTRIES = 8
    }
}
