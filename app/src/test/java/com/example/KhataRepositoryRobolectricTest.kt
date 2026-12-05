package com.example

import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.repository.DuplicateTransactionException
import com.example.data.repository.RoomKhataRepository
import com.example.domain.billing.InvoicePdfRenderer
import com.example.domain.messaging.MessageTemplateEngine
import com.example.domain.model.AccountCategory
import com.example.domain.model.CommunicationTemplate
import com.example.domain.model.InvoiceLineInput
import com.example.domain.model.PaymentMethod
import com.example.domain.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KhataRepositoryRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: RoomKhataRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = RoomKhataRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `customer credit, partial payments, supplier payables, duplicates, and reversals work atomically`() = runTest {
        repo.ensureInitialized()

        val customer = repo.createAccount(
            AccountCategory.CUSTOMER, "Ramesh Kumar", "9876543210", "Stellar Jeevan", "", ""
        )
        val supplier = repo.createAccount(
            AccountCategory.SUPPLIER, "MedPlus Distributors", "9811001100", "Noida", "09AAAAA0000A1Z5", ""
        )

        val creditTxn = repo.postLedgerTransaction(
            accountId = customer.id,
            type = TransactionType.CUSTOMER_CREDIT,
            amountPaise = 150050L,
            paymentMethod = PaymentMethod.CREDIT_BILL,
            description = "Monthly medicines",
            idempotencyKey = "key-cust-1"
        )
        repo.postLedgerTransaction(
            accountId = customer.id,
            type = TransactionType.CUSTOMER_PAYMENT,
            amountPaise = 50025L,
            paymentMethod = PaymentMethod.UPI,
            description = "Partial UPI payment",
            idempotencyKey = "key-cust-2"
        )

        try {
            repo.postLedgerTransaction(
                accountId = customer.id,
                type = TransactionType.CUSTOMER_CREDIT,
                amountPaise = 150050L,
                paymentMethod = PaymentMethod.CREDIT_BILL,
                description = "Duplicate tap",
                idempotencyKey = "key-cust-1"
            )
            fail("Expected DuplicateTransactionException")
        } catch (_: DuplicateTransactionException) {
            // Expected
        }

        val updatedCustomer = repo.observeAccount(customer.id).first()!!
        assertEquals(100025L, updatedCustomer.balancePaise)
        assertTrue(repo.verifyAccountBalanceIntegrity(customer.id))

        repo.postLedgerTransaction(
            accountId = supplier.id,
            type = TransactionType.SUPPLIER_CREDIT,
            amountPaise = 2500000L,
            paymentMethod = PaymentMethod.CREDIT_BILL,
            description = "Stock invoice #412"
        )
        repo.postLedgerTransaction(
            accountId = supplier.id,
            type = TransactionType.SUPPLIER_PAYMENT,
            amountPaise = 1000000L,
            paymentMethod = PaymentMethod.BANK_TRANSFER,
            description = "NEFT partial settlement"
        )
        val updatedSupplier = repo.observeAccount(supplier.id).first()!!
        assertEquals(1500000L, updatedSupplier.balancePaise)
        assertTrue(repo.verifyAccountBalanceIntegrity(supplier.id))

        repo.reverseTransaction(
            transactionId = creditTxn.id,
            reason = "Wrong MRP billed",
            correctedAmountPaise = 120050L,
            correctedDescription = "Monthly medicines"
        )
        val afterCorrection = repo.observeAccount(customer.id).first()!!
        assertEquals(70025L, afterCorrection.balancePaise)
        assertTrue(repo.verifyAccountBalanceIntegrity(customer.id))
        assertTrue(repo.observeAuditLogs().first().any { it.summary.contains("Wrong MRP billed") })
    }

    @Test
    fun `sequential invoice numbering, PDF generation, WhatsApp SMS templates, and encrypted backup restore`() = runTest {
        repo.ensureInitialized()

        val customer = repo.createAccount(
            AccountCategory.CUSTOMER, "AJAY CHAUHAN", "8595323537", "GULISTANPUR", "", ""
        )

        val inv1 = repo.createInvoice(
            customerAccountId = customer.id,
            patientName = "AJAY CHAUHAN",
            patientAddress = "GULISTANPUR",
            patientPhone = "8595323537",
            doctorName = "",
            doctorRegNo = "",
            invoiceDateMs = System.currentTimeMillis(),
            remark = "",
            lines = listOf(
                InvoiceLineInput(
                    productName = "DIRON 500 INJ",
                    packSize = "10ML",
                    hsnCode = "300490",
                    batchNo = "2325239A",
                    expiryText = "8/27",
                    quantity = 1,
                    mrpPaise = 123750L,
                    discountBps = 1500,
                    sgstBps = 250,
                    cgstBps = 250
                )
            ),
            postToCustomerKhata = true
        )
        val inv2 = repo.createInvoice(
            customerAccountId = null,
            patientName = "Walk-in Patient",
            patientAddress = "",
            patientPhone = "",
            doctorName = "",
            doctorRegNo = "",
            invoiceDateMs = System.currentTimeMillis(),
            remark = "",
            lines = listOf(
                InvoiceLineInput("PARACETAMOL 650", "15T", "300490", "B101", "10/27", 2, 3250L, 0, 600, 600)
            ),
            postToCustomerKhata = false
        )

        assertEquals("A023931", inv1.invoice.invoiceNumber)
        assertEquals("A023932", inv2.invoice.invoiceNumber)
        assertEquals(105200L, inv1.invoice.grandTotalPaise)
        assertEquals(105200L, repo.observeAccount(customer.id).first()!!.balancePaise)

        val settings = repo.observeSettings().first()!!
        val pdfFile = InvoicePdfRenderer.renderInvoicePdf(context, inv1, settings)
        assertTrue(pdfFile.exists() && pdfFile.length() > 500L)
        val header = pdfFile.readBytes().take(4).toByteArray().toString(Charsets.US_ASCII)
        assertEquals("%PDF", header)

        val custEntity = repo.observeAccount(customer.id).first()!!
        val reminderMsg = MessageTemplateEngine.buildMessage(
            CommunicationTemplate.OUTSTANDING_REMINDER, custEntity, settings
        )
        assertTrue(reminderMsg.contains("AJAY CHAUHAN"))
        assertTrue(reminderMsg.contains("₹1,052.00"))
        assertTrue(reminderMsg.contains("HAPPY PHARMACY"))

        val waIntent = MessageTemplateEngine.buildWhatsAppIntent(custEntity.phone, reminderMsg)
        assertEquals(Intent.ACTION_VIEW, waIntent.action)
        assertTrue(waIntent.data.toString().startsWith("https://wa.me/918595323537"))

        val smsIntent = MessageTemplateEngine.buildSmsIntent(custEntity.phone, reminderMsg)
        assertEquals(Intent.ACTION_SENDTO, smsIntent.action)
        assertEquals("smsto:8595323537", smsIntent.data.toString())

        val backup = repo.exportEncryptedBackup("HappyPass2026!", "test_backup.hpkbak")
        assertTrue(backup.encryptedBytes.size > 100)

        repo.createAccount(AccountCategory.CUSTOMER, "Temp Account", "", "", "", "")
        assertEquals(2, repo.observeAccounts(AccountCategory.CUSTOMER).first().size)

        try {
            repo.restoreEncryptedBackup(backup.encryptedBytes, "WrongPassword!", "test_backup.hpkbak")
            fail("Expected SecurityException on wrong passphrase")
        } catch (_: SecurityException) {
            // Expected
        }

        val restoredRecords = repo.restoreEncryptedBackup(backup.encryptedBytes, "HappyPass2026!", "test_backup.hpkbak")
        assertTrue(restoredRecords >= 4)
        val restoredCustomers = repo.observeAccounts(AccountCategory.CUSTOMER).first()
        assertEquals(1, restoredCustomers.size)
        assertEquals("AJAY CHAUHAN", restoredCustomers.single().name)
        assertEquals(105200L, restoredCustomers.single().balancePaise)
        assertEquals(2, repo.observeInvoices().first().size)
    }
}
