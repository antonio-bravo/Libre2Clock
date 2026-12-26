package com.tonio.libre2clock.data.sync


import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import com.tonio.libre2clock.R
import com.tonio.libre2clock.data.local.GlucoseHistoryDatabaseHelper
import com.tonio.libre2clock.data.model.AppRole
import com.tonio.libre2clock.data.model.CapillaryMeasurement
import com.tonio.libre2clock.data.model.FollowedPatient
import com.tonio.libre2clock.data.model.FollowerInfo
import com.tonio.libre2clock.data.model.GlucoseMeasurement
import com.tonio.libre2clock.data.model.HistoryBackupPayload
import com.tonio.libre2clock.data.model.InsulinDose
import com.tonio.libre2clock.data.model.SensorLog
import com.tonio.libre2clock.data.model.ShareInvite
import com.tonio.libre2clock.data.repository.PreferenceManager
import com.tonio.libre2clock.di.AppContainer
import com.tonio.libre2clock.util.LogLevel
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.tasks.await
import java.io.IOException

class CloudSyncManager(
    private val context: Context,
    private val authManager: AuthManager,
    private val preferenceManager: PreferenceManager
) {
    private val firestore: FirebaseFirestore
        get() = FirebaseFirestore.getInstance()
    private val dbHelper = AppContainer.provideHistoryDbHelper(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val eventLogger = AppContainer.provideEventLogManager(context)

    private val _cloudSyncDebugOutput = MutableStateFlow<String?>(null)
    val cloudSyncDebugOutput: StateFlow<String?> = _cloudSyncDebugOutput.asStateFlow()

    private var isListening = false
    private val syncMutex = Mutex()
    @Volatile private var lastLivePushAtMs: Long = 0L
    @Volatile private var lastLivePushDocId: String? = null

    // Para evitar fugas de memoria con los listeners
    private val listenerRegistrations = mutableListOf<ListenerRegistration>()

    private suspend fun <T> retryWithBackoff(
        stepName: String,
        times: Int = 3,
        initialDelay: Long = 1000,
        maxDelay: Long = 5000,
        factor: Double = 2.0,
        block: suspend () -> T
    ): T {
        var currentDelay = initialDelay
        repeat(times - 1) { attempt ->
            try {
                return withTimeout(15000) { block() }
            } catch (e: TimeoutCancellationException) {
                log("[$stepName] Timeout en intento ${attempt + 1}. Reintentando en ${currentDelay}ms...")
                delay(currentDelay)
                currentDelay = (currentDelay * factor).toLong().coerceAtMost(maxDelay)
            } catch (e: IOException) {
                log("[$stepName] Error de red (IO) en intento ${attempt + 1}. Reintentando...")
                delay(currentDelay)
                currentDelay = (currentDelay * factor).toLong().coerceAtMost(maxDelay)
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                    e.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ||
                    e.code == FirebaseFirestoreException.Code.ABORTED) {
                    log("[$stepName] Error de red (Firestore) en intento ${attempt + 1}. Reintentando...")
                    delay(currentDelay)
                    currentDelay = (currentDelay * factor).toLong().coerceAtMost(maxDelay)
                } else {
                    throw e
                }
            }
        }
        return withTimeout(15000) { block() }
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    init {
        scope.launch {
            combine(authManager.user, preferenceManager.isCloudSyncEnabled) { user, isEnabled ->
                user to isEnabled
            }.collect { (user, isEnabled) ->
                if (user != null && isEnabled) {
                    val role = preferenceManager.appRole.first()
                    if (role == AppRole.FOLLOWER) {
                        startFollowerSync()
                    } else {
                        val patientId = preferenceManager.patientId.first()
                        if (patientId != null) startSync(user.uid, patientId)
                    }
                }
            }
        }

        scope.launch {
            preferenceManager.settingsUpdatedAt.collect { updatedAt ->
                if (updatedAt == null) return@collect
                if (syncMutex.isLocked) return@collect

                val user = authManager.user.value
                val isEnabled = preferenceManager.isCloudSyncEnabled.first()
                val patientId = preferenceManager.patientId.first()

                if (user != null && isEnabled && patientId != null && isNetworkAvailable()) {
                    startSync(user.uid, patientId)
                }
            }
        }
    }

    fun log(msg: String) {
        val current = _cloudSyncDebugOutput.value ?: ""
        val lines = current.split("\n")
        val limitedLog = if (lines.size > 150) lines.takeLast(150).joinToString("\n") else current
        _cloudSyncDebugOutput.value = limitedLog + msg + "\n"
    }

    fun clearDebugOutput() {
        _cloudSyncDebugOutput.value = null
    }

    fun runDiagnostic() {
        _cloudSyncDebugOutput.value = ""
        scope.launch {
            log("=== Cloud Sync Diagnostic ===")
            val user = authManager.user.value
            log("Google User: ${user?.email ?: "NOT LOGGED IN"}")

            val patientId = preferenceManager.patientId.first()
            log("Patient ID: ${patientId ?: "MISSING (Login to LLU first)"}")

            if (user != null && patientId != null) {
                try {
                    log("Google UID: ${user.uid}")
                    log("Ensuring Firestore is online...")
                    firestore.enableNetwork().await()

                    log("Testing Firestore write...")
                    val testDoc = firestore.collection("users").document(user.uid)
                        .collection("patients").document(patientId)
                        .collection("config").document("diagnostic")

                    val testData = mapOf("last_test" to System.currentTimeMillis(), "device" to Build.MODEL)
                    retryWithBackoff("Diagnostic Write") { testDoc.set(testData).await() }
                    log("Result: SUCCESS")

                    startSync(user.uid, patientId)
                    log("Full sync triggered: OK")
                } catch (e: Exception) {
                    log("Result: FAIL - ${e.message}")
                    eventLogger.log(LogLevel.ERROR, "CloudSync", "Diagnostic failed", e.stackTraceToString())
                }
            }
        }
    }

    fun triggerManualSync() {
        scope.launch {
            val user = authManager.user.value
            val patientId = preferenceManager.patientId.first()
            if (user != null && patientId != null) startSync(user.uid, patientId)
        }
    }

    /**
     * Lightweight real-time upload: writes at most ONE document to glucose_history
     * every [minIntervalMs] (default 5 min = max 288 writes/day, ~1.4% of Spark quota).
     * Never touches glucose_buckets or triggers full/delta syncHistory().
     */
    suspend fun pushLatestGlucoseIfDue(
        measurement: GlucoseMeasurement,
        minIntervalMs: Long = 5L * 60_000L
    ) {
        try {
            val user = authManager.user.value ?: return
            if (!preferenceManager.isCloudSyncEnabled.first()) return
            val patientId = preferenceManager.patientId.first()?.takeIf { it.isNotBlank() } ?: return
            if (!isNetworkAvailable()) return

            val rawVal = if (measurement.value > 0) measurement.value else measurement.valueInMgPerDl
            if (rawVal <= 0) return
            val epochSec = GlucoseBinaryCodec.resolveEpochSeconds(measurement) ?: return
            if (epochSec <= 0L) return

            val nowMs = System.currentTimeMillis()
            val maxFutureSec = (nowMs / 1000L) + 120L
            if (epochSec > maxFutureSec) return

            val docId = "$epochSec-$rawVal"
            if (docId == lastLivePushDocId) return
            if (nowMs - lastLivePushAtMs < minIntervalMs) return

            val payload = if (measurement.epochSeconds == epochSec) {
                measurement
            } else {
                measurement.copy(epochSeconds = epochSec)
            }

            withTimeout(10_000L) {
                firestore.collection("users").document(user.uid)
                    .collection("patients").document(patientId)
                    .collection("glucose_history")
                    .document(docId)
                    .set(payload, SetOptions.merge())
                    .await()
            }

            lastLivePushAtMs = nowMs
            lastLivePushDocId = docId
        } catch (e: Exception) {
            Log.w("CloudSync", "Lightweight live glucose push skipped: ${e.message}")
        }
    }

    private fun startSync(googleUid: String, patientId: String) {
        scope.launch {
            if (!syncMutex.tryLock()) {
                Log.d("CloudSync", "Sync already in progress, skipping.")
                return@launch
            }

            try {
                if (!isNetworkAvailable()) {
                    log("Sync skipped: No network connection.")
                    return@launch
                }

                // --- Verificación de Whitelist (Remote Config) ---
                val currentUser = authManager.user.value
                val email = currentUser?.email
                val remoteConfigManager = RemoteConfigManager.getInstance()
                val rawConfig = remoteConfigManager.getWhitelistedEmailsRaw().trim()
                val isWhitelisted = remoteConfigManager.isEmailWhitelisted(email)

                // Si hay correos configurados en Remote Config y el usuario actual NO está en la lista:
                if (rawConfig != "[]" && rawConfig.isNotBlank() && !isWhitelisted) {
                    val deniedMsg = context.getString(R.string.cloud_sync_denied_log, email ?: "")
                    log(deniedMsg)
                    _cloudSyncDebugOutput.value = deniedMsg
                    return@launch
                }

                _cloudSyncDebugOutput.value = ""

                // Se pone a false si CUALQUIER paso crítico (2c en adelante) falla.
                // Solo si todo sale bien avanzamos el checkpoint de "última sync exitosa",
                // que es el que se usa para calcular qué registros son "nuevos" en el
                // siguiente push (ver syncDataListsToCloud). Si algo falla, dejamos el
                // checkpoint viejo: en el peor caso se reenvía algo de más (inofensivo,
                // gracias a SetOptions.merge()), pero nunca se pierde un cambio.
                var allStepsOk = true

                var currentStep = "Initializing"
                try {
                    log("=== Starting Cloud Sync ===")
                    val patientDoc = firestore.collection("users").document(googleUid)
                        .collection("patients").document(patientId)

                    currentStep = "Fetching remote settings"
                    log("1. $currentStep...")
                    val remoteSettings = retryWithBackoff(currentStep) {
                        patientDoc.collection("config").document("settings").get().await()
                    }

                    if (remoteSettings.exists()) {
                        val remotePayload = remoteSettings.toObject(HistoryBackupPayload::class.java)
                        val localTimestamp = preferenceManager.settingsUpdatedAt.first() ?: 0L
                        val remoteTimestamp = remotePayload?.settingsUpdatedAtMs ?: 0L

                        if (remoteTimestamp > localTimestamp) {
                            remotePayload?.let { payload ->
                                preferenceManager.restoreFromPayload(payload, isHardReset = false)
                                log("Settings restored from cloud (remote is newer).")
                            }
                        } else {
                            log("Skipping settings restore (local is newer or equal).")
                        }
                    }

                    currentStep = "Pulling recent history"
                    log("2a. $currentStep...")
                    pullHistory(googleUid, patientId)

                    currentStep = "Pulling data lists from cloud"
                    log("2b. $currentStep...")
                    pullDataListsFromCloud(googleUid, patientId)

                    currentStep = "Refreshing auth token"
                    log("2c. $currentStep...")
                    try {
                        val firebaseUser = authManager.user.value
                        if (firebaseUser != null) {
                            retryWithBackoff(currentStep) { firebaseUser.getIdToken(true).await() }
                            log("  -> Token refrescado OK")
                        } else {
                            log("  -> No hay usuario Firebase activo, se omite refresh explícito")
                        }
                    } catch (e: Exception) {
                        log("  -> WARNING: fallo al refrescar token: ${e.javaClass.simpleName} - ${e.message}")
                    }

                    currentStep = "Waiting for pending writes"
                    log("2d. $currentStep...")
                    try {
                        withTimeout(10000) { firestore.waitForPendingWrites().await() }
                        log("  -> Sin escrituras pendientes atascadas")
                    } catch (e: Exception) {
                        log("  -> ℹ️ Escrituras pendientes aún procesándose en segundo plano (${e.message ?: e.javaClass.simpleName}). Continuando sync de forma segura...")
                    }

                    // A partir de aquí cada paso tiene su propio try/catch: si uno falla,
                    // los siguientes igual se ejecutan. En particular, "Activating
                    // real-time listeners" es el paso que hace posible que un cambio en
                    // un dispositivo se refleje en los demás, así que SIEMPRE debe
                    // intentarse aunque algún push previo haya fallado.

                    currentStep = "Pushing settings"
                    log("3a. $currentStep...")
                    try {
                        syncSettingsToCloud(googleUid, patientId)
                    } catch (e: Exception) {
                        allStepsOk = false
                        log("  -> ❌ ERROR pushing settings: ${e.message}")
                        eventLogger.log(LogLevel.ERROR, "CloudSync", "Push settings failed", e.stackTraceToString())
                    }

                    currentStep = "Pushing data lists"
                    log("3b. $currentStep...")
                    try {
                        syncDataListsToCloud(googleUid, patientId)
                    } catch (e: Exception) {
                        allStepsOk = false
                        log("  -> ❌ ERROR pushing data lists: ${e.message}")
                        eventLogger.log(LogLevel.ERROR, "CloudSync", "Push data lists failed", e.stackTraceToString())
                    }

                    currentStep = "Pushing history"
                    log("3c. $currentStep...")
                    try {
                        syncHistory(googleUid, patientId)
                    } catch (e: Exception) {
                        allStepsOk = false
                        log("  -> ❌ ERROR pushing history: ${e.message}")
                        eventLogger.log(LogLevel.ERROR, "CloudSync", "Push history failed", e.stackTraceToString())
                    }

                    currentStep = "Activating real-time listeners"
                    log("4. $currentStep...")
                    try {
                        ensureListening(googleUid, patientId)
                    } catch (e: Exception) {
                        allStepsOk = false
                        log("  -> ❌ ERROR activating listeners: ${e.message}")
                        eventLogger.log(LogLevel.ERROR, "CloudSync", "Activate listeners failed", e.stackTraceToString())
                    }

                    if (allStepsOk) {
                        preferenceManager.saveCloudSyncLastSuccessAt(System.currentTimeMillis())
                        log("=== Sync Completed Successfully ===")
                    } else {
                        log("=== Sync Completed With Warnings (checkpoint not advanced, next sync will retry pending items) ===")
                    }
                } catch (e: TimeoutCancellationException) {
                    val errorMsg = "Sync timed out during: $currentStep"
                    Log.e("CloudSync", errorMsg, e)
                    log("❌ ERROR: $errorMsg")
                    eventLogger.log(LogLevel.ERROR, "CloudSync", errorMsg, e.stackTraceToString())
                } catch (e: Exception) {
                    val errorMsg = "Sync failed during: $currentStep - ${e.message}"
                    Log.e("CloudSync", "Sync error", e)
                    log("❌ ERROR: $errorMsg")
                    eventLogger.log(LogLevel.ERROR, "CloudSync", errorMsg, e.stackTraceToString())
                }
            } finally {
                syncMutex.unlock()
            }
        }
    }

    private suspend fun syncSettingsToCloud(googleUid: String, patientId: String) {
        val payload = preferenceManager.getSettingsOnlyPayload()

        val payloadString = payload.toString()
        val sizeKb = payloadString.toByteArray().size / 1024
        log("  -> Settings payload size: ~$sizeKb KB")

        if (sizeKb > 50) {
            log("  ⚠️ CRITICAL WARNING: Payload is too large (>50KB)!")
            log("  ⚠️ This is the root cause of the timeout. Check PreferenceManager.getSettingsOnlyPayload()")
        }

        retryWithBackoff("Sync Settings", times = 3, initialDelay = 2000, maxDelay = 5000) {
            firestore.collection("users").document(googleUid)
                .collection("patients").document(patientId)
                .collection("config").document("settings")
                .set(payload, SetOptions.merge()).await()
        }
    }

    /**
     * IMPORTANTE: este método ahora hace un push "delta" (solo nuevo/modificado desde
     * el último sync exitoso) en lugar de reenviar SIEMPRE la lista completa.
     *
     * Requiere que PreferenceManager exponga un flow con el timestamp del último sync
     * exitoso, del mismo modo que ya existe `saveCloudSyncLastSuccessAt(...)` como
     * setter. Si no existe todavía, añade algo así en PreferenceManager:
     *
     *   val cloudSyncLastSuccessAt: Flow<Long?> = dataStore.data.map { it[KEY_LAST_SUCCESS] }
     *
     * Si por algún motivo no puedes añadir ese flow ahora mismo, cambia la línea
     * `val lastSyncAt = ...` de abajo por `val lastSyncAt = 0L` para volver al
     * comportamiento anterior (reenviar todo) sin romper la compilación.
     */
    private suspend fun syncDataListsToCloud(googleUid: String, patientId: String) {
        val patientDoc = firestore.collection("users").document(googleUid)
            .collection("patients").document(patientId)

        val lastSyncAt = preferenceManager.cloudSyncLastSuccessAt.first() ?: 0L

        val allInsulin = preferenceManager.insulinDoses.first()
        val insulin = allInsulin.filter { it.updatedAtMs > lastSyncAt }
        log("  -> Insulin: ${insulin.size} nuevos/modificados (de ${allInsulin.size} totales)")
        if (insulin.isNotEmpty()) {
            val insulinColl = patientDoc.collection("insulin_doses")
            val chunks = insulin.chunked(20)
            chunks.forEachIndexed { index, chunk ->
                retryWithBackoff("Insulin Batch ${index + 1}/${chunks.size}") {
                    val batch = firestore.batch()
                    chunk.forEach { dose -> batch.set(insulinColl.document(dose.id), dose, SetOptions.merge()) }
                    batch.commit().await()
                }
            }
        }

        val allCapillary = preferenceManager.capillaryReadings.first()
        val capillary = allCapillary.filter { it.updatedAtMs > lastSyncAt }
        log("  -> Capillary: ${capillary.size} nuevos/modificados (de ${allCapillary.size} totales)")
        if (capillary.isNotEmpty()) {
            val capillaryColl = patientDoc.collection("capillary_readings")
            val chunks = capillary.chunked(20)
            chunks.forEachIndexed { index, chunk ->
                retryWithBackoff("Capillary Batch ${index + 1}/${chunks.size}") {
                    val batch = firestore.batch()
                    chunk.forEach { r -> batch.set(capillaryColl.document(r.id), r, SetOptions.merge()) }
                    batch.commit().await()
                }
            }
        }

        val allSensorLogs = preferenceManager.sensorLogs.first()
        val sensorLogs = allSensorLogs.filter { it.updatedAtMs > lastSyncAt }
        log("  -> SensorLogs: ${sensorLogs.size} nuevos/modificados (de ${allSensorLogs.size} totales)")
        if (sensorLogs.isNotEmpty()) {
            val sensorLogsColl = patientDoc.collection("sensor_logs")
            val chunks = sensorLogs.chunked(20)
            chunks.forEachIndexed { index, chunk ->
                retryWithBackoff("SensorLogs Batch ${index + 1}/${chunks.size}") {
                    val batch = firestore.batch()
                    chunk.forEach { logItem -> batch.set(sensorLogsColl.document(logItem.serialNumber), logItem, SetOptions.merge()) }
                    batch.commit().await()
                }
            }
        }
    }

    private suspend fun pullHistory(googleUid: String, patientId: String) {
        try {
            val patientDoc = firestore.collection("users").document(googleUid)
                .collection("patients").document(patientId)
            val bucketsColl = patientDoc.collection("glucose_buckets")
            val historyColl = patientDoc.collection("glucose_history")

            var totalPulled = 0
            var newestBucketEpochSec = 0L

            // 1. Fast path: fetch compressed monthly binary buckets (~3-4 docs for 90d)
            val monthKeys = GlucoseBinaryCodec.recentMonthKeysUtc(System.currentTimeMillis(), 90)
            val bucketSnaps = coroutineScope {
                monthKeys.map { key ->
                    async {
                        runCatching {
                            retryWithBackoff("Pull Bucket $key") { bucketsColl.document(key).get().await() }
                        }.getOrNull()
                    }
                }.awaitAll()
            }

            for (snap in bucketSnaps) {
                if (snap == null || !snap.exists()) continue
                val blob = snap.getBlob("payload") ?: continue
                val decoded = GlucoseBinaryCodec.decode(blob.toBytes())
                if (decoded.isNotEmpty()) {
                    dbHelper.upsertAll(decoded)
                    totalPulled += decoded.size
                    val maxSec = snap.getLong("maxEpochSec")
                        ?: decoded.maxOfOrNull { it.epochSeconds ?: 0L }
                        ?: 0L
                    if (maxSec > newestBucketEpochSec) newestBucketEpochSec = maxSec
                }
            }

            // 2. Tail sync: only fetch recent glucose_history newer than newest bucket (or full fallback if no buckets exist)
            val tailCutoffSec = if (newestBucketEpochSec > 0L) (newestBucketEpochSec - 3600L).coerceAtLeast(0L) else 0L
            var lastDoc: DocumentSnapshot? = null

            do {
                val query = retryWithBackoff("Pull History Batch") {
                    var q = historyColl.orderBy("sort_epoch_ms", Query.Direction.DESCENDING)
                    if (tailCutoffSec > 0L) {
                        q = q.whereGreaterThanOrEqualTo("sort_epoch_ms", tailCutoffSec)
                    }
                    q = q.limit(500)
                    if (lastDoc != null) {
                        q = q.startAfter(lastDoc)
                    }
                    q.get().await()
                }

                if (query.documents.isEmpty()) break

                val remote = query.documents.mapNotNull { it.toObject(GlucoseMeasurement::class.java) }
                if (remote.isNotEmpty()) {
                    dbHelper.upsertAll(remote)
                    totalPulled += remote.size
                }

                lastDoc = if (query.documents.size == 500) query.documents.last() else null
            } while (lastDoc != null)

            if (totalPulled > 0) {
                log("Successfully pulled $totalPulled history records from cloud (buckets + tail).")

                // NOTIFICACIÓN CRÍTICA A LA UI: Forzamos al repositorio central de glucosa a recargar
                // los datos recién descargados de la nube desde SQLite hacia el estado reactivo en memoria.
                try {
                    AppContainer.provideGlucoseRepository(context).syncLocalArchiveFromPreferences()
                    log("  -> State in memory synchronized with SQLite successfully.")
                } catch (repoEx: Exception) {
                    Log.e("CloudSync", "Failed to refresh repository memory state", repoEx)
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.w("CloudSync", "Pull history timed out")
            log("⚠️ Pull history timed out. Will retry next time.")
        } catch (e: Exception) {
            Log.e("CloudSync", "Error pulling history", e)
            log("❌ ERROR pulling history: ${e.message}")
            eventLogger.log(LogLevel.ERROR, "CloudSync", "Pull history failed", e.stackTraceToString())
        }
    }

    private suspend fun pullDataListsFromCloud(googleUid: String, patientId: String) {
        val patientDoc = firestore.collection("users").document(googleUid)
            .collection("patients").document(patientId)

        // 1. INSULIN DOSES
        log("  -> Pulling insulin doses from cloud...")
        try {
            val snapshot = patientDoc.collection("insulin_doses").get().await()
            val remote = snapshot.documents.mapNotNull { it.toObject(InsulinDose::class.java) }
            if (remote.isNotEmpty()) {
                val local = preferenceManager.insulinDoses.first().associateBy { it.id }.toMutableMap()
                remote.forEach { dose ->
                    val existing = local[dose.id]
                    if (existing == null || dose.updatedAtMs > existing.updatedAtMs) {
                        local[dose.id] = dose
                    }
                }
                preferenceManager.saveInsulinDoses(local.values.sortedByDescending { it.timestamp })
                log("     ✅ Merged ${remote.size} insulin doses.")
            }
        } catch (e: Exception) {
            log("     ❌ Error pulling insulin: ${e.message}")
        }

        // 2. CAPILLARY READINGS
        log("  -> Pulling capillary readings from cloud...")
        try {
            val snapshot = patientDoc.collection("capillary_readings").get().await()
            val remote = snapshot.documents.mapNotNull { it.toObject(CapillaryMeasurement::class.java) }
            if (remote.isNotEmpty()) {
                val local = preferenceManager.capillaryReadings.first().associateBy { it.id }.toMutableMap()
                remote.forEach { r ->
                    val existing = local[r.id]
                    if (existing == null || r.updatedAtMs > existing.updatedAtMs) {
                        local[r.id] = r
                    }
                }
                preferenceManager.saveCapillaryReadings(local.values.sortedByDescending { it.timestamp })
                log("     ✅ Merged ${remote.size} capillary readings.")
            }
        } catch (e: Exception) {
            log("     ❌ Error pulling capillary: ${e.message}")
        }

        // 3. SENSOR LOGS
        log("  -> Pulling sensor logs from cloud...")
        try {
            val snapshot = patientDoc.collection("sensor_logs").get().await()
            val remote = snapshot.documents.mapNotNull { it.toObject(SensorLog::class.java) }
            if (remote.isNotEmpty()) {
                val local = preferenceManager.sensorLogs.first().associateBy { it.serialNumber }.toMutableMap()
                remote.forEach { logItem ->
                    val existing = local[logItem.serialNumber]
                    if (existing == null || logItem.updatedAtMs > existing.updatedAtMs) {
                        local[logItem.serialNumber] = logItem
                    }
                }
                preferenceManager.saveSensorLogs(local.values.sortedByDescending { it.startDate })
                log("     ✅ Merged ${remote.size} sensor logs.")
            }
        } catch (e: Exception) {
            log("     ❌ Error pulling sensor logs: ${e.message}")
        }
    }

    private fun ensureListening(googleUid: String, patientId: String) {
        if (isListening) return
        isListening = true
        listenToRemoteChanges(googleUid, patientId)
    }

    private fun listenToRemoteChanges(googleUid: String, patientId: String) {
        val patientDoc = firestore.collection("users").document(googleUid)
            .collection("patients").document(patientId)

        // 1. INSULIN DOSES LISTENER
        val reg1 = patientDoc.collection("insulin_doses").addSnapshotListener { snapshots, e ->
            if (e != null || snapshots == null) return@addSnapshotListener
            scope.launch {
                try {
                    val localDoses = preferenceManager.insulinDoses.first().associateBy { it.id }.toMutableMap()
                    var hasChanges = false

                    for (change in snapshots.documentChanges) {
                        when (change.type) {
                            DocumentChange.Type.ADDED, DocumentChange.Type.MODIFIED -> {
                                val dose = change.document.toObject(InsulinDose::class.java)
                                val existing = localDoses[dose.id]
                                if (existing == null || dose.updatedAtMs > existing.updatedAtMs) {
                                    localDoses[dose.id] = dose
                                    hasChanges = true
                                }
                            }
                            DocumentChange.Type.REMOVED -> {
                                localDoses.remove(change.document.id)
                                hasChanges = true
                            }
                        }
                    }
                    if (hasChanges) {
                        preferenceManager.saveInsulinDoses(localDoses.values.sortedByDescending { it.timestamp })
                    }
                } catch (e: Exception) {
                    Log.e("CloudSync", "Error processing insulin snapshot", e)
                }
            }
        }
        listenerRegistrations.add(reg1)

        // 2. CAPILLARY READINGS LISTENER
        val reg2 = patientDoc.collection("capillary_readings").addSnapshotListener { snapshots, e ->
            if (e != null || snapshots == null) return@addSnapshotListener
            scope.launch {
                try {
                    val localReadings = preferenceManager.capillaryReadings.first().associateBy { it.id }.toMutableMap()
                    var hasChanges = false

                    for (change in snapshots.documentChanges) {
                        when (change.type) {
                            DocumentChange.Type.ADDED, DocumentChange.Type.MODIFIED -> {
                                val reading = change.document.toObject(CapillaryMeasurement::class.java)
                                val existing = localReadings[reading.id]
                                if (existing == null || reading.updatedAtMs > existing.updatedAtMs) {
                                    localReadings[reading.id] = reading
                                    hasChanges = true
                                }
                            }
                            DocumentChange.Type.REMOVED -> {
                                localReadings.remove(change.document.id)
                                hasChanges = true
                            }
                        }
                    }
                    if (hasChanges) {
                        preferenceManager.saveCapillaryReadings(localReadings.values.sortedByDescending { it.timestamp })
                    }
                } catch (e: Exception) {
                    Log.e("CloudSync", "Error processing capillary snapshot", e)
                }
            }
        }
        listenerRegistrations.add(reg2)

        // 3. SENSOR LOGS LISTENER
        val reg3 = patientDoc.collection("sensor_logs").addSnapshotListener { snapshots, e ->
            if (e != null || snapshots == null) return@addSnapshotListener
            scope.launch {
                try {
                    val localLogs = preferenceManager.sensorLogs.first().associateBy { it.serialNumber }.toMutableMap()
                    var hasChanges = false

                    for (change in snapshots.documentChanges) {
                        when (change.type) {
                            DocumentChange.Type.ADDED, DocumentChange.Type.MODIFIED -> {
                                val logItem = change.document.toObject(SensorLog::class.java)
                                val existing = localLogs[logItem.serialNumber]
                                // Nota: Asumimos que SensorLog también tiene updatedAtMs. Si no, quita esa condición.
                                if (existing == null || logItem.updatedAtMs > existing.updatedAtMs) {
                                    localLogs[logItem.serialNumber] = logItem
                                    hasChanges = true
                                }
                            }
                            DocumentChange.Type.REMOVED -> {
                                // El ID del documento en Firestore es el serialNumber
                                localLogs.remove(change.document.id)
                                hasChanges = true
                            }
                        }
                    }
                    if (hasChanges) {
                        preferenceManager.saveSensorLogs(localLogs.values.sortedByDescending { it.startDate })
                    }
                } catch (e: Exception) {
                    Log.e("CloudSync", "Error processing sensor logs snapshot", e)
                }
            }
        }
        listenerRegistrations.add(reg3)
    }

    fun stopListening() {
        listenerRegistrations.forEach { it.remove() }
        listenerRegistrations.clear()
        isListening = false
    }

    private suspend fun syncHistory(googleUid: String, patientId: String) {
        val lastSyncAt = preferenceManager.cloudSyncLastSuccessAt.first() ?: 0L
        val nowMs = System.currentTimeMillis()
        val local = if (lastSyncAt > 0L) {
            val cutoff = (lastSyncAt - 3600_000L).coerceAtLeast(0L)
            dbHelper.readWindowNewestFirst(cutoff, nowMs)
        } else {
            dbHelper.readAllNewestFirst()
        }

        if (local.isEmpty()) return

        val patientDoc = firestore.collection("users").document(googleUid)
            .collection("patients").document(patientId)
        val historyColl = patientDoc.collection("glucose_history")
        val bucketsColl = patientDoc.collection("glucose_buckets")

        // 1. Push compressed monthly binary buckets for every touched UTC month
        val touchedMonths = local.mapNotNull { m ->
            GlucoseBinaryCodec.resolveEpochSeconds(m)?.let { GlucoseBinaryCodec.monthKeyUtc(it) }
        }.toSet()

        for (monthKey in touchedMonths) {
            val ym = YearMonth.parse(monthKey)
            val startMs = ym.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            val endMs = ym.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() - 1L
            val monthReadings = dbHelper.readAllInWindow(startMs, endMs)
            if (monthReadings.isEmpty()) continue

            val encoded = GlucoseBinaryCodec.encode(monthReadings)
            val minSec = monthReadings.mapNotNull { GlucoseBinaryCodec.resolveEpochSeconds(it) }.minOrNull() ?: 0L
            val maxSec = monthReadings.mapNotNull { GlucoseBinaryCodec.resolveEpochSeconds(it) }.maxOrNull() ?: 0L
            val bucketDoc = mapOf(
                "format" to "L2C1_GZIP",
                "month" to monthKey,
                "count" to monthReadings.size,
                "minEpochSec" to minSec,
                "maxEpochSec" to maxSec,
                "updatedAtMs" to nowMs,
                "payload" to Blob.fromBytes(encoded)
            )
            retryWithBackoff("Push Bucket $monthKey") {
                bucketsColl.document(monthKey).set(bucketDoc).await()
            }
        }

        // 2. Push only recent live-tail readings (last 24h) to glucose_history for real-time listeners
        val liveTailCutoffMs = nowMs - 86_400_000L
        val liveTail = local.filter { m ->
            val sec = GlucoseBinaryCodec.resolveEpochSeconds(m) ?: return@filter false
            sec * 1000L >= liveTailCutoffMs
        }
        if (liveTail.isNotEmpty()) {
            log("  -> Pushing ${liveTail.size} live-tail glucose records + ${touchedMonths.size} compressed buckets...")
            val chunks = liveTail.chunked(400)
            chunks.forEachIndexed { index, chunk ->
                retryWithBackoff("History Batch ${index + 1}/${chunks.size}") {
                    val batch = firestore.batch()
                    chunk.forEach { m ->
                        batch.set(historyColl.document("${m.epochSeconds}-${m.value}"), m, SetOptions.merge())
                    }
                    batch.commit().await()
                }
            }
        }
    }

    fun resetCloudData(googleUid: String, patientId: String, onComplete: (Boolean) -> Unit) {
        scope.launch {
            if (!syncMutex.tryLock()) {
                onComplete(false)
                return@launch
            }
            var shouldResync = false
            try {
                log("Starting cloud data reset...")
                val patientDoc = firestore.collection("users").document(googleUid)
                    .collection("patients").document(patientId)
                val collections = listOf("insulin_doses", "capillary_readings", "glucose_history", "glucose_buckets", "sensor_logs", "config")

                for (coll in collections) {
                    var lastDoc: DocumentSnapshot? = null
                    do {
                        val query = retryWithBackoff("Reset Query $coll") {
                            if (lastDoc == null) {
                                patientDoc.collection(coll).limit(300).get().await()
                            } else {
                                patientDoc.collection(coll).orderBy(FieldPath.documentId()).startAfter(lastDoc).limit(300).get().await()
                            }
                        }

                        if (query.documents.isEmpty()) break

                        retryWithBackoff("Reset Delete $coll") {
                            val batch = firestore.batch()
                            query.documents.forEach { batch.delete(it.reference) }
                            batch.commit().await()
                        }

                        lastDoc = if (query.documents.size == 300) query.documents.last() else null
                    } while (lastDoc != null)
                }
                log("Cloud data reset successfully. Resyncing...")
                shouldResync = true
                withContext(Dispatchers.Main) { onComplete(true) }
            } catch (e: Exception) {
                Log.e("CloudSync", "Reset failed", e)
                log("Reset failed: ${e.message}")
                withContext(Dispatchers.Main) { onComplete(false) }
            } finally {
                syncMutex.unlock()
            }
            if (shouldResync) {
                startSync(googleUid, patientId)
            }
        }
    }

    fun pullSettingsOnly(googleUid: String, patientId: String, onComplete: (Boolean) -> Unit) {
        scope.launch {
            log("🔄 [Force Pull] Intentando adquirir el bloqueo de sincronización...")

            if (!syncMutex.tryLock()) {
                log("❌ [Force Pull] Cancelado: Otra sincronización ya está en progreso (mutex bloqueado).")
                withContext(Dispatchers.Main) { onComplete(false) }
                return@launch
            }

            try {
                log("🔄 [Force Pull] Bloqueo adquirido. Buscando configuración remota...")
                val patientDoc = firestore.collection("users").document(googleUid)
                    .collection("patients").document(patientId)

                val remoteSettings = retryWithBackoff("Force Pull Settings") {
                    patientDoc.collection("config").document("settings").get().await()
                }

                if (remoteSettings.exists()) {
                    log("✅ [Force Pull] Documento remoto encontrado. Deserializando...")
                    val remotePayload = remoteSettings.toObject(HistoryBackupPayload::class.java)

                    if (remotePayload != null) {
                        log("✅ [Force Pull] Deserialización exitosa. Guardando en DataStore local...")

                        val success = preferenceManager.restoreFromPayload(remotePayload, isHardReset = false)

                        if (success) {
                            log("🎉 [Force Pull] ¡Configuración restaurada desde la nube con éxito!")
                            withContext(Dispatchers.Main) { onComplete(true) }
                        } else {
                            log("❌ [Force Pull] restoreFromPayload devolvió false (fallo al guardar en DataStore).")
                            withContext(Dispatchers.Main) { onComplete(false) }
                        }
                        return@launch
                    } else {
                        log("⚠️ [Force Pull] La deserialización devolvió null (el documento en la nube está vacío o corrupto).")
                        withContext(Dispatchers.Main) { onComplete(false) }
                        return@launch
                    }
                }

                log("⚠️ [Force Pull] No se encontró ningún documento de configuración en la nube.")
                withContext(Dispatchers.Main) { onComplete(false) }

            } catch (e: Exception) {
                Log.e("CloudSync", "Force pull failed", e)
                log("❌ [Force Pull] ERROR CRÍTICO: ${e.javaClass.simpleName} - ${e.message}")
                eventLogger.log(LogLevel.ERROR, "CloudSync", "Force pull settings failed", e.stackTraceToString())
                withContext(Dispatchers.Main) { onComplete(false) }
            } finally {
                syncMutex.unlock()
                log("🔓 [Force Pull] Bloqueo de sincronización liberado.")
            }
        }
    }

    // --- Sharing & Follower Management ---

    private fun generateRandomCode(): String {
        val chars = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
        val random = java.security.SecureRandom()
        return (1..INVITE_CODE_LENGTH).map { chars[random.nextInt(chars.length)] }.joinToString("")
    }

    suspend fun generateShareInvite(
        label: String,
        expiresAtMs: Long? = null,
        multiUse: Boolean = false
    ): Result<ShareInvite> {
        return try {
            val user = authManager.user.value ?: throw Exception("Debes haber iniciado sesión con Google para compartir datos.")
            val patientId = preferenceManager.patientId.first() ?: throw Exception("ID de paciente no encontrado. Inicia sesión en LibreLinkUp primero.")

            val now = System.currentTimeMillis()
            // firestore.rules exige caducidad obligatoria (y como máximo un año)
            val expiry = expiresAtMs ?: (now + DEFAULT_INVITE_VALIDITY_MS)
            if (expiry <= now) throw Exception("La fecha de caducidad del código debe ser futura.")
            if (expiry > now + MAX_INVITE_VALIDITY_MS) throw Exception("La caducidad del código no puede superar un año.")

            val code = generateRandomCode()

            val invite = ShareInvite(
                code = code,
                ownerUid = user.uid,
                patientId = patientId,
                label = label.ifBlank { "Invitado" },
                createdAtMs = now,
                expiresAtMs = expiry,
                isUsed = false,
                active = true,
                multiUse = multiUse,
                usedBy = emptyList()
            )

            firestore.collection("share_invites").document(code).set(invite).await()
            log("🔑 Invitación generada exitosamente para '$label'")
            Result.success(invite)
        } catch (e: Exception) {
            Log.e("CloudSync", "Error generating share invite", e)
            Result.failure(e)
        }
    }

    suspend fun redeemShareInvite(code: String, customLabel: String? = null): Result<FollowedPatient> {
        return try {
            val normalizedCode = code.trim().uppercase()
            if (normalizedCode.isBlank()) throw Exception("El código no puede estar vacío.")

            // Asegurar sesión de Firebase (anónima si no tiene cuenta)
            val authResult = authManager.signInAnonymously()
            if (authResult.isFailure) {
                throw authResult.exceptionOrNull() ?: Exception("Error al conectar con Firebase")
            }
            val followerUid = authResult.getOrThrow()

            val inviteRef = firestore.collection("share_invites").document(normalizedCode)

            // Canje atómico: añade el uid a usedBy y da de alta al seguidor en la misma transacción.
            // firestore.rules solo permite crear el seguidor si el código ya incluye ese uid.
            val invite = firestore.runTransaction { tx ->
                val inviteDoc = tx.get(inviteRef)
                if (!inviteDoc.exists()) {
                    throw Exception("El código introducido no existe o ha sido eliminado.")
                }
                if (!inviteDoc.contains("usedBy")) {
                    throw Exception("Este código es antiguo y ya no se puede canjear. Pide uno nuevo al paciente.")
                }

                val current = inviteDoc.toObject(ShareInvite::class.java)
                    ?: throw Exception("Error al procesar los datos de la invitación.")

                if (!current.active) {
                    throw Exception("Esta invitación ya no está activa.")
                }
                if (current.isUsed && !current.multiUse) {
                    throw Exception("Este código ya ha sido canjeado.")
                }
                if (current.expiresAtMs != null && current.expiresAtMs < System.currentTimeMillis()) {
                    throw Exception("Este código de invitación ha caducado.")
                }
                if (followerUid in current.usedBy) {
                    throw Exception("Ya tienes acceso a este paciente con este código.")
                }

                val now = System.currentTimeMillis()
                val followerRef = firestore.collection("users").document(current.ownerUid)
                    .collection("followers").document(followerUid)

                tx.update(
                    inviteRef,
                    mapOf(
                        "usedBy" to (current.usedBy + followerUid),
                        "isUsed" to true,
                        "usedByUid" to followerUid,
                        "usedAtMs" to now
                    )
                )
                tx.set(
                    followerRef,
                    FollowerInfo(
                        followerUid = followerUid,
                        label = current.label,
                        active = true,
                        createdAtMs = now,
                        expiresAtMs = current.expiresAtMs,
                        inviteCode = normalizedCode
                    )
                )
                current
            }.await()

            // Crear el paciente seguido en local
            val followedPatient = FollowedPatient(
                patientUid = invite.ownerUid,
                patientId = invite.patientId,
                label = customLabel?.ifBlank { null } ?: invite.label,
                addedAtMs = System.currentTimeMillis()
            )

            preferenceManager.addFollowedPatient(followedPatient)
            startFollowerSync()

            log("✅ Código canjeado con éxito. Siguiendo a '${followedPatient.label}'")
            Result.success(followedPatient)
        } catch (e: Exception) {
            Log.e("CloudSync", "Error redeeming share invite", e)
            Result.failure(e)
        }
    }

    companion object {
        const val INVITE_CODE_LENGTH = 12
        const val DEFAULT_INVITE_VALIDITY_MS = 30L * 24 * 60 * 60 * 1000
        const val MAX_INVITE_VALIDITY_MS = 365L * 24 * 60 * 60 * 1000
    }

    fun getFollowers(): Flow<List<FollowerInfo>> = callbackFlow {
        val user = authManager.user.value
        if (user == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }

        val registration = firestore.collection("users").document(user.uid)
            .collection("followers")
            .whereEqualTo("active", true)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val followers = snapshot?.documents?.mapNotNull { doc ->
                    doc.toObject(FollowerInfo::class.java)
                } ?: emptyList()
                trySend(followers)
            }

        awaitClose { registration.remove() }
    }

    suspend fun revokeFollower(followerUid: String): Result<Unit> {
        return try {
            val user = authManager.user.value ?: throw Exception("No autenticado")
            firestore.collection("users").document(user.uid)
                .collection("followers").document(followerUid)
                .update("active", false).await()
            log("🔒 Seguidor $followerUid revocado con éxito")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e("CloudSync", "Error revoking follower", e)
            Result.failure(e)
        }
    }

    private val followerListenerRegistrations = mutableListOf<ListenerRegistration>()

    fun startFollowerSync() {
        scope.launch {
            // Aislamiento: no mezclar datos de un paciente seguido si el usuario está en modo paciente
            if (preferenceManager.appRole.first() != AppRole.FOLLOWER) {
                followerListenerRegistrations.forEach { it.remove() }
                followerListenerRegistrations.clear()
                return@launch
            }
            val followedList = preferenceManager.followedPatients.first()
            if (followedList.isEmpty()) return@launch

            followerListenerRegistrations.forEach { it.remove() }
            followerListenerRegistrations.clear()

            log("📡 Iniciando sincronización en tiempo real para ${followedList.size} paciente(s) seguido(s)...")

            for (patient in followedList) {
                val patientDoc = firestore.collection("users").document(patient.patientUid)
                    .collection("patients").document(patient.patientId)

                val regHistory = patientDoc.collection("glucose_history")
                    .orderBy("sort_epoch_ms", Query.Direction.DESCENDING)
                    .limit(200)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null || snapshot == null) return@addSnapshotListener
                        val measurements = snapshot.documents.mapNotNull { it.toObject(GlucoseMeasurement::class.java) }
                        if (measurements.isNotEmpty()) {
                            scope.launch {
                                if (preferenceManager.appRole.first() == AppRole.FOLLOWER) {
                                    dbHelper.upsertAll(measurements)
                                }
                            }
                        }
                    }
                followerListenerRegistrations.add(regHistory)

                val regInsulin = patientDoc.collection("insulin_doses")
                    .addSnapshotListener { snapshot, error ->
                        if (error != null || snapshot == null) return@addSnapshotListener
                        scope.launch {
                            if (preferenceManager.appRole.first() != AppRole.FOLLOWER) return@launch
                            val localDoses = preferenceManager.insulinDoses.first().associateBy { it.id }.toMutableMap()
                            var changed = false
                            for (change in snapshot.documentChanges) {
                                when (change.type) {
                                    DocumentChange.Type.ADDED, DocumentChange.Type.MODIFIED -> {
                                        val dose = change.document.toObject(InsulinDose::class.java)
                                        localDoses[dose.id] = dose
                                        changed = true
                                    }
                                    DocumentChange.Type.REMOVED -> {
                                        localDoses.remove(change.document.id)
                                        changed = true
                                    }
                                }
                            }
                            if (changed) {
                                preferenceManager.saveInsulinDoses(localDoses.values.sortedByDescending { it.timestamp })
                            }
                        }
                    }
                followerListenerRegistrations.add(regInsulin)

                val regCapillary = patientDoc.collection("capillary_readings")
                    .addSnapshotListener { snapshot, error ->
                        if (error != null || snapshot == null) return@addSnapshotListener
                        scope.launch {
                            if (preferenceManager.appRole.first() != AppRole.FOLLOWER) return@launch
                            val localCapillary = preferenceManager.capillaryReadings.first().associateBy { it.id }.toMutableMap()
                            var changed = false
                            for (change in snapshot.documentChanges) {
                                when (change.type) {
                                    DocumentChange.Type.ADDED, DocumentChange.Type.MODIFIED -> {
                                        val reading = change.document.toObject(CapillaryMeasurement::class.java)
                                        localCapillary[reading.id] = reading
                                        changed = true
                                    }
                                    DocumentChange.Type.REMOVED -> {
                                        localCapillary.remove(change.document.id)
                                        changed = true
                                    }
                                }
                            }
                            if (changed) {
                                preferenceManager.saveCapillaryReadings(localCapillary.values.sortedByDescending { it.timestamp })
                            }
                        }
                    }
                followerListenerRegistrations.add(regCapillary)

                val regSensorLogs = patientDoc.collection("sensor_logs")
                    .addSnapshotListener { snapshot, error ->
                        if (error != null || snapshot == null) return@addSnapshotListener
                        scope.launch {
                            if (preferenceManager.appRole.first() != AppRole.FOLLOWER) return@launch
                            val localLogs = preferenceManager.sensorLogs.first().associateBy { it.serialNumber }.toMutableMap()
                            var changed = false
                            for (change in snapshot.documentChanges) {
                                when (change.type) {
                                    DocumentChange.Type.ADDED, DocumentChange.Type.MODIFIED -> {
                                        val item = change.document.toObject(SensorLog::class.java)
                                        localLogs[item.serialNumber] = item
                                        changed = true
                                    }
                                    DocumentChange.Type.REMOVED -> {
                                        localLogs.remove(change.document.id)
                                        changed = true
                                    }
                                }
                            }
                            if (changed) {
                                preferenceManager.saveSensorLogs(localLogs.values.sortedByDescending { it.startDate })
                            }
                        }
                    }
                followerListenerRegistrations.add(regSensorLogs)
            }
        }
    }
}