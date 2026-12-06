package com.example.data.sync

import androidx.room.withTransaction
import com.example.data.local.AccountEntity
import com.example.data.local.AppDatabase
import com.example.data.local.AuditLogEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.data.local.InvoiceEntity
import com.example.data.local.InvoiceItemEntity
import com.example.data.local.InvoiceWithItems
import com.example.data.local.LedgerTransactionEntity
import com.example.data.local.PendingSyncOpEntity
import com.example.data.local.SyncConflictEntity
import com.example.data.local.SyncStateMetaEntity
import com.example.data.remote.SyncChangesResponseDto
import com.example.data.remote.SyncTotalsDto
import com.example.data.sync.SyncMappers.toEntities
import com.example.data.sync.SyncMappers.toEntity
import com.example.domain.model.AccountCategory
import com.example.domain.model.PendingSyncStatus
import com.example.domain.model.SyncMode
import com.example.domain.model.SyncOpEntityType
import com.example.domain.model.SyncState
import kotlinx.coroutines.flow.Flow

data class LocalMigrationSnapshot(
    val settings: BusinessSettingsEntity,
    val accounts: List<AccountEntity>,
    val transactions: List<LedgerTransactionEntity>,
    val invoicesWithItems: List<InvoiceWithItems>,
    val auditLogs: List<AuditLogEntity>
)

/**
 * Thrown during incremental delta application when a transaction references an account ID
 * that is not yet present locally in Room. Signals [SyncCoordinator] to reset cursor to 0
 * and recover atomically via a full snapshot pull.
 */
class MissingParentAccountException(
    val accountId: String
) : IllegalStateException("Parent account '$accountId' missing locally; full resync required.")

/**
 * Persistence contract used by [SyncCoordinator] and [MigrationCoordinator].
 * Implemented by [RoomSyncStore] in production and by an in-memory fake in JVM tests.
 */
interface SyncStore {
    suspend fun getMeta(): SyncStateMetaEntity
    fun observeMeta(): Flow<SyncStateMetaEntity?>
    suspend fun saveMeta(meta: SyncStateMetaEntity)
    suspend fun markSynced(cursor: Long, syncedAtMs: Long)
    suspend fun setLastError(error: String?)
    suspend fun setCertificateAlert(alert: String?)
    suspend fun setTokenRevoked(revoked: Boolean, error: String?)
    suspend fun updateBaseUrl(baseUrl: String)
    suspend fun activateSharedMode(cursor: Long)
    suspend fun resetCursorForFullResync() {
        saveMeta(getMeta().copy(lastSyncCursor = 0L))
    }
    suspend fun updateMigrationProgress(mode: SyncMode, batchId: String?, completed: Int, total: Int)

    suspend fun getDrainableOpsFifo(): List<PendingSyncOpEntity>
    fun observePendingCount(): Flow<Int>
    fun observePendingOps(): Flow<List<PendingSyncOpEntity>>
    suspend fun enqueueOp(op: PendingSyncOpEntity)
    suspend fun updateOpAttempt(
        opId: String,
        status: PendingSyncStatus,
        attemptCount: Int,
        nextRetryAtMs: Long,
        lastError: String?,
        updatedAtMs: Long
    )
    suspend fun deleteOp(opId: String)
    suspend fun deleteOpsForEntity(entityType: SyncOpEntityType, entityId: String)
    suspend fun hasPendingOpForEntity(entityType: SyncOpEntityType, entityId: String): Boolean

    fun observeOpenConflicts(): Flow<List<SyncConflictEntity>>
    fun observeOpenConflictCount(): Flow<Int>
    suspend fun upsertConflict(conflict: SyncConflictEntity)
    suspend fun getConflict(conflictId: String): SyncConflictEntity?
    suspend fun markConflictResolved(conflictId: String, choice: String)

