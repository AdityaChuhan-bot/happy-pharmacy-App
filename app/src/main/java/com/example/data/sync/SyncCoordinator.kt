package com.example.data.sync

import com.example.data.local.SyncConflictEntity
import com.example.data.local.SyncStateMetaEntity
import com.example.data.remote.AccountDto
import com.example.data.remote.BackupMetadataDto
import com.example.data.remote.BusinessSettingsDto
import com.example.data.remote.CancelInvoiceRequestDto
import com.example.data.remote.CertificatePinMismatchException
import com.example.data.remote.CreateAccountRequestDto
import com.example.data.remote.CreateInvoiceRequestDto
import com.example.data.remote.CreateTransactionRequestDto
import com.example.data.remote.DesktopApiClientFactory
import com.example.data.remote.DesktopApiService
import com.example.data.remote.PairClaimRequestDto
import com.example.data.remote.PairingQrPayload
import com.example.data.remote.PinEncoding
import com.example.data.remote.PinnedTlsOkHttpFactory
import com.example.data.remote.PrivateLanGuard
import com.example.data.remote.ProbedServerCertificate
import com.example.data.remote.ReverseTransactionRequestDto
import com.example.data.remote.RevokeDeviceRequestDto
import com.example.data.remote.SyncAckRequestDto
import com.example.data.remote.TriggerBackupRequestDto
import com.example.data.remote.UpdateAccountRequestDto
import com.example.data.remote.UpdateSettingsRequestDto
import com.example.data.security.CredentialVault
import com.example.data.security.PairedCredentials
import com.example.data.sync.SyncMappers.toEntities
import com.example.data.sync.SyncMappers.toEntity
import com.example.domain.model.PendingSyncStatus
import com.example.domain.model.SyncMode
import com.example.domain.model.SyncOpAction
import com.example.domain.model.SyncOpEntityType
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.UUID
import javax.net.ssl.SSLHandshakeException
import kotlin.math.min

interface SyncScheduler {
    fun scheduleBackgroundRetry()
    fun cancelBackgroundSync()
}

object NoOpSyncScheduler : SyncScheduler {
    override fun scheduleBackgroundRetry() = Unit
    override fun cancelBackgroundSync() = Unit
}

sealed class SyncRunOutcome {
    data class Success(val pushedCount: Int, val pulledPages: Int, val newCursor: Long) : SyncRunOutcome()
    data class Skipped(val reason: String) : SyncRunOutcome()
    data class ConflictDetected(val conflictCount: Int, val pushedCount: Int) : SyncRunOutcome()
    data class CertificateChanged(val message: String) : SyncRunOutcome()
    data class TokenRevoked(val message: String) : SyncRunOutcome()
    data class RetryableFailure(val message: String) : SyncRunOutcome()
}

sealed class PairingOutcome {
    data class Paired(
        val credentials: PairedCredentials,
        val initialCursor: Long,
        val initialSyncRequired: Boolean = true,
        val recommendedSinceCursor: Long = 0L
    ) : PairingOutcome()
    data class Failed(val code: String, val message: String) : PairingOutcome()
}

/**
 * Orchestrates pairing, pinned-TLS communication, FIFO pending-op push, cursor-based delta pull,
 * automatic mDNS IP-change recovery, certificate rotation checks, and conflict resolution.
 */
