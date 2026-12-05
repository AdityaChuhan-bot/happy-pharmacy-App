package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.backup.EncryptedBackupResult
import com.example.data.local.SyncStateMetaEntity
import com.example.domain.model.Money
import com.example.ui.MigrationUiState
import com.example.ui.components.AmountText
import com.example.ui.components.KhataCard
import com.example.ui.theme.LocalKhataColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MigrationWizardScreen(
    syncMeta: SyncStateMetaEntity,
    state: MigrationUiState,
    onPreparePreBackup: (passphrase: String, fileName: String, onReady: (Result<EncryptedBackupResult>) -> Unit) -> Unit,
    onSelectLiveRoomSource: () -> Unit,
    onLoadBackupSource: (bytes: ByteArray, passphrase: String, fileName: String) -> Unit,
    onRunPreflight: () -> Unit,
    onStartOrResumeTransfer: (Map<String, String>) -> Unit,
    onConfirmSwitchToShared: () -> Unit,
    onResetWizard: () -> Unit,
    onNotify: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val khata = LocalKhataColors.current

    var showPreBackupDialog by remember { mutableStateOf(false) }
    var preBackupPass by remember { mutableStateOf("") }
    var pendingExportBytes by remember { mutableStateOf<ByteArray?>(null) }

    var showImportSourceDialog by remember { mutableStateOf(false) }
    var importPass by remember { mutableStateOf("") }
    var pendingImportBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pendingImportFileName by remember { mutableStateOf("backup.hpkbak") }

    val duplicateResolutions = remember { mutableStateMapOf<String, String>() }

    val saveSafetyBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val bytes = pendingExportBytes
        pendingExportBytes = null
        if (uri != null && bytes != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            }.onSuccess {
                onNotify("Pre-migration safety backup saved")
            }.onFailure { err ->
                onNotify(err.message ?: "Failed to write safety backup")
            }
        }
    }

    val pickSourceBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.onSuccess { bytes ->
                if (bytes != null) {
                    pendingImportBytes = bytes
                    pendingImportFileName = uri.lastPathSegment?.substringAfterLast('/') ?: "backup.hpkbak"
                    importPass = ""
                    showImportSourceDialog = true
                }
            }.onFailure { err ->
                onNotify(err.message ?: "Unable to read backup file")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Migrate Existing Data", style = MaterialTheme.typography.titleMedium) },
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
            // Step 1: Mandatory Safety Backup & Source Selection
            KhataCard(modifier = Modifier.fillMaxWidth()) {
                Text("Step 1: Safety Backup & Source", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Local phone data is never erased automatically. Save an encrypted .hpkbak safety copy before transferring records to desktop.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            imageVector = if (state.preBackupCompleted) Icons.Default.CheckCircle else Icons.Default.Backup,
                            contentDescription = null,
                            tint = if (state.preBackupCompleted) khata.receivable else MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (state.preBackupCompleted) "Safety backup saved" else "Pre-migration backup required",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    OutlinedButton(
                        onClick = { showPreBackupDialog = true },
                        modifier = Modifier.testTag("btn_migration_pre_backup")
                    ) {
                        Text(if (state.preBackupCompleted) "Save Again" else "Create Backup")
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))
                Text("Migration Source", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !state.useEncryptedBackupSource,
                        onClick = onSelectLiveRoomSource,
                        label = { Text("Live Phone Database") },
                        modifier = Modifier.testTag("chip_source_live_room")
                    )
                    FilterChip(
                        selected = state.useEncryptedBackupSource,
                        onClick = { pickSourceBackupLauncher.launch(arrayOf("*/*")) },
                        label = { Text(state.selectedBackupFileName ?: "Encrypted .hpkbak File") },
                        modifier = Modifier.testTag("chip_source_backup_file")
                    )
                }
            }

            // Step 2: Preflight Duplicate & Integrity Check
            KhataCard(modifier = Modifier.fillMaxWidth()) {
                Text("Step 2: Preflight Duplicate & Balance Check", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Dry-run check verifies exact local account balances and identifies any overlapping customers, transactions, or invoice numbers on desktop before uploading.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    enabled = !state.isBusy && state.preBackupCompleted,
                    onClick = onRunPreflight,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn_run_migration_preflight"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (state.preflight == null) "Run Preflight Check" else "Re-Run Preflight Check")
                }

                state.preflight?.let { pf ->
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(8.dp))
                    MigrationSummaryLine("Local Accounts", "${pf.localTotals.accountCount}")
                    MigrationSummaryLine("Local Transactions", "${pf.localTotals.transactionCount}")
                    MigrationSummaryLine("Local Invoices", "${pf.localTotals.invoiceCount}")
                    MigrationMoneyLine("Local Customer Receivables", pf.localTotals.customerReceivablePaise)
                    MigrationMoneyLine("Local Supplier Payables", pf.localTotals.supplierPayablePaise)

                    if (pf.localIntegrityErrors.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Local balance warnings: ${pf.localIntegrityErrors.joinToString("; ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    val duplicates = pf.preflightResponse.duplicateAccounts + pf.preflightResponse.conflictingAccounts
                    if (duplicates.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("Possible Duplicates on Desktop (${duplicates.size})", style = MaterialTheme.typography.titleSmall)
                        duplicates.forEach { dup ->
                            val choice = duplicateResolutions[dup.localId] ?: "LINK_EXISTING"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(dup.displayLabel, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    Text(dup.reason, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    FilterChip(
                                        selected = choice == "LINK_EXISTING",
                                        onClick = { duplicateResolutions[dup.localId] = "LINK_EXISTING" },
                                        label = { Text("Link", fontSize = 11.sp) }
                                    )
                                    FilterChip(
                                        selected = choice == "KEEP_SEPARATE",
                                        onClick = { duplicateResolutions[dup.localId] = "KEEP_SEPARATE" },
                                        label = { Text("Separate", fontSize = 11.sp) }
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "No conflicting duplicates found on desktop.",
                            style = MaterialTheme.typography.bodySmall,
                            color = khata.receivable
                        )
                    }
                }
            }

            // Step 3: Resumable Chunked Transfer
            if (state.preflight != null || syncMeta.migrationBatchId != null) {
                KhataCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Step 3: Resumable Chunked Transfer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    val doneBatches = state.progress?.completedBatches ?: syncMeta.migrationCompletedBatches
                    val totalBatches = state.progress?.totalBatches ?: syncMeta.migrationTotalBatches
                    if (totalBatches > 0) {
                        LinearProgressIndicator(
                            progress = { doneBatches.toFloat() / totalBatches.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Completed $doneBatches of $totalBatches chunks (idempotent & resumable if Wi-Fi drops)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        enabled = !state.isBusy && state.preflight != null && state.report == null,
                        onClick = { onStartOrResumeTransfer(duplicateResolutions.toMap()) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_start_resume_migration"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (doneBatches > 0 && state.report == null) "Resume Transfer" else "Transfer Data to Desktop")
                    }
                }
            }

            // Step 4: Exact Paise Reconciliation Report & Explicit Switch Confirmation
            state.report?.let { rep ->
                KhataCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (rep.exactBalanceMatch) Icons.Default.CheckCircle else Icons.Default.Warning,
                            contentDescription = null,
                            tint = if (rep.exactBalanceMatch) khata.receivable else MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = if (rep.exactBalanceMatch)
                                "Step 4: Exact Balance Reconciliation Passed"
                            else
                                "Step 4: Reconciliation Variance Detected",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    MigrationSummaryLine("Imported", "${rep.imported.accounts} acct • ${rep.imported.transactions} txn • ${rep.imported.invoices} inv")
                    MigrationSummaryLine("Skipped (Already Present)", "${rep.skipped.accounts} acct • ${rep.skipped.transactions} txn • ${rep.skipped.invoices} inv")
                    MigrationSummaryLine("Conflicts Flagged", "${rep.conflicts.size}")
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    MigrationMoneyLine("Receivables — Local Before", rep.beforeLocalTotals.customerReceivablePaise)
                    MigrationMoneyLine("Receivables — Desktop After", rep.afterDesktopTotals.customerReceivablePaise)
                    Spacer(Modifier.height(4.dp))
                    MigrationMoneyLine("Payables — Local Before", rep.beforeLocalTotals.supplierPayablePaise)
                    MigrationMoneyLine("Payables — Desktop After", rep.afterDesktopTotals.supplierPayablePaise)
                    Spacer(Modifier.height(12.dp))
                    Button(
                        enabled = !state.isBusy && !state.completedSwitch,
                        onClick = onConfirmSwitchToShared,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("btn_confirm_switch_shared_mode"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(if (state.completedSwitch) "Shared Mode Active" else "Verified — Switch to Shared Mode")
                    }
                }
            }

            if (state.isBusy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Communicating with desktop host…", style = MaterialTheme.typography.bodySmall)
                }
            }

            if (!state.error.isNullOrBlank()) {
                KhataCard(modifier = Modifier.fillMaxWidth()) {
                    Text(state.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = onResetWizard) { Text("Reset Migration Progress") }
                }
            }
        }
    }

    if (showPreBackupDialog) {
        AlertDialog(
            onDismissRequest = { showPreBackupDialog = false },
            containerColor = LocalKhataColors.current.elevatedSurface,
            title = { Text("Create Pre-Migration Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter a passphrase (min 6 characters) to encrypt your safety backup file before migrating.")
                    OutlinedTextField(
                        value = preBackupPass,
                        onValueChange = { preBackupPass = it },
                        label = { Text("Backup Passphrase") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = preBackupPass.length >= 6,
                    onClick = {
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                        val fileName = "HappyPharmacy_PreMigration_$stamp.hpkbak"
                        showPreBackupDialog = false
                        onPreparePreBackup(preBackupPass, fileName) { res ->
                            res.onSuccess { exported ->
                                pendingExportBytes = exported.encryptedBytes
                                saveSafetyBackupLauncher.launch(fileName)
                            }
                        }
                        preBackupPass = ""
                    }
                ) { Text("Encrypt & Save") }
            },
            dismissButton = {
                TextButton(onClick = { showPreBackupDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showImportSourceDialog) {
        AlertDialog(
            onDismissRequest = { showImportSourceDialog = false },
            containerColor = LocalKhataColors.current.elevatedSurface,
            title = { Text("Decrypt Backup Source") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter the passphrase for $pendingImportFileName:")
                    OutlinedTextField(
                        value = importPass,
                        onValueChange = { importPass = it },
                        label = { Text("Backup Passphrase") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = importPass.isNotEmpty() && pendingImportBytes != null,
                    onClick = {
                        val bytes = pendingImportBytes ?: return@Button
                        showImportSourceDialog = false
                        onLoadBackupSource(bytes, importPass, pendingImportFileName)
                        pendingImportBytes = null
                        importPass = ""
                    }
                ) { Text("Load Snapshot") }
            },
            dismissButton = {
                TextButton(onClick = { showImportSourceDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MigrationSummaryLine(label: String, value: String) {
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

@Composable
private fun MigrationMoneyLine(label: String, paise: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AmountText(paise = paise, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
