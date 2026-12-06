package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.domain.model.AccountCategory
import com.example.domain.model.InvoiceStatus
import com.example.domain.model.PendingSyncStatus
import com.example.domain.model.SyncMode
import com.example.domain.model.SyncOpEntityType
import com.example.domain.model.SyncState
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE category = :category AND isActive = 1 ORDER BY updatedAtMs DESC")
    fun observeByCategory(category: AccountCategory): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE isActive = 1 ORDER BY name ASC")
    fun observeAllActive(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE id = :id")
    fun observeById(id: String): Flow<AccountEntity?>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun getById(id: String): AccountEntity?

    @Query("SELECT * FROM accounts ORDER BY createdAtMs ASC")
    suspend fun getAllSnapshot(): List<AccountEntity>

    @Query("SELECT COALESCE(SUM(CASE WHEN balancePaise > 0 THEN balancePaise ELSE 0 END), 0) FROM accounts WHERE category = :category AND isActive = 1")
    fun observeTotalPositiveBalance(category: AccountCategory): Flow<Long>

    @Query("SELECT COALESCE(SUM(CASE WHEN balancePaise > 0 THEN balancePaise ELSE 0 END), 0) FROM accounts WHERE category = :category AND isActive = 1")
    suspend fun getTotalPositiveBalance(category: AccountCategory): Long

    @Query("SELECT COUNT(*) FROM accounts")
    suspend fun getCount(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(account: AccountEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: AccountEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(accounts: List<AccountEntity>)

    @Update
    suspend fun update(account: AccountEntity)

    @Query("UPDATE accounts SET balancePaise = balancePaise + :deltaPaise, updatedAtMs = :updatedAtMs WHERE id = :accountId")
    suspend fun adjustBalance(accountId: String, deltaPaise: Long, updatedAtMs: Long)

    @Query("UPDATE accounts SET balancePaise = :balancePaise, updatedAtMs = :updatedAtMs WHERE id = :accountId")
    suspend fun setBalanceExact(accountId: String, balancePaise: Long, updatedAtMs: Long)

    @Query("UPDATE accounts SET syncState = :syncState WHERE id = :accountId")
    suspend fun updateSyncState(accountId: String, syncState: SyncState)

    @Query("DELETE FROM accounts")
    suspend fun clearAll()
}

@Dao
interface LedgerDao {
    @Query("SELECT * FROM ledger_transactions WHERE accountId = :accountId ORDER BY transactionDateMs DESC, createdAtMs DESC")
    fun observeForAccount(accountId: String): Flow<List<LedgerTransactionEntity>>

    @Query(
        """
        SELECT t.*, a.name AS accountName, a.phone AS accountPhone
        FROM ledger_transactions t
        INNER JOIN accounts a ON a.id = t.accountId
        WHERE t.accountCategory = :category
        ORDER BY t.transactionDateMs DESC, t.createdAtMs DESC
        LIMIT :limit
        """
    )
    fun observeRecentByCategory(category: AccountCategory, limit: Int = 10): Flow<List<TransactionWithAccount>>

    @Query(
        """
        SELECT t.*, a.name AS accountName, a.phone AS accountPhone
        FROM ledger_transactions t
        INNER JOIN accounts a ON a.id = t.accountId
        WHERE t.transactionDateMs >= :startOfDayMs
        ORDER BY t.transactionDateMs DESC, t.createdAtMs DESC
        """
    )
    fun observeSince(startOfDayMs: Long): Flow<List<TransactionWithAccount>>

    @Query("SELECT * FROM ledger_transactions WHERE id = :id")
    suspend fun getById(id: String): LedgerTransactionEntity?

    @Query("SELECT * FROM ledger_transactions WHERE idempotencyKey = :key LIMIT 1")
    suspend fun getByIdempotencyKey(key: String): LedgerTransactionEntity?

    @Query("SELECT COALESCE(SUM(signedDeltaPaise), 0) FROM ledger_transactions WHERE accountId = :accountId")
    suspend fun computeExactAccountBalance(accountId: String): Long

    @Query("SELECT * FROM ledger_transactions ORDER BY createdAtMs ASC")
    suspend fun getAllSnapshot(): List<LedgerTransactionEntity>

    @Query("SELECT COUNT(*) FROM ledger_transactions")
    suspend fun getCount(): Int

    @Query("SELECT * FROM ledger_transactions WHERE transactionDateMs BETWEEN :fromMs AND :toMs ORDER BY transactionDateMs DESC")
    suspend fun getInDateRange(fromMs: Long, toMs: Long): List<LedgerTransactionEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(transaction: LedgerTransactionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(transaction: LedgerTransactionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(transactions: List<LedgerTransactionEntity>)

    @Query("UPDATE ledger_transactions SET isReversed = 1, reversalReason = :reason, updatedAtMs = :updatedAtMs WHERE id = :id")
    suspend fun markReversed(id: String, reason: String, updatedAtMs: Long)

    @Query("UPDATE ledger_transactions SET invoiceNumber = :invoiceNumber, description = :description, syncState = :syncState, serverRevision = :serverRevision, updatedAtMs = :updatedAtMs WHERE id = :id")
    suspend fun finalizeInvoiceTransaction(
        id: String,
        invoiceNumber: String,
        description: String,
        syncState: SyncState,
        serverRevision: Long,
        updatedAtMs: Long
    )

    @Query("DELETE FROM ledger_transactions")
    suspend fun clearAll()
}

@Dao
interface InvoiceDao {
    @Transaction
    @Query("SELECT * FROM invoices ORDER BY invoiceDateMs DESC, createdAtMs DESC")
    fun observeAllWithItems(): Flow<List<InvoiceWithItems>>

    @Transaction
    @Query("SELECT * FROM invoices WHERE id = :id")
    fun observeByIdWithItems(id: String): Flow<InvoiceWithItems?>

    @Transaction
    @Query("SELECT * FROM invoices WHERE id = :id")
    suspend fun getByIdWithItems(id: String): InvoiceWithItems?

    @Query("SELECT * FROM invoices WHERE id = :id")
    suspend fun getInvoiceById(id: String): InvoiceEntity?

    @Query("SELECT * FROM invoices WHERE idempotencyKey = :key LIMIT 1")
    suspend fun getByIdempotencyKey(key: String): InvoiceEntity?

    @Query("SELECT * FROM invoices WHERE invoiceNumber = :invoiceNumber LIMIT 1")
    suspend fun getByInvoiceNumber(invoiceNumber: String): InvoiceEntity?

    @Query("DELETE FROM invoices WHERE id = :invoiceId")
    suspend fun deleteInvoiceById(invoiceId: String)

    @Query("SELECT * FROM invoices ORDER BY createdAtMs ASC")
    suspend fun getAllInvoicesSnapshot(): List<InvoiceEntity>

    @Query("SELECT COUNT(*) FROM invoices")
    suspend fun getCount(): Int

    @Query("SELECT * FROM invoice_items ORDER BY invoiceId ASC, serialNo ASC")
    suspend fun getAllItemsSnapshot(): List<InvoiceItemEntity>

    @Query("SELECT * FROM invoices WHERE invoiceDateMs BETWEEN :fromMs AND :toMs ORDER BY invoiceDateMs DESC")
    suspend fun getInvoicesInRange(fromMs: Long, toMs: Long): List<InvoiceEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertInvoice(invoice: InvoiceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInvoice(invoice: InvoiceEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertItems(items: List<InvoiceItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllInvoices(invoices: List<InvoiceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllItems(items: List<InvoiceItemEntity>)

    @Query("DELETE FROM invoice_items WHERE invoiceId = :invoiceId")
    suspend fun deleteItemsForInvoice(invoiceId: String)

    @Query(
        """
        UPDATE invoices
        SET status = :status,
            cancelledAtMs = :cancelledAtMs,
            cancellationReason = :reason,
            reversalTransactionId = :reversalTransactionId,
            syncState = :syncState,
            serverRevision = :serverRevision
        WHERE id = :invoiceId
        """
    )
    suspend fun markCancelled(
        invoiceId: String,
        status: InvoiceStatus,
        cancelledAtMs: Long,
        reason: String,
        reversalTransactionId: String?,
        syncState: SyncState,
        serverRevision: Long
    )

    @Query("DELETE FROM invoice_items")
    suspend fun clearAllItems()

    @Query("DELETE FROM invoices")
    suspend fun clearAllInvoices()
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM business_settings WHERE id = 1")
    fun observeSettings(): Flow<BusinessSettingsEntity?>

    @Query("SELECT * FROM business_settings WHERE id = 1")
    suspend fun getSettings(): BusinessSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: BusinessSettingsEntity)

    @Query("UPDATE business_settings SET nextInvoiceSequence = nextInvoiceSequence + 1, updatedAtMs = :updatedAtMs WHERE id = 1")
    suspend fun incrementInvoiceSequence(updatedAtMs: Long)
}

@Dao
interface AuditDao {
    @Query("SELECT * FROM audit_logs ORDER BY timestampMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<AuditLogEntity>>

    @Query("SELECT * FROM audit_logs ORDER BY timestampMs ASC")
    suspend fun getAllSnapshot(): List<AuditLogEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(log: AuditLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<AuditLogEntity>)

    @Query("DELETE FROM audit_logs")
    suspend fun clearAll()
}

@Dao
interface BackupHistoryDao {
    @Query("SELECT * FROM backup_history ORDER BY timestampMs DESC LIMIT 50")
    fun observeHistory(): Flow<List<BackupHistoryEntity>>

    @Query("SELECT * FROM backup_history ORDER BY timestampMs ASC")
    suspend fun getAllSnapshot(): List<BackupHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: BackupHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<BackupHistoryEntity>)

    @Query("DELETE FROM backup_history")
    suspend fun clearAll()
}

@Dao
interface PendingSyncDao {
    @Query("SELECT * FROM pending_sync_ops WHERE status != 'CONFLICT' ORDER BY createdAtMs ASC")
    suspend fun getDrainableOpsFifo(): List<PendingSyncOpEntity>

    @Query("SELECT * FROM pending_sync_ops ORDER BY createdAtMs ASC")
    fun observeAllPending(): Flow<List<PendingSyncOpEntity>>

    @Query("SELECT COUNT(*) FROM pending_sync_ops WHERE status != 'CONFLICT'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM pending_sync_ops WHERE status != 'CONFLICT'")
    suspend fun getPendingCount(): Int

    @Query("SELECT COUNT(*) FROM pending_sync_ops WHERE entityType = :entityType AND entityId = :entityId")
    suspend fun countForEntity(entityType: SyncOpEntityType, entityId: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun enqueue(op: PendingSyncOpEntity)

    @Query("UPDATE pending_sync_ops SET status = :status, attemptCount = :attemptCount, nextRetryAtMs = :nextRetryAtMs, lastError = :lastError, updatedAtMs = :updatedAtMs WHERE opId = :opId")
    suspend fun updateAttempt(
        opId: String,
        status: PendingSyncStatus,
        attemptCount: Int,
        nextRetryAtMs: Long,
        lastError: String?,
        updatedAtMs: Long
    )

    @Query("DELETE FROM pending_sync_ops WHERE opId = :opId")
    suspend fun deleteById(opId: String)

    @Query("DELETE FROM pending_sync_ops WHERE entityType = :entityType AND entityId = :entityId")
    suspend fun deleteForEntity(entityType: SyncOpEntityType, entityId: String)

    @Query("DELETE FROM pending_sync_ops")
    suspend fun clearAll()
}

@Dao
interface SyncConflictDao {
    @Query("SELECT * FROM sync_conflicts WHERE resolved = 0 ORDER BY detectedAtMs DESC")
    fun observeOpenConflicts(): Flow<List<SyncConflictEntity>>

    @Query("SELECT COUNT(*) FROM sync_conflicts WHERE resolved = 0")
    fun observeOpenConflictCount(): Flow<Int>

    @Query("SELECT * FROM sync_conflicts WHERE conflictId = :conflictId")
    suspend fun getById(conflictId: String): SyncConflictEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conflict: SyncConflictEntity)

    @Query("UPDATE sync_conflicts SET resolved = 1, resolutionChoice = :choice WHERE conflictId = :conflictId")
    suspend fun markResolved(conflictId: String, choice: String)

    @Query("DELETE FROM sync_conflicts")
    suspend fun clearAll()
}

@Dao
interface SyncMetaDao {
    @Query("SELECT * FROM sync_state_meta WHERE id = 1")
    fun observeMeta(): Flow<SyncStateMetaEntity?>

    @Query("SELECT * FROM sync_state_meta WHERE id = 1")
    suspend fun getMeta(): SyncStateMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(meta: SyncStateMetaEntity)

    @Query("UPDATE sync_state_meta SET lastSyncCursor = :cursor, lastSyncedAtMs = :syncedAtMs, lastError = NULL, certificateAlertMessage = NULL, tokenRevoked = 0 WHERE id = 1")
    suspend fun markSynced(cursor: Long, syncedAtMs: Long)

    @Query("UPDATE sync_state_meta SET lastError = :error WHERE id = 1")
    suspend fun setLastError(error: String?)

    @Query("UPDATE sync_state_meta SET certificateAlertMessage = :alert, lastError = :alert WHERE id = 1")
    suspend fun setCertificateAlert(alert: String?)

    @Query("UPDATE sync_state_meta SET tokenRevoked = :revoked, lastError = :error WHERE id = 1")
    suspend fun setTokenRevoked(revoked: Boolean, error: String?)

    @Query("UPDATE sync_state_meta SET lastResolvedBaseUrl = :baseUrl WHERE id = 1")
    suspend fun updateBaseUrl(baseUrl: String)

    @Query("UPDATE sync_state_meta SET syncMode = :mode, lastSyncCursor = :cursor, migrationBatchId = NULL, migrationCompletedBatches = 0, migrationTotalBatches = 0 WHERE id = 1")
    suspend fun activateSharedMode(mode: SyncMode, cursor: Long)

    @Query("UPDATE sync_state_meta SET syncMode = :mode, migrationBatchId = :batchId, migrationCompletedBatches = :completed, migrationTotalBatches = :total WHERE id = 1")
    suspend fun updateMigrationProgress(mode: SyncMode, batchId: String?, completed: Int, total: Int)

    @Query("UPDATE sync_state_meta SET lastSyncCursor = 0 WHERE id = 1")
    suspend fun resetCursorToZero()
}