    suspend fun applyAccountSynced(account: AccountEntity)
    suspend fun markAccountConflict(accountId: String)
    suspend fun applyTransactionSynced(txn: LedgerTransactionEntity, accountBalancePaise: Long)
    suspend fun applyReversalSynced(
        original: LedgerTransactionEntity,
        reversal: LedgerTransactionEntity,
        corrected: LedgerTransactionEntity?,
        accountBalancePaise: Long,
        auditLog: AuditLogEntity?
    )
    suspend fun applyInvoiceFinalized(
        invoice: InvoiceEntity,
        items: List<InvoiceItemEntity>,
        linkedTransaction: LedgerTransactionEntity?,
        updatedCustomerBalancePaise: Long?
    )
    suspend fun applyInvoiceCancelled(
        invoice: InvoiceEntity,
        items: List<InvoiceItemEntity>,
        reversalTransaction: LedgerTransactionEntity?,
        updatedCustomerBalancePaise: Long?
    )
    suspend fun applySettingsSynced(settings: BusinessSettingsEntity)
    suspend fun applyDeltaChanges(changes: SyncChangesResponseDto)

    suspend fun getLocalAccount(accountId: String): AccountEntity?
    suspend fun getLocalSettings(): BusinessSettingsEntity
    suspend fun loadLocalMigrationSnapshot(): LocalMigrationSnapshot
    suspend fun verifyAllLocalAccountBalances(): List<String>
    suspend fun computeLocalSyncTotals(): SyncTotalsDto? = null
    suspend fun recordAuditLog(log: AuditLogEntity)
}

class RoomSyncStore(private val db: AppDatabase) : SyncStore {

    override suspend fun getMeta(): SyncStateMetaEntity {
        return db.syncMetaDao().getMeta() ?: SyncStateMetaEntity().also {
            db.syncMetaDao().upsert(it)
        }
    }

    override fun observeMeta(): Flow<SyncStateMetaEntity?> = db.syncMetaDao().observeMeta()

    override suspend fun saveMeta(meta: SyncStateMetaEntity) {
        db.syncMetaDao().upsert(meta)
    }

    override suspend fun markSynced(cursor: Long, syncedAtMs: Long) {
        getMeta()
        db.syncMetaDao().markSynced(cursor, syncedAtMs)
    }

    override suspend fun setLastError(error: String?) {
        getMeta()
        db.syncMetaDao().setLastError(error)
    }

    override suspend fun setCertificateAlert(alert: String?) {
        getMeta()
        db.syncMetaDao().setCertificateAlert(alert)
    }

    override suspend fun setTokenRevoked(revoked: Boolean, error: String?) {
        getMeta()
        db.syncMetaDao().setTokenRevoked(revoked, error)
    }

    override suspend fun updateBaseUrl(baseUrl: String) {
        getMeta()
        db.syncMetaDao().updateBaseUrl(baseUrl)
    }

    override suspend fun activateSharedMode(cursor: Long) {
        getMeta()
        db.syncMetaDao().activateSharedMode(SyncMode.SHARED_ACTIVE, cursor)
    }

    override suspend fun resetCursorForFullResync() {
        getMeta()
        db.syncMetaDao().resetCursorToZero()
    }

    override suspend fun updateMigrationProgress(
        mode: SyncMode,
        batchId: String?,
        completed: Int,
        total: Int
    ) {
        getMeta()
        db.syncMetaDao().updateMigrationProgress(mode, batchId, completed, total)
    }

    override suspend fun getDrainableOpsFifo(): List<PendingSyncOpEntity> =
        db.pendingSyncDao().getDrainableOpsFifo()

    override fun observePendingCount(): Flow<Int> = db.pendingSyncDao().observePendingCount()

    override fun observePendingOps(): Flow<List<PendingSyncOpEntity>> =
        db.pendingSyncDao().observeAllPending()

    override suspend fun enqueueOp(op: PendingSyncOpEntity) = db.pendingSyncDao().enqueue(op)

