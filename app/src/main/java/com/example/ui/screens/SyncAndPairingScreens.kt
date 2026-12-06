package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.PendingSyncOpEntity
import com.example.data.local.SyncConflictEntity
import com.example.data.local.SyncStateMetaEntity
import com.example.data.remote.BackupMetadataDto
import com.example.data.remote.ProbedServerCertificate
import com.example.data.remote.SseConnectionState
import com.example.data.security.PairedCredentials
import com.example.data.sync.DiscoveredDesktop
import com.example.data.sync.PairingOutcome
import com.example.domain.model.Money
import com.example.domain.model.SyncMode
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.KhataCard
import com.example.ui.components.QrScannerCameraView
import com.example.ui.theme.LocalKhataColors

/**
 * Calm, compact sync status pill displayed in the Dashboard header.
 * Gives instant visibility into Local Only, Live Sync, Synced, Syncing, Pending, Offline, or Alert states.
 */
@Composable
fun SyncStatusPill(
    syncMeta: SyncStateMetaEntity,
    isPaired: Boolean,
    isSyncing: Boolean,
    pendingCount: Int,
    conflictCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sseState: SseConnectionState = SseConnectionState.DISCONNECTED
) {
    val khata = LocalKhataColors.current
    val (label, tint, bg, icon) = when {
        syncMeta.certificateAlertMessage != null || syncMeta.tokenRevoked ||
            sseState == SseConnectionState.REVOKED || sseState == SseConnectionState.CERT_ERROR ->
            Quad("Re-Pair Needed", MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.errorContainer, Icons.Default.Warning)
        conflictCount > 0 ->
            Quad("$conflictCount Conflict", khata.warning, khata.warning.copy(alpha = 0.14f), Icons.Default.Warning)
        !isPaired || syncMeta.syncMode == SyncMode.LOCAL_ONLY ->
            Quad("Local Only", MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceVariant, Icons.Default.CloudOff)
        syncMeta.syncMode == SyncMode.MIGRATION_IN_PROGRESS ->
            Quad("Migration Paused", khata.warning, khata.warning.copy(alpha = 0.14f), Icons.Default.Upload)
        isSyncing ->
            Quad("Syncing…", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer, Icons.Default.CloudSync)
        pendingCount > 0 ->
            Quad("Pending ($pendingCount)", khata.warning, khata.warning.copy(alpha = 0.14f), Icons.Default.Sync)
        syncMeta.lastError != null ->
            Quad("Offline", MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.errorContainer, Icons.Default.CloudOff)
        sseState == SseConnectionState.LIVE ->
            Quad("Live Sync", khata.receivable, khata.receivableContainer, Icons.Default.CloudDone)
        else ->
            Quad("Synced", khata.receivable, khata.receivableContainer, Icons.Default.CloudDone)
    }

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("dashboard_sync_status_pill"),
        shape = RoundedCornerShape(20.dp),
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DesktopSyncHubScreen(
    syncMeta: SyncStateMetaEntity,
    pairedCredentials: PairedCredentials?,
    visualFingerprint: String?,
    isSyncing: Boolean,
    pendingOps: List<PendingSyncOpEntity>,
    conflicts: List<SyncConflictEntity>,
    desktopBackups: List<BackupMetadataDto>,
    onSyncNow: () -> Unit,
    onOpenPairing: () -> Unit,
    onOpenMigration: () -> Unit,
    onOpenConflicts: () -> Unit,
    onRotateToken: () -> Unit,
    onRefreshDesktopBackups: () -> Unit,
    onTriggerDesktopBackup: () -> Unit,
    onUnpair: () -> Unit,
    onBack: () -> Unit,
    sseState: SseConnectionState = SseConnectionState.DISCONNECTED,
    onActivateSharedNow: () -> Unit = {},
    onFullResync: () -> Unit = {},
    onUpdateDesktopIp: (String) -> Unit = {}
) {
    val khata = LocalKhataColors.current
    var showUnpairConfirm by remember { mutableStateOf(false) }
    var showUpdateIpDialog by remember { mutableStateOf(false) }
    var desktopIpInput by remember(pairedCredentials?.baseUrl) {
        mutableStateOf(pairedCredentials?.baseUrl ?: "https://192.168.1.")
    }

    LaunchedEffect(pairedCredentials != null && syncMeta.syncMode == SyncMode.SHARED_ACTIVE) {
        if (pairedCredentials != null && syncMeta.syncMode == SyncMode.SHARED_ACTIVE) {
            onRefreshDesktopBackups()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Desktop Shared Sync", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Security Alerts Banner (Cert Changed or Token Revoked)
            if (syncMeta.certificateAlertMessage != null || syncMeta.tokenRevoked) {
                item {
                    KhataCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = "Security Alert",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(26.dp)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = if (syncMeta.certificateAlertMessage != null)
                                        "Desktop Security Certificate Changed"
                                    else
                                        "Device Access Revoked on Desktop",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = syncMeta.certificateAlertMessage
                                        ?: "Background sync is paused for safety. Re-pair with desktop to verify its new certificate and resume.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = onOpenPairing,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_repair_security_alert")
                        ) {
                            Text("Re-Pair Desktop Now")
                        }
                    }
                }
            }

            // Connection Status Card
            item {
                KhataCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(
                                    if (pairedCredentials != null) khata.receivableContainer
                                    else MaterialTheme.colorScheme.surfaceVariant
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Computer,
                                contentDescription = null,
                                tint = if (pairedCredentials != null) khata.receivable else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = pairedCredentials?.desktopName ?: "Not Paired to Desktop",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = pairedCredentials?.baseUrl
                                    ?: "Running standalone on phone (Local Only)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(10.dp))

                    SyncMetaRow("Sync Mode", syncMeta.syncMode.name.replace("_", " "))
                    SyncMetaRow(
                        "Live Stream",
                        when {
                            pairedCredentials == null || syncMeta.syncMode != SyncMode.SHARED_ACTIVE -> "Not Active"
                            sseState == SseConnectionState.LIVE -> "Live (SSE Connected)"
                            sseState == SseConnectionState.CONNECTING -> "Connecting…"
                            sseState == SseConnectionState.REVOKED -> "Revoked"
                            sseState == SseConnectionState.CERT_ERROR -> "Certificate Mismatch"
                            else -> "Standby / Reconnecting"
                        }
                    )
                    SyncMetaRow(
                        "Last Synced",
                        if (syncMeta.lastSyncedAtMs > 0L) Money.formatDateTimeDisplay(syncMeta.lastSyncedAtMs) else "Never"
                    )
                    SyncMetaRow("Sync Cursor", "#${syncMeta.lastSyncCursor}")
                    SyncMetaRow("Pending Offline Queue", "${pendingOps.size} operation(s)")
                    SyncMetaRow("Profile Conflicts", "${conflicts.size} unresolved")
                    if (visualFingerprint != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Pinned TLS SHA-256 Fingerprint",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = visualFingerprint,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (!syncMeta.lastError.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Status note: ${syncMeta.lastError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Primary Actions
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (pairedCredentials == null) {
                        Button(
                            onClick = onOpenPairing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("btn_pair_desktop"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Pair with Desktop over Local Wi-Fi")
                        }
                    } else {
                        if (syncMeta.syncMode == SyncMode.LOCAL_ONLY) {
                            Button(
                                enabled = !isSyncing,
                                onClick = onActivateSharedNow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("btn_activate_shared_sync"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Activate Shared Sync & Pull Desktop Data")
                            }
                        }

                        if (syncMeta.syncMode == SyncMode.SHARED_ACTIVE) {
                            Button(
                                enabled = !isSyncing,
                                onClick = onSyncNow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("btn_sync_now"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                if (isSyncing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(if (isSyncing) "Syncing with Desktop…" else "Sync Now")
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    enabled = !isSyncing,
                                    onClick = onFullResync,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                        .testTag("btn_full_resync"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Full Re-Sync", maxLines = 1)
                                }
                                OutlinedButton(
                                    enabled = !isSyncing,
                                    onClick = { showUpdateIpDialog = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(46.dp)
                                        .testTag("btn_update_desktop_ip"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.WifiFind, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Update IP", maxLines = 1)
                                }
                            }
                        }

                        if (conflicts.isNotEmpty()) {
                            Button(
                                onClick = onOpenConflicts,
                                colors = ButtonDefaults.buttonColors(containerColor = khata.warning),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("btn_open_conflicts"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Review & Resolve ${conflicts.size} Conflict(s)")
                            }
                        }

                        OutlinedButton(
                            onClick = onOpenMigration,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("btn_open_migration_wizard"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (syncMeta.syncMode == SyncMode.MIGRATION_IN_PROGRESS)
                                    "Resume Existing-Data Migration"
                                else
                                    "Migrate Existing Android Data to Desktop"
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onOpenPairing,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .testTag("btn_repair_desktop"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Re-Pair", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onRotateToken,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .testTag("btn_rotate_token"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Rotate Key", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { showUnpairConfirm = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .testTag("btn_unpair_desktop"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) {
                                Icon(Icons.Default.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Unpair", maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Pending Queue Section
            if (pendingOps.isNotEmpty()) {
                item {
                    KhataCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Pending Sync Queue (${pendingOps.size})", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        pendingOps.take(8).forEach { op ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${op.entityType.name} • ${op.operation.name}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "${op.status.name} (try ${op.attemptCount})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Desktop Server Backups Visibility
            if (pairedCredentials != null && syncMeta.syncMode == SyncMode.SHARED_ACTIVE) {
                item {
                    KhataCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Desktop Server Backups", style = MaterialTheme.typography.titleSmall)
                            TextButton(onClick = onTriggerDesktopBackup) {
                                Text("Snapshot Now")
                            }
                        }
                        if (desktopBackups.isEmpty()) {
                            Text(
                                text = "No desktop snapshots listed yet. Tap Snapshot Now or manage local encrypted .hpkbak files in Backup & Restore.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            desktopBackups.take(5).forEach { b ->
                                Spacer(Modifier.height(6.dp))
                                Text(b.fileName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "${Money.formatDateTimeDisplay(b.createdAtMs)} • ${b.recordCount} records",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showUnpairConfirm) {
        AlertDialog(
            onDismissRequest = { showUnpairConfirm = false },
            containerColor = LocalKhataColors.current.elevatedSurface,
            title = { Text("Disconnect from Desktop?") },
            text = {
                Text(
                    "Your phone's bearer token will be revoked and removed from Android Keystore. " +
                        "All existing local khata & invoice records stay safely on this phone in Local Only mode."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUnpairConfirm = false
                        onUnpair()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) { Text("Disconnect") }
            },
            dismissButton = {
                TextButton(onClick = { showUnpairConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showUpdateIpDialog) {
        AlertDialog(
            onDismissRequest = { showUpdateIpDialog = false },
            containerColor = LocalKhataColors.current.elevatedSurface,
            title = { Text("Update Desktop Wi-Fi IP") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "If your pharmacy router assigned a new IP address to the Windows PC, enter it below. Your pinned TLS security fingerprint will still be verified automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = desktopIpInput,
                        onValueChange = { desktopIpInput = it },
                        label = { Text("Desktop IP or HTTPS URL") },
                        placeholder = { Text("192.168.1.42 or https://192.168.1.42:8443") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_update_desktop_ip")
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = desktopIpInput.isNotBlank(),
                    onClick = {
                        showUpdateIpDialog = false
                        onUpdateDesktopIp(desktopIpInput.trim())
                    },
                    modifier = Modifier.testTag("btn_confirm_update_desktop_ip")
                ) { Text("Verify & Save") }
            },
            dismissButton = {
                TextButton(onClick = { showUpdateIpDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SyncMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DesktopPairingScreen(
    discoveredDesktops: List<DiscoveredDesktop>,
    isDiscovering: Boolean,
    probedCertificate: ProbedServerCertificate?,
    isBusy: Boolean,
    error: String?,
    justPaired: PairingOutcome.Paired?,
    onDiscoverDesktops: () -> Unit,
    onPairWithQr: (String) -> Unit,
    onProbeCertificate: (String) -> Unit,
    onPairWithManualCode: (baseUrl: String, verifiedPin: String, code: String) -> Unit,
    onGoToMigration: () -> Unit,
    onActivateSharedDirectly: (Long) -> Unit,
    onBack: () -> Unit,
    scanResetKey: Int = 0
) {
    var modeTab by remember { mutableIntStateOf(0) } // 0 = QR Scan, 1 = Manual Code + Fingerprint
    var manualUrl by remember { mutableStateOf("https://192.168.1.") }
    var manualCode by remember { mutableStateOf("") }
    var fingerprintConfirmed by remember(probedCertificate) { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onDiscoverDesktops()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pair with Pharmacy Desktop", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (justPaired != null) {
                KhataCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = "Paired",
                            tint = LocalKhataColors.current.receivable,
                            modifier = Modifier.size(30.dp)
                        )
                        Column {
                            Text("Paired Successfully", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "Connected to ${justPaired.credentials.desktopName} over pinned local HTTPS.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = onGoToMigration,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("btn_post_pair_migrate"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Migrate Existing Android Data (Recommended)")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onActivateSharedDirectly(justPaired.recommendedSinceCursor) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_post_pair_activate_direct"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Start Syncing Now (Pull Desktop Records)")
                    }
                }
                return@Column
            }

            // Mode switcher chips
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = modeTab == 0,
                    onClick = { modeTab = 0 },
                    label = { Text("Scan Desktop QR") },
                    modifier = Modifier.testTag("tab_pair_qr")
                )
                FilterChip(
                    selected = modeTab == 1,
                    onClick = { modeTab = 1 },
                    label = { Text("Manual Code & Fingerprint") },
                    modifier = Modifier.testTag("tab_pair_manual")
                )
            }

            if (modeTab == 0) {
                QrScannerCameraView(
                    onQrDecoded = { raw ->
                        if (!isBusy) onPairWithQr(raw)
                    },
                    scanResetKey = scanResetKey
                )
                KhataCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("How QR Pairing Works", style = MaterialTheme.typography.titleSmall)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Open Happy Pharmacy Desktop -> Settings -> Pair Android Device. The QR code carries the desktop's local HTTPS address, 3-minute single-use pairing code, and pinned SHA-256 certificate hash.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                // mDNS Auto-Discovery Card
                KhataCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.WifiFind, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Desktops on Local Wi-Fi", style = MaterialTheme.typography.titleSmall)
                        }
                        TextButton(onClick = onDiscoverDesktops, enabled = !isDiscovering) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isDiscovering) "Scanning…" else "Scan")
                        }
                    }
                    if (discoveredDesktops.isEmpty()) {
                        Text(
                            text = if (isDiscovering) "Searching _happypharmacy._tcp. on pharmacy Wi-Fi…"
                            else "No desktops found via mDNS yet. You can enter the desktop's local HTTPS address manually below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Spacer(Modifier.height(6.dp))
                        discoveredDesktops.forEach { d ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { manualUrl = d.baseUrl }
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(d.serviceName, style = MaterialTheme.typography.titleSmall)
                                    Text(d.baseUrl, style = MaterialTheme.typography.bodySmall)
                                }
                                Text("Select", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                }

                // Step 1: Enter Local HTTPS URL & Probe Certificate
                KhataCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Step 1: Verify Desktop TLS Certificate", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = manualUrl,
                        onValueChange = { manualUrl = it },
                        label = { Text("Desktop Local IP or HTTPS URL") },
                        placeholder = { Text("192.168.1.42 or https://192.168.1.42:8443") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_manual_desktop_url")
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        enabled = !isBusy && manualUrl.isNotBlank(),
                        onClick = { onProbeCertificate(manualUrl.trim()) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_inspect_desktop_cert"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Inspect Desktop Security Fingerprint")
                    }
                }

                // Step 2: Explicit Operator Visual Fingerprint Confirmation + 6-Digit Code
                if (probedCertificate != null) {
                    KhataCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Step 2: Confirm Fingerprint & Enter Code", style = MaterialTheme.typography.titleSmall)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Compare this SHA-256 fingerprint character-for-character with the fingerprint displayed on the Happy Pharmacy desktop screen:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                                .padding(12.dp)
                        ) {
                            Text(
                                text = probedCertificate.visualFingerprintHex,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    letterSpacing = 0.8.sp
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { fingerprintConfirmed = !fingerprintConfirmed },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = fingerprintConfirmed,
                                onCheckedChange = { fingerprintConfirmed = it },
                                modifier = Modifier.testTag("checkbox_confirm_fingerprint")
                            )
                            Text(
                                text = "Fingerprint Matches Desktop Screen",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = manualCode,
                            onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) manualCode = it },
                            label = { Text("6-Digit Desktop Pairing Code") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            enabled = fingerprintConfirmed,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_manual_pairing_code")
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            enabled = !isBusy && fingerprintConfirmed && manualCode.length == 6,
                            onClick = {
                                onPairWithManualCode(
                                    manualUrl.trim(),
                                    probedCertificate.spkiPinSha256,
                                    manualCode
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("btn_confirm_manual_pair"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Pin Certificate & Pair Device")
                        }
                    }
                }
            }

            if (isBusy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Connecting over pinned local HTTPS…", style = MaterialTheme.typography.bodySmall)
                }
            }

            if (!error.isNullOrBlank()) {
                KhataCard(modifier = Modifier.fillMaxWidth()) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncConflictsScreen(
    conflicts: List<SyncConflictEntity>,
    onKeepServer: (String) -> Unit,
    onKeepLocal: (String) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sync Conflicts (${conflicts.size})", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (conflicts.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.CheckCircle,
                        title = "No Sync Conflicts",
                        subtitle = "All customer profiles, supplier profiles, and settings match the desktop database cleanly."
                    )
                }
            } else {
                items(conflicts, key = { it.conflictId }) { c ->
                    KhataCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "${c.entityType.name}: ${c.entityLabel.ifBlank { c.entityId }}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Phone edited v${c.localVersion}, but desktop is already at v${c.serverVersion}. Both versions are preserved below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("This Phone's Changes:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(
                            text = c.localPayloadJson,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                .padding(8.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("Desktop Version (Authoritative):", style = MaterialTheme.typography.labelMedium, color = LocalKhataColors.current.receivable)
                        Text(
                            text = c.serverPayloadJson,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(LocalKhataColors.current.receivableContainer.copy(alpha = 0.5f))
                                .padding(8.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onKeepServer(c.conflictId) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("btn_conflict_keep_server_${c.conflictId}"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Keep Desktop")
                            }
                            OutlinedButton(
                                onClick = { onKeepLocal(c.conflictId) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("btn_conflict_keep_local_${c.conflictId}"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Keep Phone")
                            }
                        }
                    }
                }
            }
        }
    }
}
