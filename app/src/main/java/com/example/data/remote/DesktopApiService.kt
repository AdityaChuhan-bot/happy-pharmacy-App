package com.example.data.remote

import com.example.data.security.CredentialVault
import com.squareup.moshi.Moshi
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Canonical versioned REST API contract (`/api/v1`) shared by the Android app and the
 * desktop-hosted web backend. All monetary amounts are integer paise (`Long`); all rates are
 * integer basis points (`Int`).
 */
interface DesktopApiService {

    // 4.1 Health, Pairing, Token Lifecycle & Device Management
    @GET("api/v1/health")
    suspend fun getHealth(): Response<HealthResponseDto>

    @POST("api/v1/pair/claim")
    suspend fun claimPairing(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: PairClaimRequestDto
    ): Response<PairClaimResponseDto>

    @POST("api/v1/pair/rotate-token")
    suspend fun rotateToken(
        @Header("Idempotency-Key") idempotencyKey: String
    ): Response<RotateTokenResponseDto>

    @POST("api/v1/pair/revoke")
    suspend fun revokeDevice(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: RevokeDeviceRequestDto
    ): Response<RevokeDeviceResponseDto>

    @GET("api/v1/devices")
    suspend fun listDevices(): Response<PairedDevicesResponseDto>

    // 4.2 Customer & Supplier Management
    @GET("api/v1/accounts")
    suspend fun listAccounts(
        @Query("category") category: String? = null,
        @Query("updatedSinceMs") updatedSinceMs: Long? = null,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 100
    ): Response<AccountsPageResponseDto>

    @POST("api/v1/accounts")
    suspend fun createAccount(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: CreateAccountRequestDto
    ): Response<AccountMutationResponseDto>

    @PUT("api/v1/accounts/{id}")
    suspend fun updateAccount(
        @Path("id") accountId: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: UpdateAccountRequestDto,
        @Header("X-Expected-Version") expectedVersion: Int? = request.expectedVersion
    ): Response<AccountMutationResponseDto>

    // 4.3 Ledger Transactions, Payments & Reversals
    @GET("api/v1/ledger/transactions")
    suspend fun listTransactions(
        @Query("accountId") accountId: String? = null,
        @Query("fromMs") fromMs: Long? = null,
        @Query("toMs") toMs: Long? = null,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 100
    ): Response<TransactionsPageResponseDto>

    @POST("api/v1/ledger/transactions")
    suspend fun createTransaction(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: CreateTransactionRequestDto
    ): Response<TransactionMutationResponseDto>

    @POST("api/v1/ledger/transactions/{id}/reverse")
    suspend fun reverseTransaction(
        @Path("id") transactionId: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: ReverseTransactionRequestDto
    ): Response<ReverseTransactionResponseDto>

    // 4.4 GST Invoices & Cancellation
    @GET("api/v1/invoices")
    suspend fun listInvoices(
        @Query("search") search: String? = null,
        @Query("status") status: String? = null,
        @Query("fromMs") fromMs: Long? = null,
        @Query("toMs") toMs: Long? = null,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 50
    ): Response<InvoicesPageResponseDto>

    @GET("api/v1/invoices/{id}")
    suspend fun getInvoice(@Path("id") invoiceId: String): Response<InvoiceWithItemsDto>

    @POST("api/v1/invoices")
    suspend fun createInvoice(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: CreateInvoiceRequestDto
    ): Response<CreateInvoiceResponseDto>

    @POST("api/v1/invoices/{id}/cancel")
    suspend fun cancelInvoice(
        @Path("id") invoiceId: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: CancelInvoiceRequestDto
    ): Response<CancelInvoiceResponseDto>

    // 4.5 Business Settings, Incremental Delta Sync & Backups
    @GET("api/v1/settings")
    suspend fun getSettings(): Response<BusinessSettingsDto>

    @PUT("api/v1/settings")
    suspend fun updateSettings(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: UpdateSettingsRequestDto,
        @Header("X-Expected-Version") expectedVersion: Int? = request.expectedVersion
    ): Response<BusinessSettingsDto>

    @GET("api/v1/sync/changes")
    suspend fun getSyncChanges(
        @Query("sinceCursor") sinceCursor: Long,
        @Query("limit") limit: Int = 200,
        @Query("ackCursor") ackCursor: Long? = null
    ): Response<SyncChangesResponseDto>

    @POST("api/v1/sync/ack")
    suspend fun acknowledgeSync(
        @Body request: SyncAckRequestDto
    ): Response<SyncAckResponseDto>

    @GET("api/v1/backups/metadata")
    suspend fun getBackupMetadata(): Response<BackupListResponseDto>

    @POST("api/v1/backups/trigger")
    suspend fun triggerDesktopBackup(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: TriggerBackupRequestDto
    ): Response<BackupMetadataDto>

    // 4.6 Resumable Migration & Reconciliation
    @POST("api/v1/migration/preflight")
    suspend fun migrationPreflight(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: MigrationPreflightRequestDto
    ): Response<MigrationPreflightResponseDto>

    @POST("api/v1/migration/batch")
    suspend fun migrationBatch(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: MigrationBatchRequestDto
    ): Response<MigrationBatchResponseDto>

    @POST("api/v1/migration/finalize")
    suspend fun migrationFinalize(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body request: MigrationFinalizeRequestDto
    ): Response<MigrationReconciliationReportDto>
}

object DesktopApiClientFactory {

    private const val PLACEHOLDER_HTTPS_BASE = "https://127.0.0.1:8443/"

    fun createMoshi(): Moshi = Moshi.Builder().build()

    fun createPairedApiService(
        vault: CredentialVault,
        moshi: Moshi = createMoshi(),
        allowLoopbackForTests: Boolean = false
    ): DesktopApiService {
        val okHttp = PinnedTlsOkHttpFactory.createPairedClient(
            vault = vault,
            allowLoopbackForTests = allowLoopbackForTests
        )
        return createFromOkHttp(okHttp, moshi)
    }

    fun createEphemeralPinnedApiService(
        baseUrl: String,
        pinnedSpkiSha256: String,
        moshi: Moshi = createMoshi(),
        allowLoopbackForTests: Boolean = false
    ): DesktopApiService {
        val okHttp = PinnedTlsOkHttpFactory.createEphemeralPinnedClient(
            baseUrl = baseUrl,
            pinnedSpkiSha256 = pinnedSpkiSha256,
            allowLoopbackForTests = allowLoopbackForTests
        )
        return createFromOkHttp(okHttp, moshi)
    }

    fun createFromOkHttp(okHttp: OkHttpClient, moshi: Moshi = createMoshi()): DesktopApiService {
        return Retrofit.Builder()
            .baseUrl(PLACEHOLDER_HTTPS_BASE)
            .client(okHttp)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(DesktopApiService::class.java)
    }

    fun parseApiError(errorBodyJson: String?, moshi: Moshi = createMoshi()): ApiErrorBody? {
        if (errorBodyJson.isNullOrBlank()) return null
        return runCatching {
            moshi.adapter(ApiErrorEnvelope::class.java).fromJson(errorBodyJson)?.error
        }.getOrNull()
    }
}