    override suspend fun updateOpAttempt(
        opId: String,
        status: PendingSyncStatus,
        attemptCount: Int,
        nextRetryAtMs: Long,
        lastError: String?,
        updatedAtMs: Long
    ) {
        db.pendingSyncDao().updateAttempt(opId, status, attemptCount, nextRetryAtMs, lastError, updatedAtMs)
    }

    override suspend fun deleteOp(opId: String) = db.pendingSyncDao().deleteById(opId)

    override suspend fun deleteOpsForEntity(entityType: SyncOpEntityType, entityId: String) =
        db.pendingSyncDao().deleteForEntity(entityType, entityId)

    override suspend fun hasPendingOpForEntity(entityType: SyncOpEntityType, entityId: String): Boolean =
        db.pendingSyncDao().countForEntity(entityType, entityId) > 0

    override fun observeOpenConflicts(): Flow<List<SyncConflictEntity>> =
        db.syncConflictDao().observeOpenConflicts()

    override fun observeOpenConflictCount(): Flow<Int> =
        db.syncConflictDao().observeOpenConflictCount()

    override suspend fun upsertConflict(conflict: SyncConflictEntity) =
        db.syncConflictDao().upsert(conflict)

    override suspend fun getConflict(conflictId: String): SyncConflictEntity? =
        db.syncConflictDao().getById(conflictId)

    override suspend fun markConflictResolved(conflictId: String, choice: String) =
        db.syncConflictDao().markResolved(conflictId, choice)

    override suspend fun applyAccountSynced(account: AccountEntity) {
        db.withTransaction {
            db.accountDao().upsert(account.copy(syncState = SyncState.SYNCED))
        }
    }

    override suspend fun markAccountConflict(accountId: String) {
        db.accountDao().updateSyncState(accountId, SyncState.CONFLICT)
    }

    override suspend fun applyTransactionSynced(
        txn: LedgerTransactionEntity,
        accountBalancePaise: Long
    ) {
        db.withTransaction {
            db.ledgerDao().upsert(txn.copy(syncState = SyncState.SYNCED))
            db.accountDao().setBalanceExact(txn.accountId, accountBalancePaise, txn.updatedAtMs)
        }
    }

    override suspend fun applyReversalSynced(
        original: LedgerTransactionEntity,
        reversal: LedgerTransactionEntity,
        corrected: LedgerTransactionEntity?,
        accountBalancePaise: Long,
        auditLog: AuditLogEntity?
    ) {
        db.withTransaction {
            db.ledgerDao().upsert(original.copy(syncState = SyncState.SYNCED))
            db.ledgerDao().upsert(reversal.copy(syncState = SyncState.SYNCED))
            if (corrected != null) {
                db.ledgerDao().upsert(corrected.copy(syncState = SyncState.SYNCED))
            }
            db.accountDao().setBalanceExact(original.accountId, accountBalancePaise, reversal.updatedAtMs)
            if (auditLog != null) {
                db.auditDao().insertAll(listOf(auditLog))
            }
        }
    }

    override suspend fun applyInvoiceFinalized(
        invoice: InvoiceEntity,
        items: List<InvoiceItemEntity>,
        linkedTransaction: LedgerTransactionEntity?,
        updatedCustomerBalancePaise: Long?
    ) {
        db.withTransaction {
            db.invoiceDao().upsertInvoice(invoice.copy(syncState = SyncState.SYNCED, isProvisional = false))
            db.invoiceDao().deleteItemsForInvoice(invoice.id)
            db.invoiceDao().insertAllItems(items)
            if (linkedTransaction != null) {
                db.ledgerDao().upsert(linkedTransaction.copy(syncState = SyncState.SYNCED))
                if (updatedCustomerBalancePaise != null) {
                    db.accountDao().setBalanceExact(
                        linkedTransaction.accountId,
                        updatedCustomerBalancePaise,
                        linkedTransaction.updatedAtMs
                    )
                }
            }
        }
    }

