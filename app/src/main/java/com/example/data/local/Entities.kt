package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.example.domain.model.AccountCategory
import com.example.domain.model.AuditAction
import com.example.domain.model.BackupType
import com.example.domain.model.InvoiceStatus
import com.example.domain.model.PaymentMethod
import com.example.domain.model.PendingSyncStatus
import com.example.domain.model.SyncMode
import com.example.domain.model.SyncOpAction
import com.example.domain.model.SyncOpEntityType
import com.example.domain.model.SyncState
import com.example.domain.model.TransactionType
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
@Entity(
    tableName = "accounts",
    indices = [
        Index(value = ["category", "name"]),
        Index(value = ["phone"])
    ]
)
data class AccountEntity(
    @PrimaryKey val id: String,
    val category: AccountCategory,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val gstin: String = "",
    val notes: String = "",
    val balancePaise: Long = 0L,
    val isActive: Boolean = true,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val syncState: SyncState = SyncState.LOCAL_ONLY,
    val recordVersion: Int = 1,
    val serverRevision: Long = 0L
)

@JsonClass(generateAdapter = true)
@Entity(
    tableName = "ledger_transactions",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["idempotencyKey"], unique = true),
        Index(value = ["accountId", "transactionDateMs"]),
        Index(value = ["transactionDateMs"])
    ]
)
data class LedgerTransactionEntity(
    @PrimaryKey val id: String,
    val idempotencyKey: String,
    val accountId: String,
    val accountCategory: AccountCategory,
    val type: TransactionType,
    /** Positive increases receivable/payable; negative decreases it. */
    val signedDeltaPaise: Long,
    /** Always positive magnitude of the transaction in integer paise. */
    val amountPaise: Long,
    val transactionDateMs: Long,
    val description: String = "",
    val paymentMethod: PaymentMethod = PaymentMethod.CASH,
    val invoiceId: String? = null,
    val invoiceNumber: String? = null,
    val reversesTransactionId: String? = null,
    val isReversed: Boolean = false,
    val reversalReason: String? = null,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val syncState: SyncState = SyncState.LOCAL_ONLY,
    val serverRevision: Long = 0L
)

@JsonClass(generateAdapter = true)
@Entity(
    tableName = "invoices",
    indices = [
        Index(value = ["invoiceNumber"], unique = true),
        Index(value = ["invoiceDateMs"]),
        Index(value = ["customerAccountId"]),
        Index(value = ["idempotencyKey"], unique = true)
    ]
)
data class InvoiceEntity(
    @PrimaryKey val id: String,
    val invoiceNumber: String,
    val invoiceDateMs: Long,
    val customerAccountId: String? = null,
    val patientName: String,
    val patientAddress: String = "",
    val patientPhone: String = "",
    val doctorName: String = "",
    val doctorRegNo: String = "",
    val subTotalPaise: Long,
    val discountTotalPaise: Long,
    val taxableTotalPaise: Long,
    val sgstTotalPaise: Long,
    val cgstTotalPaise: Long,
    val roundOffPaise: Long,
    val grandTotalPaise: Long,
    val amountInWords: String,
    val remark: String = "",
    val postedToLedger: Boolean = false,
    val ledgerTransactionId: String? = null,
    val createdAtMs: Long,
    val syncState: SyncState = SyncState.LOCAL_ONLY,
    val status: InvoiceStatus = InvoiceStatus.FINAL,
    val isProvisional: Boolean = false,
    val provisionalNumber: String? = null,
    val cancelledAtMs: Long? = null,
    val cancellationReason: String? = null,
    val reversalTransactionId: String? = null,
    val idempotencyKey: String = "",
    val serverRevision: Long = 0L
)

