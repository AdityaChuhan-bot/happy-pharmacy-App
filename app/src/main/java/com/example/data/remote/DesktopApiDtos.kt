package com.example.data.remote

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi

// ---------------------------------------------------------------------------
// Standard Error Envelope
// ---------------------------------------------------------------------------

@JsonClass(generateAdapter = true)
data class ApiErrorEnvelope(
    val error: ApiErrorBody
)

@JsonClass(generateAdapter = true)
data class ApiErrorBody(
    val code: String,
    val message: String,
    val retryable: Boolean = false,
    val details: Map<String, Any?>? = null,
    val requestId: String? = null
)

// ---------------------------------------------------------------------------
// QR Pairing Payload
// ---------------------------------------------------------------------------

@JsonClass(generateAdapter = true)
data class PairingQrPayload(
    val v: Int,
    val desktopId: String,
    val serviceName: String = "HappyPharmacyDesktop",
    val urls: List<String>,
    val code: String,
    val pin: String,
    val exp: Long
) {
    fun validate(nowMs: Long = System.currentTimeMillis(), allowLoopback: Boolean = false) {
        require(v == 1) { "Unsupported pairing QR version (v=$v)." }
        require(desktopId.isNotBlank()) { "QR payload missing desktop ID." }
        require(urls.isNotEmpty()) { "QR payload missing desktop HTTPS URL." }
        require(code.length == 6 && code.all(Char::isDigit)) { "Invalid 6-digit pairing code in QR." }
        require(PinEncoding.isValidPinFormat(pin)) { "Invalid SHA-256 certificate pin in QR." }
        require(exp > nowMs) { "Pairing QR code has expired. Generate a new code on desktop." }
        urls.forEach { PrivateLanGuard.validateLocalHttpsUrl(it, allowLoopback) }
    }

    companion object {
        fun parse(rawJson: String, moshi: Moshi = Moshi.Builder().build()): PairingQrPayload {
            val adapter = moshi.adapter(PairingQrPayload::class.java)
            return adapter.fromJson(rawJson.trim())
                ?: throw IllegalArgumentException("Unrecognized Happy Pharmacy pairing QR code.")
        }
    }
}

// ---------------------------------------------------------------------------
// 4.1 Health, Pairing, Token Lifecycle & Device Management
// ---------------------------------------------------------------------------

@JsonClass(generateAdapter = true)
data class HealthResponseDto(
    val service: String,
    val apiVersion: Int,
    val desktopId: String,
    val desktopName: String = "Happy Pharmacy Desktop",
    val certPinSha256: String,
    val nextCertPinSha256: String? = null,
    val serverTimeMs: Long = 0L,
    val latest_cursor: Long? = null
)

@JsonClass(generateAdapter = true)
data class PairClaimRequestDto(
    val pairingCode: String,
    val androidDeviceId: String,
    val deviceName: String,
    val appVersion: String
)

@JsonClass(generateAdapter = true)
data class PairClaimResponseDto(
    val deviceToken: String,
    val tokenIssuedAtMs: Long,
    val desktopId: String,
    val desktopName: String,
    val certPinSha256: String,
    val nextCertPinSha256: String? = null,
    val currentCursor: Long,
    val initialSyncRequired: Boolean = true,
    val recommendedSinceCursor: Long = 0L
)

@JsonClass(generateAdapter = true)
data class RotateTokenResponseDto(
    val deviceToken: String,
    val tokenIssuedAtMs: Long
)

@JsonClass(generateAdapter = true)
data class RevokeDeviceRequestDto(
    val androidDeviceId: String
)

@JsonClass(generateAdapter = true)
data class RevokeDeviceResponseDto(
    val revoked: Boolean
)

@JsonClass(generateAdapter = true)
data class PairedDeviceDto(
    val androidDeviceId: String,
    val deviceName: String,
    val appVersion: String? = "",
    val pairedAtMs: Long = 0L,
    val lastSeenAtMs: Long? = null,
    val connectionMode: String? = null,
    val lastAckedCursor: Long? = null,
    val pendingChanges: Long? = null,
    val lastError: String? = null
)

@JsonClass(generateAdapter = true)
data class PairedDevicesResponseDto(
    val items: List<PairedDeviceDto>
)

// ---------------------------------------------------------------------------
// 4.2 Customer & Supplier Management
// ---------------------------------------------------------------------------

