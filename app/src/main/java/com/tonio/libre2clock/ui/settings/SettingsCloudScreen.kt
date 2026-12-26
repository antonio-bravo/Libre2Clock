package com.tonio.libre2clock.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tonio.libre2clock.R
import com.tonio.libre2clock.data.model.FollowedPatient
import com.tonio.libre2clock.data.model.FollowerInfo
import com.tonio.libre2clock.data.model.ShareInvite
import com.tonio.libre2clock.ui.icons.ContentCopy
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsCloudScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val firebaseUser by viewModel.firebaseUser.collectAsStateWithLifecycle()
    val isWhitelistedUser by viewModel.isWhitelistedUser.collectAsStateWithLifecycle()
    val isWhitelistActive by viewModel.isWhitelistActive.collectAsStateWithLifecycle()
    val isEnabled by viewModel.isCloudSyncEnabled.collectAsStateWithLifecycle()
    val lastSuccess by viewModel.cloudSyncLastSuccessAt.collectAsStateWithLifecycle()
    val settingsUpdated by viewModel.settingsUpdatedAt.collectAsStateWithLifecycle()
    val debugOutput by viewModel.cloudSyncDebugOutput.collectAsStateWithLifecycle()
    val isDebugLoading by viewModel.isCloudSyncDebugLoading.collectAsStateWithLifecycle()

    val isFollowerMode by viewModel.isFollowerMode.collectAsStateWithLifecycle()
    val followedPatients by viewModel.followedPatients.collectAsStateWithLifecycle()
    val activeFollowedPatientUid by viewModel.activeFollowedPatientUid.collectAsStateWithLifecycle()
    val followersList by viewModel.followersList.collectAsStateWithLifecycle()

    val backupStatusMessage by viewModel.backupStatusMessage.collectAsStateWithLifecycle()
    val isSigningInWithGoogle by viewModel.isSigningInWithGoogle.collectAsStateWithLifecycle()

    var showResetConfirm by remember { mutableStateOf(false) }
    var isResetting by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(backupStatusMessage) {
        backupStatusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBackupStatusMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_cloud_sync_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "account_section") {
                AccountSection(
                    firebaseUser = firebaseUser,
                    isWhitelisted = isWhitelistedUser,
                    isWhitelistActive = isWhitelistActive,
                    isSigningIn = isSigningInWithGoogle,
                    onSignIn = { viewModel.signInWithGoogle(context) },
                    onSignOut = viewModel::signOutFromGoogle
                )
            }

            if (firebaseUser != null) {
                item(key = "sync_options_section") {
                    val successMsg = stringResource(R.string.cloud_pull_settings_success)
                    val errorMsg = stringResource(R.string.cloud_pull_settings_error)
                    
                    SyncOptionsSection(
                        isEnabled = isEnabled,
                        lastSuccess = lastSuccess,
                        settingsUpdated = settingsUpdated,
                        onToggleSync = viewModel::updateCloudSyncEnabled,
                        onSyncNow = viewModel::triggerCloudSync,
                        onPullSettings = {
                            viewModel.pullCloudSettings { success ->
                                scope.launch {
                                    snackbarHostState.showSnackbar(if (success) successMsg else errorMsg)
                                }
                            }
                        }
                    )
                }
            }

            item(key = "diagnostic_section") {
                DiagnosticSection(
                    debugOutput = debugOutput,
                    isDebugLoading = isDebugLoading,
                    isSignedIn = firebaseUser != null,
                    onRunDiagnostic = viewModel::runCloudSyncDiagnostic,
                    onClearOutput = viewModel::clearCloudSyncDebugOutput
                )
            }

            if (firebaseUser != null) {
                item(key = "share_invites_section") {
                    ShareInvitesSection(
                        followers = followersList,
                        onGenerateInvite = viewModel::generateShareInvite,
                        onRevokeFollower = viewModel::revokeFollower,
                        onSnackbar = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                }
            }

            item(key = "follower_mode_section") {
                FollowerModeSection(
                    followedPatients = followedPatients,
                    activePatientUid = activeFollowedPatientUid,
                    onRedeemCode = viewModel::redeemShareInvite,
                    onSelectActivePatient = viewModel::selectActiveFollowedPatient,
                    onRemovePatient = viewModel::removeFollowedPatient,
                    onSnackbar = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                )
            }

            item(key = "privacy_note") {
                Text(
                    stringResource(R.string.cloud_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }

            if (firebaseUser != null) {
                item(key = "danger_zone") {
                    DangerZoneSection(
                        isResetting = isResetting,
                        onResetClick = { showResetConfirm = true }
                    )
                }
            }
        }
    }

    if (showResetConfirm) {
        val successMsg = stringResource(R.string.cloud_hard_reset_success)
        val errorMsg = stringResource(R.string.cloud_hard_reset_error)
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(stringResource(R.string.cloud_hard_reset_confirm_title)) },
            text = { Text(stringResource(R.string.cloud_hard_reset_confirm_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        isResetting = true
                        viewModel.resetCloudData { success ->
                            isResetting = false
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    if (success) successMsg else errorMsg
                                )
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.cloud_hard_reset_confirm_button))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(stringResource(R.string.event_log_close))
                }
            }
        )
    }
}

