package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.AccountEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.data.local.InvoiceWithItems
import com.example.domain.billing.InvoicePdfRenderer
import com.example.domain.model.GstSlabSummary
import com.example.domain.model.InvoiceCalculator
import com.example.domain.model.InvoiceLineInput
import com.example.domain.model.InvoiceStatus
import com.example.domain.model.Money
import com.example.ui.components.AmountText
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.KhataCard
import com.example.ui.components.KhataSearchBar
import com.example.ui.components.QrCodeCanvas
import com.example.ui.theme.LocalKhataColors
import java.util.UUID

@Composable
fun InvoiceHistoryScreen(
    invoices: List<InvoiceWithItems>,
    settings: BusinessSettingsEntity,
    onCreateInvoice: () -> Unit,
    onOpenInvoice: (String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    val filtered = remember(invoices, search) {
        val q = search.trim()
        if (q.isEmpty()) invoices
        else invoices.filter {
            it.invoice.invoiceNumber.contains(q, ignoreCase = true) ||
                it.invoice.patientName.contains(q, ignoreCase = true) ||
                it.invoice.patientPhone.contains(q, ignoreCase = true)
        }
    }

    val totalBilled = remember(invoices) { invoices.sumOf { it.invoice.grandTotalPaise } }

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
                    Text("GST Billing & Invoices", style = MaterialTheme.typography.headlineSmall)
                    KhataCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Total Billed (${invoices.size} Invoices)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(4.dp))
                                AmountText(
                                    paise = totalBilled,
                                    fontSize = 22.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Next Bill #",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${settings.invoicePrefix}${settings.nextInvoiceSequence.toString().padStart(settings.invoiceSequencePadding, '0')}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    KhataSearchBar(
                        query = search,
                        onQueryChange = { search = it },
                        placeholder = "Search invoice #, patient name, or phone",
                        testTag = "search_invoices"
                    )
                }
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.AutoMirrored.Filled.ReceiptLong,
                        title = if (invoices.isEmpty()) "No Invoices Yet" else "No Matching Invoices",
                        subtitle = "Create GST bills in Happy Pharmacy's exact format with PDF export, Scan & Pay UPI QR, and Print.",
                        actionLabel = if (invoices.isEmpty()) "Create First Invoice" else null,
                        onAction = if (invoices.isEmpty()) onCreateInvoice else null
                    )
                }
            } else {
                items(filtered, key = { it.invoice.id }) { item ->
                    val inv = item.invoice
                    KhataCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("invoice_card_${inv.invoiceNumber}"),
                        onClick = { onOpenInvoice(inv.id) },
                        contentPadding = 14.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = inv.invoiceNumber,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (inv.postedToLedger) {
                                        Text(
                                            text = "KHATA",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = LocalKhataColors.current.receivable,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(LocalKhataColors.current.receivableContainer)
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (inv.isProvisional || inv.status == InvoiceStatus.PROVISIONAL) {
                                        Text(
                                            text = "DRAFT",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = LocalKhataColors.current.warning,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(LocalKhataColors.current.warning.copy(alpha = 0.14f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    } else if (inv.status == InvoiceStatus.CANCELLED) {
                                        Text(
                                            text = "CANCELLED",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(MaterialTheme.colorScheme.errorContainer)
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = inv.patientName,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${Money.formatDateDdMmYyyy(inv.invoiceDateMs)} • ${item.items.size} item(s) • GST ${Money.formatRupees(inv.sgstTotalPaise + inv.cgstTotalPaise)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            AmountText(
                                paise = inv.grandTotalPaise,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = onCreateInvoice,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(18.dp)
                .testTag("fab_create_invoice"),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(Icons.Default.Add, contentDescription = "New Invoice")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateInvoiceScreen(
    customers: List<AccountEntity>,
    settings: BusinessSettingsEntity,
    onBack: () -> Unit,
    onSaveInvoice: (
        customerAccountId: String?,
        patientName: String,
        patientAddress: String,
        patientPhone: String,
        doctorName: String,
        doctorRegNo: String,
        invoiceDateMs: Long,
        remark: String,
        lines: List<InvoiceLineInput>,
        postToKhata: Boolean,
        idempotencyKey: String
    ) -> Unit
) {
    val idempotencyKey = remember { UUID.randomUUID().toString() }
    var selectedCustomer by remember { mutableStateOf<AccountEntity?>(null) }
    var showCustomerPicker by remember { mutableStateOf(false) }
    var patientName by remember { mutableStateOf("") }
    var patientAddress by remember { mutableStateOf("") }
    var patientPhone by remember { mutableStateOf("") }
    var doctorName by remember { mutableStateOf("") }
    var doctorRegNo by remember { mutableStateOf("") }
    var remark by remember { mutableStateOf("") }
    var postToKhata by remember { mutableStateOf(false) }

    val lineItems = remember { mutableStateListOf<InvoiceLineInput>() }
    var showAddLineDialog by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    val computed = remember(lineItems.toList()) {
        if (lineItems.isEmpty()) null else runCatching { InvoiceCalculator.calculate(lineItems) }.getOrNull()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("New Pharmacy Invoice", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Next #${settings.invoicePrefix}${settings.nextInvoiceSequence.toString().padStart(settings.invoiceSequencePadding, '0')}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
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
            // Patient & Doctor Card
            KhataCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Patient & Doctor Details", style = MaterialTheme.typography.titleMedium)
                    TextButton(
                        onClick = { showCustomerPicker = true },
                        modifier = Modifier.testTag("pick_customer_for_invoice")
                    ) {
                        Icon(Icons.Default.PersonSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (selectedCustomer != null) "Change" else "Link Customer")
                    }
                }

                if (selectedCustomer != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Linked Khata: ${selectedCustomer!!.name}", style = MaterialTheme.typography.labelLarge)
                            Text("Post Grand Total to Customer Credit?", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(
                            checked = postToKhata,
                            onCheckedChange = { postToKhata = it },
                            modifier = Modifier.testTag("toggle_post_to_khata")
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }

                OutlinedTextField(
                    value = patientName,
                    onValueChange = { patientName = it; formError = null },
                    label = { Text("Patient / Customer Name *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("invoice_patient_name_input")
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = patientAddress,
                    onValueChange = { patientAddress = it },
                    label = { Text("Patient Address") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = patientPhone,
                    onValueChange = { patientPhone = it },
                    label = { Text("Patient Phone (Optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = doctorName,
                        onValueChange = { doctorName = it },
                        label = { Text("Dr Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = doctorRegNo,
                        onValueChange = { doctorRegNo = it },
                        label = { Text("Dr Reg No.") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = remark,
                    onValueChange = { remark = it },
                    label = { Text("Remark (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Manual Medicine / Product Line Items Card (Strictly decoupled from inventory)
            KhataCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Invoice Items (${lineItems.size})", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Manual entry only • GST-inclusive MRP",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { showAddLineDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("btn_add_invoice_item")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Item")
                    }
                }

                if (lineItems.isEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "No items added yet. Tap 'Add Item' to enter product name, pack, HSN, batch, expiry, qty, MRP, discount, and GST.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Spacer(Modifier.height(10.dp))
                    computed?.lines?.forEachIndexed { idx, line ->
                        if (idx > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "${line.serialNo}. ${line.productName} ${line.packSize}".trim(),
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "HSN ${line.hsnCode.ifBlank { "-" }} • Batch ${line.batchNo.ifBlank { "-" }} • Exp ${line.expiryText.ifBlank { "-" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Qty ${line.quantity} × MRP ${Money.formatPlainDecimal(line.mrpPaise)} • Disc ${Money.formatBpsCompact(line.discountBps)}% • GST ${Money.formatBpsCompact(line.sgstBps)}+${Money.formatBpsCompact(line.cgstBps)}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                AmountText(paise = line.netAmountPaise, fontSize = 14.sp)
                                IconButton(
                                    onClick = { lineItems.removeAt(idx) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Remove item",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Live Totals Preview Card
            if (computed != null) {
                KhataCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Bill Summary", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    SummaryLine("SUB TOTAL", computed.subTotalPaise)
                    SummaryLine("DISCOUNT", computed.discountTotalPaise)
                    SummaryLine("TAXABLE VALUE", computed.taxableTotalPaise)
                    SummaryLine("SGST + CGST", computed.sgstTotalPaise + computed.cgstTotalPaise)
                    SummaryLine("ROUND OFF", computed.roundOffPaise, showPlus = true)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("GRAND TOTAL", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        AmountText(
                            paise = computed.grandTotalPaise,
                            fontSize = 20.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = computed.amountInWords,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (formError != null) {
                Text(
                    text = formError!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Button(
                enabled = !isSaving,
                onClick = {
                    when {
                        patientName.trim().isEmpty() -> formError = "Enter patient or customer name"
                        lineItems.isEmpty() -> formError = "Add at least one product line item"
                        else -> {
                            isSaving = true
                            onSaveInvoice(
                                selectedCustomer?.id,
                                patientName.trim(),
                                patientAddress.trim(),
                                patientPhone.trim(),
                                doctorName.trim(),
                                doctorRegNo.trim(),
                                System.currentTimeMillis(),
                                remark.trim(),
                                lineItems.toList(),
                                postToKhata && selectedCustomer != null,
                                idempotencyKey
                            )
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("save_invoice_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Generate & Save GST Invoice")
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showCustomerPicker) {
        AlertDialog(
            onDismissRequest = { showCustomerPicker = false },
            containerColor = LocalKhataColors.current.elevatedSurface,
            title = { Text("Select Customer Account") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (customers.isEmpty()) {
                        Text("No customer accounts yet. You can still enter walk-in patient details manually.")
                    } else {
                        customers.forEach { c ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        selectedCustomer = c
                                        patientName = c.name
                                        patientAddress = c.address
                                        patientPhone = c.phone
                                        showCustomerPicker = false
                                    }
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(c.name, style = MaterialTheme.typography.titleSmall)
                                    Text(c.phone.ifBlank { c.address }, style = MaterialTheme.typography.bodySmall)
                                }
                                AmountText(paise = c.balancePaise, fontSize = 13.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    selectedCustomer = null
                    postToKhata = false
                    showCustomerPicker = false
                }) { Text("Walk-in (Unlink)") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomerPicker = false }) { Text("Close") }
            }
        )
    }

    if (showAddLineDialog) {
        AddInvoiceLineDialog(
            defaultSgstBps = settings.defaultSgstBps,
            defaultCgstBps = settings.defaultCgstBps,
            onDismiss = { showAddLineDialog = false },
            onAdd = { item ->
                lineItems.add(item)
                formError = null
                showAddLineDialog = false
            }
        )
    }
}

@Composable
private fun SummaryLine(label: String, paise: Long, showPlus: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AmountText(paise = paise, fontSize = 14.sp, showPlus = showPlus)
    }
}

@Composable
private fun AddInvoiceLineDialog(
    defaultSgstBps: Int,
    defaultCgstBps: Int,
    onDismiss: () -> Unit,
    onAdd: (InvoiceLineInput) -> Unit
) {
    var productName by remember { mutableStateOf("") }
    var packSize by remember { mutableStateOf("") }
    var hsn by remember { mutableStateOf("300490") }
    var batch by remember { mutableStateOf("") }
    var expiry by remember { mutableStateOf("") }
    var qtyText by remember { mutableStateOf("1") }
    var mrpText by remember { mutableStateOf("") }
    var discText by remember { mutableStateOf("0") }
    var sgstText by remember { mutableStateOf(Money.formatBpsCompact(defaultSgstBps)) }
    var cgstText by remember { mutableStateOf(Money.formatBpsCompact(defaultCgstBps)) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LocalKhataColors.current.elevatedSurface,
        title = { Text("Add Product Line") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = productName,
                    onValueChange = { productName = it; error = null },
                    label = { Text("Product Name *") },
                    placeholder = { Text("e.g. DIRON 500 INJ") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("line_product_name")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = packSize,
                        onValueChange = { packSize = it },
                        label = { Text("Pack") },
                        placeholder = { Text("10ML") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = hsn,
                        onValueChange = { hsn = it },
                        label = { Text("HSN") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = batch,
                        onValueChange = { batch = it },
                        label = { Text("Batch No.") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = expiry,
                        onValueChange = { expiry = it },
                        label = { Text("Exp (MM/YY)") },
                        placeholder = { Text("8/27") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { if (it.all(Char::isDigit)) qtyText = it },
                        label = { Text("Qty *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = mrpText,
                        onValueChange = { mrpText = it; error = null },
                        label = { Text("MRP (₹) *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1.3f)
                            .testTag("line_mrp_input")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = discText,
                        onValueChange = { discText = it },
                        label = { Text("Disc %") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = sgstText,
                        onValueChange = { sgstText = it },
                        label = { Text("SGST %") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cgstText,
                        onValueChange = { cgstText = it },
                        label = { Text("CGST %") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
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
                    val qty = qtyText.toIntOrNull()
                    val mrp = Money.parseRupeesToPaise(mrpText)
                    val disc = Money.parsePercentToBps(discText)
                    val sgst = Money.parsePercentToBps(sgstText)
                    val cgst = Money.parsePercentToBps(cgstText)
                    when {
                        productName.trim().isEmpty() -> error = "Product name is required"
                        qty == null || qty <= 0 -> error = "Quantity must be positive"
                        mrp == null || mrp <= 0L -> error = "Enter valid MRP"
                        disc == null -> error = "Invalid discount %"
                        sgst == null || cgst == null -> error = "Invalid GST %"
                        else -> onAdd(
                            InvoiceLineInput(
                                productName = productName.trim(),
                                packSize = packSize.trim(),
                                hsnCode = hsn.trim(),
                                batchNo = batch.trim(),
                                expiryText = expiry.trim(),
                                quantity = qty,
                                mrpPaise = mrp,
                                discountBps = disc,
                                sgstBps = sgst,
                                cgstBps = cgst
                            )
                        )
                    }
                },
                modifier = Modifier.testTag("confirm_add_invoice_item")
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoicePreviewScreen(
    invoiceWithItems: InvoiceWithItems?,
    settings: BusinessSettingsEntity,
    onCancelInvoice: ((invoiceId: String, reason: String) -> Unit)? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var showCancelDialog by remember { mutableStateOf(false) }
    var cancelReason by remember { mutableStateOf("") }

    if (invoiceWithItems == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Invoice not found")
        }
        return
    }

    val invoice = invoiceWithItems.invoice
    val items = invoiceWithItems.items.sortedBy { it.serialNo }
    val upiUri = remember(settings, invoice.grandTotalPaise, invoice.invoiceNumber) {
        InvoicePdfRenderer.buildUpiPaymentUri(settings, invoice.grandTotalPaise, invoice.invoiceNumber)
    }
    val slabs = remember(items) {
        items
            .filter { it.sgstBps > 0 || it.cgstBps > 0 }
            .groupBy { it.sgstBps to it.cgstBps }
            .map { (rates, grp) ->
                GstSlabSummary(
                    sgstBps = rates.first,
                    cgstBps = rates.second,
                    taxablePaise = grp.sumOf { it.taxablePaise },
                    sgstPaise = grp.sumOf { it.sgstPaise },
                    cgstPaise = grp.sumOf { it.cgstPaise }
                )
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Invoice ${invoice.invoiceNumber}", style = MaterialTheme.typography.titleMedium)
                        Text(
                            invoice.patientName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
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
            // Action Buttons: Share PDF & Print
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        val file = InvoicePdfRenderer.renderInvoicePdf(context, invoiceWithItems, settings)
                        InvoicePdfRenderer.sharePdf(context, file, "Invoice ${invoice.invoiceNumber}")
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("btn_share_invoice_pdf"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share PDF")
                }
                OutlinedButton(
                    onClick = {
                        val file = InvoicePdfRenderer.renderInvoicePdf(context, invoiceWithItems, settings)
                        InvoicePdfRenderer.printPdf(context, file, "HappyPharmacy_${invoice.invoiceNumber}")
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("btn_print_invoice"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Print Bill")
                }
            }

            if (invoice.isProvisional || invoice.status == InvoiceStatus.PROVISIONAL) {
                KhataCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                    Text(
                        text = "PROVISIONAL DRAFT — PENDING OFFICIAL BILL NUMBER",
                        style = MaterialTheme.typography.labelLarge,
                        color = LocalKhataColors.current.warning,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Created while offline. Desktop will automatically assign the next official sequential bill number upon Wi-Fi sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (invoice.status == InvoiceStatus.CANCELLED) {
                KhataCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                    Text(
                        text = "CANCELLED INVOICE (NUMBER RETAINED — NEVER REUSED)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                    if (!invoice.cancellationReason.isNullOrBlank()) {
                        Text(
                            text = "Reason: ${invoice.cancellationReason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (onCancelInvoice != null) {
                TextButton(
                    onClick = { showCancelDialog = true },
                    modifier = Modifier
                        .align(Alignment.End)
                        .testTag("btn_cancel_invoice")
                ) {
                    Text("Cancel Invoice (Append Reversal)", color = MaterialTheme.colorScheme.error)
                }
            }

            if (showCancelDialog && onCancelInvoice != null) {
                AlertDialog(
                    onDismissRequest = { showCancelDialog = false },
                    containerColor = LocalKhataColors.current.elevatedSurface,
                    title = { Text("Cancel Invoice ${invoice.invoiceNumber}?") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "This marks the invoice CANCELLED without deleting it or reusing its bill number. " +
                                    "If posted to customer khata, an automatic reversal entry will offset the balance."
                            )
                            OutlinedTextField(
                                value = cancelReason,
                                onValueChange = { cancelReason = it },
                                label = { Text("Cancellation Reason *") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_cancel_invoice_reason")
                            )
                        }
                    },
                    confirmButton = {
                        Button(
                            enabled = cancelReason.trim().isNotEmpty(),
                            onClick = {
                                val r = cancelReason.trim()
                                showCancelDialog = false
                                cancelReason = ""
                                onCancelInvoice(invoice.id, r)
                            },
                            modifier = Modifier.testTag("confirm_cancel_invoice")
                        ) { Text("Confirm Cancel") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showCancelDialog = false }) { Text("Close") }
                    }
                )
            }

            // Faithful On-Screen Print Preview of Happy Pharmacy Invoice
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .border(1.dp, Color.Black)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Header: Business + QR + Patient
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(Modifier.weight(1.3f)) {
                        Text(
                            text = settings.businessName,
                            color = Color(0xFF1B2A7A),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(settings.addressLine1, color = Color(0xFF1B2A7A), fontSize = 10.sp)
                        Text(settings.addressLine2, color = Color(0xFF1B2A7A), fontSize = 10.sp)
                        Text("Phone : ${settings.phone}", color = Color(0xFF1B2A7A), fontSize = 10.sp)
                    }
                    if (upiUri != null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        ) {
                            Text("Scan & Pay", fontSize = 8.sp, color = Color.Black)
                            QrCodeCanvas(
                                content = upiUri,
                                modifier = Modifier
                                    .size(72.dp)
                                    .border(0.5.dp, Color.LightGray)
                            )
                        }
                    }
                }

                HorizontalDivider(color = Color.Black, thickness = 0.7.dp)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("Patient Name : ${invoice.patientName.uppercase()}", fontWeight = FontWeight.Bold, fontSize = 11.sp, color = Color.Black)
                        if (invoice.patientAddress.isNotBlank()) {
                            Text("Patient Address : ${invoice.patientAddress.uppercase()}", fontSize = 10.sp, color = Color.Black)
                        }
                        if (invoice.doctorName.isNotBlank() || invoice.doctorRegNo.isNotBlank()) {
                            Text("Dr Name : ${invoice.doctorName}   Reg: ${invoice.doctorRegNo}", fontSize = 10.sp, color = Color.Black)
                        }
                    }
                }

                HorizontalDivider(color = Color.Black, thickness = 0.7.dp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("GSTIN : ${settings.gstin}", color = Color(0xFF1B2A7A), fontSize = 10.sp)
                        Text("D.L.No. : ${settings.drugLicenceNo}", color = Color(0xFF1B2A7A), fontSize = 9.5.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("INVOICE", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.Black)
                        Text("No: ${invoice.invoiceNumber}", fontWeight = FontWeight.SemiBold, fontSize = 10.sp, color = Color.Black)
                        Text("Date: ${Money.formatDateDdMmYyyy(invoice.invoiceDateMs)}", fontSize = 10.sp, color = Color.Black)
                    }
                }

                // Scrollable 12-Column Item Table matching printed invoice
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .border(0.7.dp, Color.Black)
                ) {
                    Row(
                        modifier = Modifier
                            .background(Color(0xFFD6F4F5))
                            .padding(vertical = 4.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TableCell("SN", 22.dp, true)
                        TableCell("PRODUCT NAME", 130.dp, true)
                        TableCell("PACK", 44.dp, true)
                        TableCell("HSN", 50.dp, true)
                        TableCell("BATCH", 68.dp, true)
                        TableCell("EXP", 38.dp, true)
                        TableCell("QTY", 28.dp, true)
                        TableCell("MRP", 54.dp, true)
                        TableCell("DISC", 42.dp, true)
                        TableCell("SGST", 38.dp, true)
                        TableCell("CGST", 38.dp, true)
                        TableCell("AMT", 58.dp, true)
                    }
                    HorizontalDivider(color = Color.Black, thickness = 0.7.dp)
                    items.forEach { item ->
                        Row(
                            modifier = Modifier.padding(vertical = 4.dp, horizontal = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TableCell("${item.serialNo}.", 22.dp)
                            TableCell(item.productName.uppercase(), 130.dp)
                            TableCell(item.packSize.uppercase(), 44.dp)
                            TableCell(item.hsnCode, 50.dp)
                            TableCell(item.batchNo.uppercase(), 68.dp)
                            TableCell(item.expiryText, 38.dp)
                            TableCell(item.quantity.toString(), 28.dp)
                            TableCell(Money.formatPlainDecimal(item.mrpPaise), 54.dp)
                            TableCell(Money.formatBps(item.discountBps), 42.dp)
                            TableCell(Money.formatBps(item.sgstBps), 38.dp)
                            TableCell(Money.formatBps(item.cgstBps), 38.dp)
                            TableCell(Money.formatPlainDecimal(item.netAmountPaise), 58.dp)
                        }
                    }
                }

                Text(
                    text = InvoiceCalculator.formatGstSummaryLine(slabs, settings.footerGreeting),
                    fontSize = 9.5.sp,
                    color = Color.Black
                )

                HorizontalDivider(color = Color.Black, thickness = 0.7.dp)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1.2f)) {
                        Text("Terms & Conditions", fontWeight = FontWeight.Bold, fontSize = 10.sp, color = Color.Black)
                        Text(settings.termsText, fontSize = 8.5.sp, lineHeight = 11.sp, color = Color.Black)
                        if (invoice.remark.isNotBlank()) {
                            Text("Remark : ${invoice.remark}", fontSize = 9.sp, color = Color.Black)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(0.9f), horizontalAlignment = Alignment.End) {
                        InvoiceTotalRow("SUB TOTAL", invoice.subTotalPaise)
                        InvoiceTotalRow("DISCOUNT", invoice.discountTotalPaise)
                        InvoiceTotalRow("ROUND OFF", invoice.roundOffPaise)
                        HorizontalDivider(color = Color.Black, modifier = Modifier.padding(vertical = 4.dp))
                        InvoiceTotalRow("GRAND TOTAL", invoice.grandTotalPaise, bold = true)
                    }
                }

                HorizontalDivider(color = Color.Black, thickness = 0.7.dp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(invoice.amountInWords, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = Color.Black, modifier = Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        Text("For ${settings.businessName}", fontSize = 9.5.sp, color = Color.Black)
                        Text("Authorised Signatory", fontSize = 9.sp, color = Color.DarkGray)
                    }
                }
            }
        }
    }
}

@Composable
private fun TableCell(text: String, width: androidx.compose.ui.unit.Dp, bold: Boolean = false) {
    Text(
        text = text,
        modifier = Modifier.width(width),
        fontSize = 9.5.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        color = Color.Black,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun InvoiceTotalRow(label: String, paise: Long, bold: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = if (bold) 11.sp else 9.5.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold, color = Color.Black)
        Text(
            text = Money.formatPlainDecimal(paise),
            fontSize = if (bold) 11.sp else 9.5.sp,
            fontWeight = FontWeight.Bold,
            color = Color.Black
        )
    }
}