    override suspend fun applyInvoiceCancelled(
        invoice: InvoiceEntity,
        items: List<InvoiceItemEntity>,
        reversalTransaction: LedgerTransactionEntity?,
        updatedCustomerBalancePaise: Long?
    ) {
        db.withTransaction {
            db.invoiceDao().upsertInvoice(invoice.copy(syncState = SyncState.SYNCED))
            if (items.isNotEmpty()) {
                db.invoiceDao().deleteItemsForInvoice(invoice.id)
                db.invoiceDao().insertAllItems(items)
            }
            if (reversalTransaction != null) {
                db.ledgerDao().upsert(reversalTransaction.copy(syncState = SyncState.SYNCED))
                if (updatedCustomerBalancePaise != null) {
                    db.accountDao().setBalanceExact(
                        reversalTransaction.accountId,
                        updatedCustomerBalancePaise,
                        reversalTransaction.updatedAtMs
                    )
                }
            }
        }
    }

    override suspend fun applySettingsSynced(settings: BusinessSettingsEntity) {
        db.settingsDao().upsert(settings)
    }

    override suspend fun applyDeltaChanges(changes: SyncChangesResponseDto) {
        db.withTransaction {
            // 1. Apply accounts first (parent FK for ledger_transactions)
            val serverAccountIds = mutableSetOf<String>()
            for (dto in changes.accounts) {
                serverAccountIds.add(dto.id)
                val hasLocalUpdate = db.pendingSyncDao().countForEntity(SyncOpEntityType.ACCOUNT, dto.id) > 0
                if (!hasLocalUpdate) {
                    db.accountDao().upsert(dto.toEntity())
                } else {
                    // Preserve local pending profile edits while accepting authoritative balance if needed
                    db.accountDao().setBalanceExact(dto.id, dto.balancePaise, dto.updatedAtMs)
                }
            }

            // 2. Apply append-only ledger transactions & verify parent FK before insert
            val affectedAccountIds = mutableSetOf<String>()
            for (dto in changes.transactions) {
                val parentExists = serverAccountIds.contains(dto.accountId) ||
                    db.accountDao().getById(dto.accountId) != null
                if (!parentExists) {
                    throw MissingParentAccountException(dto.accountId)
                }
                db.ledgerDao().upsert(dto.toEntity())
                affectedAccountIds.add(dto.accountId)
            }

            // 3. Apply invoices + items safely (handle unique invoiceNumber collision with stale local ID)
            for (invDto in changes.invoices) {
                val (invEntity, itemEntities) = invDto.toEntities()
                val existingByNumber = db.invoiceDao().getByInvoiceNumber(invEntity.invoiceNumber)
                if (existingByNumber != null && existingByNumber.id != invEntity.id) {
                    db.invoiceDao().deleteInvoiceById(existingByNumber.id)
                }
                db.invoiceDao().upsertInvoice(invEntity)
                db.invoiceDao().deleteItemsForInvoice(invEntity.id)
                db.invoiceDao().insertAllItems(itemEntities)
            }

            // 4. Reconcile exact account balances for every touched or snapshot account
            val serverAccountBalances = changes.accounts.associate { it.id to it.balancePaise }
            val pendingOps = db.pendingSyncDao().getDrainableOpsFifo()
            val accountsToReconcile = LinkedHashSet<String>().apply {
                addAll(affectedAccountIds)
                addAll(serverAccountIds)
                if (changes.isFullSnapshot) {
                    addAll(db.accountDao().getAllSnapshot().map { it.id })
                }
            }
            val now = System.currentTimeMillis()
            for (accountId in accountsToReconcile) {
                val hasPendingLedgerOpForAccount = pendingOps.any { op ->
                    (op.entityType == SyncOpEntityType.TRANSACTION ||
                        op.entityType == SyncOpEntityType.INVOICE ||
                        op.entityType == SyncOpEntityType.REVERSAL ||
                        op.entityType == SyncOpEntityType.INVOICE_CANCEL) &&
                        op.payloadJson.contains(accountId)
                }
                val targetBalance = if (!hasPendingLedgerOpForAccount && serverAccountBalances.containsKey(accountId)) {
                    serverAccountBalances.getValue(accountId)
                } else {
                    db.ledgerDao().computeExactAccountBalance(accountId)
                }
                db.accountDao().setBalanceExact(accountId, targetBalance, now)
            }

            // 5. Apply business settings if no pending local settings edit
            changes.settings?.let { settingsDto ->
                val hasPendingSettings = db.pendingSyncDao().countForEntity(SyncOpEntityType.SETTINGS, "1") > 0
                if (!hasPendingSettings) {
                    db.settingsDao().upsert(settingsDto.toEntity())
                }
            }

            // 6. Apply audit logs
            if (changes.auditLogs.isNotEmpty()) {
                db.auditDao().insertAll(changes.auditLogs.map { it.toEntity() })
            }

            // 7. Advance delta cursor atomically inside the same transaction
            val meta = db.syncMetaDao().getMeta() ?: SyncStateMetaEntity()
            val committedCursor = if (changes.isFullSnapshot) {
                changes.nextCursor
            } else {
                maxOf(meta.lastSyncCursor, changes.nextCursor)
            }
            db.syncMetaDao().upsert(
                meta.copy(
                    lastSyncCursor = committedCursor,
                    lastSyncedAtMs = System.currentTimeMillis(),
                    lastError = null
                )
            )
        }
    }

