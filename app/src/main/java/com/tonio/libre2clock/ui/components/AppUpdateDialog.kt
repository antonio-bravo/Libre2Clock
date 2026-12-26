package com.tonio.libre2clock.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tonio.libre2clock.BuildConfig
import com.tonio.libre2clock.R
import com.tonio.libre2clock.util.ApkVariant
import com.tonio.libre2clock.util.AppReleaseInfo
import com.tonio.libre2clock.util.AppUpdateManager
import com.tonio.libre2clock.util.AppUpdateState
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppUpdateDialog(
    updateState: AppUpdateState,
    updateManager: AppUpdateManager,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var canInstallPackages by remember {
        mutableStateOf(updateManager.canRequestPackageInstalls(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canInstallPackages = updateManager.canRequestPackageInstalls(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val release: AppReleaseInfo? = when (updateState) {
        is AppUpdateState.UpdateAvailable -> updateState.release
        is AppUpdateState.Downloading -> updateState.release
        is AppUpdateState.ReadyToInstall -> updateState.release
        is AppUpdateState.Error -> updateState.release
        else -> null
    }

    val initialVariant = when (updateState) {
        is AppUpdateState.UpdateAvailable -> updateState.preferredVariant
        is AppUpdateState.Downloading -> updateState.variant
        is AppUpdateState.ReadyToInstall -> updateState.variant
        else -> if (BuildConfig.DEBUG) ApkVariant.DEBUG else ApkVariant.RELEASE
    }

    var selectedVariant by remember(release?.tagName, initialVariant) {
        mutableStateOf(initialVariant)
    }

    AlertDialog(
        onDismissRequest = {
            if (updateState !is AppUpdateState.Downloading) {
                onDismiss()
            }
        },
        title = { Text(stringResource(R.string.update_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (release != null) {
                    Text(
                        text = stringResource(
                            R.string.update_dialog_version_line,
                            BuildConfig.VERSION_NAME,
                            release.versionName
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                when (updateState) {
                    is AppUpdateState.UpdateAvailable -> {
                        val variants = updateState.release.availableVariants()
                        if (variants.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.update_dialog_variant_label),
                                style = MaterialTheme.typography.labelLarge
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                variants.forEach { variant ->
                                    val asset = updateState.release.assetFor(variant)
                                    val baseLabel = when (variant) {
                                        ApkVariant.RELEASE -> stringResource(R.string.update_variant_release)
                                        ApkVariant.DEBUG -> stringResource(R.string.update_variant_debug)
                                    }
                                    val sizeLabel = asset?.sizeBytes
                                        ?.takeIf { it > 0L }
                                        ?.let { " (${formatMegabytes(it)})" }
                                        ?: ""
                                    FilterChip(
                                        selected = selectedVariant == variant,
                                        onClick = { selectedVariant = variant },
                                        label = { Text("$baseLabel$sizeLabel") }
                                    )
                                }
                            }

                            val currentBuildTypeLabel = if (BuildConfig.DEBUG) "Debug" else "Release"
                            val isMismatch = (BuildConfig.DEBUG && selectedVariant == ApkVariant.RELEASE) ||
                                (!BuildConfig.DEBUG && selectedVariant == ApkVariant.DEBUG)
                            if (isMismatch) {
                                Text(
                                    text = stringResource(
                                        R.string.update_variant_mismatch_note,
                                        currentBuildTypeLabel
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }

                        if (updateState.release.releaseNotes.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.update_release_notes_label),
                                style = MaterialTheme.typography.labelLarge
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                            ) {
                                Text(
                                    text = updateState.release.releaseNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .verticalScroll(rememberScrollState())
                                        .padding(10.dp)
                                )
                            }
                        }
                    }

                    is AppUpdateState.Downloading -> {
                        val variantLabel = when (updateState.variant) {
                            ApkVariant.RELEASE -> stringResource(R.string.update_variant_release)
                            ApkVariant.DEBUG -> stringResource(R.string.update_variant_debug)
                        }
                        Text(
                            text = stringResource(R.string.update_downloading_progress, variantLabel),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (updateState.progress != null) {
                            LinearProgressIndicator(
                                progress = { updateState.progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = stringResource(
                                    R.string.update_downloading_bytes,
                                    formatMegabytes(updateState.downloadedBytes),
                                    formatMegabytes(updateState.totalBytes)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }

                    is AppUpdateState.ReadyToInstall -> {
                        val variantLabel = when (updateState.variant) {
                            ApkVariant.RELEASE -> stringResource(R.string.update_variant_release)
                            ApkVariant.DEBUG -> stringResource(R.string.update_variant_debug)
                        }
                        Text(
                            text = stringResource(R.string.update_ready_message, variantLabel),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (!canInstallPackages) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.update_permission_needed),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    is AppUpdateState.Error -> {
                        Text(
                            text = updateState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    else -> Unit
                }
            }
        },
        confirmButton = {
            when (updateState) {
                is AppUpdateState.UpdateAvailable -> {
                    Button(
                        onClick = { updateManager.downloadUpdate(updateState.release, selectedVariant) }
                    ) {
                        Text(stringResource(R.string.update_btn_download))
                    }
                }

                is AppUpdateState.ReadyToInstall -> {
                    if (canInstallPackages) {
                        val installErrorText = stringResource(R.string.update_error_install)
                        Button(
                            onClick = {
                                val launched = updateManager.installApk(context, updateState.apkFile)
                                if (!launched) {
                                    Toast.makeText(
                                        context,
                                        installErrorText,
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        ) {
                            Text(stringResource(R.string.update_btn_install))
                        }
                    } else {
                        Button(
                            onClick = {
                                context.startActivity(updateManager.createUnknownSourcesIntent(context))
                            }
                        ) {
                            Text(stringResource(R.string.update_btn_allow_install))
                        }
                    }
                }

                is AppUpdateState.Error -> {
                    Button(
                        onClick = { updateManager.checkForUpdates(force = true) }
                    ) {
                        Text(stringResource(R.string.update_btn_retry))
                    }
                }

                else -> Unit
            }
        },
        dismissButton = {
            if (updateState is AppUpdateState.Downloading) {
                TextButton(onClick = { updateManager.cancelDownload() }) {
                    Text(stringResource(R.string.update_btn_cancel_download))
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.update_btn_later))
                }
            }
        }
    )
}

private fun formatMegabytes(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
