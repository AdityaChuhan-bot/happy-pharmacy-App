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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.AccountEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.data.local.InvoiceWithItems
import com.example.data.local.TransactionWithAccount
import com.example.domain.model.AccountCategory
import com.example.domain.model.Money
import com.example.domain.model.TransactionType
import com.example.ui.components.AmountText
import com.example.ui.components.KhataCard
import com.example.ui.components.KhataSearchBar
import com.example.ui.theme.LocalKhataColors

@Composable
fun DashboardScreen(
    settings: BusinessSettingsEntity,
    totalReceivablesPaise: Long,
    totalPayablesPaise: Long,
    todayTransactions: List<TransactionWithAccount>,
    recentCustomerActivity: List<TransactionWithAccount>,
    recentSupplierActivity: List<TransactionWithAccount>,
    allAccounts: List<AccountEntity>,
    invoices: List<InvoiceWithItems>,
    onOpenAccount: (String) -> Unit,
    onOpenCustomers: () -> Unit,
    onOpenSuppliers: () -> Unit,
    onNewInvoice: () -> Unit,
    onOpenInvoice: (String) -> Unit,
    isDarkTheme: Boolean = false,
    onToggleTheme: () -> Unit = {},
    syncStatusPill: (@Composable () -> Unit)? = null
) {
    var searchQuery by remember { mutableStateOf("") }
    val khata = LocalKhataColors.current

    val todayCollected = remember(todayTransactions) {
        todayTransactions
            .filter { it.transaction.type == TransactionType.CUSTOMER_PAYMENT }
            .sumOf { it.transaction.amountPaise }
    }
    val todayCreditGiven = remember(todayTransactions) {
        todayTransactions
            .filter { it.transaction.type == TransactionType.CUSTOMER_CREDIT }
            .sumOf { it.transaction.amountPaise }
    }
    val todaySupplierPaid = remember(todayTransactions) {
        todayTransactions
            .filter { it.transaction.type == TransactionType.SUPPLIER_PAYMENT }
            .sumOf { it.transaction.amountPaise }
    }

    val searchMatchesAccounts = remember(searchQuery, allAccounts) {
        val q = searchQuery.trim()
        if (q.isEmpty()) emptyList()
        else allAccounts.filter {
            it.name.contains(q, ignoreCase = true) || it.phone.contains(q, ignoreCase = true)
        }.take(6)
    }
    val searchMatchesInvoices = remember(searchQuery, invoices) {
        val q = searchQuery.trim()
        if (q.isEmpty()) emptyList()
        else invoices.filter {
            it.invoice.invoiceNumber.contains(q, ignoreCase = true) ||
                it.invoice.patientName.contains(q, ignoreCase = true)
        }.take(5)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = settings.businessName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "GSTIN ${settings.gstin}  •  ${settings.addressLine2}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (syncStatusPill != null) {
                    Spacer(Modifier.width(8.dp))
                    syncStatusPill()
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, khata.hairline)
                ) {
                    IconButton(
                        onClick = onToggleTheme,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("theme_toggle_button")
                    ) {
                        Icon(
                            imageVector = if (isDarkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                            contentDescription = stringResource(
                                if (isDarkTheme) R.string.cd_switch_to_light_mode else R.string.cd_switch_to_dark_mode
                            ),
                            tint = if (isDarkTheme) khata.warning else MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Global Search Bar
        item {
            KhataSearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = "Search customers, suppliers, phone, or invoice #",
                testTag = "dashboard_search_input"
            )
        }

        if (searchQuery.isNotBlank()) {
            item {
                KhataCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Search Results",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    if (searchMatchesAccounts.isEmpty() && searchMatchesInvoices.isEmpty()) {
                        Text(
                            text = "No matching accounts or invoices found.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        searchMatchesAccounts.forEach { acc ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onOpenAccount(acc.id) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(acc.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${if (acc.category == AccountCategory.CUSTOMER) "Customer" else "Supplier"} • ${acc.phone.ifBlank { "No phone" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                AmountText(
                                    paise = acc.balancePaise,
                                    fontSize = 14.sp,
                                    color = if (acc.category == AccountCategory.CUSTOMER) khata.receivable else khata.payable
                                )
                            }
                        }
                        searchMatchesInvoices.forEach { inv ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onOpenInvoice(inv.invoice.id) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "Invoice ${inv.invoice.invoiceNumber}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        "${inv.invoice.patientName} • ${Money.formatDateDdMmYyyy(inv.invoice.invoiceDateMs)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                AmountText(paise = inv.invoice.grandTotalPaise, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
        }

        // Primary KPI Cards: Customer Receivables & Supplier Payables
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                KpiSummaryCard(
                    title = "Customer Receivables",
                    subtitle = "To Collect",
                    amountPaise = totalReceivablesPaise,
                    accentColor = khata.receivable,
                    accentBg = khata.receivableContainer,
                    icon = Icons.Default.ArrowDownward,
                    onClick = onOpenCustomers,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("kpi_customer_receivables")
                )
                KpiSummaryCard(
                    title = "Supplier Payables",
                    subtitle = "To Pay",
                    amountPaise = totalPayablesPaise,
                    accentColor = khata.payable,
                    accentBg = khata.payableContainer,
                    icon = Icons.Default.ArrowUpward,
                    onClick = onOpenSuppliers,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("kpi_supplier_payables")
                )
            }
        }

        // Quick Actions Grid
        item {
            KhataCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                Text(
                    text = "Quick Actions",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickActionTile(
                        icon = Icons.AutoMirrored.Filled.ReceiptLong,
                        label = "New Bill",
                        tint = MaterialTheme.colorScheme.primary,
                        bg = MaterialTheme.colorScheme.primaryContainer,
                        onClick = onNewInvoice,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_action_new_invoice")
                    )
                    QuickActionTile(
                        icon = Icons.Default.People,
                        label = "Customers",
                        tint = khata.receivable,
                        bg = khata.receivableContainer,
                        onClick = onOpenCustomers,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_action_customers")
                    )
                    QuickActionTile(
                        icon = Icons.Default.Storefront,
                        label = "Suppliers",
                        tint = khata.payable,
                        bg = khata.payableContainer,
                        onClick = onOpenSuppliers,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_action_suppliers")
                    )
                }
            }
        }

        // Today's Activity Summary
        item {
            KhataCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Today's Ledger Flow",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "${todayTransactions.size} entries",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TodayMetricPill("Collected", todayCollected, khata.receivable, Modifier.weight(1f))
                    TodayMetricPill("Credit Given", todayCreditGiven, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    TodayMetricPill("Paid Supp.", todaySupplierPaid, khata.payable, Modifier.weight(1f))
                }
            }
        }

        // Recent Customer Activity
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recent Customer Activity", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onOpenCustomers) { Text("View All") }
            }
        }

        if (recentCustomerActivity.isEmpty()) {
            item {
                KhataCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                    Text(
                        text = "No customer transactions yet. Open Customers to add your first khata entry.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(recentCustomerActivity.take(5), key = { it.transaction.id }) { item ->
                ActivityRowCard(item = item, onClick = { onOpenAccount(item.transaction.accountId) })
            }
        }

        // Recent Supplier Activity
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recent Supplier Activity", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onOpenSuppliers) { Text("View All") }
            }
        }

        if (recentSupplierActivity.isEmpty()) {
            item {
                KhataCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                    Text(
                        text = "No supplier transactions yet. Open Suppliers to track distributor payables.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(recentSupplierActivity.take(5), key = { it.transaction.id }) { item ->
                ActivityRowCard(item = item, onClick = { onOpenAccount(item.transaction.accountId) })
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun KpiSummaryCard(
    title: String,
    subtitle: String,
    amountPaise: Long,
    accentColor: Color,
    accentBg: Color,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    KhataCard(
        modifier = modifier,
        onClick = onClick,
        contentPadding = 14.dp
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(accentBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(16.dp))
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = accentColor,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(10.dp))
        AmountText(
            paise = amountPaise,
            fontSize = 19.sp,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    tint: Color,
    bg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .minimumInteractiveComponentSize(),
        shape = RoundedCornerShape(14.dp),
        color = bg.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, LocalKhataColors.current.hairline)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TodayMetricPill(
    label: String,
    paise: Long,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        AmountText(paise = paise, fontSize = 13.sp, color = accent)
    }
}

@Composable
private fun ActivityRowCard(
    item: TransactionWithAccount,
    onClick: () -> Unit
) {
    val khata = LocalKhataColors.current
    val tx = item.transaction
    val (label, color) = when (tx.type) {
        TransactionType.CUSTOMER_CREDIT -> "Credit Given" to MaterialTheme.colorScheme.primary
        TransactionType.CUSTOMER_PAYMENT -> "Payment Received" to khata.success
        TransactionType.SUPPLIER_CREDIT -> "Credit Purchase" to khata.danger
        TransactionType.SUPPLIER_PAYMENT -> "Paid Supplier" to khata.danger
        TransactionType.REVERSAL -> "Reversal Entry" to khata.warning
    }

    KhataCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        contentPadding = 12.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (tx.invoiceId != null) Icons.Default.Description else Icons.Default.AccountBalanceWallet,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.accountName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$label • ${tx.paymentMethod.label} • ${Money.formatShortDate(tx.transactionDateMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                AmountText(paise = tx.amountPaise, fontSize = 14.sp, color = color)
                if (tx.isReversed) {
                    Text(
                        text = "REVERSED",
                        style = MaterialTheme.typography.labelSmall,
                        color = khata.warning
                    )
                }
            }
        }
    }
}
