package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.AccountEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.data.local.LedgerTransactionEntity
import com.example.domain.billing.QrCodeGenerator
import com.example.domain.messaging.MessageTemplateEngine
import com.example.domain.model.AccountCategory
import com.example.domain.model.CommunicationTemplate
import com.example.domain.model.Money
import com.example.ui.theme.LocalKhataColors
import com.example.ui.theme.TabularAmountStyle

@Composable
fun KhataCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val khataColors = LocalKhataColors.current
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = modifier
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, khataColors.hairline),
        shadowElevation = if (khataColors.isDark) 0.dp else 1.dp
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun AmountText(
    paise: Long,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 16.sp,
    color: Color = MaterialTheme.colorScheme.onSurface,
    showPlus: Boolean = false,
    fontWeight: FontWeight = FontWeight.SemiBold
) {
    Text(
        text = Money.formatRupees(paise, includeSymbol = true, showPlus = showPlus),
        modifier = modifier,
        style = TabularAmountStyle.copy(
            fontSize = fontSize,
            fontWeight = fontWeight,
            color = color
        ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
fun BalanceStatusPill(
    category: AccountCategory,
    balancePaise: Long,
    modifier: Modifier = Modifier
) {
    val khata = LocalKhataColors.current
    val (bg, fg, label, icon) = when {
        balancePaise == 0L -> Quad(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "Settled",
            Icons.Default.CheckCircle
        )
        category == AccountCategory.CUSTOMER && balancePaise > 0L -> Quad(
            khata.receivableContainer,
            khata.receivable,
            "You'll Get",
            Icons.AutoMirrored.Filled.CallReceived
        )
        category == AccountCategory.CUSTOMER && balancePaise < 0L -> Quad(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.primary,
            "Advance",
            Icons.AutoMirrored.Filled.CallMade
        )
        category == AccountCategory.SUPPLIER && balancePaise > 0L -> Quad(
            khata.payableContainer,
            khata.payable,
            "You'll Give",
            Icons.AutoMirrored.Filled.CallMade
        )
        else -> Quad(
            khata.receivableContainer,
            khata.receivable,
            "Advance Paid",
            Icons.AutoMirrored.Filled.CallReceived
        )
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@Composable
fun KhataSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    testTag: String = "search_input"
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
        placeholder = {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = stringResource(R.string.cd_search),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cd_clear_search)
                    )
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = LocalKhataColors.current.hairline
        )
    )
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    KhataCard(modifier = modifier.fillMaxWidth(), contentPadding = 24.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun QrCodeCanvas(
    content: String,
    modifier: Modifier = Modifier
) {
    val matrix = remember(content) {
        runCatching { QrCodeGenerator.encode(content) }.getOrNull()
    }
    if (matrix != null) {
        Canvas(
            modifier = modifier
                .background(Color.White)
                .padding(4.dp)
        ) {
            val cellSize = minOf(size.width, size.height) / matrix.size
            val offsetX = (size.width - cellSize * matrix.size) / 2f
            val offsetY = (size.height - cellSize * matrix.size) / 2f
            for (y in 0 until matrix.size) {
                for (x in 0 until matrix.size) {
                    if (matrix.get(x, y)) {
                        drawRect(
                            color = Color.Black,
                            topLeft = Offset(offsetX + x * cellSize, offsetY + y * cellSize),
                            size = Size(cellSize + 0.5f, cellSize + 0.5f)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunicationTemplateSheet(
    account: AccountEntity,
    settings: BusinessSettingsEntity,
    latestTransaction: LedgerTransactionEntity?,
    recentTransactions: List<LedgerTransactionEntity>,
    initialTemplate: CommunicationTemplate,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val availableTemplates = remember(account.category) {
        if (account.category == AccountCategory.CUSTOMER) {
            listOf(
                CommunicationTemplate.OUTSTANDING_REMINDER,
                CommunicationTemplate.PAYMENT_RECEIVED,
                CommunicationTemplate.CUSTOMER_STATEMENT,
                CommunicationTemplate.NEW_TRANSACTION
            )
        } else {
            listOf(
                CommunicationTemplate.SUPPLIER_PAYMENT_CONFIRM,
                CommunicationTemplate.NEW_TRANSACTION,
                CommunicationTemplate.CUSTOMER_STATEMENT
            )
        }
    }
    var selectedTemplate by remember {
        mutableStateOf(
            if (initialTemplate in availableTemplates) initialTemplate else availableTemplates.first()
        )
    }
    var messageText by remember(selectedTemplate, account.balancePaise, latestTransaction?.id) {
        mutableStateOf(
            MessageTemplateEngine.buildMessage(
                template = selectedTemplate,
                account = account,
                settings = settings,
                latestTransaction = latestTransaction,
                recentTransactions = recentTransactions
            )
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = LocalKhataColors.current.elevatedSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Send via WhatsApp or SMS",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "${account.name}  •  ${account.phone.ifBlank { "No phone saved" }}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                availableTemplates.take(2).forEach { tpl ->
                    FilterChip(
                        selected = selectedTemplate == tpl,
                        onClick = { selectedTemplate = tpl },
                        label = {
                            Text(
                                text = tpl.title.substringBefore(" Confirmation").substringBefore(" Reminder"),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (availableTemplates.size > 2) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    availableTemplates.drop(2).forEach { tpl ->
                        FilterChip(
                            selected = selectedTemplate == tpl,
                            onClick = { selectedTemplate = tpl },
                            label = {
                                Text(
                                    text = tpl.title.substringBefore(" Notification"),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            OutlinedTextField(
                value = messageText,
                onValueChange = { messageText = it },
                label = { Text("Preview & Edit Message (Confirm before sending)") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("message_template_preview"),
                minLines = 5,
                maxLines = 9,
                shape = RoundedCornerShape(14.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = {
                        MessageTemplateEngine.launchWhatsApp(context, account.phone, messageText)
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("send_whatsapp_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LocalKhataColors.current.success,
                        contentColor = LocalKhataColors.current.onSuccess
                    )
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("WhatsApp")
                }

                OutlinedButton(
                    onClick = {
                        MessageTemplateEngine.launchSms(context, account.phone, messageText)
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("send_sms_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Sms, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("SMS")
                }
            }
        }
    }
}
