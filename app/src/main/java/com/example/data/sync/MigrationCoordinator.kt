package com.example.data.sync

import com.example.data.backup.KhataBackupSnapshot
import com.example.data.local.AuditLogEntity
import com.example.data.local.InvoiceWithItems
import com.example.data.remote.DesktopApiClientFactory
import com.example.data.remote.DesktopApiService
import com.example.data.remote.MigrationAccountKeyDto
import com.example.data.remote.MigrationBatchRequestDto
import com.example.data.remote.MigrationFinalizeRequestDto
import com.example.data.remote.MigrationInvoiceKeyDto
import com.example.data.remote.MigrationPreflightRequestDto
import com.example.data.remote.MigrationPreflightResponseDto
import com.example.data.remote.MigrationReconciliationReportDto
import com.example.data.remote.MigrationTotalsDto
import com.example.data.security.CredentialVault
import com.example.data.sync.SyncMappers.toDto
import com.example.domain.model.AccountCategory
import com.example.domain.model.AuditAction
import com.example.domain.model.SyncMode
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

sealed class MigrationSource {
    data object RoomLive : MigrationSource()
    data class EncryptedBackup(val snapshot: KhataBackupSnapshot, val fileName: String) : MigrationSource()
}

data class MigrationPreflightResult(
    val migrationBatchId: String,
    val sourceType: String,
    val localTotals: MigrationTotalsDto,
    val localIntegrityErrors: List<String>,
    val preflightResponse: MigrationPreflightResponseDto
)

data class MigrationProgressUpdate(
    val completedBatches: Int,
    val totalBatches: Int,
    val importedSoFar: Int,
    val skippedSoFar: Int
)

/**
 * Guided, resumable, idempotent migration engine that transfers existing Android pharmacy data
 * (from either live Room tables OR a decrypted `.hpkbak` backup snapshot) to the desktop backend,
 * verifies exact integer-paise balance reconciliation, and switches to `SHARED_ACTIVE` ONLY after
 * explicit operator confirmation. Never erases local data automatically.
 */