class SyncCoordinator(
    private val store: SyncStore,
    private val vault: CredentialVault,
    private val rediscoveryProvider: DesktopRediscoveryProvider? = null,
    private val scheduler: SyncScheduler = NoOpSyncScheduler,
    private val moshi: Moshi = DesktopApiClientFactory.createMoshi(),
    private val allowLoopbackForTests: Boolean = false,
    private val apiServiceFactory: (CredentialVault) -> DesktopApiService = { v ->
        DesktopApiClientFactory.createPairedApiService(
            vault = v,
            moshi = moshi,
            allowLoopbackForTests = allowLoopbackForTests
        )
    },
    private val ephemeralApiFactory: (String, String) -> DesktopApiService = { url, pin ->
        DesktopApiClientFactory.createEphemeralPinnedApiService(
            baseUrl = url,
            pinnedSpkiSha256 = pin,
            moshi = moshi,
            allowLoopbackForTests = allowLoopbackForTests
        )
    }
) {
    private val syncMutex = Mutex()
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val apiService: DesktopApiService by lazy { apiServiceFactory(vault) }

    // -----------------------------------------------------------------------
    // Pairing & Security Verification
    // -----------------------------------------------------------------------

    suspend fun probeManualServerCertificate(baseUrl: String): ProbedServerCertificate =
        withContext(Dispatchers.IO) {
            PinnedTlsOkHttpFactory.probeServerCertificateFingerprint(
                baseUrl = baseUrl,
                allowLoopbackForTests = allowLoopbackForTests
            )
        }

    suspend fun pairWithQrPayload(
        rawQrJson: String,
        deviceName: String,
        appVersion: String
    ): PairingOutcome = withContext(Dispatchers.IO) {
        val payload = try {
            PairingQrPayload.parse(rawQrJson, moshi).also {
                it.validate(allowLoopback = allowLoopbackForTests)
            }
        } catch (e: Exception) {
            return@withContext PairingOutcome.Failed("INVALID_QR", e.message ?: "Invalid pairing QR code.")
        }

        var lastError: PairingOutcome.Failed? = null
        for (url in payload.urls) {
            val outcome = claimPairing(
                baseUrl = url,
                pinnedSpkiSha256 = payload.pin,
                pairingCode = payload.code,
                deviceName = deviceName,
                appVersion = appVersion
            )
            if (outcome is PairingOutcome.Paired) return@withContext outcome
            if (outcome is PairingOutcome.Failed) {
                lastError = outcome
                // Do not retry other URLs if desktop explicitly rejected the pairing code
                if (outcome.code in setOf(
                        "PAIRING_CODE_EXPIRED",
                        "PAIRING_CODE_USED",
                        "RATE_LIMITED",
                        "VALIDATION_ERROR",
                        "UNAUTHORIZED",
                        "HTTP_401"
                    )
                ) {
                    return@withContext outcome
                }
            }
        }
        lastError ?: PairingOutcome.Failed("UNREACHABLE", "Unable to reach desktop over local Wi-Fi.")
    }

    /**
     * Completes manual pairing ONLY after the operator has visually confirmed the desktop's
     * SHA-256 SPKI fingerprint returned by [probeManualServerCertificate].
     */
    suspend fun pairWithVerifiedManualCode(
        baseUrl: String,
        verifiedPinSha256: String,
        pairingCode: String,
        deviceName: String,
        appVersion: String
    ): PairingOutcome = withContext(Dispatchers.IO) {
        val cleanCode = pairingCode.trim()
        if (cleanCode.length != 6 || !cleanCode.all(Char::isDigit)) {
            return@withContext PairingOutcome.Failed("VALIDATION_ERROR", "Enter the 6-digit pairing code shown on desktop.")
        }
        val normalizedUrl = try {
            PrivateLanGuard.normalizeManualHttpsUrl(baseUrl, allowLoopback = allowLoopbackForTests)
        } catch (e: Exception) {
            return@withContext PairingOutcome.Failed("UNSAFE_URL", e.message ?: "Local HTTPS URL required.")
        }
        claimPairing(
            baseUrl = normalizedUrl,
            pinnedSpkiSha256 = verifiedPinSha256,
            pairingCode = cleanCode,
            deviceName = deviceName,
            appVersion = appVersion
        )
    }

    private suspend fun claimPairing(
        baseUrl: String,
        pinnedSpkiSha256: String,
        pairingCode: String,
        deviceName: String,
        appVersion: String
    ): PairingOutcome {
        val androidDeviceId = vault.getOrCreateAndroidDeviceId()
        return try {
            val ephemeralApi = ephemeralApiFactory(baseUrl, pinnedSpkiSha256)
            val response = ephemeralApi.claimPairing(
                idempotencyKey = UUID.randomUUID().toString(),
                request = PairClaimRequestDto(
                    pairingCode = pairingCode,
                    androidDeviceId = androidDeviceId,
                    deviceName = deviceName,
                    appVersion = appVersion
                )
            )
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                if (!PinEncoding.pinsMatchConstantTime(body.certPinSha256, pinnedSpkiSha256)) {
                    return PairingOutcome.Failed(
                        "CERT_PIN_MISMATCH",
                        "Desktop returned a mismatched certificate fingerprint. Pairing aborted."
                    )
                }
                val creds = PairedCredentials(
                    androidDeviceId = androidDeviceId,
                    desktopDeviceId = body.desktopId,
                    desktopName = body.desktopName,
                    baseUrl = baseUrl.trimEnd('/'),
                    deviceToken = body.deviceToken,
                    activeCertPinSha256 = body.certPinSha256,
                    nextCertPinSha256 = body.nextCertPinSha256,
                    tokenIssuedAtMs = body.tokenIssuedAtMs
                )
                vault.savePairedCredentials(creds)
                val existingMeta = store.getMeta()
                store.saveMeta(
                    existingMeta.copy(
                        desktopDeviceId = body.desktopId,
                        desktopName = body.desktopName,
                        lastResolvedBaseUrl = creds.baseUrl,
                        lastError = null,
                        certificateAlertMessage = null,
                        tokenRevoked = false
                    )
                )
                PairingOutcome.Paired(
                    credentials = creds,
                    initialCursor = body.currentCursor,
                    initialSyncRequired = body.initialSyncRequired,
                    recommendedSinceCursor = body.recommendedSinceCursor.coerceAtLeast(0L)
                )
            } else {
                val apiError = parseError(response)
                val code = apiError?.code ?: when (response.code()) {
                    401 -> "UNAUTHORIZED"
                    409 -> "PAIRING_CODE_USED"
                    410 -> "PAIRING_CODE_EXPIRED"
                    429 -> "RATE_LIMITED"
                    else -> "HTTP_${response.code()}"
                }
                val message = apiError?.message ?: when (response.code()) {
                    401 -> "Pairing code rejected by desktop. Generate a fresh pairing code and retry."
                    409 -> "This pairing code was already used. Generate a fresh code on desktop."
                    410 -> "This pairing code has expired. Generate a new code on desktop."
                    429 -> "Too many failed pairing attempts. Wait 5 minutes before trying again."
                    else -> "Pairing failed (HTTP ${response.code()})."
                }
                PairingOutcome.Failed(code, message)
            }
        } catch (e: CertificatePinMismatchException) {
            PairingOutcome.Failed("CERT_PIN_MISMATCH", e.message ?: "Desktop certificate mismatch.")
        } catch (e: SocketTimeoutException) {
            PairingOutcome.Failed(
                "TIMEOUT",
                "Desktop connection timed out. Check Wi-Fi and Windows Firewall for port 8443."
            )
        } catch (e: ConnectException) {
            PairingOutcome.Failed(
                "UNREACHABLE",
                "Could not reach desktop at $baseUrl. Confirm both devices are on the same Wi-Fi."
            )
        } catch (e: SSLHandshakeException) {
            PairingOutcome.Failed(
                "TLS_ERROR",
                e.message ?: "Secure TLS handshake with desktop failed. Verify date/time on phone and PC."
            )
        } catch (e: Exception) {
            PairingOutcome.Failed("NETWORK_ERROR", e.message ?: "Unable to connect to desktop over local Wi-Fi.")
        }
    }

    /**
     * Activates Shared Desktop Mode. Always defaults [initialCursor] to `0L` so initial sync
     * fetches the full authoritative snapshot of pre-existing desktop customers, suppliers,
     * ledger transactions, invoices, and settings.
     */
    suspend fun activateSharedModeWithoutMigration(initialCursor: Long = 0L) {
        store.activateSharedMode(initialCursor.coerceAtLeast(0L))
    }

    /**
     * Updates the paired desktop LAN IP / HTTPS URL without re-pairing (for Wi-Fi DHCP IP changes).
     * Verifies the pinned SPKI certificate and matching `desktopId` via `GET /api/v1/health`
     * before persisting the new URL.
     */
    suspend fun updateDesktopBaseUrl(rawInput: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val creds = vault.getPairedCredentials()
                ?: throw IllegalStateException("Desktop is not paired yet.")
            val normalizedUrl = PrivateLanGuard.normalizeManualHttpsUrl(
                rawInput = rawInput,
                allowLoopback = allowLoopbackForTests
            )
            val pinsToTry = creds.allowedPins()
            var verifiedHealth: com.example.data.remote.HealthResponseDto? = null
            var lastFailure: Throwable? = null
            for (pin in pinsToTry) {
                try {
                    val probeApi = ephemeralApiFactory(normalizedUrl, pin)
                    val resp = probeApi.getHealth()
                    val body = resp.body()
                    if (resp.isSuccessful && body != null) {
                        verifiedHealth = body
                        break
                    } else {
                        lastFailure = IOException("Desktop health check returned HTTP ${resp.code()}.")
                    }
                } catch (e: Throwable) {
                    lastFailure = e
                }
            }
            val health = verifiedHealth
                ?: throw (lastFailure ?: IOException("Unable to verify desktop at $normalizedUrl."))
            if (health.desktopId != creds.desktopDeviceId) {
                throw IOException(
                    "The server at $normalizedUrl is a different desktop (${health.desktopName}). " +
                        "Unpair first if you want to switch computers."
                )
            }
            vault.updateBaseUrl(normalizedUrl)
            store.updateBaseUrl(normalizedUrl)
            store.setLastError(null)
            normalizedUrl
        }
    }

    /**
     * Resets the local delta cursor to 0 and immediately performs a full authoritative snapshot sync
     * (used on `sync:reset` SSE events or manual operator "Full Re-Sync").
     */
    suspend fun resetCursorAndFullResync(): SyncRunOutcome {
        syncMutex.withLock {
            store.resetCursorForFullResync()
        }
        return syncNow()
    }

    suspend fun handleRemoteRevocation(reason: String) {
        store.setTokenRevoked(true, reason)
        scheduler.cancelBackgroundSync()
    }

    suspend fun handleCertificateMismatch(message: String) {
        store.setCertificateAlert(message)
        scheduler.cancelBackgroundSync()
    }

    suspend fun rotateDeviceToken(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val response = apiService.rotateToken(UUID.randomUUID().toString())
            val body = response.body()
            if (!response.isSuccessful || body == null) {
                throw IOException(parseError(response)?.message ?: "Token rotation failed (${response.code()})")
            }
            vault.updateDeviceToken(body.deviceToken, body.tokenIssuedAtMs)
        }
    }

    suspend fun unpairDevice(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val creds = vault.getPairedCredentials()
            if (creds != null) {
                runCatching {
                    apiService.revokeDevice(
                        idempotencyKey = UUID.randomUUID().toString(),
                        request = RevokeDeviceRequestDto(creds.androidDeviceId)
                    )
                }
            }
            vault.clearPairedCredentials()
            scheduler.cancelBackgroundSync()
            store.saveMeta(SyncStateMetaEntity(syncMode = SyncMode.LOCAL_ONLY))
        }
    }

    // -----------------------------------------------------------------------
    // Main Sync Cycle: Push FIFO Queue -> Delta Pull -> Reconcile
    // -----------------------------------------------------------------------

    suspend fun syncNow(): SyncRunOutcome = syncMutex.withLock {
        val creds = vault.getPairedCredentials()
            ?: return SyncRunOutcome.Skipped("Desktop not paired yet.")
        val meta = store.getMeta()
        if (meta.syncMode != SyncMode.SHARED_ACTIVE) {
            return SyncRunOutcome.Skipped("Shared mode not active yet.")
        }
        if (meta.tokenRevoked) {
            return SyncRunOutcome.TokenRevoked("Device token was revoked on desktop. Please re-pair.")
        }
        if (meta.certificateAlertMessage != null) {
            return SyncRunOutcome.CertificateChanged(meta.certificateAlertMessage)
        }

        _isSyncing.value = true
        try {
            executeSyncCycleWithIpFailover(creds, allowFailoverRetry = true)
        } finally {
            _isSyncing.value = false
        }
    }

    private suspend fun executeSyncCycleWithIpFailover(
        creds: PairedCredentials,
        allowFailoverRetry: Boolean
    ): SyncRunOutcome = withContext(Dispatchers.IO) {
        try {
            // Optional lightweight health check to capture planned certificate rotation pins
            checkCertificateRotation()

            // Phase 1: Drain pending_sync_ops in strict FIFO order
            val (pushed, conflicts, terminalOutcome) = drainPendingQueue()
            if (terminalOutcome != null) {
                return@withContext terminalOutcome
            }

            // Phase 2: Pull incremental changes from authoritative desktop database
            val (pulledPages, newCursor, pullTerminal) = pullIncrementalChanges()
            if (pullTerminal != null) {
                return@withContext pullTerminal
            }

            if (conflicts > 0) {
                SyncRunOutcome.ConflictDetected(conflictCount = conflicts, pushedCount = pushed)
            } else {
                SyncRunOutcome.Success(pushedCount = pushed, pulledPages = pulledPages, newCursor = newCursor)
            }
        } catch (certErr: CertificatePinMismatchException) {
            val msg = "Desktop Security Certificate Changed — Re-Pair Required"
            store.setCertificateAlert(msg)
            scheduler.cancelBackgroundSync()
            SyncRunOutcome.CertificateChanged(msg)
        } catch (jsonErr: JsonDataException) {
            val msg = "Sync data format error: ${jsonErr.message ?: "Unexpected server payload"}"
            store.setLastError(msg)
            reportSyncErrorBestEffort(store.getMeta().lastSyncCursor, msg)
            SyncRunOutcome.RetryableFailure(msg)
        } catch (jsonErr: JsonEncodingException) {
            val msg = "Sync JSON error: ${jsonErr.message ?: "Malformed server response"}"
            store.setLastError(msg)
            reportSyncErrorBestEffort(store.getMeta().lastSyncCursor, msg)
            SyncRunOutcome.RetryableFailure(msg)
        } catch (ioErr: IOException) {
            // If desktop LAN IP changed after router/PC restart, attempt automatic mDNS failover once
            if (allowFailoverRetry && rediscoveryProvider != null) {
                val newBaseUrl = rediscoveryProvider.rediscoverVerifiedBaseUrl(
                    desktopDeviceId = creds.desktopDeviceId,
                    allowedPins = creds.allowedPins()
                )
                if (newBaseUrl != null && newBaseUrl != creds.baseUrl) {
                    vault.updateBaseUrl(newBaseUrl)
                    store.updateBaseUrl(newBaseUrl)
                    val refreshedCreds = vault.getPairedCredentials() ?: creds.copy(baseUrl = newBaseUrl)
                    return@withContext executeSyncCycleWithIpFailover(refreshedCreds, allowFailoverRetry = false)
                }
            }
            val msg = when (ioErr) {
                is SocketTimeoutException -> "Desktop connection timed out on Wi-Fi. Will retry automatically."
                is ConnectException -> "Desktop unreachable at ${creds.baseUrl}. Check Wi-Fi or update Desktop IP."
                else -> ioErr.message ?: "Desktop unreachable on local Wi-Fi. Will retry automatically."
            }
            store.setLastError(msg)
            scheduler.scheduleBackgroundRetry()
            SyncRunOutcome.RetryableFailure(msg)
        }
    }

    private suspend fun checkCertificateRotation() {
        val response = runCatching { apiService.getHealth() }.getOrNull() ?: return
        val body = response.body() ?: return
        if (!response.isSuccessful) return
        val current = vault.getPairedCredentials() ?: return
        val activePin = body.certPinSha256
        val nextPin = body.nextCertPinSha256
        if (PinEncoding.isValidPinFormat(activePin) &&
            (activePin != current.activeCertPinSha256 || nextPin != current.nextCertPinSha256)
        ) {
            // Only accept rotation pin advertised over an already-verified pinned TLS channel
            if (current.allowedPins().any { PinEncoding.pinsMatchConstantTime(it, activePin) }) {
                vault.updateRotatedPins(activePin, nextPin?.takeIf { PinEncoding.isValidPinFormat(it) })
            }
        }
    }

    private data class PushSummary(
        val pushedCount: Int,
        val conflictCount: Int,
        val terminal: SyncRunOutcome? = null
    )

    private suspend fun drainPendingQueue(): PushSummary {
        val ops = store.getDrainableOpsFifo()
        var pushed = 0
        var conflicts = 0

        for (op in ops) {
            val now = System.currentTimeMillis()
            store.updateOpAttempt(
                opId = op.opId,
                status = PendingSyncStatus.IN_FLIGHT,
                attemptCount = op.attemptCount + 1,
                nextRetryAtMs = now,
                lastError = null,
                updatedAtMs = now
            )

            when (val res = dispatchSingleOp(op)) {
                is OpDispatchResult.Succeeded -> {
                    store.deleteOp(op.opId)
                    pushed++
                }
                is OpDispatchResult.Conflict -> {
                    store.updateOpAttempt(
                        opId = op.opId,
                        status = PendingSyncStatus.CONFLICT,
                        attemptCount = op.attemptCount + 1,
                        nextRetryAtMs = 0L,
                        lastError = res.reason,
                        updatedAtMs = System.currentTimeMillis()
                    )
                    conflicts++
                }
                is OpDispatchResult.TokenRevoked -> {
                    store.setTokenRevoked(true, res.message)
                    scheduler.cancelBackgroundSync()
                    return PushSummary(pushed, conflicts, SyncRunOutcome.TokenRevoked(res.message))
                }
                is OpDispatchResult.RetryableError -> {
                    val backoffMs = computeExponentialBackoffMs(op.attemptCount + 1)
                    store.updateOpAttempt(
                        opId = op.opId,
                        status = PendingSyncStatus.FAILED_RETRY,
                        attemptCount = op.attemptCount + 1,
                        nextRetryAtMs = System.currentTimeMillis() + backoffMs,
                        lastError = res.message,
                        updatedAtMs = System.currentTimeMillis()
                    )
                    store.setLastError(res.message)
                    scheduler.scheduleBackgroundRetry()
                    return PushSummary(pushed, conflicts, SyncRunOutcome.RetryableFailure(res.message))
                }
                is OpDispatchResult.NonRetryableDrop -> {
                    // Already reversed / already cancelled on desktop — drop duplicate local op safely
                    store.deleteOp(op.opId)
                }
            }
        }
        return PushSummary(pushed, conflicts, null)
    }

    private sealed class OpDispatchResult {
        data object Succeeded : OpDispatchResult()
        data class Conflict(val reason: String) : OpDispatchResult()
        data class TokenRevoked(val message: String) : OpDispatchResult()
        data class RetryableError(val message: String) : OpDispatchResult()
        data object NonRetryableDrop : OpDispatchResult()
    }

    private suspend fun dispatchSingleOp(op: com.example.data.local.PendingSyncOpEntity): OpDispatchResult {
        return when (op.entityType to op.operation) {
            SyncOpEntityType.ACCOUNT to SyncOpAction.CREATE -> {
                val req = moshi.adapter(CreateAccountRequestDto::class.java).fromJson(op.payloadJson)
                    ?: return OpDispatchResult.NonRetryableDrop
                val resp = apiService.createAccount(op.idempotencyKey, req)
                handleCommonErrors(resp) ?: run {
                    val body = resp.body()!!
                    store.applyAccountSynced(body.account.toEntity())
                    OpDispatchResult.Succeeded
                }
            }

            SyncOpEntityType.ACCOUNT to SyncOpAction.UPDATE -> {
                val req = moshi.adapter(UpdateAccountRequestDto::class.java).fromJson(op.payloadJson)
                    ?: return OpDispatchResult.NonRetryableDrop
                val resp = apiService.updateAccount(op.entityId, op.idempotencyKey, req, req.expectedVersion)
                if (resp.code() == 409) {
                    val errText = resp.errorBody()?.string()
                    stageAccountConflict(op, req, errText)
                    return OpDispatchResult.Conflict("Account modified on desktop; review conflict.")
                }
                handleCommonErrors(resp) ?: run {
                    val body = resp.body()!!
                    store.applyAccountSynced(body.account.toEntity())
                    OpDispatchResult.Succeeded
                }
            }

            SyncOpEntityType.TRANSACTION to SyncOpAction.CREATE -> {
                val req = moshi.adapter(CreateTransactionRequestDto::class.java).fromJson(op.payloadJson)
                    ?: return OpDispatchResult.NonRetryableDrop
                val resp = apiService.createTransaction(op.idempotencyKey, req)
                handleCommonErrors(resp) ?: run {
                    val body = resp.body()!!
                    store.applyTransactionSynced(body.transaction.toEntity(), body.accountBalancePaise)
                    OpDispatchResult.Succeeded
                }
            }

            SyncOpEntityType.REVERSAL to SyncOpAction.REVERSE -> {
                val req = moshi.adapter(ReverseTransactionRequestDto::class.java).fromJson(op.payloadJson)
                    ?: return OpDispatchResult.NonRetryableDrop
                val resp = apiService.reverseTransaction(op.entityId, op.idempotencyKey, req)
                if (resp.code() == 409) {
                    return OpDispatchResult.NonRetryableDrop // ALREADY_REVERSED on desktop
                }
                handleCommonErrors(resp) ?: run {
                    val body = resp.body()!!
                    store.applyReversalSynced(
                        original = body.originalTransaction.toEntity(),
                        reversal = body.reversalTransaction.toEntity(),
                        corrected = body.correctedTransaction?.toEntity(),
                        accountBalancePaise = body.accountBalancePaise,
                        auditLog = body.auditLog?.toEntity()
                    )
                    OpDispatchResult.Succeeded
                }
            }

            SyncOpEntityType.INVOICE to SyncOpAction.CREATE -> {
                val req = moshi.adapter(CreateInvoiceRequestDto::class.java).fromJson(op.payloadJson)
                    ?: return OpDispatchResult.NonRetryableDrop
                val resp = apiService.createInvoice(op.idempotencyKey, req)
                handleCommonErrors(resp) ?: run {
                    val body = resp.body()!!
                    val (invEntity, itemEntities) = body.invoice.toEntities()
                    store.applyInvoiceFinalized(
                        invoice = invEntity,
                        items = itemEntities,
                        linkedTransaction = body.linkedTransaction?.toEntity(),
                        updatedCustomerBalancePaise = body.updatedCustomerBalancePaise
                    )
                    OpDispatchResult.Succeeded
                }
            }

            SyncOpEntityType.INVOICE_CANCEL to SyncOpAction.CANCEL -> {
                val req = moshi.adapter(CancelInvoiceRequestDto::class.java).fromJson(op.payloadJson)
                    ?: return OpDispatchResult.NonRetryableDrop
                val resp = apiService.cancelInvoice(op.entityId, op.idempotencyKey, req)
                if (resp.code() == 409) {
                    return OpDispatchResult.NonRetryableDrop // INVOICE_ALREADY_CANCELLED
                }
                handleCommonErrors(resp) ?: run {
                    val body = resp.body()!!
                    val (invEntity, itemEntities) = body.invoice.toEntities()
                    store.applyInvoiceCancelled(
                        invoice = invEntity,
                        items = itemEntities,
                        reversalTransaction = body.reversalTransaction?.toEntity(),
                        updatedCustomerBalancePaise = body.updatedCustomerBalancePaise
                    )
                    OpDispatchResult.Succeeded
                }
            }

            SyncOpEntityType.SETTINGS to SyncOpAction.UPDATE -> {
                val req = moshi.adapter(UpdateSettingsRequestDto::class.java).fromJson(op.payloadJson)
                    ?: return OpDispatchResult.NonRetryableDrop
                val resp = apiService.updateSettings(op.idempotencyKey, req, req.expectedVersion)
                if (resp.code() == 409) {
                    val errText = resp.errorBody()?.string()
                    stageSettingsConflict(op, req, errText)
                    return OpDispatchResult.Conflict("Business settings modified on desktop; review conflict.")
                }
                handleCommonErrors(resp) ?: run {
                    val body = resp.body()!!
                    store.applySettingsSynced(body.toEntity())
                    OpDispatchResult.Succeeded
                }
            }

            else -> OpDispatchResult.NonRetryableDrop
        }
    }

    private suspend fun stageAccountConflict(
        op: com.example.data.local.PendingSyncOpEntity,
        localReq: UpdateAccountRequestDto,
        errorBodyJson: String?
    ) {
        val parsedError = DesktopApiClientFactory.parseApiError(errorBodyJson, moshi)
        val serverRecordAny = parsedError?.details?.get("serverRecord")
        val serverRecordJson = if (serverRecordAny != null) {
            moshi.adapter(Any::class.java).toJson(serverRecordAny)
        } else {
            "{}"
        }
        val serverRecordVersion = ((serverRecordAny as? Map<*, *>)?.get("recordVersion") as? Number)?.toInt()
        val serverVer = (parsedError?.details?.get("currentVersion") as? Number)?.toInt()
            ?: serverRecordVersion
            ?: (localReq.expectedVersion + 1)

        store.markAccountConflict(op.entityId)
        store.upsertConflict(
            SyncConflictEntity(
                conflictId = "conflict_${op.entityType.name}_${op.entityId}",
                entityType = SyncOpEntityType.ACCOUNT,
                entityId = op.entityId,
                entityLabel = localReq.name,
                localVersion = localReq.expectedVersion,
                serverVersion = serverVer,
                localPayloadJson = op.payloadJson,
                serverPayloadJson = serverRecordJson,
                detectedAtMs = System.currentTimeMillis(),
                resolved = false
            )
        )
    }

    private suspend fun stageSettingsConflict(
        op: com.example.data.local.PendingSyncOpEntity,
        localReq: UpdateSettingsRequestDto,
        errorBodyJson: String?
    ) {
        val parsedError = DesktopApiClientFactory.parseApiError(errorBodyJson, moshi)
        val serverRecordAny = parsedError?.details?.get("serverRecord")
        val serverRecordJson = if (serverRecordAny != null) {
            moshi.adapter(Any::class.java).toJson(serverRecordAny)
        } else {
            "{}"
        }
        val serverRecordVersion = ((serverRecordAny as? Map<*, *>)?.get("recordVersion") as? Number)?.toInt()
        val serverVer = (parsedError?.details?.get("currentVersion") as? Number)?.toInt()
            ?: serverRecordVersion
            ?: (localReq.expectedVersion + 1)

        store.upsertConflict(
            SyncConflictEntity(
                conflictId = "conflict_SETTINGS_1",
                entityType = SyncOpEntityType.SETTINGS,
                entityId = "1",
                entityLabel = "Business Settings",
                localVersion = localReq.expectedVersion,
                serverVersion = serverVer,
                localPayloadJson = op.payloadJson,
                serverPayloadJson = serverRecordJson,
                detectedAtMs = System.currentTimeMillis(),
                resolved = false
            )
        )
    }

    private suspend fun pullIncrementalChanges(): Triple<Int, Long, SyncRunOutcome?> {
        var cursor = store.getMeta().lastSyncCursor.coerceAtLeast(0L)
        var pages = 0
        var hasMore = true
        var retriedFullResync = false
        var shouldSendFinalAck = false

        var totalsWarning: String? = null

        while (hasMore && pages < 100) {
            val pageLimit = if (cursor == 0L) 500 else 200
            val resp = apiService.getSyncChanges(
                sinceCursor = cursor,
                limit = pageLimit,
                ackCursor = cursor.takeIf { it > 0L }
            )
            if (resp.code() == 401 || resp.code() == 403) {
                val msg = "Device authentication revoked on desktop. Please re-pair."
                store.setTokenRevoked(true, msg)
                scheduler.cancelBackgroundSync()
                return Triple(pages, cursor, SyncRunOutcome.TokenRevoked(msg))
            }
            if (!resp.isSuccessful || resp.body() == null) {
                val msg = parseError(resp)?.message ?: "Delta sync failed (HTTP ${resp.code()})."
                store.setLastError(msg)
                scheduler.scheduleBackgroundRetry()
                return Triple(pages, cursor, SyncRunOutcome.RetryableFailure(msg))
            }
            val body = resp.body()!!

            // Server signalled cursor out of range / compacted / reset -> reset to 0 and pull full snapshot
            if (body.requiresFullResync && cursor > 0L && !retriedFullResync) {
                store.resetCursorForFullResync()
                cursor = 0L
                retriedFullResync = true
                continue
            }

            // Strict commit-before-ack: write all entities + cursor inside one atomic Room transaction FIRST
            try {
                store.applyDeltaChanges(body)
            } catch (missingParent: MissingParentAccountException) {
                if (cursor > 0L && !retriedFullResync) {
                    store.resetCursorForFullResync()
                    cursor = 0L
                    retriedFullResync = true
                    continue
                }
                val msg = missingParent.message ?: "Missing parent account during sync."
                store.setLastError(msg)
                reportSyncErrorBestEffort(body.nextCursor, msg)
                scheduler.scheduleBackgroundRetry()
                return Triple(pages, cursor, SyncRunOutcome.RetryableFailure(msg))
            } catch (commitErr: Throwable) {
                // Local Room commit failed -> DO NOT advance cursor; report ERROR to desktop!
                val msg = "Local database commit failed: ${commitErr.message ?: commitErr.javaClass.simpleName}"
                store.setLastError(msg)
                reportSyncErrorBestEffort(body.nextCursor, msg)
                scheduler.scheduleBackgroundRetry()
                return Triple(pages, cursor, SyncRunOutcome.RetryableFailure(msg))
            }

            val committedCursor = if (body.isFullSnapshot) {
                body.nextCursor
            } else {
                maxOf(cursor, body.nextCursor)
            }
            cursor = committedCursor
            hasMore = body.hasMore
            pages++
            shouldSendFinalAck = true

            // Verify local Room totals against desktop's authoritative SyncTotalsDto at the end of a pull.
            // If an already-paired device previously skipped initial records (stale cursor), auto-heal once
            // by resetting cursor to 0 and pulling a full authoritative snapshot.
            val serverTotals = body.totals
            if (!hasMore && serverTotals != null && store.getDrainableOpsFifo().isEmpty()) {
                val localTotals = store.computeLocalSyncTotals()
                if (localTotals != null && localTotals != serverTotals) {
                    if (cursor > 0L && !retriedFullResync && !body.isFullSnapshot) {
                        store.resetCursorForFullResync()
                        cursor = 0L
                        retriedFullResync = true
                        hasMore = true
                        shouldSendFinalAck = false
                        continue
                    } else {
                        totalsWarning = "Totals mismatch with desktop (local recv=${localTotals.customerReceivablePaise}p vs desktop=${serverTotals.customerReceivablePaise}p). Check un-migrated local entries or run Full Re-Sync."
                    }
                } else {
                    totalsWarning = null
                }
            }

            // Acknowledge each intermediate page in multi-page pulls so progress survives interruption
            if (hasMore) {
                val ackRevoked = sendCommitAck(cursor)
                if (ackRevoked != null) {
                    return Triple(pages, cursor, ackRevoked)
                }
                shouldSendFinalAck = false
            }
        }

        store.markSynced(cursor, System.currentTimeMillis())
        if (totalsWarning != null) {
            store.setLastError(totalsWarning)
        }

        // Strict commit-before-ack: only acknowledge OK after Room has committed the final cursor
        if (shouldSendFinalAck) {
            val ackRevoked = sendCommitAck(cursor)
            if (ackRevoked != null) {
                return Triple(pages, cursor, ackRevoked)
            }
        }

        return Triple(pages, cursor, null)
    }

    private suspend fun sendCommitAck(committedCursor: Long): SyncRunOutcome.TokenRevoked? {
        return try {
            val resp = apiService.acknowledgeSync(
                SyncAckRequestDto(status = "OK", cursor = committedCursor)
            )
            if (resp.code() == 401 || resp.code() == 403) {
                val msg = "Device authentication revoked on desktop. Please re-pair."
                store.setTokenRevoked(true, msg)
                scheduler.cancelBackgroundSync()
                SyncRunOutcome.TokenRevoked(msg)
            } else {
                null
            }
        } catch (_: Throwable) {
            // Local Room state is already durably committed; ackCursor will also be piggybacked on next pull.
            null
        }
    }

    private suspend fun reportSyncErrorBestEffort(attemptedCursor: Long, errorMessage: String) {
        runCatching {
            apiService.acknowledgeSync(
                SyncAckRequestDto(
                    status = "ERROR",
                    cursor = attemptedCursor,
                    errorMessage = errorMessage.take(300)
                )
            )
        }
    }

    // -----------------------------------------------------------------------
    // Conflict Resolution Actions
    // -----------------------------------------------------------------------

    suspend fun resolveConflictKeepServer(conflictId: String): Result<Unit> = runCatching {
        val conflict = store.getConflict(conflictId)
            ?: throw IllegalArgumentException("Conflict record not found.")
        when (conflict.entityType) {
            SyncOpEntityType.ACCOUNT -> {
                val serverDto = moshi.adapter(AccountDto::class.java).fromJson(conflict.serverPayloadJson)
                if (serverDto != null) {
                    store.applyAccountSynced(serverDto.toEntity())
                }
                store.deleteOpsForEntity(SyncOpEntityType.ACCOUNT, conflict.entityId)
            }
            SyncOpEntityType.SETTINGS -> {
                val serverDto = moshi.adapter(BusinessSettingsDto::class.java).fromJson(conflict.serverPayloadJson)
                if (serverDto != null) {
                    store.applySettingsSynced(serverDto.toEntity())
                }
                store.deleteOpsForEntity(SyncOpEntityType.SETTINGS, "1")
            }
            else -> Unit
        }
        store.markConflictResolved(conflictId, "KEEP_SERVER")
        syncNow()
    }

    suspend fun resolveConflictKeepLocal(conflictId: String): Result<Unit> = runCatching {
        val conflict = store.getConflict(conflictId)
            ?: throw IllegalArgumentException("Conflict record not found.")
        val now = System.currentTimeMillis()
        when (conflict.entityType) {
            SyncOpEntityType.ACCOUNT -> {
                val localReq = moshi.adapter(UpdateAccountRequestDto::class.java)
                    .fromJson(conflict.localPayloadJson)
                    ?: throw IllegalStateException("Local account conflict payload unreadable.")
                val rebased = localReq.copy(expectedVersion = conflict.serverVersion)
                store.deleteOpsForEntity(SyncOpEntityType.ACCOUNT, conflict.entityId)
                store.enqueueOp(
                    com.example.data.local.PendingSyncOpEntity(
                        opId = UUID.randomUUID().toString(),
                        idempotencyKey = UUID.randomUUID().toString(),
                        entityType = SyncOpEntityType.ACCOUNT,
                        entityId = conflict.entityId,
                        operation = SyncOpAction.UPDATE,
                        payloadJson = moshi.adapter(UpdateAccountRequestDto::class.java).toJson(rebased),
                        expectedVersion = conflict.serverVersion,
                        createdAtMs = now,
                        updatedAtMs = now
                    )
                )
            }
            SyncOpEntityType.SETTINGS -> {
                val localReq = moshi.adapter(UpdateSettingsRequestDto::class.java)
                    .fromJson(conflict.localPayloadJson)
                    ?: throw IllegalStateException("Local settings conflict payload unreadable.")
                val rebased = localReq.copy(expectedVersion = conflict.serverVersion)
                store.deleteOpsForEntity(SyncOpEntityType.SETTINGS, "1")
                store.enqueueOp(
                    com.example.data.local.PendingSyncOpEntity(
                        opId = UUID.randomUUID().toString(),
                        idempotencyKey = UUID.randomUUID().toString(),
                        entityType = SyncOpEntityType.SETTINGS,
                        entityId = "1",
                        operation = SyncOpAction.UPDATE,
                        payloadJson = moshi.adapter(UpdateSettingsRequestDto::class.java).toJson(rebased),
                        expectedVersion = conflict.serverVersion,
                        createdAtMs = now,
                        updatedAtMs = now
                    )
                )
            }
            else -> Unit
        }
        store.markConflictResolved(conflictId, "KEEP_LOCAL")
        syncNow()
    }

    // -----------------------------------------------------------------------
    // Desktop Backup Visibility & Trigger
    // -----------------------------------------------------------------------

    suspend fun fetchDesktopBackups(): Result<List<BackupMetadataDto>> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = apiService.getBackupMetadata()
            val body = resp.body()
            if (!resp.isSuccessful || body == null) {
                throw IOException(parseError(resp)?.message ?: "Unable to fetch desktop backups.")
            }
            body.items
        }
    }

    suspend fun triggerDesktopBackup(note: String = "Triggered from Android"): Result<BackupMetadataDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = apiService.triggerDesktopBackup(
                    idempotencyKey = UUID.randomUUID().toString(),
                    request = TriggerBackupRequestDto(
                        idempotencyKey = UUID.randomUUID().toString(),
                        note = note
                    )
                )
                val body = resp.body()
                if (!resp.isSuccessful || body == null) {
                    throw IOException(parseError(resp)?.message ?: "Desktop backup trigger failed.")
                }
                body
            }
        }

    private fun <T> handleCommonErrors(resp: Response<T>): OpDispatchResult? {
        if (resp.isSuccessful && resp.body() != null) return null
        val err = parseError(resp)
        return when (resp.code()) {
            401, 403 -> OpDispatchResult.TokenRevoked(err?.message ?: "Device token revoked. Please re-pair.")
            400, 422 -> OpDispatchResult.Conflict(err?.message ?: "Desktop rejected change (HTTP ${resp.code()}).")
            429, in 500..599 -> OpDispatchResult.RetryableError(err?.message ?: "Server busy (${resp.code()}); retrying.")
            else -> OpDispatchResult.RetryableError(err?.message ?: "Sync request failed (HTTP ${resp.code()}).")
        }
    }

    private fun <T> parseError(resp: Response<T>) =
        DesktopApiClientFactory.parseApiError(runCatching { resp.errorBody()?.string() }.getOrNull(), moshi)

    private fun computeExponentialBackoffMs(attempt: Int): Long {
        val exp = 1L shl min(attempt - 1, 6)
        return min(15_000L * exp, 15 * 60_000L)
    }
}