// --- Componentes Extraídos para Aislar Recomposiciones ---

@Composable
private fun AccountSection(
    firebaseUser: com.google.firebase.auth.FirebaseUser?,
    isWhitelisted: Boolean,
    isWhitelistActive: Boolean,
    isSigningIn: Boolean,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit
) {
    SettingsSection(title = stringResource(R.string.cloud_account_section)) {
        Column(modifier = Modifier.padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.AccountCircle,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = if (firebaseUser != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    Text(
                        if (firebaseUser != null) stringResource(R.string.cloud_connected_as) else stringResource(R.string.cloud_not_connected),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        firebaseUser?.email ?: stringResource(R.string.cloud_connect_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )

                    if (firebaseUser != null && isWhitelisted) {
                        Spacer(modifier = Modifier.height(4.dp))
                        AssistChip(
                            onClick = {},
                            label = { Text(stringResource(R.string.cloud_whitelist_free_access), style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                labelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    } else if (firebaseUser != null && isWhitelistActive) {
                        Spacer(modifier = Modifier.height(4.dp))
                        AssistChip(
                            onClick = {},
                            label = { Text(stringResource(R.string.cloud_whitelist_no_access), style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                labelColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        )
                    }
                }
            }

            if (firebaseUser != null && isWhitelistActive && !isWhitelisted) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "⚠️ " + stringResource(R.string.cloud_whitelist_no_access_desc, firebaseUser.email ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (firebaseUser == null) {
                Button(
                    onClick = onSignIn,
                    enabled = !isSigningIn,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isSigningIn) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Conectando...")
                    } else {
                        Icon(Icons.Default.Person, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.cloud_connect_button))
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onSignOut,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.cloud_logout_button))
                }
            }
        }
    }
}

@Composable
private fun SyncOptionsSection(
    isEnabled: Boolean,
    lastSuccess: Long?,
    settingsUpdated: Long?,
    onToggleSync: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onPullSettings: () -> Unit
) {
    // OPTIMIZACIÓN: Memoizar el formateo de fechas para evitar recálculos en cada recomposición
    val formattedSettingsUpdated = remember(settingsUpdated) { settingsUpdated?.let { formatTimestamp(it) } }
    val formattedLastSuccess = remember(lastSuccess) { lastSuccess?.let { formatTimestamp(it) } }

    SettingsSection(title = stringResource(R.string.cloud_options_section)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    stringResource(R.string.cloud_auto_sync_label),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    stringResource(R.string.cloud_auto_sync_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = isEnabled, onCheckedChange = onToggleSync)
        }

        Spacer(modifier = Modifier.height(8.dp))

        // ✅ CORRECCIÓN: Usar ?.let para garantizar que 'it' sea String (no nulo) 
        // y pasarlo directamente como argumento vararg a stringResource
        Text(
            text = formattedSettingsUpdated?.let { 
                stringResource(R.string.cloud_settings_modified_at, it) 
            } ?: stringResource(R.string.cloud_settings_default),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(8.dp))

        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // ✅ CORRECCIÓN: Misma lógica segura para el último éxito de sincronización
                Text(
                    text = formattedLastSuccess?.let { 
                        stringResource(R.string.cloud_last_sync, it) 
                    } ?: stringResource(R.string.cloud_sync_pending),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                TextButton(onClick = onSyncNow) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.cloud_sync_now), style = MaterialTheme.typography.labelMedium)
                }
            }
            
            OutlinedButton(
                onClick = onPullSettings,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.cloud_pull_settings))
            }
        }
    }
}