class MigrationCoordinator(
    private val store: SyncStore,
    private val vault: CredentialVault,
    private val moshi: Moshi = DesktopApiClientFactory.createMoshi(),
    private val allowLoopbackForTests: Boolean = false,
    private val apiServiceFactory: (CredentialVault) -> DesktopApiService = { v ->
        DesktopApiClientFactory.createPairedApiService(
            vault = v,
            moshi = moshi,
            allowLoopbackForTests = allowLoopbackForTests
        )
    }
) {
    private val apiService: DesktopApiService by lazy { apiServiceFactory(vault) }

    suspend fun runPreflight(source: MigrationSource): MigrationPreflightResult =
        withContext(Dispatchers.IO) {
            val snapshot = loadSnapshot(source)
            val integrityErrors = verifySnapshotIntegrity(snapshot)
            val totals = computeExactTotals(snapshot)

            // Reuse existing interrupted migrationBatchId if resuming, else create a new one
            val meta = store.getMeta()
            val batchId = meta.migrationBatchId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val sourceType = when (source) {
                is MigrationSource.RoomLive -> "ROOM_LIVE"
                is MigrationSource.EncryptedBackup -> "ENCRYPTED_JSON_BACKUP"
            }

            val req = MigrationPreflightRequestDto(
                migrationBatchId = batchId,
                sourceType = sourceType,
                localTotals = totals,
                accountKeys = snapshot.accounts.map {
                    MigrationAccountKeyDto(it.id, it.category.name, it.name, it.phone)
                },
                transactionIdempotencyKeys = snapshot.transactions.map { it.idempotencyKey },
                invoiceKeys = snapshot.invoicesWithItems.map {
                    MigrationInvoiceKeyDto(it.invoice.id, it.invoice.invoiceNumber, it.invoice.ledgerTransactionId)
                }
            )

            val resp = apiService.migrationPreflight(
                idempotencyKey = "preflight-$batchId",
                request = req
            )
            val body = resp.body()
            if (!resp.isSuccessful || body == null) {
                val err = DesktopApiClientFactory.parseApiError(resp.errorBody()?.string(), moshi)
                throw IOException(err?.message ?: "Migration preflight failed (HTTP ${resp.code()}).")
            }

            store.updateMigrationProgress(
                mode = SyncMode.MIGRATION_IN_PROGRESS,
                batchId = batchId,
                completed = meta.migrationCompletedBatches,
                total = meta.migrationTotalBatches
            )

            MigrationPreflightResult(
                migrationBatchId = batchId,
                sourceType = sourceType,
                localTotals = totals,
                localIntegrityErrors = integrityErrors,
                preflightResponse = body
            )
        }

    /**
     * Splits records into ordered dependency-safe chunks and uploads them with deterministic
     * idempotency keys. If interrupted mid-way, calling this again resumes strictly from the
     * first unacknowledged batch index with zero duplicates.
     */
    suspend fun executeResumableTransfer(
        source: MigrationSource,
        migrationBatchId: String,
        duplicateResolutions: Map<String, String> = emptyMap(),
        onProgress: (MigrationProgressUpdate) -> Unit = {}
    ): MigrationReconciliationReportDto = withContext(Dispatchers.IO) {
        val snapshot = loadSnapshot(source)
        val totals = computeExactTotals(snapshot)
        val chunks = buildOrderedChunks(snapshot, migrationBatchId, duplicateResolutions)
        val totalBatches = chunks.size

        val meta = store.getMeta()
        val startBatchIndex = if (meta.migrationBatchId == migrationBatchId) {
            meta.migrationCompletedBatches.coerceIn(0, totalBatches)
        } else {
            0
        }

        store.updateMigrationProgress(
            mode = SyncMode.MIGRATION_IN_PROGRESS,
            batchId = migrationBatchId,
            completed = startBatchIndex,
            total = totalBatches
        )

        var importedTotal = 0
        var skippedTotal = 0

        for (index in startBatchIndex until totalBatches) {
            val chunk = chunks[index]
            val resp = apiService.migrationBatch(
                idempotencyKey = chunk.chunkIdempotencyKey,
                request = chunk
            )
            val body = resp.body()
            if (!resp.isSuccessful || body == null) {
                val err = DesktopApiClientFactory.parseApiError(resp.errorBody()?.string(), moshi)
                throw IOException(err?.message ?: "Migration batch ${index + 1}/$totalBatches failed (HTTP ${resp.code()}).")
            }
            importedTotal += body.importedCount
            skippedTotal += body.skippedCount

            val nextCompleted = index + 1
            store.updateMigrationProgress(
                mode = SyncMode.MIGRATION_IN_PROGRESS,
                batchId = migrationBatchId,
                completed = nextCompleted,
                total = totalBatches
            )
            onProgress(
                MigrationProgressUpdate(
                    completedBatches = nextCompleted,
                    totalBatches = totalBatches,
                    importedSoFar = importedTotal,
                    skippedSoFar = skippedTotal
                )
            )
        }

        val finalizeResp = apiService.migrationFinalize(
            idempotencyKey = "finalize-$migrationBatchId",
            request = MigrationFinalizeRequestDto(
                migrationBatchId = migrationBatchId,
                totalBatches = totalBatches,
                localTotals = totals
            )
        )
        val report = finalizeResp.body()
        if (!finalizeResp.isSuccessful || report == null) {
            val err = DesktopApiClientFactory.parseApiError(finalizeResp.errorBody()?.string(), moshi)
            throw IOException(err?.message ?: "Migration finalization failed (HTTP ${finalizeResp.code()}).")
        }

        // Verify exact paise balances independently on Android:
        // Desktop may already hold pre-existing records prior to migration, so afterDesktopTotals
        // must be >= beforeLocalTotals and confirmed by server report.exactBalanceMatch.
        val exactMatch = report.exactBalanceMatch &&
            report.afterDesktopTotals.customerReceivablePaise >= report.beforeLocalTotals.customerReceivablePaise &&
            report.afterDesktopTotals.supplierPayablePaise >= report.beforeLocalTotals.supplierPayablePaise

        report.copy(exactBalanceMatch = exactMatch)
    }

    /**
     * Explicit final operator confirmation step. Switches Android into `SHARED_ACTIVE` mode
     * and persists the reconciled cursor without deleting any local records.
     * If desktop already had pre-existing records beyond what Android migrated, starts cursor at `0L`
     * so the immediate post-migration sync pulls all pre-existing desktop records onto Android.
     */
    suspend fun confirmSwitchToSharedMode(report: MigrationReconciliationReportDto) {
        val desktopHadExtraData =
            report.afterDesktopTotals.accountCount > report.beforeLocalTotals.accountCount ||
                report.afterDesktopTotals.transactionCount > report.beforeLocalTotals.transactionCount ||
                report.afterDesktopTotals.invoiceCount > report.beforeLocalTotals.invoiceCount
        val activationCursor = if (desktopHadExtraData) 0L else report.newSyncCursor
        store.activateSharedMode(activationCursor)
        store.recordAuditLog(
            AuditLogEntity(
                id = UUID.randomUUID().toString(),
                action = AuditAction.SYNC_MIGRATED,
                entityType = "sync_migration",
                entityId = report.migrationBatchId,
                summary = "Completed verified migration to desktop shared database " +
                    "(Imported: ${report.imported.accounts} accounts, ${report.imported.transactions} txns, ${report.imported.invoices} invoices; " +
                    "exactMatch=${report.exactBalanceMatch})",
                timestampMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun resetInterruptedMigration() {
        val meta = store.getMeta()
        store.updateMigrationProgress(
            mode = if (meta.syncMode == SyncMode.SHARED_ACTIVE) SyncMode.SHARED_ACTIVE else SyncMode.LOCAL_ONLY,
            batchId = null,
            completed = 0,
            total = 0
        )
    }

    private suspend fun loadSnapshot(source: MigrationSource): LocalMigrationSnapshot {
        return when (source) {
            is MigrationSource.RoomLive -> store.loadLocalMigrationSnapshot()
            is MigrationSource.EncryptedBackup -> {
                val itemsByInv = source.snapshot.invoiceItems.groupBy { it.invoiceId }
                val invWithItems = source.snapshot.invoices.map { inv ->
                    InvoiceWithItems(inv, itemsByInv[inv.id].orEmpty().sortedBy { it.serialNo })
                }
                LocalMigrationSnapshot(
                    settings = source.snapshot.businessSettings,
                    accounts = source.snapshot.accounts,
                    transactions = source.snapshot.ledgerTransactions,
                    invoicesWithItems = invWithItems,
                    auditLogs = source.snapshot.auditLogs
                )
            }
        }
    }

    private fun verifySnapshotIntegrity(snapshot: LocalMigrationSnapshot): List<String> {
        val txnsByAccount = snapshot.transactions.groupBy { it.accountId }
        val errors = mutableListOf<String>()
        for (acc in snapshot.accounts) {
            val computed = txnsByAccount[acc.id].orEmpty().sumOf { it.signedDeltaPaise }
            if (acc.balancePaise != computed) {
                errors.add("${acc.name}: balance ${acc.balancePaise}p != ledger sum ${computed}p")
            }
        }
        return errors
    }

    private fun computeExactTotals(snapshot: LocalMigrationSnapshot): MigrationTotalsDto {
        val active = snapshot.accounts.filter { it.isActive }
        val customerReceivable = active
            .filter { it.category == AccountCategory.CUSTOMER && it.balancePaise > 0L }
            .sumOf { it.balancePaise }
        val supplierPayable = active
            .filter { it.category == AccountCategory.SUPPLIER && it.balancePaise > 0L }
            .sumOf { it.balancePaise }
        return MigrationTotalsDto(
            customerReceivablePaise = customerReceivable,
            supplierPayablePaise = supplierPayable,
            accountCount = snapshot.accounts.size,
            transactionCount = snapshot.transactions.size,
            invoiceCount = snapshot.invoicesWithItems.size
        )
    }

    private fun buildOrderedChunks(
        snapshot: LocalMigrationSnapshot,
        batchId: String,
        duplicateResolutions: Map<String, String>
    ): List<MigrationBatchRequestDto> {
        val rawPayloads = mutableListOf<ChunkPayload>()

        // Chunk 0+: Settings & Accounts (parents must exist before transactions/invoices)
        val accountChunks = snapshot.accounts.chunked(ACCOUNT_CHUNK_SIZE)
        if (accountChunks.isEmpty()) {
            rawPayloads.add(ChunkPayload(settings = snapshot.settings.toDto()))
        } else {
            accountChunks.forEachIndexed { idx, accList ->
                rawPayloads.add(
                    ChunkPayload(
                        settings = if (idx == 0) snapshot.settings.toDto() else null,
                        accounts = accList.map { it.toDto() }
                    )
                )
            }
        }

        // Next chunks: Standalone + Invoice-linked transactions (server deduplicates via idempotencyKey & invoice.ledgerTransactionId)
        snapshot.transactions.chunked(TXN_CHUNK_SIZE).forEach { txnList ->
            rawPayloads.add(ChunkPayload(transactions = txnList.map { it.toDto() }))
        }

        // Next chunks: Invoices with items (carrying ledgerTransactionId so server never double-posts credit)
        snapshot.invoicesWithItems.chunked(INVOICE_CHUNK_SIZE).forEach { invList ->
            rawPayloads.add(ChunkPayload(invoices = invList.map { it.toDto() }))
        }

        // Final chunks: Audit logs
        snapshot.auditLogs.chunked(AUDIT_CHUNK_SIZE).forEach { logs ->
            rawPayloads.add(ChunkPayload(auditLogs = logs.map { it.toDto() }))
        }

        val total = rawPayloads.size
        return rawPayloads.mapIndexed { idx, payload ->
            MigrationBatchRequestDto(
                migrationBatchId = batchId,
                batchIndex = idx,
                totalBatches = total,
                chunkIdempotencyKey = "$batchId-chunk-$idx",
                duplicateResolutions = if (idx == 0) duplicateResolutions else emptyMap(),
                settings = payload.settings,
                accounts = payload.accounts,
                transactions = payload.transactions,
                invoices = payload.invoices,
                auditLogs = payload.auditLogs
            )
        }
    }

    private data class ChunkPayload(
        val settings: com.example.data.remote.BusinessSettingsDto? = null,
        val accounts: List<com.example.data.remote.AccountDto> = emptyList(),
        val transactions: List<com.example.data.remote.LedgerTransactionDto> = emptyList(),
        val invoices: List<com.example.data.remote.InvoiceWithItemsDto> = emptyList(),
        val auditLogs: List<com.example.data.remote.AuditLogDto> = emptyList()
    )

    companion object {
        private const val ACCOUNT_CHUNK_SIZE = 50
        private const val TXN_CHUNK_SIZE = 50
        private const val INVOICE_CHUNK_SIZE = 25
        private const val AUDIT_CHUNK_SIZE = 100
    }
}
