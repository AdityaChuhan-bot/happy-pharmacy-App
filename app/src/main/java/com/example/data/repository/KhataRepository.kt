package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.backup.EncryptedBackupManager
import com.example.data.backup.EncryptedBackupResult
import com.example.data.backup.KhataBackupSnapshot
import com.example.data.local.AccountEntity
import com.example.data.local.AppDatabase
import com.example.data.local.AuditLogEntity
import com.example.data.local.BackupHistoryEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.data.local.InvoiceEntity
import com.example.data.local.InvoiceItemEntity
import com.example.data.local.InvoiceWithItems
import com.example.data.local.LedgerTransactionEntity
import com.example.data.local.PendingSyncOpEntity
import com.example.data.local.SyncStateMetaEntity
import com.example.data.local.TransactionWithAccount
import com.example.data.remote.CancelInvoiceRequestDto
import com.example.data.remote.CreateAccountRequestDto
import com.example.data.remote.CreateInvoiceRequestDto
import com.example.data.remote.CreateTransactionRequestDto
import com.example.data.remote.DesktopApiClientFactory
import com.example.data.remote.InvoiceItemInputDto
import com.example.data.remote.ReverseTransactionRequestDto
import com.example.data.remote.UpdateAccountRequestDto
import com.example.data.remote.UpdateSettingsRequestDto
import com.example.domain.model.AccountCategory
import com.example.domain.model.AuditAction
import com.example.domain.model.BackupType
import com.example.domain.model.InvoiceCalculator
import com.example.domain.model.InvoiceLineInput
import com.example.domain.model.InvoiceStatus
import com.example.domain.model.Money
import com.example.domain.model.PaymentMethod
import com.example.domain.model.SyncMode
import com.example.domain.model.SyncOpAction
import com.example.domain.model.SyncOpEntityType
import com.example.domain.model.SyncState
import com.example.domain.model.TransactionType
import com.squareup.moshi.Moshi
import kotlinx.coroutines.flow.Flow
import java.util.Calendar
import java.util.Locale
import java.util.UUID

data class FinancialReport(
    val fromDateMs: Long,
    val toDateMs: Long,
    val totalCustomerReceivablePaise: Long,
    val totalSupplierPayablePaise: Long,
    val periodCustomerCreditPaise: Long,
    val periodCustomerPaymentsPaise: Long,
    val periodSupplierCreditPaise: Long,
    val periodSupplierPaymentsPaise: Long,
    val periodInvoiceCount: Int,
    val periodInvoiceGrandTotalPaise: Long,
    val periodTaxablePaise: Long,
    val periodSgstPaise: Long,
    val periodCgstPaise: Long,
    val periodDiscountPaise: Long,
    val topReceivables: List<AccountEntity>,
    val topPayables: List<AccountEntity>
)

class DuplicateTransactionException(message: String) : IllegalStateException(message)

/**
 * Modular, API-ready repository interface for single-user pharmacy Khata & GST billing.
 * Preserves full offline functionality in both LOCAL_ONLY and SHARED_ACTIVE modes.
 */
interface KhataRepository {
    suspend fun ensureInitialized()

    fun observeSettings(): Flow<BusinessSettingsEntity?>
    fun observeAccounts(category: AccountCategory): Flow<List<AccountEntity>>
    fun observeAllAccounts(): Flow<List<AccountEntity>>
    fun observeAccount(accountId: String): Flow<AccountEntity?>
    fun observeTotalReceivables(): Flow<Long>
    fun observeTotalPayables(): Flow<Long>
    fun observeAccountTransactions(accountId: String): Flow<List<LedgerTransactionEntity>>
    fun observeRecentCustomerActivity(limit: Int = 8): Flow<List<TransactionWithAccount>>
    fun observeRecentSupplierActivity(limit: Int = 8): Flow<List<TransactionWithAccount>>
    fun observeTodayTransactions(): Flow<List<TransactionWithAccount>>
    fun observeInvoices(): Flow<List<InvoiceWithItems>>
    fun observeInvoice(invoiceId: String): Flow<InvoiceWithItems?>
    fun observeAuditLogs(): Flow<List<AuditLogEntity>>
    fun observeBackupHistory(): Flow<List<BackupHistoryEntity>>

    suspend fun createAccount(
        category: AccountCategory,
        name: String,
        phone: String,
        address: String,
        gstin: String,
        notes: String
    ): AccountEntity

    suspend fun updateAccount(
        accountId: String,
        name: String,
        phone: String,
        address: String,
        gstin: String,
        notes: String
    ): AccountEntity

    suspend fun postLedgerTransaction(
        accountId: String,
        type: TransactionType,
        amountPaise: Long,
        paymentMethod: PaymentMethod,
        description: String,
        transactionDateMs: Long = System.currentTimeMillis(),
        idempotencyKey: String = UUID.randomUUID().toString(),
        invoiceId: String? = null,
        invoiceNumber: String? = null
    ): LedgerTransactionEntity

    suspend fun reverseTransaction(
        transactionId: String,
        reason: String,
        correctedAmountPaise: Long? = null,
        correctedDescription: String? = null
    ): LedgerTransactionEntity

    suspend fun verifyAccountBalanceIntegrity(accountId: String): Boolean

    suspend fun createInvoice(
        customerAccountId: String?,
        patientName: String,
        patientAddress: String,
        patientPhone: String,
        doctorName: String,
        doctorRegNo: String,
        invoiceDateMs: Long,
        remark: String,
        lines: List<InvoiceLineInput>,
        postToCustomerKhata: Boolean,
        idempotencyKey: String = UUID.randomUUID().toString()
    ): InvoiceWithItems