@Composable
private fun DiagnosticSection(
    debugOutput: String?,
    isDebugLoading: Boolean,
    isSignedIn: Boolean,
    onRunDiagnostic: () -> Unit,
    onClearOutput: () -> Unit
) {
    SettingsSection(title = stringResource(R.string.cloud_diag_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onRunDiagnostic,
                modifier = Modifier.fillMaxWidth(),
                enabled = !isDebugLoading && isSignedIn
            ) {
                if (isDebugLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text(stringResource(R.string.cloud_diag_run))
                }
            }

            if (debugOutput != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(R.string.cloud_diag_log_title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            TextButton(onClick = onClearOutput) {
                                Text(stringResource(R.string.cloud_diag_close))
                            }
                        }
                        
                        // OPTIMIZACIÓN: Scroll interno y altura máxima para logs grandes, evitando bloqueos de UI
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 250.dp)
                                .padding(top = 8.dp)
                        ) {
                            SelectionContainer {
                                Text(
                                    text = debugOutput.trim(),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState())
                                        .padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DangerZoneSection(
    isResetting: Boolean,
    onResetClick: () -> Unit
) {
    Column {
        // OPTIMIZACIÓN: Eliminado el Spacer superior redundante, ya que LazyColumn usa spacedBy(16.dp)
        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 8.dp)
        ) {
            Icon(
                Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                stringResource(R.string.cloud_danger_zone),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Bold
            )
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.2f)),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.cloud_hard_reset_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error
                )
                Text(
                    stringResource(R.string.cloud_hard_reset_desc),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onResetClick,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isResetting
                ) {
                    if (isResetting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onError
                        )
                    } else {
                        Text(stringResource(R.string.cloud_hard_reset_button))
                    }
                }
            }
        }
    }
}

// OPTIMIZACIÓN: DateTimeFormatter es thread-safe por diseño, eliminando la necesidad de 'synchronized'
private val timestampFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
    .withZone(ZoneId.systemDefault())

