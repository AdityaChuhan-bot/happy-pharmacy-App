package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.backup.EncryptedBackupResult
import com.example.data.local.BackupHistoryEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.domain.model.BackupType
import com.example.domain.model.Money
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.KhataCard
import com.example.ui.components.ThemeCustomizationCard
import com.example.ui.theme.AppColorPalette
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.LocalKhataColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BusinessSettingsScreen(
    settings: BusinessSettingsEntity,
    onSave: (BusinessSettingsEntity) -> Unit,
    onBack: () -> Unit,
    colorPalette: AppColorPalette = AppColorPalette.NAVY_PLATINUM,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    isDarkTheme: Boolean = false,
    onSelectColorPalette: (AppColorPalette) -> Unit = {},
    onSelectThemeMode: (AppThemeMode) -> Unit = {}
) {
    var businessName by remember(settings) { mutableStateOf(settings.businessName) }
    var address1 by remember(settings) { mutableStateOf(settings.addressLine1) }
    var address2 by remember(settings) { mutableStateOf(settings.addressLine2) }
    var phone by remember(settings) { mutableStateOf(settings.phone) }
    var gstin by remember(settings) { mutableStateOf(settings.gstin) }
    var dlNo by remember(settings) { mutableStateOf(settings.drugLicenceNo) }
    var prefix by remember(settings) { mutableStateOf(settings.invoicePrefix) }
    var nextSeq by remember(settings) { mutableStateOf(settings.nextInvoiceSequence.toString()) }
    var sgstText by remember(settings) { mutableStateOf(Money.formatBpsCompact(settings.defaultSgstBps)) }
    var cgstText by remember(settings) { mutableStateOf(Money.formatBpsCompact(settings.defaultCgstBps)) }
    var upiId by remember(settings) { mutableStateOf(settings.upiId) }
    var upiPayee by remember(settings) { mutableStateOf(settings.upiPayeeName) }
    var showQr by remember(settings) { mutableStateOf(settings.showPaymentQr) }
    var dynamicQr by remember(settings) { mutableStateOf(settings.dynamicQrAmount) }
    var terms by remember(settings) { mutableStateOf(settings.termsText) }
    var greeting by remember(settings) { mutableStateOf(settings.footerGreeting) }
    var error by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Business & Invoice Settings", style = MaterialTheme.typography.titleMedium) },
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ThemeCustomizationCard(
                colorPalette = colorPalette,
                themeMode = themeMode,
                isDarkTheme = isDarkTheme,
                onSelectColorPalette = onSelectColorPalette,
                onSelectThemeMode = onSelectThemeMode
            )

            KhataCard(modifier = Modifier.fillMaxWidth()) {
                Text("Pharmacy Profile (Printed on Invoices)", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = businessName,
                    onValueChange = { businessName = it; error = null },
                    label = { Text("Business Name *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("settings_business_name")
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = address1,
                    onValueChange = { address1 = it },
                    label = { Text("Address Line 1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = address2,
                    onValueChange = { address2 = it },
                    label = { Text("Address Line 2") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone Number(s)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = gstin,
                    onValueChange = { gstin = it },
                    label = { Text("GSTIN") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = dlNo,
                    onValueChange = { dlNo = it },
                    label = { Text("Drug Licence No. (D.L.No.)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            KhataCard(modifier = Modifier.fillMaxWidth()) {
                Text("Invoice Sequence & Default GST", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = prefix,
                        onValueChange = { prefix = it },
                        label = { Text("Prefix") },
                        singleLine = true,
                        modifier = Modifier.weight(0.7f)
                    )
                    OutlinedTextField(
                        value = nextSeq,
                        onValueChange = { if (it.all(Char::isDigit)) nextSeq = it },
                        label = { Text("Next Invoice #") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1.3f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sgstText,
                        onValueChange = { sgstText = it },
                        label = { Text("Default SGST %") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cgstText,
                        onValueChange = { cgstText = it },
                        label = { Text("Default CGST %") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            KhataCard(modifier = Modifier.fillMaxWidth()) {
                Text("Scan & Pay UPI QR Settings", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = upiId,
                    onValueChange = { upiId = it },
                    label = { Text("UPI ID (e.g. 8595323537@upi)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = upiPayee,
                    onValueChange = { upiPayee = it },
                    label = { Text("UPI Payee Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Show Scan & Pay QR on Invoice", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = showQr, onCheckedChange = { showQr = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pre-fill Invoice Grand Total in QR", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = dynamicQr, onCheckedChange = { dynamicQr = it }, enabled = showQr)
                }
            }

            KhataCard(modifier = Modifier.fillMaxWidth()) {
                Text("Terms & Footer", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = terms,
                    onValueChange = { terms = it },
                    label = { Text("Terms & Conditions (up to 4 lines)") },
                    minLines = 4,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = greeting,
                    onValueChange = { greeting = it },
                    label = { Text("Invoice Greeting") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (error != null) {
                Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            Button(
                onClick = {
                    val seq = nextSeq.toLongOrNull()
                    val sgst = Money.parsePercentToBps(sgstText)
                    val cgst = Money.parsePercentToBps(cgstText)
                    when {
                        businessName.trim().isEmpty() -> error = "Business name is required"
                        seq == null || seq <= 0L -> error = "Next invoice number must be positive"
                        sgst == null || cgst == null -> error = "Enter valid default GST percentages"
                        else -> onSave(
                            settings.copy(
                                businessName = businessName.trim(),
                                addressLine1 = address1.trim(),
                                addressLine2 = address2.trim(),
                                phone = phone.trim(),
                                gstin = gstin.trim(),
                                drugLicenceNo = dlNo.trim(),
                                invoicePrefix = prefix.trim(),
                                nextInvoiceSequence = seq,
                                defaultSgstBps = sgst,
                                defaultCgstBps = cgst,
                                upiId = upiId.trim(),
                                upiPayeeName = upiPayee.trim(),
                                showPaymentQr = showQr,
                                dynamicQrAmount = dynamicQr,
                                termsText = terms.trim(),
                                footerGreeting = greeting.trim()
                            )
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("save_settings_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Save Business Settings")
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupRestoreScreen(
    history: List<BackupHistoryEntity>,
    onPrepareEncryptedExport: (passphrase: String, fileName: String, onReady: (Result<EncryptedBackupResult>) -> Unit) -> Unit,
    onRestoreEncryptedBytes: (bytes: ByteArray, passphrase: String, fileName: String, onDone: (Result<Int>) -> Unit) -> Unit,
    onNotify: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var showExportDialog by remember { mutableStateOf(false) }
    var pendingExportBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val bytes = pendingExportBytes
        pendingExportBytes = null
        if (uri != null && bytes != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(bytes)
                } ?: error("Unable to open destination file")
            }.onSuccess {
                onNotify("Encrypted backup saved safely (${bytes.size / 1024 + 1} KB)")
            }.onFailure { err ->
                onNotify("Failed writing backup: ${err.message}")
            }
        }
    }

    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingRestoreUri = uri
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Encrypted Backup & Restore", style = MaterialTheme.typography.titleMedium) },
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
            item {
                KhataCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text("AES-256-GCM Encrypted Backups", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Local SQLite database • Zero cloud credentials stored in app",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Backups encrypt all customer & supplier ledgers, GST invoices, staff accounts, business settings, and audit logs using your chosen passphrase (PBKDF2-SHA256 + SHA-256 integrity verification).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { showExportDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_export_backup"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export")
                        }
                        OutlinedButton(
                            onClick = { openBackupLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_restore_backup"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Restore")
                        }
                    }
                }
            }

            item {
                Text("Backup & Restore History", style = MaterialTheme.typography.titleMedium)
            }

            if (history.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.Security,
                        title = "No Backups Recorded Yet",
                        subtitle = "Create a manual encrypted backup regularly and store it in Google Drive or safe device storage."
                    )
                }
            } else {
                items(history, key = { it.id }) { entry ->
                    KhataCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (entry.type == BackupType.EXPORT) "ENCRYPTED EXPORT" else "VERIFIED RESTORE",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (entry.type == BackupType.EXPORT) MaterialTheme.colorScheme.primary else LocalKhataColors.current.receivable,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = Money.formatDateTimeDisplay(entry.timestampMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(entry.fileName, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${entry.recordCount} records • SHA256 ${entry.checksumSha256.take(12)}…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showExportDialog) {
        var passphrase by remember { mutableStateOf("") }
        var confirmPass by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            containerColor = LocalKhataColors.current.elevatedSurface,
            title = { Text("Encrypt Backup File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Choose a strong passphrase (min 6 characters). You will need this exact passphrase to restore this backup.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it; err = null },
                        label = { Text("Backup Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("backup_passphrase_input")
                    )
                    OutlinedTextField(
                        value = confirmPass,
                        onValueChange = { confirmPass = it; err = null },
                        label = { Text("Confirm Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (err != null) Text(err!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    when {
                        passphrase.length < 6 -> err = "Passphrase must be at least 6 characters"
                        passphrase != confirmPass -> err = "Passphrases do not match"
                        else -> {
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                            val fileName = "HappyPharmacy_Khata_$stamp.hpkbak"
                            onPrepareEncryptedExport(passphrase, fileName) { res ->
                                res.onSuccess { encrypted ->
                                    showExportDialog = false
                                    pendingExportBytes = encrypted.encryptedBytes
                                    createBackupLauncher.launch(fileName)
                                }.onFailure { e ->
                                    err = e.message ?: "Encryption failed"
                                }
                            }
                        }
                    }
                }) { Text("Create Encrypted File") }
            },
            dismissButton = { TextButton(onClick = { showExportDialog = false }) { Text("Cancel") } }
        )
    }

    val restoreUri = pendingRestoreUri
    if (restoreUri != null) {
        var passphrase by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            containerColor = LocalKhataColors.current.elevatedSurface,
            title = { Text("Restore Encrypted Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Restoring will replace current local database records after verifying decryption and SHA-256 integrity.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it; err = null },
                        label = { Text("Backup Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (err != null) Text(err!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (passphrase.isEmpty()) {
                        err = "Enter backup passphrase"
                        return@Button
                    }
                    val bytes = runCatching {
                        context.contentResolver.openInputStream(restoreUri)?.use { it.readBytes() }
                    }.getOrNull()
                    if (bytes == null || bytes.isEmpty()) {
                        err = "Unable to read selected backup file"
                        return@Button
                    }
                    val fileName = restoreUri.lastPathSegment?.substringAfterLast('/') ?: "backup.hpkbak"
                    onRestoreEncryptedBytes(bytes, passphrase, fileName) { res ->
                        res.onSuccess {
                            pendingRestoreUri = null
                        }.onFailure { e ->
                            err = e.message ?: "Incorrect passphrase or invalid backup"
                        }
                    }
                }) { Text("Verify & Restore") }
            },
            dismissButton = { TextButton(onClick = { pendingRestoreUri = null }) { Text("Cancel") } }
        )
    }
}
