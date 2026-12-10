package com.tonio.libre2clock.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.tonio.libre2clock.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class ApkVariant(val suffixLabel: String) {
    RELEASE(".apk"),
    DEBUG("_debug.apk")
}

data class ApkAsset(
    val variant: ApkVariant,
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long
)

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val publishedAt: String?,
    val releaseAsset: ApkAsset?,
    val debugAsset: ApkAsset?
) {
    fun assetFor(variant: ApkVariant): ApkAsset? = when (variant) {
        ApkVariant.RELEASE -> releaseAsset
        ApkVariant.DEBUG -> debugAsset
    }

    fun availableVariants(): List<ApkVariant> = buildList {
        if (releaseAsset != null) add(ApkVariant.RELEASE)
        if (debugAsset != null) add(ApkVariant.DEBUG)
    }
}

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(
        val currentVersion: String,
        val latestVersion: String
    ) : AppUpdateState

    data class UpdateAvailable(
        val currentVersion: String,
        val release: AppReleaseInfo,
        val preferredVariant: ApkVariant
    ) : AppUpdateState

    data class Downloading(
        val release: AppReleaseInfo,
        val variant: ApkVariant,
        val progress: Float?,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : AppUpdateState

    data class ReadyToInstall(
        val release: AppReleaseInfo,
        val variant: ApkVariant,
        val apkFile: File
    ) : AppUpdateState

    data class Error(
        val message: String,
        val release: AppReleaseInfo? = null
    ) : AppUpdateState
}