@Suppress("DEPRECATION")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareInvitesSection(
    followers: List<FollowerInfo>,
    onGenerateInvite: (String, Long?, Boolean, (Result<ShareInvite>) -> Unit) -> Unit,
    onRevokeFollower: (String, (Result<Unit>) -> Unit) -> Unit,
    onSnackbar: (String) -> Unit
) {
    var labelInput by remember { mutableStateOf("") }
    var selectedExpiryType by remember { mutableIntStateOf(0) }
    var customExpiryMs by remember { mutableStateOf<Long?>(null) }
    var multiUse by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    val datePickerState = rememberDatePickerState()

    var generatedInvite by remember { mutableStateOf<ShareInvite?>(null) }
    var isGenerating by remember { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current

    val targetExpiresAtMs: Long? = when (selectedExpiryType) {
        0 -> null
        1 -> customExpiryMs ?: (System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000)
        else -> null
    }

    if (showDatePicker) {
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val sel = datePickerState.selectedDateMillis
                    if (sel != null) {
                        customExpiryMs = sel
                        selectedExpiryType = 1
                    }
                    showDatePicker = false
                }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    SettingsSection(title = stringResource(R.string.share_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.share_generate_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = labelInput,
                onValueChange = { labelInput = it },
                label = { Text(stringResource(R.string.share_follower_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Text(stringResource(R.string.share_expiry_label), style = MaterialTheme.typography.labelMedium)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedExpiryType == 0,
                    onClick = { selectedExpiryType = 0; customExpiryMs = null },
                    label = { Text(stringResource(R.string.share_default_expiry)) }
                )

                val customChipText = if (selectedExpiryType == 1 && customExpiryMs != null) {
                    val formatted = Instant.ofEpochMilli(customExpiryMs!!).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                    stringResource(R.string.share_until_date, formatted)
                } else {
                    stringResource(R.string.share_custom_date)
                }

                FilterChip(
                    selected = selectedExpiryType == 1,
                    onClick = { showDatePicker = true },
                    label = { Text(customChipText) },
                    leadingIcon = { Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.share_multi_use_title),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        stringResource(R.string.share_multi_use_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = multiUse,
                    onCheckedChange = { multiUse = it }
                )
            }

            Button(
                onClick = {
                    if (labelInput.isBlank()) {
                        onSnackbar("Name is required")
                        return@Button
                    }
                    isGenerating = true
                    onGenerateInvite(labelInput, targetExpiresAtMs, multiUse) { result ->
                        isGenerating = false
                        result.fold(
                            onSuccess = { invite ->
                                generatedInvite = invite
                            },
                            onFailure = { err ->
                                onSnackbar(err.message ?: "Error")
                            }
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isGenerating
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.share_generate_button))
                }
            }

            generatedInvite?.let { invite ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(stringResource(R.string.share_code_for, invite.label), style = MaterialTheme.typography.labelLarge)
                        SelectionContainer {
                            Text(
                                invite.code,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                clipboardManager.setText(AnnotatedString(invite.code))
                                onSnackbar("Code copied")
                            }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.share_copy_button))
                            }
                            Text(stringResource(R.string.share_copy_button), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (followers.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider()
                Text(stringResource(R.string.share_authorized_followers), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                followers.forEach { follower ->
                    val expirySubtitle = if (follower.expiresAtMs != null) {
                        val dateStr = Instant.ofEpochMilli(follower.expiresAtMs).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                        stringResource(R.string.share_expires_on, dateStr)
                    } else {
                        stringResource(R.string.share_unlimited_access)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(follower.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            Text(expirySubtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        TextButton(
                            onClick = {
                                onRevokeFollower(follower.followerUid) { res ->
                                    res.fold(
                                        onSuccess = {},
                                        onFailure = { err -> onSnackbar(err.message ?: "Error") }
                                    )
                                }
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.share_revoke_button))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowerModeSection(
    followedPatients: List<FollowedPatient>,
    activePatientUid: String?,
    onRedeemCode: (String, String?, (Result<FollowedPatient>) -> Unit) -> Unit,
    onSelectActivePatient: (String) -> Unit,
    onRemovePatient: (String) -> Unit,
    onSnackbar: (String) -> Unit
) {
    var codeInput by remember { mutableStateOf("") }
    var customLabelInput by remember { mutableStateOf("") }
    var isRedeeming by remember { mutableStateOf(false) }

    SettingsSection(title = stringResource(R.string.share_tab_join)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.share_join_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = codeInput,
                onValueChange = { codeInput = it.uppercase() },
                label = { Text(stringResource(R.string.share_code_hint)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            OutlinedTextField(
                value = customLabelInput,
                onValueChange = { customLabelInput = it },
                label = { Text(stringResource(R.string.share_patient_label_hint)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Button(
                onClick = {
                    if (codeInput.isBlank()) {
                        onSnackbar("Code required")
                        return@Button
                    }
                    isRedeeming = true
                    onRedeemCode(codeInput, customLabelInput) { result ->
                        isRedeeming = false
                        result.fold(
                            onSuccess = { _ ->
                                codeInput = ""
                                customLabelInput = ""
                            },
                            onFailure = { err ->
                                onSnackbar(err.message ?: "Error")
                            }
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isRedeeming
            ) {
                if (isRedeeming) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.share_connect_button))
                }
            }

            if (followedPatients.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider()
                Text(stringResource(R.string.share_followed_patients), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                followedPatients.forEach { patient ->
                    val isSelected = patient.patientUid == activePatientUid
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(patient.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                                Text(
                                    if (isSelected) stringResource(R.string.share_viewing_active) else stringResource(R.string.share_change_patient),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row {
                                if (!isSelected) {
                                    IconButton(onClick = { onSelectActivePatient(patient.patientUid) }) {
                                        Icon(Icons.Default.Check, contentDescription = "Seleccionar paciente")
                                    }
                                }
                                IconButton(onClick = { onRemovePatient(patient.patientUid) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Dejar de seguir", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatTimestamp(timestamp: Long): String {
    return timestampFormatter.format(Instant.ofEpochMilli(timestamp))
}