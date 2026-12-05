package com.example

import com.example.data.backup.EncryptedBackupManager
import com.example.data.backup.KhataBackupSnapshot
import com.example.data.local.AccountEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.data.local.LedgerTransactionEntity
import com.example.domain.messaging.MessageTemplateEngine
import com.example.domain.model.AccountCategory
import com.example.domain.model.CommunicationTemplate
import com.example.domain.model.PaymentMethod
import com.example.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CoreDomainAndSecurityUnitTest {

    @Test
    fun `encrypted backup manager encrypts with AES-256-GCM, rejects wrong passphrase, and restores exact snapshot`() {
        val manager = EncryptedBackupManager()
        val now = 1_760_000_000_000L
        val snapshot = KhataBackupSnapshot(
            schemaVersion = 2,
            exportedAtMs = now,
            businessSettings = BusinessSettingsEntity(updatedAtMs = now),
            accounts = listOf(
                AccountEntity("acc-1", AccountCategory.CUSTOMER, "AJAY CHAUHAN", "8595323537", "GULISTANPUR", "", "", 105200L, true, now, now),
                AccountEntity("acc-2", AccountCategory.SUPPLIER, "MedDistributors", "9811001100", "Noida", "09AAAAA0000A1Z5", "", 2500000L, true, now, now)
            ),
            ledgerTransactions = listOf(
                LedgerTransactionEntity(
                    id = "tx-1",
                    idempotencyKey = "idem-1",
                    accountId = "acc-1",
                    accountCategory = AccountCategory.CUSTOMER,
                    type = TransactionType.CUSTOMER_CREDIT,
                    signedDeltaPaise = 105200L,
                    amountPaise = 105200L,
                    transactionDateMs = now,
                    description = "Invoice A023930",
                    paymentMethod = PaymentMethod.CREDIT_BILL,
                    invoiceNumber = "A023930",
                    createdAtMs = now,
                    updatedAtMs = now
                )
            ),
            invoices = emptyList(),
            invoiceItems = emptyList(),
            auditLogs = emptyList(),
            backupHistory = emptyList()
        )

        val encrypted = manager.encryptSnapshot(snapshot, "HappySecure2026!")
        assertTrue(encrypted.encryptedBytes.size > 64)
        assertEquals(64, encrypted.sha256Hex.length)

        val rawString = String(encrypted.encryptedBytes, Charsets.ISO_8859_1)
        assertFalse(rawString.contains("AJAY CHAUHAN"))
        assertFalse(rawString.contains("09BUFPC6569L1Z3"))

        try {
            manager.decryptSnapshot(encrypted.encryptedBytes, "WrongPassphrase!")
            fail("Expected SecurityException for wrong passphrase")
        } catch (_: SecurityException) {
            // Expected
        }

        val tampered = encrypted.encryptedBytes.copyOf()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()
        try {
            manager.decryptSnapshot(tampered, "HappySecure2026!")
            fail("Expected SecurityException for tampered backup")
        } catch (_: SecurityException) {
            // Expected
        }

        val (restored, sha256) = manager.decryptSnapshot(encrypted.encryptedBytes, "HappySecure2026!")
        assertEquals(encrypted.sha256Hex, sha256)
        assertEquals(2, restored.accounts.size)
        assertEquals(105200L, restored.accounts.first().balancePaise)
        assertEquals("09BUFPC6569L1Z3", restored.businessSettings.gstin)
    }

    @Test
    fun `all 5 communication templates populate exact party, balance, and pharmacy details`() {
        val settings = BusinessSettingsEntity()
        val now = 1_760_000_000_000L
        val customer = AccountEntity(
            id = "c1", category = AccountCategory.CUSTOMER, name = "AJAY CHAUHAN",
            phone = "8595323537", balancePaise = 105200L,
            createdAtMs = now, updatedAtMs = now
        )
        val supplier = AccountEntity(
            id = "s1", category = AccountCategory.SUPPLIER, name = "Apollo Wholesale",
            phone = "9810012345", balancePaise = 1500000L,
            createdAtMs = now, updatedAtMs = now
        )
        val txn = LedgerTransactionEntity(
            id = "t1", idempotencyKey = "k1", accountId = "c1",
            accountCategory = AccountCategory.CUSTOMER, type = TransactionType.CUSTOMER_PAYMENT,
            signedDeltaPaise = -50000L, amountPaise = 50000L, transactionDateMs = now,
            description = "Part payment", paymentMethod = PaymentMethod.UPI,
            createdAtMs = now, updatedAtMs = now
        )

        val reminder = MessageTemplateEngine.buildMessage(CommunicationTemplate.OUTSTANDING_REMINDER, customer, settings)
        assertTrue(reminder.contains("AJAY CHAUHAN"))
        assertTrue(reminder.contains("₹1,052.00"))
        assertTrue(reminder.contains("HAPPY PHARMACY"))

        val paymentRx = MessageTemplateEngine.buildMessage(CommunicationTemplate.PAYMENT_RECEIVED, customer, settings, txn)
        assertTrue(paymentRx.contains("₹500.00"))
        assertTrue(paymentRx.contains("UPI"))

        val statement = MessageTemplateEngine.buildMessage(CommunicationTemplate.CUSTOMER_STATEMENT, customer, settings, txn, listOf(txn))
        assertTrue(statement.contains("Account Statement"))
        assertTrue(statement.contains("₹1,052.00"))

        val newTxn = MessageTemplateEngine.buildMessage(CommunicationTemplate.NEW_TRANSACTION, customer, settings, txn)
        assertTrue(newTxn.contains("payment of ₹500.00"))

        val suppConfirm = MessageTemplateEngine.buildMessage(CommunicationTemplate.SUPPLIER_PAYMENT_CONFIRM, supplier, settings, txn)
        assertTrue(suppConfirm.contains("Apollo Wholesale"))
        assertTrue(suppConfirm.contains("₹15,000.00"))

        assertEquals("918595323537", MessageTemplateEngine.normalizePhoneForWhatsApp("85953-23537"))
        assertEquals("919810012345", MessageTemplateEngine.normalizePhoneForWhatsApp("09810012345"))
    }
}