class AppUpdateManager(
    private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private val hasCheckedInSession = AtomicBoolean(false)
    private var downloadJob: Job? = null

    fun checkForUpdates(force: Boolean = false) {
        val currentState = _state.value
        if (currentState is AppUpdateState.Checking || currentState is AppUpdateState.Downloading) {
            return
        }
        if (!force && !hasCheckedInSession.compareAndSet(false, true)) {
            return
        }
        if (force) {
            hasCheckedInSession.set(true)
        }

        scope.launch {
            _state.value = AppUpdateState.Checking
            try {
                val release = fetchLatestRelease()
                val currentVersion = BuildConfig.VERSION_NAME
                if (isRemoteVersionNewer(currentVersion, release.versionName)) {
                    val preferredVariant = pickPreferredVariant(release)
                    if (preferredVariant != null) {
                        _state.value = AppUpdateState.UpdateAvailable(
                            currentVersion = currentVersion,
                            release = release,
                            preferredVariant = preferredVariant
                        )
                    } else {
                        _state.value = AppUpdateState.Error(
                            message = "No APK assets found in release ${release.tagName}",
                            release = release
                        )
                    }
                } else {
                    _state.value = AppUpdateState.UpToDate(
                        currentVersion = currentVersion,
                        latestVersion = release.versionName
                    )
                }
            } catch (e: Exception) {
                if (force) {
                    _state.value = AppUpdateState.Error(
                        message = e.message ?: "Error checking for updates"
                    )
                } else {
                    // Silent failure on automatic background check
                    _state.value = AppUpdateState.Idle
                }
            }
        }
    }

    fun downloadUpdate(release: AppReleaseInfo, variant: ApkVariant) {
        val asset = release.assetFor(variant) ?: run {
            _state.value = AppUpdateState.Error(
                message = "APK variant ${variant.suffixLabel} not available in release ${release.tagName}",
                release = release
            )
            return
        }

        downloadJob?.cancel()
        downloadJob = scope.launch {
            val updatesDir = File(context.cacheDir, UPDATES_DIR).apply { mkdirs() }
            // Clean previous downloaded APKs
            updatesDir.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }

            val safeName = asset.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val targetFile = File(updatesDir, safeName)
            val tempFile = File(updatesDir, "$safeName.part")

            _state.value = AppUpdateState.Downloading(
                release = release,
                variant = variant,
                progress = if (asset.sizeBytes > 0L) 0f else null,
                downloadedBytes = 0L,
                totalBytes = asset.sizeBytes
            )

            try {
                val request = Request.Builder()
                    .url(asset.downloadUrl)
                    .header("User-Agent", USER_AGENT)
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}")
                    }
                    val body = response.body
                    val contentLength = body.contentLength().takeIf { it > 0L } ?: asset.sizeBytes

                    body.byteStream().use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            var downloaded = 0L
                            var lastEmitTime = 0L

                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read

                                val now = System.currentTimeMillis()
                                if (now - lastEmitTime >= 100L || (contentLength > 0L && downloaded >= contentLength)) {
                                    lastEmitTime = now
                                    val progress = if (contentLength > 0L) {
                                        (downloaded.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        null
                                    }
                                    _state.value = AppUpdateState.Downloading(
                                        release = release,
                                        variant = variant,
                                        progress = progress,
                                        downloadedBytes = downloaded,
                                        totalBytes = contentLength
                                    )
                                }
                            }
                            output.flush()
                        }
                    }
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }

                _state.value = AppUpdateState.ReadyToInstall(
                    release = release,
                    variant = variant,
                    apkFile = targetFile
                )
            } catch (e: CancellationException) {
                tempFile.delete()
                val preferred = pickPreferredVariant(release) ?: variant
                _state.value = AppUpdateState.UpdateAvailable(
                    currentVersion = BuildConfig.VERSION_NAME,
                    release = release,
                    preferredVariant = preferred
                )
            } catch (e: Exception) {
                tempFile.delete()
                _state.value = AppUpdateState.Error(
                    message = e.message ?: "Download failed",
                    release = release
                )
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
    }

    fun canRequestPackageInstalls(activityContext: Context = context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activityContext.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun createUnknownSourcesIntent(activityContext: Context = context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activityContext.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun installApk(activityContext: Context, apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        val uri = FileProvider.getUriForFile(
            activityContext,
            "${activityContext.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activityContext.startActivity(intent)
        return true
    }

    private suspend fun fetchLatestRelease(): AppReleaseInfo = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(LATEST_RELEASE_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("GitHub API HTTP ${response.code}")
            }
            val body = response.body.string()
            parseReleaseJson(body)
        }
    }

    companion object {
        const val REPO_OWNER = "antonio-bravo"
        const val REPO_NAME = "Libre2Clock"
        const val LATEST_RELEASE_URL =
            "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
        private const val USER_AGENT = "Libre2Clock-Android"
        private const val UPDATES_DIR = "updates"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

        private val jsonParser = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        @Serializable
        private data class GitHubReleaseDto(
            @SerialName("tag_name") val tagName: String = "",
            val name: String? = null,
            val body: String? = null,
            @SerialName("html_url") val htmlUrl: String? = null,
            @SerialName("published_at") val publishedAt: String? = null,
            val assets: List<GitHubAssetDto> = emptyList()
        )

        @Serializable
        private data class GitHubAssetDto(
            val name: String = "",
            @SerialName("browser_download_url") val browserDownloadUrl: String = "",
            val size: Long = -1L
        )

        internal fun parseReleaseJson(jsonString: String): AppReleaseInfo {
            val dto = jsonParser.decodeFromString<GitHubReleaseDto>(jsonString)
            val tagName = dto.tagName.trim()
            val cleanVersion = tagName.removePrefix("v").removePrefix("V")
            val title = dto.name?.takeIf { it.isNotBlank() } ?: tagName
            val releaseNotes = dto.body?.trim().orEmpty()
            val htmlUrl = dto.htmlUrl?.takeIf { it.isNotBlank() }
                ?: "https://github.com/$REPO_OWNER/$REPO_NAME/releases"
            val publishedAt = dto.publishedAt?.takeIf { it.isNotBlank() }

            var releaseAsset: ApkAsset? = null
            var debugAsset: ApkAsset? = null

            for (asset in dto.assets) {
                val name = asset.name
                val url = asset.browserDownloadUrl
                val size = asset.size
                if (name.isBlank() || url.isBlank()) continue

                when {
                    name.endsWith("_debug.apk", ignoreCase = true) -> {
                        debugAsset = ApkAsset(
                            variant = ApkVariant.DEBUG,
                            name = name,
                            downloadUrl = url,
                            sizeBytes = size
                        )
                    }
                    name.endsWith(".apk", ignoreCase = true) -> {
                        releaseAsset = ApkAsset(
                            variant = ApkVariant.RELEASE,
                            name = name,
                            downloadUrl = url,
                            sizeBytes = size
                        )
                    }
                }
            }

            return AppReleaseInfo(
                tagName = tagName,
                versionName = cleanVersion,
                title = title,
                releaseNotes = releaseNotes,
                htmlUrl = htmlUrl,
                publishedAt = publishedAt,
                releaseAsset = releaseAsset,
                debugAsset = debugAsset
            )
        }

        internal fun pickPreferredVariant(release: AppReleaseInfo): ApkVariant? {
            return if (BuildConfig.DEBUG) {
                if (release.debugAsset != null) ApkVariant.DEBUG else if (release.releaseAsset != null) ApkVariant.RELEASE else null
            } else {
                if (release.releaseAsset != null) ApkVariant.RELEASE else if (release.debugAsset != null) ApkVariant.DEBUG else null
            }
        }

        internal fun isRemoteVersionNewer(currentVersion: String, remoteVersion: String): Boolean {
            val currentClean = currentVersion.trim().removePrefix("v").removePrefix("V")
            val remoteClean = remoteVersion.trim().removePrefix("v").removePrefix("V")
            if (remoteClean.isBlank()) return false
            if (currentClean.isBlank()) return true

            val currentParts = currentClean.split('.')
            val remoteParts = remoteClean.split('.')
            val maxLen = maxOf(currentParts.size, remoteParts.size)

            for (i in 0 until maxLen) {
                val curToken = currentParts.getOrNull(i)?.substringBefore('-') ?: "0"
                val remToken = remoteParts.getOrNull(i)?.substringBefore('-') ?: "0"

                val curNum = curToken.toLongOrNull()
                val remNum = remToken.toLongOrNull()

                if (curNum != null && remNum != null) {
                    if (remNum != curNum) {
                        return remNum > curNum
                    }
                } else {
                    // Non-numeric dev/local version (e.g. "1.local") is considered older than a numeric release
                    if (curNum == null && remNum != null) return true
                    if (curNum != null && remNum == null) return false
                    val cmp = remToken.compareTo(curToken, ignoreCase = true)
                    if (cmp != 0) return cmp > 0
                }
            }
            return false
        }
    }
}