    suspend fun cancelInvoice(
        invoiceId: String,
        reason: String
    ): InvoiceWithItems

    suspend fun updateBusinessSettings(settings: BusinessSettingsEntity)
    suspend fun generateFinancialReport(fromDateMs: Long, toDateMs: Long): FinancialReport
    suspend fun exportEncryptedBackup(passphrase: String, fileName: String): EncryptedBackupResult
    suspend fun restoreEncryptedBackup(encryptedBytes: ByteArray, passphrase: String, fileName: String): Int
    suspend fun decryptBackupSnapshot(encryptedBytes: ByteArray, passphrase: String): KhataBackupSnapshot
}

class RoomKhataRepository(
    private val db: AppDatabase,
    private val backupManager: EncryptedBackupManager = EncryptedBackupManager(),
    private val moshi: Moshi = DesktopApiClientFactory.createMoshi(),
    private val onLocalSyncOpQueued: () -> Unit = {}
) : KhataRepository {

    override suspend fun ensureInitialized() {
        val existing = db.settingsDao().getSettings()
        if (existing == null) {
            db.settingsDao().upsert(BusinessSettingsEntity())
        }
        val meta = db.syncMetaDao().getMeta()
        if (meta == null) {
            db.syncMetaDao().upsert(SyncStateMetaEntity())
        }
    }

    private suspend fun isSharedActive(): Boolean {
        return db.syncMetaDao().getMeta()?.syncMode == SyncMode.SHARED_ACTIVE
    }

    override fun observeSettings(): Flow<BusinessSettingsEntity?> = db.settingsDao().observeSettings()
    override fun observeAccounts(category: AccountCategory): Flow<List<AccountEntity>> =
        db.accountDao().observeByCategory(category)

    override fun observeAllAccounts(): Flow<List<AccountEntity>> = db.accountDao().observeAllActive()
    override fun observeAccount(accountId: String): Flow<AccountEntity?> = db.accountDao().observeById(accountId)
    override fun observeTotalReceivables(): Flow<Long> =
        db.accountDao().observeTotalPositiveBalance(AccountCategory.CUSTOMER)

    override fun observeTotalPayables(): Flow<Long> =
        db.accountDao().observeTotalPositiveBalance(AccountCategory.SUPPLIER)

    override fun observeAccountTransactions(accountId: String): Flow<List<LedgerTransactionEntity>> =
        db.ledgerDao().observeForAccount(accountId)

    override fun observeRecentCustomerActivity(limit: Int): Flow<List<TransactionWithAccount>> =
        db.ledgerDao().observeRecentByCategory(AccountCategory.CUSTOMER, limit)

    override fun observeRecentSupplierActivity(limit: Int): Flow<List<TransactionWithAccount>> =
        db.ledgerDao().observeRecentByCategory(AccountCategory.SUPPLIER, limit)

    override fun observeTodayTransactions(): Flow<List<TransactionWithAccount>> {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return db.ledgerDao().observeSince(cal.timeInMillis)
    }

    override fun observeInvoices(): Flow<List<InvoiceWithItems>> = db.invoiceDao().observeAllWithItems()
    override fun observeInvoice(invoiceId: String): Flow<InvoiceWithItems?> =
        db.invoiceDao().observeByIdWithItems(invoiceId)

    override fun observeAuditLogs(): Flow<List<AuditLogEntity>> = db.auditDao().observeRecent()
    override fun observeBackupHistory(): Flow<List<BackupHistoryEntity>> = db.backupHistoryDao().observeHistory()

    override suspend fun createAccount(
        category: AccountCategory,
        name: String,
        phone: String,
        address: String,
        gstin: String,
        notes: String
    ): AccountEntity {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Account name cannot be empty" }
        val now = System.currentTimeMillis()
        val shared = isSharedActive()
        val account = AccountEntity(
            id = UUID.randomUUID().toString(),
            category = category,
            name = cleanName,
            phone = phone.trim(),
            address = address.trim(),
            gstin = gstin.trim().uppercase(Locale.US),
            notes = notes.trim(),
            balancePaise = 0L,
            isActive = true,
            createdAtMs = now,
            updatedAtMs = now,
            syncState = if (shared) SyncState.PENDING_SYNC else SyncState.LOCAL_ONLY
        )
        db.withTransaction {
            db.accountDao().insert(account)
            db.auditDao().insert(
                AuditLogEntity(
                    id = UUID.randomUUID().toString(),
                    action = AuditAction.ACCOUNT_CREATED,
                    entityType = "accounts",
                    entityId = account.id,
                    summary = "Created ${category.name.lowercase()} account: ${account.name}",
                    timestampMs = now
                )
            )
            if (shared) {
                val idempotencyKey = UUID.randomUUID().toString()
                val req = CreateAccountRequestDto(
                    id = account.id,
                    idempotencyKey = idempotencyKey,
                    category = account.category.name,
                    name = account.name,
                    phone = account.phone,
                    address = account.address,
                    gstin = account.gstin,
                    notes = account.notes
                )
                db.pendingSyncDao().enqueue(
                    PendingSyncOpEntity(
                        opId = UUID.randomUUID().toString(),
                        idempotencyKey = idempotencyKey,
                        entityType = SyncOpEntityType.ACCOUNT,
                        entityId = account.id,
                        operation = SyncOpAction.CREATE,
                        payloadJson = moshi.adapter(CreateAccountRequestDto::class.java).toJson(req),
                        expectedVersion = 1,
                        createdAtMs = now,
                        updatedAtMs = now
                    )
                )
            }
        }
        if (shared) onLocalSyncOpQueued()
        return account
    }

    override suspend fun updateAccount(
        accountId: String,
        name: String,
        phone: String,
        address: String,
        gstin: String,
        notes: String
    ): AccountEntity {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Account name cannot be empty" }
        val now = System.currentTimeMillis()
        val shared = isSharedActive()
        val updated = db.withTransaction {
            val existing = db.accountDao().getById(accountId)
                ?: throw IllegalArgumentException("Account not found")
            val next = existing.copy(
                name = cleanName,
                phone = phone.trim(),
                address = address.trim(),
                gstin = gstin.trim().uppercase(Locale.US),
                notes = notes.trim(),
                updatedAtMs = now,
                syncState = if (shared) SyncState.PENDING_SYNC else existing.syncState
            )
            db.accountDao().update(next)
            db.auditDao().insert(
                AuditLogEntity(
                    id = UUID.randomUUID().toString(),
                    action = AuditAction.ACCOUNT_UPDATED,
                    entityType = "accounts",
                    entityId = next.id,
                    summary = "Updated ${next.category.name.lowercase()} profile: ${next.name}",
                    timestampMs = now
                )
            )
            if (shared) {
                val idempotencyKey = UUID.randomUUID().toString()
                val req = UpdateAccountRequestDto(
                    expectedVersion = existing.recordVersion,
                    name = next.name,
                    phone = next.phone,
                    address = next.address,
                    gstin = next.gstin,
                    notes = next.notes,
                    isActive = next.isActive
                )
                db.pendingSyncDao().enqueue(
                    PendingSyncOpEntity(
                        opId = UUID.randomUUID().toString(),
                        idempotencyKey = idempotencyKey,
                        entityType = SyncOpEntityType.ACCOUNT,
                        entityId = next.id,
                        operation = SyncOpAction.UPDATE,
                        payloadJson = moshi.adapter(UpdateAccountRequestDto::class.java).toJson(req),
                        expectedVersion = existing.recordVersion,
                        createdAtMs = now,
                        updatedAtMs = now
                    )
                )
            }
            next
        }
        if (shared) onLocalSyncOpQueued()
        return updated
    }

    override suspend fun postLedgerTransaction(
        accountId: String,
        type: TransactionType,
        amountPaise: Long,
        paymentMethod: PaymentMethod,
        description: String,
        transactionDateMs: Long,
        idempotencyKey: String,
        invoiceId: String?,
        invoiceNumber: String?
    ): LedgerTransactionEntity {
        require(amountPaise > 0L) { "Transaction amount must be greater than zero" }
        require(type != TransactionType.REVERSAL) { "Use reverseTransaction() for reversals" }
        val shared = isSharedActive()

        val txn = db.withTransaction {
            val existingDup = db.ledgerDao().getByIdempotencyKey(idempotencyKey)
            if (existingDup != null) {
                throw DuplicateTransactionException("Duplicate transaction submission blocked.")
            }

            val account = db.accountDao().getById(accountId)
                ?: throw IllegalArgumentException("Account not found")

            val signedDelta = computeSignedDelta(account.category, type, amountPaise)
            val now = System.currentTimeMillis()
            val entry = LedgerTransactionEntity(
                id = UUID.randomUUID().toString(),
                idempotencyKey = idempotencyKey,
                accountId = accountId,
                accountCategory = account.category,
                type = type,
                signedDeltaPaise = signedDelta,
                amountPaise = amountPaise,
                transactionDateMs = transactionDateMs,
                description = description.trim(),
                paymentMethod = paymentMethod,
                invoiceId = invoiceId,
                invoiceNumber = invoiceNumber,
                createdAtMs = now,
                updatedAtMs = now,
                syncState = if (shared) SyncState.PENDING_SYNC else SyncState.LOCAL_ONLY
            )
            db.ledgerDao().insert(entry)
            db.accountDao().adjustBalance(accountId, signedDelta, now)
            db.auditDao().insert(
                AuditLogEntity(
                    id = UUID.randomUUID().toString(),
                    action = AuditAction.TXN_CREATED,
                    entityType = "ledger_transactions",
                    entityId = entry.id,
                    summary = "${type.name} ${Money.formatRupees(amountPaise)} for ${account.name} (${paymentMethod.label})",
                    afterJson = """{"amountPaise":$amountPaise,"signedDeltaPaise":$signedDelta,"type":"${type.name}"}""",
                    timestampMs = now
                )
            )
            if (shared) {
                val req = CreateTransactionRequestDto(
                    id = entry.id,
                    idempotencyKey = entry.idempotencyKey,
                    accountId = entry.accountId,
                    type = entry.type.name,
                    amountPaise = entry.amountPaise,
                    paymentMethod = entry.paymentMethod.name,
                    description = entry.description,
                    transactionDateMs = entry.transactionDateMs
                )
                db.pendingSyncDao().enqueue(
                    PendingSyncOpEntity(
                        opId = UUID.randomUUID().toString(),
                        idempotencyKey = entry.idempotencyKey,
                        entityType = SyncOpEntityType.TRANSACTION,
                        entityId = entry.id,
                        operation = SyncOpAction.CREATE,
                        payloadJson = moshi.adapter(CreateTransactionRequestDto::class.java).toJson(req),
                        createdAtMs = now,
                        updatedAtMs = now
                    )
                )
            }
            entry
        }
        if (shared) onLocalSyncOpQueued()
        return txn
    }

    override suspend fun reverseTransaction(
        transactionId: String,
        reason: String,
        correctedAmountPaise: Long?,
        correctedDescription: String?
    ): LedgerTransactionEntity {
        val cleanReason = reason.trim()
        require(cleanReason.isNotEmpty()) { "A reason is required to reverse a transaction" }
        if (correctedAmountPaise != null) {
            require(correctedAmountPaise > 0L) { "Corrected amount must be greater than zero" }
        }
        val shared = isSharedActive()

        val reversal = db.withTransaction {
            val original = db.ledgerDao().getById(transactionId)
                ?: throw IllegalArgumentException("Original transaction not found")
            if (original.type == TransactionType.REVERSAL) {
                throw IllegalStateException("A reversal entry cannot itself be reversed")
            }
            if (original.isReversed) {
                throw IllegalStateException("This transaction has already been reversed")
            }
            val account = db.accountDao().getById(original.accountId)
                ?: throw IllegalStateException("Account missing for transaction")

            val now = System.currentTimeMillis()
            val offsetDelta = -original.signedDeltaPaise
            val reversalEntity = LedgerTransactionEntity(
                id = UUID.randomUUID().toString(),
                idempotencyKey = "REV-${original.id}",
                accountId = original.accountId,
                accountCategory = original.accountCategory,
                type = TransactionType.REVERSAL,
                signedDeltaPaise = offsetDelta,
                amountPaise = original.amountPaise,
                transactionDateMs = now,
                description = "Reversal: $cleanReason",
                paymentMethod = original.paymentMethod,
                invoiceId = original.invoiceId,
                invoiceNumber = original.invoiceNumber,
                reversesTransactionId = original.id,
                isReversed = false,
                reversalReason = cleanReason,
                createdAtMs = now,
                updatedAtMs = now,
                syncState = if (shared) SyncState.PENDING_SYNC else SyncState.LOCAL_ONLY
            )

            db.ledgerDao().markReversed(original.id, cleanReason, now)
            db.ledgerDao().insert(reversalEntity)
            db.accountDao().adjustBalance(original.accountId, offsetDelta, now)

            var correctedId: String? = null
            if (correctedAmountPaise != null) {
                val correctedDelta = computeSignedDelta(
                    original.accountCategory,
                    original.type,
                    correctedAmountPaise
                )
                val correctedTxn = LedgerTransactionEntity(
                    id = UUID.randomUUID().toString(),
                    idempotencyKey = "CORR-${original.id}-$now",
                    accountId = original.accountId,
                    accountCategory = original.accountCategory,
                    type = original.type,
                    signedDeltaPaise = correctedDelta,
                    amountPaise = correctedAmountPaise,
                    transactionDateMs = now,
                    description = (correctedDescription?.trim().orEmpty().ifEmpty {
                        original.description.ifEmpty { "Corrected entry" }
                    }) + " (Corrected)",
                    paymentMethod = original.paymentMethod,
                    invoiceId = original.invoiceId,
                    invoiceNumber = original.invoiceNumber,
                    createdAtMs = now + 1,
                    updatedAtMs = now + 1,
                    syncState = if (shared) SyncState.PENDING_SYNC else SyncState.LOCAL_ONLY
                )
                db.ledgerDao().insert(correctedTxn)
                db.accountDao().adjustBalance(original.accountId, correctedDelta, now + 1)
                correctedId = correctedTxn.id
            }

            db.auditDao().insert(
                AuditLogEntity(
                    id = UUID.randomUUID().toString(),
                    action = AuditAction.TXN_REVERSED,
                    entityType = "ledger_transactions",
                    entityId = original.id,
                    summary = "Reversed ${Money.formatRupees(original.amountPaise)} on ${account.name}: $cleanReason" +
                        if (correctedAmountPaise != null) " (Corrected to ${Money.formatRupees(correctedAmountPaise)})" else "",
                    beforeJson = """{"id":"${original.id}","amountPaise":${original.amountPaise},"delta":${original.signedDeltaPaise}}""",
                    afterJson = """{"reversalId":"${reversalEntity.id}","correctedAmountPaise":${correctedAmountPaise ?: 0}}""",
                    timestampMs = now
                )
            )
            if (shared) {
                val req = ReverseTransactionRequestDto(
                    idempotencyKey = reversalEntity.idempotencyKey,
                    reversalId = reversalEntity.id,
                    reason = cleanReason,
                    correctedTransactionId = correctedId,
                    correctedAmountPaise = correctedAmountPaise,
                    correctedDescription = correctedDescription?.trim()?.takeIf { it.isNotEmpty() }
                )
                db.pendingSyncDao().enqueue(
                    PendingSyncOpEntity(
                        opId = UUID.randomUUID().toString(),
                        idempotencyKey = reversalEntity.idempotencyKey,
                        entityType = SyncOpEntityType.REVERSAL,
                        entityId = original.id,
                        operation = SyncOpAction.REVERSE,
                        payloadJson = moshi.adapter(ReverseTransactionRequestDto::class.java).toJson(req),
                        createdAtMs = now,
                        updatedAtMs = now
                    )
                )
            }
            reversalEntity
        }
        if (shared) onLocalSyncOpQueued()
        return reversal
    }

    override suspend fun verifyAccountBalanceIntegrity(accountId: String): Boolean {
        val account = db.accountDao().getById(accountId) ?: return false
        val summed = db.ledgerDao().computeExactAccountBalance(accountId)
        return account.balancePaise == summed
    }

    override suspend fun createInvoice(
        customerAccountId: String?,
        patientName: String,
        patientAddress: String,
        patientPhone: String,
        doctorName: String,
        doctorRegNo: String,
        invoiceDateMs: Long,
        remark: String,
        lines: List<InvoiceLineInput>,
        postToCustomerKhata: Boolean,
        idempotencyKey: String
    ): InvoiceWithItems {
        require(patientName.trim().isNotEmpty()) { "Patient / customer name is required" }
        require(lines.isNotEmpty()) { "At least one product line item is required" }
        if (postToCustomerKhata && customerAccountId == null) {
            throw IllegalArgumentException("Select a Customer Khata account to post this bill to credit")
        }

        val computed = InvoiceCalculator.calculate(lines)
        val shared = isSharedActive()

        val result = db.withTransaction {
            val existingInvoice = db.invoiceDao().getByIdempotencyKey(idempotencyKey)
            if (existingInvoice != null) {
                throw DuplicateTransactionException("Invoice was already saved.")
            }

            val settings = db.settingsDao().getSettings() ?: BusinessSettingsEntity().also {
                db.settingsDao().upsert(it)
            }
            val now = System.currentTimeMillis()
            val invoiceId = UUID.randomUUID().toString()

            // In SHARED_ACTIVE mode, desktop assigns the authoritative sequential number.
            // Locally we assign a clear provisional draft number until synced.
            val provisionalNum = if (shared) {
                "DRAFT-${invoiceId.replace("-", "").take(6).uppercase(Locale.US)}"
            } else {
                null
            }
            val invoiceNumber = provisionalNum ?: run {
                val paddedSeq = settings.nextInvoiceSequence.toString()
                    .padStart(settings.invoiceSequencePadding.coerceIn(1, 10), '0')
                "${settings.invoicePrefix.trim()}$paddedSeq"
            }

            var postedLedgerId: String? = null
            var ledgerIdempotencyKey: String? = null
            if (postToCustomerKhata && customerAccountId != null && computed.grandTotalPaise > 0L) {
                val txnKey = if (shared) "INV-TXN-$idempotencyKey" else idempotencyKey
                val dup = db.ledgerDao().getByIdempotencyKey(txnKey)
                if (dup != null) {
                    throw DuplicateTransactionException("Invoice was already posted.")
                }
                val account = db.accountDao().getById(customerAccountId)
                    ?: throw IllegalArgumentException("Selected customer account not found")
                require(account.category == AccountCategory.CUSTOMER) {
                    "Invoices can only be posted to Customer accounts"
                }
                val ledgerTxn = LedgerTransactionEntity(
                    id = UUID.randomUUID().toString(),
                    idempotencyKey = txnKey,
                    accountId = customerAccountId,
                    accountCategory = AccountCategory.CUSTOMER,
                    type = TransactionType.CUSTOMER_CREDIT,
                    signedDeltaPaise = computed.grandTotalPaise,
                    amountPaise = computed.grandTotalPaise,
                    transactionDateMs = invoiceDateMs,
                    description = "Invoice $invoiceNumber",
                    paymentMethod = PaymentMethod.CREDIT_BILL,
                    invoiceId = invoiceId,
                    invoiceNumber = invoiceNumber,
                    createdAtMs = now,
                    updatedAtMs = now,
                    syncState = if (shared) SyncState.PENDING_SYNC else SyncState.LOCAL_ONLY
                )
                db.ledgerDao().insert(ledgerTxn)
                db.accountDao().adjustBalance(customerAccountId, computed.grandTotalPaise, now)
                postedLedgerId = ledgerTxn.id
                ledgerIdempotencyKey = txnKey
            }

            val invoiceEntity = InvoiceEntity(
                id = invoiceId,
                invoiceNumber = invoiceNumber,
                invoiceDateMs = invoiceDateMs,
                customerAccountId = customerAccountId,
                patientName = patientName.trim(),
                patientAddress = patientAddress.trim(),
                patientPhone = patientPhone.trim(),
                doctorName = doctorName.trim(),
                doctorRegNo = doctorRegNo.trim(),
                subTotalPaise = computed.subTotalPaise,
                discountTotalPaise = computed.discountTotalPaise,
                taxableTotalPaise = computed.taxableTotalPaise,
                sgstTotalPaise = computed.sgstTotalPaise,
                cgstTotalPaise = computed.cgstTotalPaise,
                roundOffPaise = computed.roundOffPaise,
                grandTotalPaise = computed.grandTotalPaise,
                amountInWords = computed.amountInWords,
                remark = remark.trim(),
                postedToLedger = postedLedgerId != null,
                ledgerTransactionId = postedLedgerId,
                createdAtMs = now,
                syncState = if (shared) SyncState.PENDING_SYNC else SyncState.LOCAL_ONLY,
                status = if (shared) InvoiceStatus.PROVISIONAL else InvoiceStatus.FINAL,
                isProvisional = shared,
                provisionalNumber = provisionalNum,
                idempotencyKey = idempotencyKey
            )

            val itemEntities = computed.lines.map { line ->
                InvoiceItemEntity(
                    id = UUID.randomUUID().toString(),
                    invoiceId = invoiceId,
                    serialNo = line.serialNo,
                    productName = line.productName,
                    packSize = line.packSize,
                    hsnCode = line.hsnCode,
                    batchNo = line.batchNo,
                    expiryText = line.expiryText,
                    quantity = line.quantity,
                    mrpPaise = line.mrpPaise,
                    discountBps = line.discountBps,
                    sgstBps = line.sgstBps,
                    cgstBps = line.cgstBps,
                    grossPaise = line.grossPaise,
                    discountPaise = line.discountPaise,
                    netAmountPaise = line.netAmountPaise,
                    taxablePaise = line.taxablePaise,
                    sgstPaise = line.sgstPaise,
                    cgstPaise = line.cgstPaise
                )
            }

            db.invoiceDao().insertInvoice(invoiceEntity)
            db.invoiceDao().insertItems(itemEntities)
            if (!shared) {
                db.settingsDao().incrementInvoiceSequence(now)
            }
            db.auditDao().insert(
                AuditLogEntity(
                    id = UUID.randomUUID().toString(),
                    action = AuditAction.INVOICE_CREATED,
                    entityType = "invoices",
                    entityId = invoiceId,
                    summary = "Created Invoice $invoiceNumber for ${invoiceEntity.patientName} (${Money.formatRupees(invoiceEntity.grandTotalPaise)})",
                    timestampMs = now
                )
            )
            if (shared) {
                // CRITICAL: Queue ONLY ONE INVOICE/CREATE op carrying ledgerTransactionId & ledgerIdempotencyKey
                // so desktop creates both invoice + linked credit atomically with ZERO duplicate Khata credits.
                val req = CreateInvoiceRequestDto(
                    id = invoiceId,
                    idempotencyKey = idempotencyKey,
                    provisionalNumber = provisionalNum,
                    invoiceDateMs = invoiceDateMs,
                    customerAccountId = customerAccountId,
                    patientName = invoiceEntity.patientName,
                    patientAddress = invoiceEntity.patientAddress,
                    patientPhone = invoiceEntity.patientPhone,
                    doctorName = invoiceEntity.doctorName,
                    doctorRegNo = invoiceEntity.doctorRegNo,
                    remark = invoiceEntity.remark,
                    postToCustomerKhata = postedLedgerId != null,
                    ledgerTransactionId = postedLedgerId,
                    ledgerIdempotencyKey = ledgerIdempotencyKey,
                    items = lines.map { line ->
                        InvoiceItemInputDto(
                            productName = line.productName,
                            packSize = line.packSize,
                            hsnCode = line.hsnCode,
                            batchNo = line.batchNo,
                            expiryText = line.expiryText,
                            quantity = line.quantity,
                            mrpPaise = line.mrpPaise,
                            discountBps = line.discountBps,
                            sgstBps = line.sgstBps,
                            cgstBps = line.cgstBps
                        )
                    }
                )
                db.pendingSyncDao().enqueue(
                    PendingSyncOpEntity(
                        opId = UUID.randomUUID().toString(),
                        idempotencyKey = idempotencyKey,
                        entityType = SyncOpEntityType.INVOICE,
                        entityId = invoiceId,
                        operation = SyncOpAction.CREATE,
                        payloadJson = moshi.adapter(CreateInvoiceRequestDto::class.java).toJson(req),
                        createdAtMs = now,
                        updatedAtMs = now
                    )
                )
            }
            InvoiceWithItems(invoiceEntity, itemEntities)
        }
        if (shared) onLocalSyncOpQueued()
        return result
    }

    override suspend fun cancelInvoice(
        invoiceId: String,
        reason: String
    ): InvoiceWithItems {
        val cleanReason = reason.trim()
        require(cleanReason.isNotEmpty()) { "Cancellation reason is required" }
        val shared = isSharedActive()
        val now = System.currentTimeMillis()

        val updated = db.withTransaction {
            val current = db.invoiceDao().getByIdWithItems(invoiceId)
                ?: throw IllegalArgumentException("Invoice not found")
            val inv = current.invoice
            if (inv.status == InvoiceStatus.CANCELLED) {
                throw IllegalStateException("Invoice ${inv.invoiceNumber} is already cancelled")
            }

            var reversalId: String? = null
            val linkedTxnId = inv.ledgerTransactionId
            if (inv.postedToLedger && linkedTxnId != null) {
                val origTxn = db.ledgerDao().getById(linkedTxnId)
                if (origTxn != null && !origTxn.isReversed) {
                    val rev = LedgerTransactionEntity(
                        id = UUID.randomUUID().toString(),
                        idempotencyKey = "REV-INV-${inv.id}",
                        accountId = origTxn.accountId,
                        accountCategory = origTxn.accountCategory,
                        type = TransactionType.REVERSAL,
                        signedDeltaPaise = -origTxn.signedDeltaPaise,
                        amountPaise = origTxn.amountPaise,
                        transactionDateMs = now,
                        description = "Cancelled Invoice ${inv.invoiceNumber}: $cleanReason",
                        paymentMethod = origTxn.paymentMethod,
                        invoiceId = inv.id,
                        invoiceNumber = inv.invoiceNumber,
                        reversesTransactionId = origTxn.id,
                        isReversed = false,
                        reversalReason = cleanReason,
                        createdAtMs = now,
                        updatedAtMs = now,
                        syncState = if (shared) SyncState.PENDING_SYNC else SyncState.LOCAL_ONLY
                    )
                    db.ledgerDao().markReversed(origTxn.id, "Invoice cancelled: $cleanReason", now)
                    db.ledgerDao().insert(rev)
                    db.accountDao().adjustBalance(origTxn.accountId, -origTxn.signedDeltaPaise, now)
                    reversalId = rev.id
                }
            }

            val cancelledEntity = inv.copy(
                status = InvoiceStatus.CANCELLED,
                cancelledAtMs = now,
                cancellationReason = cleanReason,
                reversalTransactionId = reversalId,
                syncState = if (shared) SyncState.PENDING_SYNC else inv.syncState
            )
            db.invoiceDao().upsertInvoice(cancelledEntity)
            db.auditDao().insert(
                AuditLogEntity(
                    id = UUID.randomUUID().toString(),
                    action = AuditAction.INVOICE_CANCELLED,
                    entityType = "invoices",
                    entityId = inv.id,
                    summary = "Cancelled Invoice ${inv.invoiceNumber} (${inv.patientName}): $cleanReason",
                    timestampMs = now
                )
            )
            if (shared) {
                val cancelKey = "CANCEL-INV-${inv.id}"
                val req = CancelInvoiceRequestDto(
                    idempotencyKey = cancelKey,
                    reason = cleanReason,
                    reversalTransactionId = reversalId
                )
                db.pendingSyncDao().enqueue(
                    PendingSyncOpEntity(
                        opId = UUID.randomUUID().toString(),
                        idempotencyKey = cancelKey,
                        entityType = SyncOpEntityType.INVOICE_CANCEL,
                        entityId = inv.id,
                        operation = SyncOpAction.CANCEL,
                        payloadJson = moshi.adapter(CancelInvoiceRequestDto::class.java).toJson(req),
                        createdAtMs = now,
                        updatedAtMs = now
                    )
                )
            }
            InvoiceWithItems(cancelledEntity, current.items)
        }
        if (shared) onLocalSyncOpQueued()
        return updated
    }

    override suspend fun updateBusinessSettings(settings: BusinessSettingsEntity) {
        require(settings.businessName.trim().isNotEmpty()) { "Business name is required" }
        require(settings.nextInvoiceSequence > 0L) { "Invoice sequence must be positive" }
        val now = System.currentTimeMillis()
        val shared = isSharedActive()
        val sanitized = settings.copy(
            id = 1,
            businessName = settings.businessName.trim(),
            addressLine1 = settings.addressLine1.trim(),
            addressLine2 = settings.addressLine2.trim(),
            phone = settings.phone.trim(),
            gstin = settings.gstin.trim().uppercase(Locale.US),
            drugLicenceNo = settings.drugLicenceNo.trim(),
            invoicePrefix = settings.invoicePrefix.trim(),
            upiId = settings.upiId.trim(),
            upiPayeeName = settings.upiPayeeName.trim(),
            updatedAtMs = now
        )
        db.withTransaction {
            val previousVersion = db.settingsDao().getSettings()?.recordVersion ?: sanitized.recordVersion
            db.settingsDao().upsert(sanitized)
            db.auditDao().insert(
                AuditLogEntity(
                    id = UUID.randomUUID().toString(),
                    action = AuditAction.SETTINGS_UPDATED,
                    entityType = "business_settings",
                    entityId = "1",
                    summary = "Updated business profile / billing settings (${sanitized.businessName})",
                    timestampMs = now
                )
            )
            if (shared) {
                val key = UUID.randomUUID().toString()
                val req = UpdateSettingsRequestDto(
                    expectedVersion = previousVersion,
                    businessName = sanitized.businessName,
                    addressLine1 = sanitized.addressLine1,
                    addressLine2 = sanitized.addressLine2,
                    phone = sanitized.phone,
                    gstin = sanitized.gstin,
                    drugLicenceNo = sanitized.drugLicenceNo,
                    invoicePrefix = sanitized.invoicePrefix,
                    nextInvoiceSequence = sanitized.nextInvoiceSequence,
                    invoiceSequencePadding = sanitized.invoiceSequencePadding,
                    defaultSgstBps = sanitized.defaultSgstBps,
                    defaultCgstBps = sanitized.defaultCgstBps,
                    upiId = sanitized.upiId,
                    upiPayeeName = sanitized.upiPayeeName,
                    showPaymentQr = sanitized.showPaymentQr,
                    dynamicQrAmount = sanitized.dynamicQrAmount,
                    termsText = sanitized.termsText,
                    footerGreeting = sanitized.footerGreeting
                )
                db.pendingSyncDao().enqueue(
                    PendingSyncOpEntity(
                        opId = UUID.randomUUID().toString(),
                        idempotencyKey = key,
                        entityType = SyncOpEntityType.SETTINGS,
                        entityId = "1",
                        operation = SyncOpAction.UPDATE,
                        payloadJson = moshi.adapter(UpdateSettingsRequestDto::class.java).toJson(req),
                        expectedVersion = previousVersion,
                        createdAtMs = now,
                        updatedAtMs = now
                    )
                )
            }
        }
        if (shared) onLocalSyncOpQueued()
    }

    override suspend fun generateFinancialReport(
        fromDateMs: Long,
        toDateMs: Long
    ): FinancialReport {
        val accounts = db.accountDao().getAllSnapshot().filter { it.isActive }
        val txns = db.ledgerDao().getInDateRange(fromDateMs, toDateMs)
        val invoices = db.invoiceDao().getInvoicesInRange(fromDateMs, toDateMs)
            .filter { it.status != InvoiceStatus.CANCELLED }

        val customers = accounts.filter { it.category == AccountCategory.CUSTOMER }
        val suppliers = accounts.filter { it.category == AccountCategory.SUPPLIER }

        val periodCustomerCredit = txns
            .filter { it.accountCategory == AccountCategory.CUSTOMER && it.signedDeltaPaise > 0L && it.type != TransactionType.REVERSAL }
            .sumOf { it.amountPaise }
        val periodCustomerPayments = txns
            .filter { it.accountCategory == AccountCategory.CUSTOMER && it.signedDeltaPaise < 0L && it.type != TransactionType.REVERSAL }
            .sumOf { it.amountPaise }
        val periodSupplierCredit = txns
            .filter { it.accountCategory == AccountCategory.SUPPLIER && it.signedDeltaPaise > 0L && it.type != TransactionType.REVERSAL }
            .sumOf { it.amountPaise }
        val periodSupplierPayments = txns
            .filter { it.accountCategory == AccountCategory.SUPPLIER && it.signedDeltaPaise < 0L && it.type != TransactionType.REVERSAL }
            .sumOf { it.amountPaise }

        return FinancialReport(
            fromDateMs = fromDateMs,
            toDateMs = toDateMs,
            totalCustomerReceivablePaise = customers.filter { it.balancePaise > 0L }.sumOf { it.balancePaise },
            totalSupplierPayablePaise = suppliers.filter { it.balancePaise > 0L }.sumOf { it.balancePaise },
            periodCustomerCreditPaise = periodCustomerCredit,
            periodCustomerPaymentsPaise = periodCustomerPayments,
            periodSupplierCreditPaise = periodSupplierCredit,
            periodSupplierPaymentsPaise = periodSupplierPayments,
            periodInvoiceCount = invoices.size,
            periodInvoiceGrandTotalPaise = invoices.sumOf { it.grandTotalPaise },
            periodTaxablePaise = invoices.sumOf { it.taxableTotalPaise },
            periodSgstPaise = invoices.sumOf { it.sgstTotalPaise },
            periodCgstPaise = invoices.sumOf { it.cgstTotalPaise },
            periodDiscountPaise = invoices.sumOf { it.discountTotalPaise },
            topReceivables = customers.filter { it.balancePaise > 0L }.sortedByDescending { it.balancePaise }.take(8),
            topPayables = suppliers.filter { it.balancePaise > 0L }.sortedByDescending { it.balancePaise }.take(8)
        )
    }

    override suspend fun exportEncryptedBackup(
        passphrase: String,
        fileName: String
    ): EncryptedBackupResult {
        val now = System.currentTimeMillis()
        val snapshot = db.withTransaction {
            val settings = db.settingsDao().getSettings() ?: BusinessSettingsEntity()
            KhataBackupSnapshot(
                schemaVersion = 3,
                exportedAtMs = now,
                businessSettings = settings,
                accounts = db.accountDao().getAllSnapshot(),
                ledgerTransactions = db.ledgerDao().getAllSnapshot(),
                invoices = db.invoiceDao().getAllInvoicesSnapshot(),
                invoiceItems = db.invoiceDao().getAllItemsSnapshot(),
                auditLogs = db.auditDao().getAllSnapshot(),
                backupHistory = db.backupHistoryDao().getAllSnapshot()
            )
        }

        val result = backupManager.encryptSnapshot(snapshot, passphrase)

        db.withTransaction {
            db.backupHistoryDao().insert(
                BackupHistoryEntity(
                    id = UUID.randomUUID().toString(),
                    type = BackupType.EXPORT,
                    fileName = fileName,
                    recordCount = result.recordCount,
                    checksumSha256 = result.sha256Hex,
                    status = "SUCCESS",
                    timestampMs = now,
                    notes = "AES-256-GCM encrypted backup exported"
                )
            )
            db.auditDao().insert(
                AuditLogEntity(
                    id = UUID.randomUUID().toString(),
                    action = AuditAction.BACKUP_EXPORTED,
                    entityType = "backup",
                    entityId = fileName,
                    summary = "Exported encrypted backup ($fileName, ${result.recordCount} records)",
                    timestampMs = now
                )
            )
        }
        return result
    }

    override suspend fun restoreEncryptedBackup(
        encryptedBytes: ByteArray,
        passphrase: String,
        fileName: String
    ): Int {
        val (snapshot, sha256Hex) = backupManager.decryptSnapshot(encryptedBytes, passphrase)
        val now = System.currentTimeMillis()
        val sanitizedInvoices = snapshot.invoices.map { inv ->
            if (inv.idempotencyKey.isBlank()) inv.copy(idempotencyKey = inv.id) else inv
        }

        db.withTransaction {
            db.invoiceDao().clearAllItems()
            db.invoiceDao().clearAllInvoices()
            db.ledgerDao().clearAll()
            db.accountDao().clearAll()
            db.auditDao().clearAll()
            db.backupHistoryDao().clearAll()

            db.settingsDao().upsert(snapshot.businessSettings)
            db.accountDao().insertAll(snapshot.accounts)
            db.ledgerDao().insertAll(snapshot.ledgerTransactions)
            db.invoiceDao().insertAllInvoices(sanitizedInvoices)
            db.invoiceDao().insertAllItems(snapshot.invoiceItems)
            db.auditDao().insertAll(snapshot.auditLogs)
            db.backupHistoryDao().insertAll(snapshot.backupHistory)

            db.backupHistoryDao().insert(
                BackupHistoryEntity(
                    id = UUID.randomUUID().toString(),
                    type = BackupType.RESTORE,
                    fileName = fileName,
                    recordCount = snapshot.totalRecordCount(),
                    checksumSha256 = sha256Hex,
                    status = "SUCCESS",
                    timestampMs = now,
                    notes = "Verified SHA-256 & restored from backup dated ${Money.formatDateTimeDisplay(snapshot.exportedAtMs)}"
                )
            )
            db.auditDao().insert(
                AuditLogEntity(
                    id = UUID.randomUUID().toString(),
                    action = AuditAction.BACKUP_RESTORED,
                    entityType = "backup",
                    entityId = fileName,
                    summary = "Restored encrypted backup ($fileName, ${snapshot.totalRecordCount()} records)",
                    timestampMs = now
                )
            )
        }
        return snapshot.totalRecordCount()
    }

    override suspend fun decryptBackupSnapshot(
        encryptedBytes: ByteArray,
        passphrase: String
    ): KhataBackupSnapshot {
        return backupManager.decryptSnapshot(encryptedBytes, passphrase).first
    }

    private fun computeSignedDelta(
        category: AccountCategory,
        type: TransactionType,
        amountPaise: Long
    ): Long {
        return when (category) {
            AccountCategory.CUSTOMER -> when (type) {
                TransactionType.CUSTOMER_CREDIT -> amountPaise
                TransactionType.CUSTOMER_PAYMENT -> -amountPaise
                else -> throw IllegalArgumentException("Invalid transaction type $type for CUSTOMER account")
            }
            AccountCategory.SUPPLIER -> when (type) {
                TransactionType.SUPPLIER_CREDIT -> amountPaise
                TransactionType.SUPPLIER_PAYMENT -> -amountPaise
                else -> throw IllegalArgumentException("Invalid transaction type $type for SUPPLIER account")
            }
        }
    }
}
