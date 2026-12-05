package com.example.domain.messaging

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.local.AccountEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.data.local.LedgerTransactionEntity
import com.example.domain.model.AccountCategory
import com.example.domain.model.CommunicationTemplate
import com.example.domain.model.Money
import com.example.domain.model.TransactionType
import java.net.URLEncoder

/**
 * Generates pre-written, auto-populated WhatsApp & SMS communication messages
 * and launches user-confirmed Android sharing intents (no paid APIs, no auto-sending).
 */
object MessageTemplateEngine {

    fun buildMessage(
        template: CommunicationTemplate,
        account: AccountEntity,
        settings: BusinessSettingsEntity,
        latestTransaction: LedgerTransactionEntity? = null,
        recentTransactions: List<LedgerTransactionEntity> = emptyList()
    ): String {
        val pharmacy = settings.businessName
        val phoneLine = if (settings.phone.isNotBlank()) "Contact: ${settings.phone}" else ""
        val balanceText = Money.formatRupees(account.balancePaise)
        val txnAmount = latestTransaction?.let { Money.formatRupees(it.amountPaise) } ?: "₹0.00"
        val txnDate = latestTransaction?.let { Money.formatDateDdMmYyyy(it.transactionDateMs) }
            ?: Money.formatDateDdMmYyyy(System.currentTimeMillis())
        val txnDesc = latestTransaction?.description?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
        val invoiceRef = latestTransaction?.invoiceNumber?.takeIf { it.isNotBlank() }?.let { " [Bill #$it]" } ?: ""
        val paymentMode = latestTransaction?.paymentMethod?.label ?: ""

        return when (template) {
            CommunicationTemplate.OUTSTANDING_REMINDER -> buildString {
                appendLine("Dear ${account.name},")
                appendLine("This is a friendly payment reminder from $pharmacy.")
                appendLine("Outstanding Balance: $balanceText")
                if (settings.upiId.isNotBlank()) {
                    appendLine("UPI ID: ${settings.upiId}")
                }
                appendLine("Please settle at your convenience. Thank you!")
                if (phoneLine.isNotBlank()) append(phoneLine)
            }.trim()

            CommunicationTemplate.PAYMENT_RECEIVED -> buildString {
                appendLine("Dear ${account.name},")
                appendLine("Thank you! $pharmacy has received your payment of $txnAmount via $paymentMode on $txnDate$txnDesc.")
                appendLine("Updated Balance: $balanceText")
                if (phoneLine.isNotBlank()) append(phoneLine)
            }.trim()

            CommunicationTemplate.CUSTOMER_STATEMENT -> buildString {
                val roleLabel = if (account.category == AccountCategory.CUSTOMER) "Receivable" else "Payable"
                appendLine("$pharmacy - Account Statement")
                appendLine("Account: ${account.name}")
                appendLine("Date: ${Money.formatDateDdMmYyyy(System.currentTimeMillis())}")
                appendLine("Current $roleLabel Balance: $balanceText")
                if (recentTransactions.isNotEmpty()) {
                    appendLine("--- Recent Entries ---")
                    recentTransactions.take(8).forEach { tx ->
                        val kind = when (tx.type) {
                            TransactionType.CUSTOMER_CREDIT -> "Credit"
                            TransactionType.CUSTOMER_PAYMENT -> "Paid"
                            TransactionType.SUPPLIER_CREDIT -> "Purchase"
                            TransactionType.SUPPLIER_PAYMENT -> "Paid"
                            TransactionType.REVERSAL -> "Reversal"
                        }
                        val note = tx.description.takeIf { it.isNotBlank() }?.let { " - $it" } ?: ""
                        appendLine("${Money.formatShortDate(tx.transactionDateMs)} | $kind: ${Money.formatRupees(tx.amountPaise)}$note")
                    }
                }
                if (phoneLine.isNotBlank()) append(phoneLine)
            }.trim()

            CommunicationTemplate.NEW_TRANSACTION -> buildString {
                val actionLabel = when (latestTransaction?.type) {
                    TransactionType.CUSTOMER_CREDIT -> "credit entry of $txnAmount"
                    TransactionType.CUSTOMER_PAYMENT -> "payment of $txnAmount"
                    TransactionType.SUPPLIER_CREDIT -> "credit purchase entry of $txnAmount"
                    TransactionType.SUPPLIER_PAYMENT -> "payment of $txnAmount"
                    TransactionType.REVERSAL -> "reversal adjustment of $txnAmount"
                    null -> "ledger update"
                }
                appendLine("Dear ${account.name},")
                appendLine("A new $actionLabel$invoiceRef$txnDesc was recorded on $txnDate at $pharmacy.")
                appendLine("Updated Balance: $balanceText")
                if (phoneLine.isNotBlank()) append(phoneLine)
            }.trim()

            CommunicationTemplate.SUPPLIER_PAYMENT_CONFIRM -> buildString {
                appendLine("Dear ${account.name},")
                appendLine("Payment Confirmation from $pharmacy:")
                appendLine("Amount Paid: $txnAmount via $paymentMode on $txnDate$txnDesc")
                appendLine("Remaining Payable Balance: $balanceText")
                appendLine("Please confirm receipt. Thank you.")
                if (phoneLine.isNotBlank()) append(phoneLine)
            }.trim()
        }
    }

    /** Formats a raw Indian phone number into E.164 digits without '+' (e.g., 919876543210) for wa.me links. */
    fun normalizePhoneForWhatsApp(rawPhone: String): String {
        val digits = rawPhone.filter { it.isDigit() }
        return when {
            digits.length == 10 -> "91$digits"
            digits.length == 11 && digits.startsWith("0") -> "91${digits.drop(1)}"
            else -> digits
        }
    }

    fun buildWhatsAppIntent(rawPhone: String, message: String): Intent {
        val normalized = normalizePhoneForWhatsApp(rawPhone)
        val encoded = URLEncoder.encode(message, "UTF-8")
        val url = if (normalized.isNotEmpty()) {
            "https://wa.me/$normalized?text=$encoded"
        } else {
            "https://wa.me/?text=$encoded"
        }
        return Intent(Intent.ACTION_VIEW, Uri.parse(url))
    }

    fun buildSmsIntent(rawPhone: String, message: String): Intent {
        val digits = rawPhone.filter { it.isDigit() || it == '+' }
        return Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$digits")).apply {
            putExtra("sms_body", message)
        }
    }

    fun buildShareSheetIntent(message: String, subject: String): Intent {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, message)
        }
        return Intent.createChooser(sendIntent, subject)
    }

    fun launchWhatsApp(context: Context, rawPhone: String, message: String) {
        val waIntent = buildWhatsAppIntent(rawPhone, message).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(waIntent)
        } catch (_: Exception) {
            context.startActivity(
                buildShareSheetIntent(message, "Share via WhatsApp").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun launchSms(context: Context, rawPhone: String, message: String) {
        val smsIntent = buildSmsIntent(rawPhone, message).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(smsIntent)
        } catch (_: Exception) {
            context.startActivity(
                buildShareSheetIntent(message, "Send SMS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