@JsonClass(generateAdapter = true)
@Entity(
    tableName = "invoice_items",
    foreignKeys = [
        ForeignKey(
            entity = InvoiceEntity::class,
            parentColumns = ["id"],
            childColumns = ["invoiceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["invoiceId"])]
)
data class InvoiceItemEntity(
    @PrimaryKey val id: String,
    val invoiceId: String,
    val serialNo: Int,
    val productName: String,
    val packSize: String = "",
    val hsnCode: String = "",
    val batchNo: String = "",
    val expiryText: String = "",
    val quantity: Int,
    val mrpPaise: Long,
    val discountBps: Int,
    val sgstBps: Int,
    val cgstBps: Int,
    val grossPaise: Long,
    val discountPaise: Long,
    val netAmountPaise: Long,
    val taxablePaise: Long,
    val sgstPaise: Long,
    val cgstPaise: Long
)

data class InvoiceWithItems(
    @Embedded val invoice: InvoiceEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "invoiceId"
    )
    val items: List<InvoiceItemEntity>
)

data class TransactionWithAccount(
    @Embedded val transaction: LedgerTransactionEntity,
    val accountName: String,
    val accountPhone: String
)

@JsonClass(generateAdapter = true)
@Entity(tableName = "business_settings")
data class BusinessSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val businessName: String = "HAPPY PHARMACY",
    val addressLine1: String = "SHOP NO-CH 14, STELLAR JEEVAN SOCIETY",
    val addressLine2: String = "SECTOR 1, GREATER NOIDA WEST",
    val phone: String = "8595323537, EX-714",
    val gstin: String = "09BUFPC6569L1Z3",
    val drugLicenceNo: String = "RLF/20/21/UP2025/019570/019509",
    val invoicePrefix: String = "A",
    val nextInvoiceSequence: Long = 23931L,
    val invoiceSequencePadding: Int = 6,
    val defaultSgstBps: Int = 250,
    val defaultCgstBps: Int = 250,
    val upiId: String = "8595323537@upi",
    val upiPayeeName: String = "HAPPY PHARMACY",
    val showPaymentQr: Boolean = true,
    val dynamicQrAmount: Boolean = true,
    val termsText: String = "Goods once sold will not be taken back or exchanged.\n" +
        "Bills not paid due date will attract 24% interest.\n" +
        "All disputes subject to Jurisdiction only.\n" +
        "Prescribed Sales Tax declaration will be given.",
    val footerGreeting: String = "GET WELL SOON",
    val updatedAtMs: Long = System.currentTimeMillis(),
    val recordVersion: Int = 1,
    val serverRevision: Long = 0L
)

@JsonClass(generateAdapter = true)
@Entity(
    tableName = "audit_logs",
    indices = [Index(value = ["timestampMs"])]
)
data class AuditLogEntity(
    @PrimaryKey val id: String,
    val action: AuditAction,
    val entityType: String,
    val entityId: String,
    val summary: String,
    val beforeJson: String? = null,
    val afterJson: String? = null,
    val timestampMs: Long,
    val serverRevision: Long = 0L
)

@JsonClass(generateAdapter = true)
@Entity(
    tableName = "backup_history",
    indices = [Index(value = ["timestampMs"])]
)
data class BackupHistoryEntity(
    @PrimaryKey val id: String,
    val type: BackupType,
    val fileName: String,
    val recordCount: Int,
    val checksumSha256: String,
    val status: String,
    val timestampMs: Long,
    val notes: String = ""
)

/**
 * Durable FIFO pending synchronization queue. Persists across app closures and device reboots.
 */
@Entity(
    tableName = "pending_sync_ops",
    indices = [
        Index(value = ["idempotencyKey"], unique = true),
        Index(value = ["status", "createdAtMs"]),
        Index(value = ["entityType", "entityId"])
    ]
)
data class PendingSyncOpEntity(
    @PrimaryKey val opId: String,
    val idempotencyKey: String,
    val entityType: SyncOpEntityType,
    val entityId: String,
    val operation: SyncOpAction,
    val payloadJson: String,
    val expectedVersion: Int? = null,
    val status: PendingSyncStatus = PendingSyncStatus.QUEUED,
    val attemptCount: Int = 0,
    val nextRetryAtMs: Long = 0L,
    val lastError: String? = null,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

/**
 * Preserves both local and desktop versions whenever an optimistic concurrency 409 conflict
 * occurs on mutable profiles (accounts or business_settings). Never silently overwrites data.
 */
@Entity(
    tableName = "sync_conflicts",
    indices = [
        Index(value = ["resolved", "detectedAtMs"]),
        Index(value = ["entityType", "entityId"])
    ]
)
data class SyncConflictEntity(
    @PrimaryKey val conflictId: String,
    val entityType: SyncOpEntityType,
    val entityId: String,
    val entityLabel: String = "",
    val localVersion: Int,
    val serverVersion: Int,
    val localPayloadJson: String,
    val serverPayloadJson: String,
    val detectedAtMs: Long,
    val resolved: Boolean = false,
    val resolutionChoice: String? = null
)

/**
 * Singleton row (id = 1) tracking shared database mode, desktop pairing metadata, delta cursor,
 * and resumable migration progress.
 */
@Entity(tableName = "sync_state_meta")
data class SyncStateMetaEntity(
    @PrimaryKey val id: Int = 1,
    val syncMode: SyncMode = SyncMode.LOCAL_ONLY,
    val desktopDeviceId: String? = null,
    val desktopName: String? = null,
    val lastResolvedBaseUrl: String? = null,
    val lastSyncCursor: Long = 0L,
    val lastSyncedAtMs: Long = 0L,
    val lastError: String? = null,
    val certificateAlertMessage: String? = null,
    val tokenRevoked: Boolean = false,
    val migrationBatchId: String? = null,
    val migrationCompletedBatches: Int = 0,
    val migrationTotalBatches: Int = 0
)
