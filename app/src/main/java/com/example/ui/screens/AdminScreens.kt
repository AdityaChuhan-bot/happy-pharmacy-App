package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalPharmacy
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.AuditLogEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.domain.model.Money
import com.example.ui.ReportUiState
import com.example.ui.components.AmountText
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.KhataCard
import com.example.ui.components.ThemeCustomizationCard
import com.example.ui.theme.AppColorPalette
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.LocalKhataColors

@Composable
fun MoreHubScreen(
    settings: BusinessSettingsEntity,
    colorPalette: AppColorPalette = AppColorPalette.NAVY_PLATINUM,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    isDarkTheme: Boolean = false,
    onSelectColorPalette: (AppColorPalette) -> Unit = {},
    onSelectThemeMode: (AppThemeMode) -> Unit = {},
    syncSummarySubtitle: String = "Pair with pharmacy desktop over local Wi-Fi HTTPS",
    onOpenSyncHub: () -> Unit = {},
    onOpenReports: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenAuditLog: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Reports & Settings", style = MaterialTheme.typography.headlineSmall)
        }

        // Pharmacy Profile Banner
        item {
            KhataCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocalPharmacy,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(settings.businessName, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${settings.addressLine1}, ${settings.addressLine2}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "GSTIN ${settings.gstin} • D.L. ${settings.drugLicenceNo}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Theme & Appearance (Palette + Light / Dark / System)
        item {
            ThemeCustomizationCard(
                colorPalette = colorPalette,
                themeMode = themeMode,
                isDarkTheme = isDarkTheme,
                onSelectColorPalette = onSelectColorPalette,
                onSelectThemeMode = onSelectThemeMode
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MoreMenuItem(
                    icon = Icons.Default.Sync,
                    title = "Desktop Shared Sync & Pairing",
                    subtitle = syncSummarySubtitle,
                    onClick = onOpenSyncHub,
                    testTag = "menu_desktop_sync"
                )
                MoreMenuItem(
                    icon = Icons.Default.Assessment,
                    title = "Financial & GST Reports",
                    subtitle = "Receivables, payables, period cashflow & GST totals",
                    onClick = onOpenReports,
                    testTag = "menu_reports"
                )
                MoreMenuItem(
                    icon = Icons.Default.Settings,
                    title = "Business & Invoice Settings",
                    subtitle = "GSTIN, D.L.No., invoice numbering, UPI QR & tax defaults",
                    onClick = onOpenSettings,
                    testTag = "menu_settings"
                )
                MoreMenuItem(
                    icon = Icons.Default.Backup,
                    title = "Encrypted Backup & Restore",
                    subtitle = "AES-256-GCM password-protected backup files & history",
                    onClick = onOpenBackup,
                    testTag = "menu_backup"
                )
                MoreMenuItem(
                    icon = Icons.Default.History,
                    title = "Transaction Audit Log",
                    subtitle = "Immutable history of entries, reversals & settings changes",
                    onClick = onOpenAuditLog,
                    testTag = "menu_audit"
                )
            }
        }
    }
}

@Composable
private fun MoreMenuItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String
) {
    KhataCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        onClick = onClick,
        contentPadding = 14.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinancialReportsScreen(
    reportState: ReportUiState,
    onLoadReport: (daysBack: Int) -> Unit,
    onBack: () -> Unit
) {
    var selectedDays by remember { mutableIntStateOf(30) }
    val khata = LocalKhataColors.current

    LaunchedEffect(selectedDays) {
        onLoadReport(selectedDays)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Financial & GST Report", style = MaterialTheme.typography.titleMedium) },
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7 to "7D", 30 to "30D", 90 to "90D", 365 to "1Y").forEach { (days, label) ->
                        FilterChip(
                            selected = selectedDays == days,
                            onClick = { selectedDays = days },
                            label = { Text(label) }
                        )
                    }
                }
            }

            if (reportState.isLoading) {
                item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else if (reportState.error != null) {
                item {
                    KhataCard(modifier = Modifier.fillMaxWidth()) {
                        Text(reportState.error, color = MaterialTheme.colorScheme.error)
                    }
                }
            } else if (reportState.report != null) {
                val r = reportState.report
                item {
                    KhataCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Overall Khata Position", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        ReportRow("Total Customer Receivables", r.totalCustomerReceivablePaise, khata.receivable)
                        ReportRow("Total Supplier Payables", r.totalSupplierPayablePaise, khata.payable)
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        ReportRow(
                            "Net Position (Receivable - Payable)",
                            r.totalCustomerReceivablePaise - r.totalSupplierPayablePaise,
                            MaterialTheme.colorScheme.primary
                        )
                    }
                }

                item {
                    KhataCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Period Ledger Activity (Last $selectedDays Days)", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        ReportRow("Customer Credit Given", r.periodCustomerCreditPaise)
                        ReportRow("Customer Payments Collected", r.periodCustomerPaymentsPaise, khata.receivable)
                        ReportRow("Supplier Credit Purchases", r.periodSupplierCreditPaise)
                        ReportRow("Supplier Payments Made", r.periodSupplierPaymentsPaise, khata.payable)
                    }
                }

                item {
                    KhataCard(modifier = Modifier.fillMaxWidth()) {
                        Text("GST Billing Summary (${r.periodInvoiceCount} Invoices)", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        ReportRow("Taxable Turnover", r.periodTaxablePaise)
                        ReportRow("Total SGST", r.periodSgstPaise)
                        ReportRow("Total CGST", r.periodCgstPaise)
                        ReportRow("Total Discounts", r.periodDiscountPaise)
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        ReportRow("Grand Billed Total", r.periodInvoiceGrandTotalPaise, MaterialTheme.colorScheme.primary)
                    }
                }

                if (r.topReceivables.isNotEmpty()) {
                    item {
                        KhataCard(modifier = Modifier.fillMaxWidth()) {
                            Text("Top Customer Receivables", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            r.topReceivables.forEach { acc ->
                                ReportRow(acc.name, acc.balancePaise, khata.receivable)
                            }
                        }
                    }
                }

                if (r.topPayables.isNotEmpty()) {
                    item {
                        KhataCard(modifier = Modifier.fillMaxWidth()) {
                            Text("Top Supplier Payables", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            r.topPayables.forEach { acc ->
                                ReportRow(acc.name, acc.balancePaise, khata.payable)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportRow(
    label: String,
    paise: Long,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        AmountText(paise = paise, fontSize = 14.sp, color = valueColor)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditLogScreen(
    logs: List<AuditLogEntity>,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Immutable Audit Log", style = MaterialTheme.typography.titleMedium) },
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (logs.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.History,
                        title = "No Audit Events Yet",
                        subtitle = "Every financial entry, reversal, invoice, settings update, and backup action is automatically logged here."
                    )
                }
            } else {
                items(logs, key = { it.id }) { log ->
                    KhataCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = log.action.name.replace("_", " "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = Money.formatDateTimeDisplay(log.timestampMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(log.summary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