@JsonClass(generateAdapter = true)
data class AccountDto(
    val id: String,
    val category: String,
    val name: String,
    val phone: String? = "",
    val address: String? = "",
    val gstin: String? = "",
    val notes: String? = "",
    val balancePaise: Long = 0L,
    val isActive: Boolean = true,
    val recordVersion: Int = 1,
    val serverRevision: Long = 0L,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@JsonClass(generateAdapter = true)
data class AccountsPageResponseDto(
    val items: List<AccountDto>,
    val nextCursor: String? = null,
    val hasMore: Boolean = false
)

@JsonClass(generateAdapter = true)
data class CreateAccountRequestDto(
    val id: String,
    val idempotencyKey: String,
    val category: String,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val gstin: String = "",
    val notes: String = ""
)

@JsonClass(generateAdapter = true)
data class UpdateAccountRequestDto(
    val expectedVersion: Int,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val gstin: String = "",
    val notes: String = "",
    val isActive: Boolean = true
)

@JsonClass(generateAdapter = true)
data class AccountMutationResponseDto(
    val account: AccountDto,
    val serverRevision: Long
)

// ---------------------------------------------------------------------------
// 4.3 Ledger Transactions, Payments & Reversals
// ---------------------------------------------------------------------------

@JsonClass(generateAdapter = true)
data class LedgerTransactionDto(
    val id: String,
    val idempotencyKey: String? = null,
    val accountId: String,
    val accountCategory: String,
    val type: String,
    val signedDeltaPaise: Long,
    val amountPaise: Long,
    val transactionDateMs: Long,
    val description: String? = "",
    val paymentMethod: String? = "CASH",
    val invoiceId: String? = null,
    val invoiceNumber: String? = null,
    val reversesTransactionId: String? = null,
    val isReversed: Boolean = false,
    val reversalReason: String? = null,
    val serverRevision: Long = 0L,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@JsonClass(generateAdapter = true)
data class TransactionsPageResponseDto(
    val items: List<LedgerTransactionDto>,
    val nextCursor: String? = null,
    val hasMore: Boolean = false
)

@JsonClass(generateAdapter = true)
data class CreateTransactionRequestDto(
    val id: String,
    val idempotencyKey: String,
    val accountId: String,
    val type: String,
    val amountPaise: Long,
    val paymentMethod: String,
    val description: String = "",
    val transactionDateMs: Long
)

@JsonClass(generateAdapter = true)
data class TransactionMutationResponseDto(
    val transaction: LedgerTransactionDto,
    val accountBalancePaise: Long,
    val serverRevision: Long
)

@JsonClass(generateAdapter = true)
data class ReverseTransactionRequestDto(
    val idempotencyKey: String,
    val reversalId: String,
    val reason: String,
    val correctedTransactionId: String? = null,
    val correctedAmountPaise: Long? = null,
    val correctedDescription: String? = null
)

@JsonClass(generateAdapter = true)
data class ReverseTransactionResponseDto(
    val originalTransaction: LedgerTransactionDto,
    val reversalTransaction: LedgerTransactionDto,
    val correctedTransaction: LedgerTransactionDto? = null,
    val accountBalancePaise: Long,
    val auditLog: AuditLogDto? = null,
    val serverRevision: Long
)

// ---------------------------------------------------------------------------
// 4.4 GST Invoices & Cancellation
// ---------------------------------------------------------------------------

@JsonClass(generateAdapter = true)
data class InvoiceItemDto(
    val id: String,
    val invoiceId: String,
    val serialNo: Int,
    val productName: String,
    val packSize: String? = "",
    val hsnCode: String? = "",
    val batchNo: String? = "",
    val expiryText: String? = "",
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

@JsonClass(generateAdapter = true)
data class InvoiceDto(
    val id: String,
    val idempotencyKey: String? = null,
    val invoiceNumber: String,
    val provisionalNumber: String? = null,
    val status: String? = "FINAL",
    val isProvisional: Boolean = false,
    val invoiceDateMs: Long,
    val customerAccountId: String? = null,
    val patientName: String,
    val patientAddress: String? = "",
    val patientPhone: String? = "",
    val doctorName: String? = "",
    val doctorRegNo: String? = "",
    val subTotalPaise: Long,
    val discountTotalPaise: Long,
    val taxableTotalPaise: Long,
    val sgstTotalPaise: Long,
    val cgstTotalPaise: Long,
    val roundOffPaise: Long,
    val grandTotalPaise: Long,
    val amountInWords: String? = "",
    val remark: String? = "",
    val postedToLedger: Boolean = false,
    val ledgerTransactionId: String? = null,
    val cancelledAtMs: Long? = null,
    val cancellationReason: String? = null,
    val reversalTransactionId: String? = null,
    val serverRevision: Long = 0L,
    val createdAtMs: Long
)

@JsonClass(generateAdapter = true)
data class InvoiceWithItemsDto(
    val invoice: InvoiceDto,
    val items: List<InvoiceItemDto>
)

@JsonClass(generateAdapter = true)
data class InvoicesPageResponseDto(
    val items: List<InvoiceWithItemsDto>,
    val nextCursor: String? = null,
    val hasMore: Boolean = false
)

@JsonClass(generateAdapter = true)
data class InvoiceItemInputDto(
    val productName: String,
    val packSize: String = "",
    val hsnCode: String = "",
    val batchNo: String = "",
    val expiryText: String = "",
    val quantity: Int,
    val mrpPaise: Long,
    val discountBps: Int,
    val sgstBps: Int,
    val cgstBps: Int
)

@JsonClass(generateAdapter = true)
data class CreateInvoiceRequestDto(
    val id: String,
    val idempotencyKey: String,
    val provisionalNumber: String? = null,
    val invoiceDateMs: Long,
    val customerAccountId: String? = null,
    val patientName: String,
    val patientAddress: String = "",
    val patientPhone: String = "",
    val doctorName: String = "",
    val doctorRegNo: String = "",
    val remark: String = "",
    val postToCustomerKhata: Boolean = false,
    val ledgerTransactionId: String? = null,
    val ledgerIdempotencyKey: String? = null,
    val items: List<InvoiceItemInputDto>
)

@JsonClass(generateAdapter = true)
data class CreateInvoiceResponseDto(
    val invoice: InvoiceWithItemsDto,
    val linkedTransaction: LedgerTransactionDto? = null,
    val updatedCustomerBalancePaise: Long? = null,
    val serverRevision: Long
)

@JsonClass(generateAdapter = true)
data class CancelInvoiceRequestDto(
    val idempotencyKey: String,
    val reason: String,
    val reversalTransactionId: String? = null
)

@JsonClass(generateAdapter = true)
data class CancelInvoiceResponseDto(
    val invoice: InvoiceWithItemsDto,
    val reversalTransaction: LedgerTransactionDto? = null,
    val updatedCustomerBalancePaise: Long? = null,
    val serverRevision: Long
)

// ---------------------------------------------------------------------------
// 4.5 Business Settings, Incremental Delta Sync & Backups
// ---------------------------------------------------------------------------

@JsonClass(generateAdapter = true)
data class BusinessSettingsDto(
    val businessName: String = "Happy Pharmacy",
    val addressLine1: String? = "",
    val addressLine2: String? = "",
    val phone: String? = "",
    val gstin: String? = "",
    val drugLicenceNo: String? = "",
    val invoicePrefix: String? = "HP",
    val nextInvoiceSequence: Long = 1L,
    val invoiceSequencePadding: Int = 4,
    val defaultSgstBps: Int = 600,
    val defaultCgstBps: Int = 600,
    val upiId: String? = "",
    val upiPayeeName: String? = "",
    val showPaymentQr: Boolean = true,
    val dynamicQrAmount: Boolean = true,
    val termsText: String? = "",
    val footerGreeting: String? = "",
    val recordVersion: Int = 1,
    val serverRevision: Long = 0L,
    val updatedAtMs: Long = 0L
)

@JsonClass(generateAdapter = true)
data class UpdateSettingsRequestDto(
    val expectedVersion: Int,
    val businessName: String,
    val addressLine1: String,
    val addressLine2: String,
    val phone: String,
    val gstin: String,
    val drugLicenceNo: String,
    val invoicePrefix: String,
    val nextInvoiceSequence: Long,
    val invoiceSequencePadding: Int,
    val defaultSgstBps: Int,
    val defaultCgstBps: Int,
    val upiId: String,
    val upiPayeeName: String,
    val showPaymentQr: Boolean,
    val dynamicQrAmount: Boolean,
    val termsText: String,
    val footerGreeting: String
)

@JsonClass(generateAdapter = true)
data class AuditLogDto(
    val id: String,
    val action: String,
    val entityType: String,
    val entityId: String,
    val summary: String? = "",
    val beforeJson: String? = null,
    val afterJson: String? = null,
    val serverRevision: Long = 0L,
    val timestampMs: Long
)

@JsonClass(generateAdapter = true)
data class SyncTotalsDto(
    val customerReceivablePaise: Long = 0L,
    val supplierPayablePaise: Long = 0L,
    val accountCount: Int = 0,
    val transactionCount: Int = 0,
    val invoiceCount: Int = 0
)

@JsonClass(generateAdapter = true)
data class SyncChangesResponseDto(
    val fromCursor: Long,
    val nextCursor: Long,
    val serverLatestCursor: Long? = null,
    val hasMore: Boolean = false,
    val isFullSnapshot: Boolean = false,
    val requiresFullResync: Boolean = false,
    val accounts: List<AccountDto> = emptyList(),
    val transactions: List<LedgerTransactionDto> = emptyList(),
    val invoices: List<InvoiceWithItemsDto> = emptyList(),
    val settings: BusinessSettingsDto? = null,
    val auditLogs: List<AuditLogDto> = emptyList(),
    val totals: SyncTotalsDto? = null
)

@JsonClass(generateAdapter = true)
data class SyncAckRequestDto(
    val status: String,
    val cursor: Long,
    val errorMessage: String? = null
)

@JsonClass(generateAdapter = true)
data class SyncAckResponseDto(
    val acknowledged: Boolean = true,
    val status: String? = null,
    val ackedCursor: Long = 0L,
    val latestCursor: Long = 0L,
    val pendingChanges: Long = 0L,
    val serverTimeMs: Long = 0L
)

@JsonClass(generateAdapter = true)
data class BackupMetadataDto(
    val id: String,
    val fileName: String,
    val recordCount: Int,
    val checksumSha256: String? = "",
    val createdAtMs: Long,
    val note: String? = ""
)

@JsonClass(generateAdapter = true)
data class BackupListResponseDto(
    val items: List<BackupMetadataDto>
)

@JsonClass(generateAdapter = true)
data class TriggerBackupRequestDto(
    val idempotencyKey: String,
    val note: String = ""
)

// ---------------------------------------------------------------------------
// 4.6 Resumable Migration & Reconciliation
// ---------------------------------------------------------------------------

@JsonClass(generateAdapter = true)
data class MigrationTotalsDto(
    val customerReceivablePaise: Long,
    val supplierPayablePaise: Long,
    val accountCount: Int,
    val transactionCount: Int,
    val invoiceCount: Int
)

@JsonClass(generateAdapter = true)
data class MigrationAccountKeyDto(
    val id: String,
    val category: String,
    val name: String,
    val phone: String
)

@JsonClass(generateAdapter = true)
data class MigrationInvoiceKeyDto(
    val id: String,
    val invoiceNumber: String,
    val ledgerTransactionId: String? = null
)

@JsonClass(generateAdapter = true)
data class MigrationPreflightRequestDto(
    val migrationBatchId: String,
    val sourceType: String,
    val localTotals: MigrationTotalsDto,
    val accountKeys: List<MigrationAccountKeyDto>,
    val transactionIdempotencyKeys: List<String>,
    val invoiceKeys: List<MigrationInvoiceKeyDto>
)

@JsonClass(generateAdapter = true)
data class MigrationDuplicateItemDto(
    val entityType: String,
    val localId: String,
    val desktopId: String? = null,
    val displayLabel: String,
    val reason: String
)

@JsonClass(generateAdapter = true)
data class MigrationPreflightResponseDto(
    val duplicateAccounts: List<MigrationDuplicateItemDto> = emptyList(),
    val duplicateTransactionKeys: List<String> = emptyList(),
    val duplicateInvoiceNumbers: List<String> = emptyList(),
    val conflictingAccounts: List<MigrationDuplicateItemDto> = emptyList(),
    val recommendedActions: List<String> = emptyList(),
    val canProceed: Boolean = true
)

@JsonClass(generateAdapter = true)
data class MigrationBatchRequestDto(
    val migrationBatchId: String,
    val batchIndex: Int,
    val totalBatches: Int,
    val chunkIdempotencyKey: String,
    val duplicateResolutions: Map<String, String> = emptyMap(),
    val settings: BusinessSettingsDto? = null,
    val accounts: List<AccountDto> = emptyList(),
    val transactions: List<LedgerTransactionDto> = emptyList(),
    val invoices: List<InvoiceWithItemsDto> = emptyList(),
    val auditLogs: List<AuditLogDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class MigrationBatchResponseDto(
    val batchIndex: Int,
    val importedCount: Int,
    val skippedCount: Int,
    val conflictCount: Int,
    val acknowledgedBatches: List<Int> = emptyList()
)

@JsonClass(generateAdapter = true)
data class MigrationFinalizeRequestDto(
    val migrationBatchId: String,
    val totalBatches: Int,
    val localTotals: MigrationTotalsDto
)

@JsonClass(generateAdapter = true)
data class MigrationEntityCountsDto(
    val accounts: Int = 0,
    val transactions: Int = 0,
    val invoices: Int = 0
)

@JsonClass(generateAdapter = true)
data class MigrationReconciliationReportDto(
    val migrationBatchId: String,
    val imported: MigrationEntityCountsDto,
    val skipped: MigrationEntityCountsDto,
    val conflicts: List<MigrationDuplicateItemDto> = emptyList(),
    val beforeLocalTotals: MigrationTotalsDto,
    val afterDesktopTotals: MigrationTotalsDto,
    val exactBalanceMatch: Boolean,
    val newSyncCursor: Long
)
