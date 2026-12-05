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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.AccountEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.data.local.LedgerTransactionEntity
import com.example.domain.billing.InvoicePdfRenderer
import com.example.domain.model.AccountCategory
import com.example.domain.model.CommunicationTemplate
import com.example.domain.model.Money
import com.example.domain.model.PaymentMethod
import com.example.domain.model.TransactionType
import com.example.ui.components.AmountText
import com.example.ui.components.BalanceStatusPill
import com.example.ui.components.CommunicationTemplateSheet
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.KhataCard
import com.example.ui.components.KhataSearchBar
import com.example.ui.theme.LocalKhataColors
import java.util.UUID

private enum class AccountFilter(val label: String) {
    ALL("All"),
    DUE("Outstanding"),
    SETTLED("Settled")
}

@Composable
fun AccountListScreen(
    category: AccountCategory,
    accounts: List<AccountEntity>,
    totalOutstandingPaise: Long,
    onOpenAccount: (String) -> Unit,
    onCreateAccount: (name: String, phone: String, address: String, gstin: String, notes: String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(AccountFilter.ALL) }
    var showAddDialog by remember { mutableStateOf(false) }

    val isCustomer = category == AccountCategory.CUSTOMER
    val khata = LocalKhataColors.current
    val accent = if (isCustomer) khata.receivable else khata.payable
    val title = if (isCustomer) "Customer Accounts" else "Supplier Accounts"
    val entityLabel = if (isCustomer) "Customer" else "Supplier"

    val filtered = remember(accounts, search, filter) {
        accounts.filter { acc ->
            val matchesQuery = search.isBlank() ||
                acc.name.contains(search.trim(), ignoreCase = true) ||
                acc.phone.contains(search.trim(), ignoreCase = true)
            val matchesFilter = when (filter) {
                AccountFilter.ALL -> true
                AccountFilter.DUE -> acc.balancePaise > 0L
                AccountFilter.SETTLED -> acc.balancePaise == 0L
            }
            matchesQuery && matchesFilter
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(text = title, style = MaterialTheme.typography.headlineSmall)
                    KhataCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = if (isCustomer) "Total Receivable" else "Total Payable",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(4.dp))
                                AmountText(
                                    paise = totalOutstandingPaise,
                                    fontSize = 24.sp,
                                    color = accent,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${accounts.size}",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${entityLabel}s",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    KhataSearchBar(
                        query = search,
                        onQueryChange = { search = it },
                        placeholder = "Search $entityLabel by name or phone",
                        testTag = "search_${category.name.lowercase()}"
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AccountFilter.entries.forEach { f ->
                            FilterChip(
                                selected = filter == f,
                                onClick = { filter = f },
                                label = { Text(f.label) }
                            )
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = if (isCustomer) Icons.Default.People else Icons.Default.Storefront,
                        title = if (accounts.isEmpty()) "No ${entityLabel}s Yet" else "No Matches",
                        subtitle = if (accounts.isEmpty()) {
                            "Add your first $entityLabel to start tracking credits, partial payments, and statements."
                        } else {
                            "Try clearing your search or filter."
                        },
                        actionLabel = if (accounts.isEmpty()) "Add $entityLabel" else null,
                        onAction = if (accounts.isEmpty()) { { showAddDialog = true } } else null
                    )
                }
            } else {
                items(filtered, key = { it.id }) { account ->
                    KhataCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("account_card_${account.id}"),
                        onClick = { onOpenAccount(account.id) },
                        contentPadding = 14.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = account.name.take(2).uppercase(),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = account.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = account.phone.ifBlank { account.address.ifBlank { "No phone" } },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                AmountText(
                                    paise = kotlin.math.abs(account.balancePaise),
                                    fontSize = 15.sp,
                                    color = if (account.balancePaise > 0L) accent else MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.height(4.dp))
                                BalanceStatusPill(category = category, balancePaise = account.balancePaise)
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(18.dp)
                .testTag("fab_add_${category.name.lowercase()}"),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(Icons.Default.Add, contentDescription = "Add $entityLabel")
        }
    }

    if (showAddDialog) {
        AccountEditorDialog(
            title = "New $entityLabel Account",
            isSupplier = !isCustomer,
            initial = null,
            onDismiss = { showAddDialog = false },
            onSave = { name, phone, address, gstin, notes ->
                onCreateAccount(name, phone, address, gstin, notes)
                showAddDialog = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountDetailScreen(
    account: AccountEntity?,
    transactions: List<LedgerTransactionEntity>,
    settings: BusinessSettingsEntity,
    onBack: () -> Unit,
    onUpdateAccount: (name: String, phone: String, address: String, gstin: String, notes: String) -> Unit,
    onPostTransaction: (
        type: TransactionType,
        amountPaise: Long,
        paymentMethod: PaymentMethod,
        description: String,
        idempotencyKey: String,
        onDone: (LedgerTransactionEntity?) -> Unit
    ) -> Unit,
    onReverseTransaction: (
        txnId: String,
        reason: String,
        correctedAmountPaise: Long?,
        correctedDesc: String?,
        onDone: () -> Unit
    ) -> Unit
) {
    val context = LocalContext.current
    val khata = LocalKhataColors.current

    var showEditAccount by remember { mutableStateOf(false) }
    var pendingTxnType by remember { mutableStateOf<TransactionType?>(null) }
    var reversingTxn by remember { mutableStateOf<LedgerTransactionEntity?>(null) }
    var communicationState by remember {
        mutableStateOf<Pair<CommunicationTemplate, LedgerTransactionEntity?>?>(null)
    }

    if (account == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Account not found")
        }
        return
    }

    val isCustomer = account.category == AccountCategory.CUSTOMER
    val accent = if (isCustomer) khata.receivable else khata.payable

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = account.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${if (isCustomer) "Customer" else "Supplier"} • ${account.phone.ifBlank { "No phone" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showEditAccount = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("edit_account_button")
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit account")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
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
            // Balance & Action Hero Card
            item {
                KhataCard(modifier = Modifier.fillMaxWidth(), contentPadding = 18.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = if (isCustomer) "Outstanding Receivable" else "Outstanding Payable",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            AmountText(
                                paise = kotlin.math.abs(account.balancePaise),
                                fontSize = 28.sp,
                                color = if (account.balancePaise > 0L) accent else MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("account_balance_amount")
                            )
                        }
                        BalanceStatusPill(category = account.category, balancePaise = account.balancePaise)
                    }

                    if (account.address.isNotBlank() || account.gstin.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        if (account.address.isNotBlank()) {
                            Text(
                                text = account.address,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (account.gstin.isNotBlank()) {
                            Text(
                                text = "GSTIN: ${account.gstin}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // Primary Financial Action Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                pendingTxnType = if (isCustomer) {
                                    TransactionType.CUSTOMER_CREDIT
                                } else {
                                    TransactionType.SUPPLIER_CREDIT
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_add_credit"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isCustomer) MaterialTheme.colorScheme.primary else khata.danger,
                                contentColor = if (isCustomer) MaterialTheme.colorScheme.onPrimary else khata.onDanger
                            )
                        ) {
                            Text(if (isCustomer) "Give Credit" else "Credit Purchase")
                        }
                        Button(
                            onClick = {
                                pendingTxnType = if (isCustomer) {
                                    TransactionType.CUSTOMER_PAYMENT
                                } else {
                                    TransactionType.SUPPLIER_PAYMENT
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_add_payment"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isCustomer) khata.success else MaterialTheme.colorScheme.primary,
                                contentColor = if (isCustomer) khata.onSuccess else MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Text(if (isCustomer) "Receive Payment" else "Pay Supplier")
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Communication & Statement Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val defaultTpl = if (isCustomer) {
                                    CommunicationTemplate.OUTSTANDING_REMINDER
                                } else {
                                    CommunicationTemplate.SUPPLIER_PAYMENT_CONFIRM
                                }
                                communicationState = defaultTpl to transactions.firstOrNull()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("btn_whatsapp_sms_reminder"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isCustomer) "Remind / SMS" else "Confirm / SMS", maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = {
                                val pdf = InvoicePdfRenderer.renderAccountStatementPdf(
                                    context, account, transactions, settings
                                )
                                InvoicePdfRenderer.sharePdf(context, pdf, "${account.name} Statement")
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("btn_statement_pdf"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = "Share Statement PDF", modifier = Modifier.size(18.dp))
                        }

                        OutlinedButton(
                            onClick = {
                                val pdf = InvoicePdfRenderer.renderAccountStatementPdf(
                                    context, account, transactions, settings
                                )
                                InvoicePdfRenderer.printPdf(context, pdf, "${account.name} Statement")
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("btn_statement_print"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Print, contentDescription = "Print Statement", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Transaction History (${transactions.size})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Tap undo to reverse",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (transactions.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.History,
                        title = "No Entries Yet",
                        subtitle = "Record a credit entry or payment above. Every transaction is immutable and audit-logged."
                    )
                }
            } else {
                items(transactions, key = { it.id }) { tx ->
                    LedgerEntryRow(
                        tx = tx,
                        canReverse = !tx.isReversed && tx.type != TransactionType.REVERSAL,
                        onReverseClick = { reversingTxn = tx },
                        onNotifyClick = {
                            val tpl = when (tx.type) {
                                TransactionType.CUSTOMER_PAYMENT -> CommunicationTemplate.PAYMENT_RECEIVED
                                TransactionType.SUPPLIER_PAYMENT -> CommunicationTemplate.SUPPLIER_PAYMENT_CONFIRM
                                else -> CommunicationTemplate.NEW_TRANSACTION
                            }
                            communicationState = tpl to tx
                        }
                    )
                }
            }
        }
    }

    if (showEditAccount) {
        AccountEditorDialog(
            title = "Edit ${if (isCustomer) "Customer" else "Supplier"}",
            isSupplier = !isCustomer,
            initial = account,
            onDismiss = { showEditAccount = false },
            onSave = { name, phone, address, gstin, notes ->
                onUpdateAccount(name, phone, address, gstin, notes)
                showEditAccount = false
            }
        )
    }

    val activeTxnType = pendingTxnType
    if (activeTxnType != null) {
        RecordTransactionDialog(
            accountName = account.name,
            type = activeTxnType,
            onDismiss = { pendingTxnType = null },
            onSubmit = { amountPaise, method, desc, key ->
                onPostTransaction(activeTxnType, amountPaise, method, desc, key) { created ->
                    pendingTxnType = null
                    if (created != null && account.phone.isNotBlank()) {
                        val autoTpl = when (activeTxnType) {
                            TransactionType.CUSTOMER_PAYMENT -> CommunicationTemplate.PAYMENT_RECEIVED
                            TransactionType.SUPPLIER_PAYMENT -> CommunicationTemplate.SUPPLIER_PAYMENT_CONFIRM
                            else -> CommunicationTemplate.NEW_TRANSACTION
                        }
                        communicationState = autoTpl to created
                    }
                }
            }
        )
    }

    val activeReversal = reversingTxn
    if (activeReversal != null) {
        ReverseTransactionDialog(
            transaction = activeReversal,
            onDismiss = { reversingTxn = null },
            onConfirm = { reason, correctedPaise, correctedDesc ->
                onReverseTransaction(activeReversal.id, reason, correctedPaise, correctedDesc) {
                    reversingTxn = null
                }
            }
        )
    }

    val comm = communicationState
    if (comm != null) {
        CommunicationTemplateSheet(
            account = account,
            settings = settings,
            latestTransaction = comm.second,
            recentTransactions = transactions,
            initialTemplate = comm.first,
            onDismiss = { communicationState = null }
        )
    }
}

@Composable
private fun LedgerEntryRow(
    tx: LedgerTransactionEntity,
    canReverse: Boolean,
    onReverseClick: () -> Unit,
    onNotifyClick: () -> Unit
) {
    val khata = LocalKhataColors.current
    val (typeTitle, tint) = when (tx.type) {
        TransactionType.CUSTOMER_CREDIT -> "Credit Given" to MaterialTheme.colorScheme.primary
        TransactionType.CUSTOMER_PAYMENT -> "Payment Received" to khata.success
        TransactionType.SUPPLIER_CREDIT -> "Credit Purchase" to khata.danger
        TransactionType.SUPPLIER_PAYMENT -> "Payment Made" to khata.danger
        TransactionType.REVERSAL -> "Reversal Entry" to khata.warning
    }

    KhataCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("txn_row_${tx.id}"),
        contentPadding = 14.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = typeTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = tint,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (tx.isReversed) TextDecoration.LineThrough else TextDecoration.None
                    )
                    if (tx.invoiceNumber != null) {
                        Text(
                            text = "#${tx.invoiceNumber}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (tx.isReversed) {
                        Text(
                            text = "REVERSED",
                            style = MaterialTheme.typography.labelSmall,
                            color = khata.warning,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${Money.formatDateTimeDisplay(tx.transactionDateMs)} • ${tx.paymentMethod.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (tx.description.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = tx.description,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                AmountText(
                    paise = tx.signedDeltaPaise,
                    fontSize = 15.sp,
                    color = tint,
                    showPlus = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(
                        onClick = onNotifyClick,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Share transaction notice",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (canReverse) {
                        IconButton(
                            onClick = onReverseClick,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("reverse_txn_${tx.id}")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Undo,
                                contentDescription = "Reverse transaction",
                                tint = khata.warning,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountEditorDialog(
    title: String,
    isSupplier: Boolean,
    initial: AccountEntity?,
    onDismiss: () -> Unit,
    onSave: (name: String, phone: String, address: String, gstin: String, notes: String) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var phone by remember { mutableStateOf(initial?.phone ?: "") }
    var address by remember { mutableStateOf(initial?.address ?: "") }
    var gstin by remember { mutableStateOf(initial?.gstin ?: "") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LocalKhataColors.current.elevatedSurface,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("Full Name *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("account_name_input")
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Mobile Number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("account_phone_input")
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Address") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (isSupplier) {
                    OutlinedTextField(
                        value = gstin,
                        onValueChange = { gstin = it },
                        label = { Text("Supplier GSTIN (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.trim().isEmpty()) error = "Name is required"
                    else onSave(name.trim(), phone.trim(), address.trim(), gstin.trim(), notes.trim())
                },
                modifier = Modifier.testTag("save_account_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun RecordTransactionDialog(
    accountName: String,
    type: TransactionType,
    onDismiss: () -> Unit,
    onSubmit: (amountPaise: Long, method: PaymentMethod, description: String, idempotencyKey: String) -> Unit
) {
    val idempotencyKey = remember { UUID.randomUUID().toString() }
    var amountText by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedMethod by remember {
        mutableStateOf(
            if (type == TransactionType.CUSTOMER_CREDIT || type == TransactionType.SUPPLIER_CREDIT) {
                PaymentMethod.CREDIT_BILL
            } else {
                PaymentMethod.CASH
            }
        )
    }
    var isSubmitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val heading = when (type) {
        TransactionType.CUSTOMER_CREDIT -> "Give Credit to $accountName"
        TransactionType.CUSTOMER_PAYMENT -> "Receive Payment from $accountName"
        TransactionType.SUPPLIER_CREDIT -> "Credit Purchase from $accountName"
        TransactionType.SUPPLIER_PAYMENT -> "Pay Supplier $accountName"
        TransactionType.REVERSAL -> "Reversal"
    }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        containerColor = LocalKhataColors.current.elevatedSurface,
        title = { Text(heading, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it; error = null },
                    label = { Text("Amount (₹) *") },
                    placeholder = { Text("e.g. 1052.00") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("txn_amount_input")
                )
                Text("Payment Mode", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(PaymentMethod.CASH, PaymentMethod.UPI, PaymentMethod.BANK_TRANSFER).forEach { m ->
                        FilterChip(
                            selected = selectedMethod == m,
                            onClick = { selectedMethod = m },
                            label = { Text(m.label, maxLines = 1) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(PaymentMethod.CARD, PaymentMethod.CREDIT_BILL).forEach { m ->
                        FilterChip(
                            selected = selectedMethod == m,
                            onClick = { selectedMethod = m },
                            label = { Text(m.label, maxLines = 1) }
                        )
                    }
                }
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description / Bill Ref (Optional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("txn_desc_input")
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isSubmitting,
                onClick = {
                    val paise = Money.parseRupeesToPaise(amountText)
                    if (paise == null || paise <= 0L) {
                        error = "Enter a valid positive amount (up to 2 decimal places)"
                    } else {
                        isSubmitting = true
                        onSubmit(paise, selectedMethod, description.trim(), idempotencyKey)
                    }
                },
                modifier = Modifier.testTag("confirm_txn_button")
            ) {
                Text("Save Entry")
            }
        },
        dismissButton = {
            TextButton(enabled = !isSubmitting, onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ReverseTransactionDialog(
    transaction: LedgerTransactionEntity,
    onDismiss: () -> Unit,
    onConfirm: (reason: String, correctedPaise: Long?, correctedDesc: String?) -> Unit
) {
    var reason by remember { mutableStateOf("") }
    var correctedAmount by remember { mutableStateOf("") }
    var correctedDesc by remember { mutableStateOf(transaction.description) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LocalKhataColors.current.elevatedSurface,
        title = { Text("Reverse / Correct Entry") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Original amount: ${Money.formatRupees(transaction.amountPaise)}. " +
                        "Completed entries are never deleted; an offsetting reversal entry with full audit trail will be posted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it; error = null },
                    label = { Text("Reason for Reversal *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reversal_reason_input")
                )
                OutlinedTextField(
                    value = correctedAmount,
                    onValueChange = { correctedAmount = it; error = null },
                    label = { Text("Optional Corrected Amount (₹)") },
                    placeholder = { Text("Leave blank to only reverse") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                if (correctedAmount.isNotBlank()) {
                    OutlinedTextField(
                        value = correctedDesc,
                        onValueChange = { correctedDesc = it },
                        label = { Text("Corrected Note") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedReason = reason.trim()
                    if (trimmedReason.isEmpty()) {
                        error = "Reason is required for audit compliance"
                        return@Button
                    }
                    val corrPaise = if (correctedAmount.isBlank()) {
                        null
                    } else {
                        Money.parseRupeesToPaise(correctedAmount).also {
                            if (it == null || it <= 0L) {
                                error = "Enter a valid positive corrected amount"
                            }
                        }
                    }
                    if (error == null) {
                        onConfirm(trimmedReason, corrPaise, correctedDesc.takeIf { corrPaise != null })
                    }
                },
                modifier = Modifier.testTag("confirm_reversal_button")
            ) {
                Text("Confirm Reversal")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