    override suspend fun getLocalAccount(accountId: String): AccountEntity? =
        db.accountDao().getById(accountId)

    override suspend fun getLocalSettings(): BusinessSettingsEntity =
        db.settingsDao().getSettings() ?: BusinessSettingsEntity()

    override suspend fun loadLocalMigrationSnapshot(): LocalMigrationSnapshot {
        return db.withTransaction {
            val settings = db.settingsDao().getSettings() ?: BusinessSettingsEntity()
            val accounts = db.accountDao().getAllSnapshot()
            val transactions = db.ledgerDao().getAllSnapshot()
            val invoices = db.invoiceDao().getAllInvoicesSnapshot()
            val itemsByInvoice = db.invoiceDao().getAllItemsSnapshot().groupBy { it.invoiceId }
            val invoicesWithItems = invoices.map { inv ->
                InvoiceWithItems(inv, itemsByInvoice[inv.id].orEmpty().sortedBy { it.serialNo })
            }
            val auditLogs = db.auditDao().getAllSnapshot()
            LocalMigrationSnapshot(
                settings = settings,
                accounts = accounts,
                transactions = transactions,
                invoicesWithItems = invoicesWithItems,
                auditLogs = auditLogs
            )
        }
    }

    override suspend fun verifyAllLocalAccountBalances(): List<String> {
        val accounts = db.accountDao().getAllSnapshot()
        val mismatches = mutableListOf<String>()
        for (acc in accounts) {
            val computed = db.ledgerDao().computeExactAccountBalance(acc.id)
            if (acc.balancePaise != computed) {
                mismatches.add("${acc.name}: stored=${acc.balancePaise} vs ledgerSum=$computed")
            }
        }
        return mismatches
    }

    override suspend fun computeLocalSyncTotals(): SyncTotalsDto {
        return db.withTransaction {
            SyncTotalsDto(
                customerReceivablePaise = db.accountDao().getTotalPositiveBalance(AccountCategory.CUSTOMER),
                supplierPayablePaise = db.accountDao().getTotalPositiveBalance(AccountCategory.SUPPLIER),
                accountCount = db.accountDao().getCount(),
                transactionCount = db.ledgerDao().getCount(),
                invoiceCount = db.invoiceDao().getCount()
            )
        }
    }

    override suspend fun recordAuditLog(log: AuditLogEntity) {
        db.auditDao().insertAll(listOf(log))
    }
}
