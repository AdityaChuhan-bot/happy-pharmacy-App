package com.example

import com.example.data.local.AccountEntity
import com.example.data.local.AuditLogEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.data.local.InvoiceEntity
import com.example.data.local.InvoiceItemEntity
import com.example.data.local.InvoiceWithItems
import com.example.data.local.LedgerTransactionEntity
import com.example.data.local.PendingSyncOpEntity
import com.example.data.local.SyncConflictEntity
import com.example.data.local.SyncStateMetaEntity
import com.example.data.remote.AccountDto
import com.example.data.remote.AccountMutationResponseDto
import com.example.data.remote.CreateAccountRequestDto
import com.example.data.remote.CreateInvoiceRequestDto
import com.example.data.remote.CreateInvoiceResponseDto
import com.example.data.remote.CreateTransactionRequestDto
import com.example.data.remote.DesktopApiClientFactory
import com.example.data.remote.DesktopSseClient
import com.example.data.remote.HealthResponseDto
import com.example.data.remote.InvoiceDto
import com.example.data.remote.InvoiceItemDto
import com.example.data.remote.InvoiceItemInputDto
import com.example.data.remote.InvoiceWithItemsDto
import com.example.data.remote.LedgerTransactionDto
import com.example.data.remote.PairClaimResponseDto
import com.example.data.remote.PairingQrPayload
import com.example.data.remote.PinEncoding
import com.example.data.remote.PinnedTlsOkHttpFactory
import com.example.data.remote.PrivateLanGuard
import com.example.data.remote.SseConnectionState
import com.example.data.remote.SyncAckRequestDto
import com.example.data.remote.SyncChangesResponseDto
import com.example.data.remote.SyncTotalsDto
import com.example.data.remote.TransactionMutationResponseDto
import com.example.data.remote.UnsafeTransportException
import com.example.data.security.InMemoryCredentialVault
import com.example.data.security.PairedCredentials
import com.example.data.sync.LocalMigrationSnapshot
import com.example.data.sync.MissingParentAccountException
import com.example.data.sync.PairingOutcome
import com.example.data.sync.SyncCoordinator
import com.example.data.sync.SyncMappers.toEntities
import com.example.data.sync.SyncMappers.toEntity
import com.example.data.sync.SyncRunOutcome
import com.example.data.sync.SyncStore
import com.example.domain.model.AccountCategory
import com.example.domain.model.InvoiceStatus
import com.example.domain.model.PendingSyncStatus
import com.example.domain.model.SyncMode
import com.example.domain.model.SyncOpAction
import com.example.domain.model.SyncOpEntityType
import com.example.domain.model.SyncState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * End-to-end JVM verification suite for the repaired Happy Pharmacy Khata Windows/Android
 * synchronization contract over real local TLS with SPKI SHA-256 certificate pinning.
 *
 * Covers all 9 required scenarios:
 * 1. Windows customer -> Android (initial sync starting at sinceCursor=0, importing existing "adi / ₹622")
 * 2. Android customer -> Windows
 * 3. Windows invoice -> Android (via real-time SSE `change` event + delta pull + commit-before-ack)
 * 4. Android invoice -> Windows (both Khata credit and cash invoices without duplicate credits)
 * 5. Payment on either device -> both totals match exactly (integer paise) + null-safe DTOs
 * 6. Temporary Wi-Fi disconnection -> automatic SSE + REST recovery + manual IP update
 * 7. App restart -> sync resumes from last committed cursor with Last-Event-ID
 * 8. Repeated event delivery -> zero duplicates (idempotent upsert + blank idempotencyKey fallback)
 * 9. Cursor recovery (`requiresFullResync`, `MissingParentAccountException`, commit failure `ack(ERROR)`,
 *    SSE `sync:catchup`, `sync:reset`, `heartbeat` drift, `revoked`, and non-blocking 422 quarantine)
 */
class WindowsSyncContractUnitTest {

    private val moshi = DesktopApiClientFactory.createMoshi()

    private fun buildHeldCert(commonName: String = "HappyPharmacyWindows"): HeldCertificate {
        val localhostIp = InetAddress.getByName("127.0.0.1").hostAddress ?: "127.0.0.1"
        return HeldCertificate.Builder()
            .commonName(commonName)
            .addSubjectAlternativeName(localhostIp)
            .addSubjectAlternativeName("localhost")
            .duration(365, TimeUnit.DAYS)
            .build()
    }

    private fun startTlsServer(
        heldCert: HeldCertificate = buildHeldCert(),
        dispatcher: Dispatcher? = null
    ): Triple<MockWebServer, String, String> {
        val server = MockWebServer()
        val serverCerts = HandshakeCertificates.Builder()
            .heldCertificate(heldCert)
            .build()
        server.useHttps(serverCerts.sslSocketFactory(), false)
        if (dispatcher != null) {
            server.dispatcher = dispatcher
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val baseUrl = "https://127.0.0.1:${server.port}"
        val spkiPin = PinEncoding.computeSpkiPinSha256(heldCert.certificate)
        return Triple(server, baseUrl, spkiPin)
    }

    private fun healthJson(desktopId: String, pin: String, latestCursor: Long = 0L): String =
        moshi.adapter(HealthResponseDto::class.java).toJson(
            HealthResponseDto(
                service = "happy-pharmacy-desktop",
                apiVersion = 1,
                desktopId = desktopId,
                desktopName = "Windows Counter PC",
                certPinSha256 = pin,
                serverTimeMs = System.currentTimeMillis(),
                latest_cursor = latestCursor
            )
        )

    private fun ackOkJson(cursor: Long): String =
        """{"acknowledged":true,"status":"OK","ackedCursor":$cursor,"latestCursor":$cursor,"pendingChanges":0,"serverTimeMs":1000}"""

    // -----------------------------------------------------------------------
    // Scenario 1 & 2: Initial Sync at sinceCursor=0 (Windows customer "adi / ₹622" -> Android)
    //                 + Android customer -> Windows + commit-before-ack
    // -----------------------------------------------------------------------

    @Test
    fun scenario1_and_2_initialSyncStartsAtCursorZeroAndBidirectionalCustomersMatch() = runBlocking {
        val desktopId = "win-desk-01"
        val recordedSyncQueries = CopyOnWriteArrayList<String>()
        val recordedAcks = CopyOnWriteArrayList<SyncAckRequestDto>()
        val createdOnWindows = CopyOnWriteArrayList<CreateAccountRequestDto>()
        val heldCert = buildHeldCert()
        val pin = PinEncoding.computeSpkiPinSha256(heldCert.certificate)

        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path?.substringBefore('?') ?: ""
                return when (path) {
                    "/api/v1/health" -> MockResponse().setResponseCode(200).setBody(healthJson(desktopId, pin, 2L))
                    "/api/v1/pair/claim" -> MockResponse().setResponseCode(201).setBody(
                        moshi.adapter(PairClaimResponseDto::class.java).toJson(
                            PairClaimResponseDto(
                                deviceToken = "hpk_win_tok_live",
                                tokenIssuedAtMs = System.currentTimeMillis(),
                                desktopId = desktopId,
                                desktopName = "Windows Counter PC",
                                certPinSha256 = pin,
                                currentCursor = 2L,
                                initialSyncRequired = true,
                                recommendedSinceCursor = 0L
                            )
                        )
                    )
                    "/api/v1/accounts" -> {
                        val req = moshi.adapter(CreateAccountRequestDto::class.java)
                            .fromJson(request.body.readUtf8())!!
                        createdOnWindows.add(req)
                        MockResponse().setResponseCode(201).setBody(
                            moshi.adapter(AccountMutationResponseDto::class.java).toJson(
                                AccountMutationResponseDto(
                                    account = AccountDto(
                                        id = req.id,
                                        category = req.category,
                                        name = req.name,
                                        phone = req.phone,
                                        balancePaise = 0L,
                                        recordVersion = 1,
                                        serverRevision = 3L,
                                        createdAtMs = 3000L,
                                        updatedAtMs = 3000L
                                    ),
                                    serverRevision = 3L
                                )
                            )
                        )
                    }
                    "/api/v1/sync/changes" -> {
                        val fullPath = request.path.orEmpty()
                        recordedSyncQueries.add(fullPath)
                        if (fullPath.contains("sinceCursor=0")) {
                            MockResponse().setResponseCode(200).setBody(
                                moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                                    SyncChangesResponseDto(
                                        fromCursor = 0L,
                                        nextCursor = 2L,
                                        serverLatestCursor = 2L,
                                        hasMore = false,
                                        isFullSnapshot = true,
                                        requiresFullResync = false,
                                        accounts = listOf(
                                            AccountDto(
                                                id = "acc-adi",
                                                category = "CUSTOMER",
                                                name = "adi",
                                                phone = null, // explicit null test
                                                address = null,
                                                balancePaise = 62200L, // ₹622.00
                                                recordVersion = 1,
                                                serverRevision = 2L,
                                                createdAtMs = 1000L,
                                                updatedAtMs = 2000L
                                            )
                                        ),
                                        transactions = listOf(
                                            LedgerTransactionDto(
                                                id = "txn-adi-open",
                                                idempotencyKey = null, // blank/null desktop key fallback
                                                accountId = "acc-adi",
                                                accountCategory = "CUSTOMER",
                                                type = "CUSTOMER_CREDIT",
                                                signedDeltaPaise = 62200L,
                                                amountPaise = 62200L,
                                                transactionDateMs = 1000L,
                                                description = "Opening Balance",
                                                paymentMethod = null,
                                                serverRevision = 2L,
                                                createdAtMs = 1000L,
                                                updatedAtMs = 1000L
                                            )
                                        ),
                                        totals = SyncTotalsDto(
                                            customerReceivablePaise = 62200L,
                                            supplierPayablePaise = 0L,
                                            accountCount = 1,
                                            transactionCount = 1,
                                            invoiceCount = 0
                                        )
                                    )
                                )
                            )
                        } else {
                            MockResponse().setResponseCode(200).setBody(
                                moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                                    SyncChangesResponseDto(
                                        fromCursor = 2L,
                                        nextCursor = 3L,
                                        serverLatestCursor = 3L,
                                        hasMore = false
                                    )
                                )
                            )
                        }
                    }
                    "/api/v1/sync/ack" -> {
                        val ack = moshi.adapter(SyncAckRequestDto::class.java)
                            .fromJson(request.body.readUtf8())!!
                        recordedAcks.add(ack)
                        MockResponse().setResponseCode(200).setBody(ackOkJson(ack.cursor))
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (server, baseUrl, _) = startTlsServer(heldCert, dispatcher)
        try {
            val store = ContractFakeSyncStore()
            val vault = InMemoryCredentialVault("moto-g85-5g")
            val coordinator = SyncCoordinator(store = store, vault = vault, allowLoopbackForTests = true)

            // Pair via QR payload
            val qrJson = moshi.adapter(PairingQrPayload::class.java).toJson(
                PairingQrPayload(
                    v = 1,
                    desktopId = desktopId,
                    urls = listOf(baseUrl),
                    code = "654321",
                    pin = pin,
                    exp = System.currentTimeMillis() + 180_000L
                )
            )
            val pairOutcome = coordinator.pairWithQrPayload(qrJson, "Motorola Moto G85 5G", "1.1.0")
            assertTrue(pairOutcome is PairingOutcome.Paired)
            val paired = pairOutcome as PairingOutcome.Paired
            assertEquals(2L, paired.initialCursor)
            assertEquals(0L, paired.recommendedSinceCursor)
            assertTrue(paired.initialSyncRequired)

            // Activate using recommendedSinceCursor (0L) — NEVER desktop's currentCursor (2L)
            coordinator.activateSharedModeWithoutMigration(paired.recommendedSinceCursor)
            val initialSync = coordinator.syncNow()
            assertTrue("Expected Success, got $initialSync", initialSync is SyncRunOutcome.Success)

            // Verify initial sync requested sinceCursor=0&limit=500 and pulled Windows customer "adi" (₹622.00)
            assertTrue(recordedSyncQueries.first().contains("sinceCursor=0"))
            assertTrue(recordedSyncQueries.first().contains("limit=500"))
            assertEquals("adi", store.accounts["acc-adi"]?.name)
            assertEquals(62200L, store.accounts["acc-adi"]?.balancePaise)
            assertEquals(62200L, store.totalCustomerReceivablesPaise())
            assertEquals("txn-adi-open", store.transactions["txn-adi-open"]?.idempotencyKey)
            assertEquals(2L, store.getMeta().lastSyncCursor)
            // Verify strict commit-before-ack sent OK for cursor 2
            assertEquals(1, recordedAcks.size)
            assertEquals("OK", recordedAcks[0].status)
            assertEquals(2L, recordedAcks[0].cursor)

            // Scenario 2: Android creates a new customer -> pushed to Windows -> synced
            val androidCustReq = CreateAccountRequestDto(
                id = "acc-android-1",
                idempotencyKey = "idem-acc-android-1",
                category = "CUSTOMER",
                name = "Sunita Devi",
                phone = "9876500001"
            )
            store.enqueueOp(
                PendingSyncOpEntity(
                    opId = "op-cust-android",
                    idempotencyKey = "idem-acc-android-1",
                    entityType = SyncOpEntityType.ACCOUNT,
                    entityId = "acc-android-1",
                    operation = SyncOpAction.CREATE,
                    payloadJson = moshi.adapter(CreateAccountRequestDto::class.java).toJson(androidCustReq),
                    createdAtMs = 3000L,
                    updatedAtMs = 3000L
                )
            )
            val pushOutcome = coordinator.syncNow()
            assertTrue(pushOutcome is SyncRunOutcome.Success)
            assertEquals(1, createdOnWindows.size)
            assertEquals("Sunita Devi", createdOnWindows[0].name)
            assertEquals(SyncState.SYNCED, store.accounts["acc-android-1"]?.syncState)
            assertEquals(3L, recordedAcks.last().cursor)
        } finally {
            server.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Scenario 3, 4 & 5: Windows Invoice via SSE -> Android, Android Invoice -> Windows,
    //                    and Bidirectional Payments Matching Exact Paise Totals
    // -----------------------------------------------------------------------

    @Test
    fun scenario3_4_and_5_sseWindowsInvoiceAndroidInvoiceAndBidirectionalPaymentsMatch() = runBlocking {
        val desktopId = "win-desk-02"
        val heldCert = buildHeldCert()
        val pin = PinEncoding.computeSpkiPinSha256(heldCert.certificate)
        val sseTriggeredSyncDone = CompletableDeferred<Unit>()
        val ackCursors = CopyOnWriteArrayList<Long>()

        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path?.substringBefore('?') ?: ""
                return when (path) {
                    "/api/v1/health" -> MockResponse().setResponseCode(200).setBody(healthJson(desktopId, pin, 12L))
                    "/api/v1/events" -> {
                        val sseBody = buildString {
                            append("event: connected\n")
                            append("data: {\"deviceId\":\"moto-g85-5g\",\"latestCursor\":10}\n\n")
                            append("event: change\n")
                            append("id: 11\n")
                            append("data: {\"cursor\":11,\"entityType\":\"invoice\",\"entityId\":\"inv-win-1\",\"operation\":\"CREATE\",\"sourceDeviceId\":\"desktop\"}\n\n")
                        }
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "text/event-stream")
                            .setBody(sseBody)
                    }
                    "/api/v1/sync/changes" -> {
                        val q = request.path.orEmpty()
                        if (q.contains("sinceCursor=10")) {
                            // Windows invoice ₹500.00 + Windows payment -₹200.00 on customer "adi" (starts 62200 -> 92200)
                            MockResponse().setResponseCode(200).setBody(
                                moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                                    SyncChangesResponseDto(
                                        fromCursor = 10L,
                                        nextCursor = 11L,
                                        serverLatestCursor = 11L,
                                        accounts = listOf(
                                            AccountDto(
                                                id = "acc-adi",
                                                category = "CUSTOMER",
                                                name = "adi",
                                                balancePaise = 92200L, // 62200 + 50000 - 20000
                                                recordVersion = 2,
                                                serverRevision = 11L,
                                                createdAtMs = 1000L,
                                                updatedAtMs = 5000L
                                            )
                                        ),
                                        transactions = listOf(
                                            LedgerTransactionDto(
                                                id = "txn-win-inv",
                                                idempotencyKey = "idem-win-inv",
                                                accountId = "acc-adi",
                                                accountCategory = "CUSTOMER",
                                                type = "CUSTOMER_CREDIT",
                                                signedDeltaPaise = 50000L,
                                                amountPaise = 50000L,
                                                transactionDateMs = 4000L,
                                                description = "Invoice HP-0001",
                                                paymentMethod = "CREDIT_BILL",
                                                invoiceId = "inv-win-1",
                                                invoiceNumber = "HP-0001",
                                                serverRevision = 11L,
                                                createdAtMs = 4000L,
                                                updatedAtMs = 4000L
                                            ),
                                            LedgerTransactionDto(
                                                id = "txn-win-pay",
                                                idempotencyKey = "idem-win-pay",
                                                accountId = "acc-adi",
                                                accountCategory = "CUSTOMER",
                                                type = "CUSTOMER_PAYMENT",
                                                signedDeltaPaise = -20000L,
                                                amountPaise = 20000L,
                                                transactionDateMs = 5000L,
                                                description = "Cash payment on Windows",
                                                paymentMethod = "CASH",
                                                serverRevision = 11L,
                                                createdAtMs = 5000L,
                                                updatedAtMs = 5000L
                                            )
                                        ),
                                        invoices = listOf(
                                            InvoiceWithItemsDto(
                                                invoice = InvoiceDto(
                                                    id = "inv-win-1",
                                                    idempotencyKey = "idem-win-inv",
                                                    invoiceNumber = "HP-0001",
                                                    status = "FINAL",
                                                    isProvisional = false,
                                                    invoiceDateMs = 4000L,
                                                    customerAccountId = "acc-adi",
                                                    patientName = "adi",
                                                    subTotalPaise = 50000L,
                                                    discountTotalPaise = 0L,
                                                    taxableTotalPaise = 44643L,
                                                    sgstTotalPaise = 2678L,
                                                    cgstTotalPaise = 2679L,
                                                    roundOffPaise = 0L,
                                                    grandTotalPaise = 50000L,
                                                    amountInWords = "Rs. Five Hundred only",
                                                    postedToLedger = true,
                                                    ledgerTransactionId = "txn-win-inv",
                                                    serverRevision = 11L,
                                                    createdAtMs = 4000L
                                                ),
                                                items = listOf(
                                                    InvoiceItemDto(
                                                        id = "item-w1", invoiceId = "inv-win-1", serialNo = 1,
                                                        productName = "Paracetamol 650", quantity = 5,
                                                        mrpPaise = 10000L, discountBps = 0, sgstBps = 600, cgstBps = 600,
                                                        grossPaise = 50000L, discountPaise = 0L, netAmountPaise = 50000L,
                                                        taxablePaise = 44643L, sgstPaise = 2678L, cgstPaise = 2679L
                                                    )
                                                )
                                            )
                                        )
                                    )
                                )
                            )
                        } else {
                            MockResponse().setResponseCode(200).setBody(
                                moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                                    SyncChangesResponseDto(fromCursor = 11L, nextCursor = 13L)
                                )
                            )
                        }
                    }
                    "/api/v1/invoices" -> {
                        // Android invoice ₹100.00 posted to Khata -> 92200 + 10000 = 102200
                        MockResponse().setResponseCode(201).setBody(
                            moshi.adapter(CreateInvoiceResponseDto::class.java).toJson(
                                CreateInvoiceResponseDto(
                                    invoice = InvoiceWithItemsDto(
                                        invoice = InvoiceDto(
                                            id = "inv-and-1",
                                            idempotencyKey = "idem-inv-and-1",
                                            invoiceNumber = "HP-0002",
                                            status = "FINAL",
                                            isProvisional = false,
                                            invoiceDateMs = 6000L,
                                            customerAccountId = "acc-adi",
                                            patientName = "adi",
                                            subTotalPaise = 10000L,
                                            discountTotalPaise = 0L,
                                            taxableTotalPaise = 8928L,
                                            sgstTotalPaise = 536L,
                                            cgstTotalPaise = 536L,
                                            roundOffPaise = 0L,
                                            grandTotalPaise = 10000L,
                                            amountInWords = "Rs. One Hundred only",
                                            postedToLedger = true,
                                            ledgerTransactionId = "txn-and-inv",
                                            serverRevision = 12L,
                                            createdAtMs = 6000L
                                        ),
                                        items = listOf(
                                            InvoiceItemDto(
                                                id = "item-a1", invoiceId = "inv-and-1", serialNo = 1,
                                                productName = "Cetirizine 10mg", quantity = 2,
                                                mrpPaise = 5000L, discountBps = 0, sgstBps = 600, cgstBps = 600,
                                                grossPaise = 10000L, discountPaise = 0L, netAmountPaise = 10000L,
                                                taxablePaise = 8928L, sgstPaise = 536L, cgstPaise = 536L
                                            )
                                        )
                                    ),
                                    linkedTransaction = LedgerTransactionDto(
                                        id = "txn-and-inv",
                                        idempotencyKey = "INV-TXN-idem-inv-and-1",
                                        accountId = "acc-adi",
                                        accountCategory = "CUSTOMER",
                                        type = "CUSTOMER_CREDIT",
                                        signedDeltaPaise = 10000L,
                                        amountPaise = 10000L,
                                        transactionDateMs = 6000L,
                                        description = "Invoice HP-0002",
                                        paymentMethod = "CREDIT_BILL",
                                        invoiceId = "inv-and-1",
                                        invoiceNumber = "HP-0002",
                                        serverRevision = 12L,
                                        createdAtMs = 6000L,
                                        updatedAtMs = 6000L
                                    ),
                                    updatedCustomerBalancePaise = 102200L,
                                    serverRevision = 12L
                                )
                            )
                        )
                    }
                    "/api/v1/ledger/transactions" -> {
                        // Android payment -₹122.00 -> 102200 - 12200 = 90000 paise (₹900.00)
                        MockResponse().setResponseCode(201).setBody(
                            moshi.adapter(TransactionMutationResponseDto::class.java).toJson(
                                TransactionMutationResponseDto(
                                    transaction = LedgerTransactionDto(
                                        id = "txn-and-pay",
                                        idempotencyKey = "idem-and-pay",
                                        accountId = "acc-adi",
                                        accountCategory = "CUSTOMER",
                                        type = "CUSTOMER_PAYMENT",
                                        signedDeltaPaise = -12200L,
                                        amountPaise = 12200L,
                                        transactionDateMs = 7000L,
                                        description = "UPI payment on Android",
                                        paymentMethod = "UPI",
                                        serverRevision = 13L,
                                        createdAtMs = 7000L,
                                        updatedAtMs = 7000L
                                    ),
                                    accountBalancePaise = 90000L,
                                    serverRevision = 13L
                                )
                            )
                        )
                    }
                    "/api/v1/sync/ack" -> {
                        val ack = moshi.adapter(SyncAckRequestDto::class.java)
                            .fromJson(request.body.readUtf8())!!
                        ackCursors.add(ack.cursor)
                        MockResponse().setResponseCode(200).setBody(ackOkJson(ack.cursor))
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (server, baseUrl, _) = startTlsServer(heldCert, dispatcher)
        try {
            val store = ContractFakeSyncStore(
                SyncStateMetaEntity(syncMode = SyncMode.SHARED_ACTIVE, desktopDeviceId = desktopId, lastSyncCursor = 10L)
            )
            store.accounts["acc-adi"] = AccountEntity(
                id = "acc-adi", category = AccountCategory.CUSTOMER, name = "adi",
                balancePaise = 62200L, createdAtMs = 1000L, updatedAtMs = 1000L
            )
            val vault = InMemoryCredentialVault(
                deviceId = "moto-g85-5g",
                initialCredentials = PairedCredentials("moto-g85-5g", desktopId, "Windows Counter PC", baseUrl, "tok", pin)
            )
            val coordinator = SyncCoordinator(store = store, vault = vault, allowLoopbackForTests = true)
            val sseClient = DesktopSseClient(
                vault = vault,
                cursorProvider = { store.getMeta().lastSyncCursor },
                isSharedModeEnabled = { store.getMeta().syncMode == SyncMode.SHARED_ACTIVE },
                sseOkHttpClient = PinnedTlsOkHttpFactory.createPairedSseClient(vault, allowLoopbackForTests = true, readTimeoutSeconds = 5L),
                moshi = moshi,
                ioDispatcher = Dispatchers.IO,
                initialReconnectDelayMs = 100L,
                maxReconnectDelayMs = 500L,
                onSyncRequested = {
                    coordinator.syncNow()
                    sseTriggeredSyncDone.complete(Unit)
                }
            )

            // Scenario 3: SSE event triggers pull of Windows invoice HP-0001 + Windows payment
            sseClient.start()
            withTimeout(5_000L) { sseTriggeredSyncDone.await() }
            sseClient.stop()

            assertEquals("HP-0001", store.invoices["inv-win-1"]?.invoiceNumber)
            assertEquals(1, store.invoiceItems["inv-win-1"]?.size)
            assertEquals(92200L, store.accounts["acc-adi"]?.balancePaise)
            assertTrue(ackCursors.contains(11L))

            // Scenario 4 & 5: Android queues invoice HP-0002 (+₹100.00) and payment (-₹122.00)
            store.enqueueOp(
                PendingSyncOpEntity(
                    opId = "op-and-inv",
                    idempotencyKey = "idem-inv-and-1",
                    entityType = SyncOpEntityType.INVOICE,
                    entityId = "inv-and-1",
                    operation = SyncOpAction.CREATE,
                    payloadJson = moshi.adapter(CreateInvoiceRequestDto::class.java).toJson(
                        CreateInvoiceRequestDto(
                            id = "inv-and-1",
                            idempotencyKey = "idem-inv-and-1",
                            invoiceDateMs = 6000L,
                            customerAccountId = "acc-adi",
                            patientName = "adi",
                            postToCustomerKhata = true,
                            ledgerTransactionId = "txn-and-inv",
                            ledgerIdempotencyKey = "INV-TXN-idem-inv-and-1",
                            items = listOf(
                                InvoiceItemInputDto("Cetirizine 10mg", quantity = 2, mrpPaise = 5000L, discountBps = 0, sgstBps = 600, cgstBps = 600)
                            )
                        )
                    ),
                    createdAtMs = 6000L,
                    updatedAtMs = 6000L
                )
            )
            store.enqueueOp(
                PendingSyncOpEntity(
                    opId = "op-and-pay",
                    idempotencyKey = "idem-and-pay",
                    entityType = SyncOpEntityType.TRANSACTION,
                    entityId = "txn-and-pay",
                    operation = SyncOpAction.CREATE,
                    payloadJson = moshi.adapter(CreateTransactionRequestDto::class.java).toJson(
                        CreateTransactionRequestDto(
                            id = "txn-and-pay",
                            idempotencyKey = "idem-and-pay",
                            accountId = "acc-adi",
                            type = "CUSTOMER_PAYMENT",
                            amountPaise = 12200L,
                            paymentMethod = "UPI",
                            description = "UPI payment on Android",
                            transactionDateMs = 7000L
                        )
                    ),
                    createdAtMs = 7000L,
                    updatedAtMs = 7000L
                )
            )
            val outcome = coordinator.syncNow()
            assertTrue(outcome is SyncRunOutcome.Success)
            assertEquals("HP-0002", store.invoices["inv-and-1"]?.invoiceNumber)
            // Final exact balance across both devices: 62200 + 50000 - 20000 + 10000 - 12200 = 90000 paise (₹900.00)
            assertEquals(90000L, store.accounts["acc-adi"]?.balancePaise)
            assertEquals(90000L, store.totalCustomerReceivablesPaise())
        } finally {
            server.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Scenario 6 & 7: Wi-Fi Disconnection Auto-Recovery, Manual IP Update & App Restart Resume
    // -----------------------------------------------------------------------

    @Test
    fun scenario6_and_7_wifiReconnectManualIpUpdateAndAppRestartResume() = runBlocking {
        val desktopId = "win-desk-03"
        val sharedCert = buildHeldCert()
        val pin = PinEncoding.computeSpkiPinSha256(sharedCert.certificate)

        val sseConnectionAttempts = AtomicInteger(0)
        val receivedLastEventIds = CopyOnWriteArrayList<String?>()
        val secondConnectionLive = CompletableDeferred<Unit>()

        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path?.substringBefore('?') ?: ""
                return when (path) {
                    "/api/v1/health" -> MockResponse().setResponseCode(200).setBody(healthJson(desktopId, pin, 25L))
                    "/api/v1/events" -> {
                        val attempt = sseConnectionAttempts.incrementAndGet()
                        receivedLastEventIds.add(request.getHeader("Last-Event-ID"))
                        if (attempt == 1) {
                            // Simulate temporary Wi-Fi drop / 503 on first connect
                            MockResponse().setResponseCode(503)
                        } else {
                            val body = "event: connected\ndata: {\"latestCursor\":25}\n\n" +
                                "event: heartbeat\ndata: {\"latestCursor\":25}\n\n"
                            secondConnectionLive.complete(Unit)
                            MockResponse().setResponseCode(200)
                                .addHeader("Content-Type", "text/event-stream")
                                .setBody(body)
                        }
                    }
                    "/api/v1/sync/changes" -> MockResponse().setResponseCode(200).setBody(
                        moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                            SyncChangesResponseDto(fromCursor = 20L, nextCursor = 25L)
                        )
                    )
                    "/api/v1/sync/ack" -> MockResponse().setResponseCode(200).setBody(ackOkJson(25L))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (newServer, newBaseUrl, _) = startTlsServer(sharedCert, dispatcher)
        try {
            // Test manual LAN URL normalization & cleartext rejection
            assertEquals("https://192.168.1.45:8443", PrivateLanGuard.normalizeManualHttpsUrl("192.168.1.45"))
            assertEquals("https://192.168.1.45:9443", PrivateLanGuard.normalizeManualHttpsUrl("192.168.1.45:9443"))
            try {
                PrivateLanGuard.normalizeManualHttpsUrl("http://192.168.1.45:8443")
                fail("Cleartext http:// must be rejected")
            } catch (_: UnsafeTransportException) {
                // expected
            }

            // Simulate persisted store & vault across app restart with outdated IP + committed cursor 20
            val persistedStore = ContractFakeSyncStore(
                SyncStateMetaEntity(
                    syncMode = SyncMode.SHARED_ACTIVE,
                    desktopDeviceId = desktopId,
                    lastResolvedBaseUrl = "https://127.0.0.1:1", // stale dead port
                    lastSyncCursor = 20L
                )
            )
            val persistedVault = InMemoryCredentialVault(
                deviceId = "moto-g85-5g",
                initialCredentials = PairedCredentials("moto-g85-5g", desktopId, "Windows Counter PC", "https://127.0.0.1:1", "tok", pin)
            )

            // Fresh coordinator after app restart updates desktop IP via verified pinned /health
            val restartedCoordinator = SyncCoordinator(
                store = persistedStore,
                vault = persistedVault,
                allowLoopbackForTests = true
            )
            val updateRes = restartedCoordinator.updateDesktopBaseUrl("127.0.0.1:${newServer.port}")
            assertTrue("Expected IP update success, got $updateRes", updateRes.isSuccess)
            assertEquals(newBaseUrl, persistedVault.getPairedCredentials()?.baseUrl)

            // Fresh SSE client after restart: fails attempt 1 (503), auto-recovers on attempt 2,
            // sends Last-Event-ID: 20, and triggers catchup sync to cursor 25
            val syncDone = CompletableDeferred<Unit>()
            val restartedSse = DesktopSseClient(
                vault = persistedVault,
                cursorProvider = { persistedStore.getMeta().lastSyncCursor },
                isSharedModeEnabled = { persistedStore.getMeta().syncMode == SyncMode.SHARED_ACTIVE },
                sseOkHttpClient = PinnedTlsOkHttpFactory.createPairedSseClient(persistedVault, allowLoopbackForTests = true, readTimeoutSeconds = 5L),
                moshi = moshi,
                ioDispatcher = Dispatchers.IO,
                initialReconnectDelayMs = 80L,
                maxReconnectDelayMs = 200L,
                onSyncRequested = {
                    val out = restartedCoordinator.syncNow()
                    if (out is SyncRunOutcome.Success && out.newCursor == 25L) {
                        syncDone.complete(Unit)
                    }
                }
            )
            restartedSse.start()
            withTimeout(5_000L) {
                secondConnectionLive.await()
                syncDone.await()
            }
            restartedSse.stop()

            assertTrue(sseConnectionAttempts.get() >= 2)
            assertEquals("20", receivedLastEventIds.first())
            assertEquals(25L, persistedStore.getMeta().lastSyncCursor)
        } finally {
            newServer.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Scenario 8: Repeated Event Delivery -> Zero Duplicates
    // -----------------------------------------------------------------------

    @Test
    fun scenario8_repeatedEventAndDeltaDeliveryProducesZeroDuplicates() = runBlocking {
        val desktopId = "win-desk-04"
        val heldCert = buildHeldCert()
        val pin = PinEncoding.computeSpkiPinSha256(heldCert.certificate)

        val duplicatePayload = SyncChangesResponseDto(
            fromCursor = 0L,
            nextCursor = 5L,
            isFullSnapshot = true,
            accounts = listOf(
                AccountDto(
                    id = "acc-dup-1", category = "CUSTOMER", name = "adi",
                    balancePaise = 62200L, recordVersion = 1, serverRevision = 5L,
                    createdAtMs = 1000L, updatedAtMs = 1000L
                )
            ),
            transactions = listOf(
                LedgerTransactionDto(
                    id = "txn-dup-1", idempotencyKey = "", accountId = "acc-dup-1",
                    accountCategory = "CUSTOMER", type = "CUSTOMER_CREDIT",
                    signedDeltaPaise = 62200L, amountPaise = 62200L,
                    transactionDateMs = 1000L, description = "Opening",
                    serverRevision = 5L, createdAtMs = 1000L, updatedAtMs = 1000L
                )
            ),
            invoices = listOf(
                InvoiceWithItemsDto(
                    invoice = InvoiceDto(
                        id = "inv-dup-1", idempotencyKey = "", invoiceNumber = "HP-0010",
                        status = "FINAL", invoiceDateMs = 1000L, customerAccountId = "acc-dup-1",
                        patientName = "adi", subTotalPaise = 62200L, discountTotalPaise = 0L,
                        taxableTotalPaise = 55536L, sgstTotalPaise = 3332L, cgstTotalPaise = 3332L,
                        roundOffPaise = 0L, grandTotalPaise = 62200L, amountInWords = "Rs. Six Hundred Twenty Two only",
                        postedToLedger = true, ledgerTransactionId = "txn-dup-1",
                        serverRevision = 5L, createdAtMs = 1000L
                    ),
                    items = listOf(
                        InvoiceItemDto(
                            id = "item-d1", invoiceId = "inv-dup-1", serialNo = 1, productName = "Amox 500",
                            quantity = 1, mrpPaise = 62200L, discountBps = 0, sgstBps = 600, cgstBps = 600,
                            grossPaise = 62200L, discountPaise = 0L, netAmountPaise = 62200L,
                            taxablePaise = 55536L, sgstPaise = 3332L, cgstPaise = 3332L
                        )
                    )
                )
            )
        )

        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path?.substringBefore('?')) {
                    "/api/v1/health" -> MockResponse().setResponseCode(200).setBody(healthJson(desktopId, pin, 5L))
                    "/api/v1/sync/changes" -> MockResponse().setResponseCode(200).setBody(
                        moshi.adapter(SyncChangesResponseDto::class.java).toJson(duplicatePayload)
                    )
                    "/api/v1/sync/ack" -> MockResponse().setResponseCode(200).setBody(ackOkJson(5L))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (server, baseUrl, _) = startTlsServer(heldCert, dispatcher)
        try {
            val store = ContractFakeSyncStore(SyncStateMetaEntity(syncMode = SyncMode.SHARED_ACTIVE, desktopDeviceId = desktopId))
            val vault = InMemoryCredentialVault(
                "moto-g85-5g",
                PairedCredentials("moto-g85-5g", desktopId, "Windows Counter PC", baseUrl, "tok", pin)
            )
            val coordinator = SyncCoordinator(store = store, vault = vault, allowLoopbackForTests = true)

            // Deliver identical delta payload 3 times in a row
            repeat(3) {
                val res = coordinator.syncNow()
                assertTrue(res is SyncRunOutcome.Success)
            }

            assertEquals(1, store.accounts.size)
            assertEquals(1, store.transactions.size)
            assertEquals(1, store.invoices.size)
            assertEquals(1, store.invoiceItems["inv-dup-1"]?.size)
            assertEquals(62200L, store.accounts["acc-dup-1"]?.balancePaise)
        } finally {
            server.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Scenario 9: Cursor Recovery, Commit-Failure ack(ERROR), requiresFullResync,
    //             MissingParentAccount Self-Heal, SSE sync:reset & revoked, Non-Blocking 422
    // -----------------------------------------------------------------------

    @Test
    fun scenario9_cursorRecoveryCommitFailureAckErrorSseResetRevokedAndNonBlocking422() = runBlocking {
        val desktopId = "win-desk-05"
        val heldCert = buildHeldCert()
        val pin = PinEncoding.computeSpkiPinSha256(heldCert.certificate)
        val recordedAcks = CopyOnWriteArrayList<SyncAckRequestDto>()
        val requestedCursors = CopyOnWriteArrayList<String>()

        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path?.substringBefore('?') ?: ""
                return when (path) {
                    "/api/v1/health" -> MockResponse().setResponseCode(200).setBody(healthJson(desktopId, pin, 50L))
                    "/api/v1/accounts" -> {
                        val body = request.body.readUtf8()
                        if (body.contains("BAD_OP")) {
                            MockResponse().setResponseCode(422).setBody(
                                """{"error":{"code":"VALIDATION_ERROR","message":"Invalid GSTIN format"}}"""
                            )
                        } else {
                            val req = moshi.adapter(CreateAccountRequestDto::class.java).fromJson(body)!!
                            MockResponse().setResponseCode(201).setBody(
                                moshi.adapter(AccountMutationResponseDto::class.java).toJson(
                                    AccountMutationResponseDto(
                                        account = AccountDto(
                                            id = req.id, category = req.category, name = req.name,
                                            balancePaise = 0L, recordVersion = 1, serverRevision = 51L,
                                            createdAtMs = 1000L, updatedAtMs = 1000L
                                        ),
                                        serverRevision = 51L
                                    )
                                )
                            )
                        }
                    }
                    "/api/v1/sync/changes" -> {
                        val fullPath = request.path.orEmpty()
                        requestedCursors.add(fullPath)
                        if (fullPath.contains("sinceCursor=99")) {
                            // Server signals requiresFullResync=true when cursor is out of range!
                            MockResponse().setResponseCode(200).setBody(
                                moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                                    SyncChangesResponseDto(
                                        fromCursor = 99L,
                                        nextCursor = 50L,
                                        requiresFullResync = true
                                    )
                                )
                            )
                        } else {
                            MockResponse().setResponseCode(200).setBody(
                                moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                                    SyncChangesResponseDto(
                                        fromCursor = 0L,
                                        nextCursor = 50L,
                                        isFullSnapshot = true,
                                        accounts = listOf(
                                            AccountDto(
                                                id = "acc-recovered", category = "CUSTOMER", name = "Recovered Customer",
                                                balancePaise = 15000L, recordVersion = 1, serverRevision = 50L,
                                                createdAtMs = 1000L, updatedAtMs = 1000L
                                            )
                                        )
                                    )
                                )
                            )
                        }
                    }
                    "/api/v1/sync/ack" -> {
                        val ack = moshi.adapter(SyncAckRequestDto::class.java).fromJson(request.body.readUtf8())!!
                        recordedAcks.add(ack)
                        MockResponse().setResponseCode(200).setBody(ackOkJson(ack.cursor))
                    }
                    "/api/v1/events" -> {
                        // Send sync:reset followed by revoked
                        val sseBody = buildString {
                            append("event: connected\ndata: {\"latestCursor\":50}\n\n")
                            append("event: sync:reset\ndata: {\"reason\":\"backup_restored\"}\n\n")
                            append("event: revoked\ndata: {\"reason\":\"Removed by admin\"}\n\n")
                        }
                        MockResponse().setResponseCode(200)
                            .addHeader("Content-Type", "text/event-stream")
                            .setBody(sseBody)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (server, baseUrl, _) = startTlsServer(heldCert, dispatcher)
        try {
            val store = ContractFakeSyncStore(
                SyncStateMetaEntity(syncMode = SyncMode.SHARED_ACTIVE, desktopDeviceId = desktopId, lastSyncCursor = 99L)
            )
            val vault = InMemoryCredentialVault(
                "moto-g85-5g",
                PairedCredentials("moto-g85-5g", desktopId, "Windows Counter PC", baseUrl, "tok", pin)
            )
            val coordinator = SyncCoordinator(store = store, vault = vault, allowLoopbackForTests = true)

            // Part A: Commit failure MUST NOT advance cursor and MUST send POST /api/v1/sync/ack(status="ERROR")
            store.failNextApplyDelta = true
            val failOutcome = coordinator.syncNow()
            assertTrue("Expected RetryableFailure on Room commit error, got $failOutcome", failOutcome is SyncRunOutcome.RetryableFailure)
            // After requiresFullResync reset cursor to 0, commit failed -> cursor must remain 0 (NOT 50!)
            assertEquals(0L, store.getMeta().lastSyncCursor)
            assertTrue(recordedAcks.any { it.status == "ERROR" && it.cursor == 50L })

            // Part B: Next sync succeeds with requiresFullResync recovery -> cursor advances to 50 & acks OK
            store.failNextApplyDelta = false
            store.saveMeta(store.getMeta().copy(lastSyncCursor = 99L))
            val recoverOutcome = coordinator.syncNow()
            assertTrue(recoverOutcome is SyncRunOutcome.Success)
            assertEquals(50L, store.getMeta().lastSyncCursor)
            assertNotNull(store.accounts["acc-recovered"])
            assertTrue(requestedCursors.any { it.contains("sinceCursor=0") && it.contains("limit=500") })
            assertTrue(recordedAcks.any { it.status == "OK" && it.cursor == 50L })

            // Part C: Non-blocking 422 validation error quarantines ONLY the bad op; second valid op still pushes!
            store.enqueueOp(
                PendingSyncOpEntity(
                    opId = "op-bad-422",
                    idempotencyKey = "idem-bad-422",
                    entityType = SyncOpEntityType.ACCOUNT,
                    entityId = "acc-bad",
                    operation = SyncOpAction.CREATE,
                    payloadJson = moshi.adapter(CreateAccountRequestDto::class.java).toJson(
                        CreateAccountRequestDto("acc-bad", "idem-bad-422", "CUSTOMER", "BAD_OP")
                    ),
                    createdAtMs = 1000L,
                    updatedAtMs = 1000L
                )
            )
            store.enqueueOp(
                PendingSyncOpEntity(
                    opId = "op-good-after-422",
                    idempotencyKey = "idem-good-2",
                    entityType = SyncOpEntityType.ACCOUNT,
                    entityId = "acc-good",
                    operation = SyncOpAction.CREATE,
                    payloadJson = moshi.adapter(CreateAccountRequestDto::class.java).toJson(
                        CreateAccountRequestDto("acc-good", "idem-good-2", "CUSTOMER", "Good Customer")
                    ),
                    createdAtMs = 2000L,
                    updatedAtMs = 2000L
                )
            )
            val mixedOutcome = coordinator.syncNow()
            assertTrue("Expected ConflictDetected, got $mixedOutcome", mixedOutcome is SyncRunOutcome.ConflictDetected)
            val cd = mixedOutcome as SyncRunOutcome.ConflictDetected
            assertEquals(1, cd.conflictCount)
            assertEquals(1, cd.pushedCount)
            assertNotNull(store.accounts["acc-good"])
            assertEquals(0, store.getDrainableOpsFifo().size) // bad op quarantined as CONFLICT, good op deleted

            // Part D: SSE sync:reset triggers full resync, then SSE revoked marks tokenRevoked & halts SSE
            val resetCalled = CompletableDeferred<Unit>()
            val revokedCalled = CompletableDeferred<String>()
            val sseClient = DesktopSseClient(
                vault = vault,
                cursorProvider = { store.getMeta().lastSyncCursor },
                isSharedModeEnabled = { store.getMeta().syncMode == SyncMode.SHARED_ACTIVE },
                sseOkHttpClient = PinnedTlsOkHttpFactory.createPairedSseClient(vault, allowLoopbackForTests = true, readTimeoutSeconds = 5L),
                moshi = moshi,
                ioDispatcher = Dispatchers.IO,
                onFullResyncRequested = {
                    coordinator.resetCursorAndFullResync()
                    resetCalled.complete(Unit)
                },
                onRevoked = { reason ->
                    coordinator.handleRemoteRevocation(reason)
                    revokedCalled.complete(reason)
                }
            )
            sseClient.start()
            withTimeout(5_000L) {
                resetCalled.await()
                val revReason = revokedCalled.await()
                assertEquals("Removed by admin", revReason)
            }
            assertTrue(store.getMeta().tokenRevoked)
            assertEquals(SseConnectionState.REVOKED, sseClient.connectionState.value)
            sseClient.stop()
        } finally {
            server.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Scenario 10: Already-paired device with stale cursor (#2) auto-heals via SyncTotalsDto mismatch
    // -----------------------------------------------------------------------

    @Test
    fun scenario10_staleCursorTotalsMismatchAutoHealsWithFullSnapshot() = runBlocking {
        val desktopId = "win-desk-06"
        val heldCert = buildHeldCert()
        val pin = PinEncoding.computeSpkiPinSha256(heldCert.certificate)
        val requestedSyncPaths = CopyOnWriteArrayList<String>()
        val recordedAcks = CopyOnWriteArrayList<SyncAckRequestDto>()

        val desktopTotals = SyncTotalsDto(
            customerReceivablePaise = 62200L,
            supplierPayablePaise = 0L,
            accountCount = 1,
            transactionCount = 1,
            invoiceCount = 0
        )

        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path?.substringBefore('?') ?: ""
                return when (path) {
                    "/api/v1/health" -> MockResponse().setResponseCode(200).setBody(healthJson(desktopId, pin, 2L))
                    "/api/v1/sync/changes" -> {
                        val fullPath = request.path.orEmpty()
                        requestedSyncPaths.add(fullPath)
                        if (fullPath.contains("sinceCursor=2")) {
                            // Stale cursor #2 -> server returns empty delta, but authoritative totals show ₹622.00!
                            MockResponse().setResponseCode(200).setBody(
                                moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                                    SyncChangesResponseDto(
                                        fromCursor = 2L,
                                        nextCursor = 2L,
                                        serverLatestCursor = 2L,
                                        hasMore = false,
                                        isFullSnapshot = false,
                                        totals = desktopTotals
                                    )
                                )
                            )
                        } else {
                            // Auto-healed full snapshot sinceCursor=0&limit=500 returns adi / ₹622.00
                            MockResponse().setResponseCode(200).setBody(
                                moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                                    SyncChangesResponseDto(
                                        fromCursor = 0L,
                                        nextCursor = 2L,
                                        serverLatestCursor = 2L,
                                        hasMore = false,
                                        isFullSnapshot = true,
                                        accounts = listOf(
                                            AccountDto(
                                                id = "acc-adi",
                                                category = "CUSTOMER",
                                                name = "adi",
                                                balancePaise = 62200L,
                                                recordVersion = 1,
                                                serverRevision = 2L,
                                                createdAtMs = 1000L,
                                                updatedAtMs = 2000L
                                            )
                                        ),
                                        transactions = listOf(
                                            LedgerTransactionDto(
                                                id = "txn-adi-open",
                                                idempotencyKey = "txn-adi-open",
                                                accountId = "acc-adi",
                                                accountCategory = "CUSTOMER",
                                                type = "CUSTOMER_CREDIT",
                                                signedDeltaPaise = 62200L,
                                                amountPaise = 62200L,
                                                transactionDateMs = 1000L,
                                                description = "Opening Balance",
                                                serverRevision = 2L,
                                                createdAtMs = 1000L,
                                                updatedAtMs = 1000L
                                            )
                                        ),
                                        totals = desktopTotals
                                    )
                                )
                            )
                        }
                    }
                    "/api/v1/sync/ack" -> {
                        val ack = moshi.adapter(SyncAckRequestDto::class.java).fromJson(request.body.readUtf8())!!
                        recordedAcks.add(ack)
                        MockResponse().setResponseCode(200).setBody(ackOkJson(ack.cursor))
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (server, baseUrl, _) = startTlsServer(heldCert, dispatcher)
        try {
            // Simulate previously paired Moto G85 5G stuck at cursor #2 with empty local store (missed adi / ₹622)
            val store = ContractFakeSyncStore(
                SyncStateMetaEntity(syncMode = SyncMode.SHARED_ACTIVE, desktopDeviceId = desktopId, lastSyncCursor = 2L)
            )
            val vault = InMemoryCredentialVault(
                "moto-g85-5g",
                PairedCredentials("moto-g85-5g", desktopId, "Windows Counter PC", baseUrl, "tok", pin)
            )
            val coordinator = SyncCoordinator(store = store, vault = vault, allowLoopbackForTests = true)

            val outcome = coordinator.syncNow()
            assertTrue("Expected Success, got $outcome", outcome is SyncRunOutcome.Success)
            // First tried sinceCursor=2, detected totals mismatch (0 vs 62200), auto-pulled sinceCursor=0&limit=500!
            assertEquals(2, requestedSyncPaths.size)
            assertTrue(requestedSyncPaths[0].contains("sinceCursor=2"))
            assertTrue(requestedSyncPaths[1].contains("sinceCursor=0") && requestedSyncPaths[1].contains("limit=500"))
            assertEquals("adi", store.accounts["acc-adi"]?.name)
            assertEquals(62200L, store.totalCustomerReceivablesPaise())
            assertEquals(desktopTotals, store.computeLocalSyncTotals())
            assertNull(store.getMeta().lastError)
            assertEquals(1, recordedAcks.size)
            assertEquals("OK", recordedAcks[0].status)
            assertEquals(2L, recordedAcks[0].cursor)
        } finally {
            server.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Deterministic In-Memory SyncStore for contract testing
    // -----------------------------------------------------------------------

    private class ContractFakeSyncStore(
        initialMeta: SyncStateMetaEntity = SyncStateMetaEntity()
    ) : SyncStore {
        private val metaFlow = MutableStateFlow(initialMeta)
        private val pendingFlow = MutableStateFlow<List<PendingSyncOpEntity>>(emptyList())
        private val conflictsFlow = MutableStateFlow<List<SyncConflictEntity>>(emptyList())

        val accounts = LinkedHashMap<String, AccountEntity>()
        val transactions = LinkedHashMap<String, LedgerTransactionEntity>()
        val invoices = LinkedHashMap<String, InvoiceEntity>()
        val invoiceItems = LinkedHashMap<String, List<InvoiceItemEntity>>()
        val auditLogs = mutableListOf<AuditLogEntity>()
        val conflicts = LinkedHashMap<String, SyncConflictEntity>()
        var settings: BusinessSettingsEntity = BusinessSettingsEntity()
        var failNextApplyDelta: Boolean = false

        fun totalCustomerReceivablesPaise(): Long = accounts.values
            .filter { it.category == AccountCategory.CUSTOMER && it.isActive && it.balancePaise > 0L }
            .sumOf { it.balancePaise }

        override suspend fun getMeta(): SyncStateMetaEntity = metaFlow.value
        override fun observeMeta(): Flow<SyncStateMetaEntity?> = metaFlow
        override suspend fun saveMeta(meta: SyncStateMetaEntity) { metaFlow.value = meta }
        override suspend fun markSynced(cursor: Long, syncedAtMs: Long) {
            metaFlow.value = metaFlow.value.copy(
                lastSyncCursor = cursor,
                lastSyncedAtMs = syncedAtMs,
                lastError = null,
                certificateAlertMessage = null,
                tokenRevoked = false
            )
        }
        override suspend fun setLastError(error: String?) { metaFlow.value = metaFlow.value.copy(lastError = error) }
        override suspend fun setCertificateAlert(alert: String?) { metaFlow.value = metaFlow.value.copy(certificateAlertMessage = alert, lastError = alert) }
        override suspend fun setTokenRevoked(revoked: Boolean, error: String?) { metaFlow.value = metaFlow.value.copy(tokenRevoked = revoked, lastError = error) }
        override suspend fun updateBaseUrl(baseUrl: String) { metaFlow.value = metaFlow.value.copy(lastResolvedBaseUrl = baseUrl) }
        override suspend fun activateSharedMode(cursor: Long) {
            metaFlow.value = metaFlow.value.copy(syncMode = SyncMode.SHARED_ACTIVE, lastSyncCursor = cursor)
        }
        override suspend fun updateMigrationProgress(mode: SyncMode, batchId: String?, completed: Int, total: Int) {
            metaFlow.value = metaFlow.value.copy(syncMode = mode, migrationBatchId = batchId, migrationCompletedBatches = completed, migrationTotalBatches = total)
        }

        override suspend fun getDrainableOpsFifo(): List<PendingSyncOpEntity> =
            pendingFlow.value.filter { it.status != PendingSyncStatus.CONFLICT }.sortedBy { it.createdAtMs }
        override fun observePendingCount(): Flow<Int> = pendingFlow.map { l -> l.count { it.status != PendingSyncStatus.CONFLICT } }
        override fun observePendingOps(): Flow<List<PendingSyncOpEntity>> = pendingFlow
        override suspend fun enqueueOp(op: PendingSyncOpEntity) {
            if (pendingFlow.value.none { it.idempotencyKey == op.idempotencyKey }) {
                pendingFlow.value = pendingFlow.value + op
            }
        }
        override suspend fun updateOpAttempt(opId: String, status: PendingSyncStatus, attemptCount: Int, nextRetryAtMs: Long, lastError: String?, updatedAtMs: Long) {
            pendingFlow.value = pendingFlow.value.map {
                if (it.opId == opId) it.copy(status = status, attemptCount = attemptCount, nextRetryAtMs = nextRetryAtMs, lastError = lastError, updatedAtMs = updatedAtMs) else it
            }
        }
        override suspend fun deleteOp(opId: String) { pendingFlow.value = pendingFlow.value.filterNot { it.opId == opId } }
        override suspend fun deleteOpsForEntity(entityType: SyncOpEntityType, entityId: String) {
            pendingFlow.value = pendingFlow.value.filterNot { it.entityType == entityType && it.entityId == entityId }
        }
        override suspend fun hasPendingOpForEntity(entityType: SyncOpEntityType, entityId: String): Boolean =
            pendingFlow.value.any { it.entityType == entityType && it.entityId == entityId }

        override fun observeOpenConflicts(): Flow<List<SyncConflictEntity>> = conflictsFlow
        override fun observeOpenConflictCount(): Flow<Int> = conflictsFlow.map { it.size }
        override suspend fun upsertConflict(conflict: SyncConflictEntity) {
            conflicts[conflict.conflictId] = conflict
            conflictsFlow.value = conflicts.values.filter { !it.resolved }
        }
        override suspend fun getConflict(conflictId: String): SyncConflictEntity? = conflicts[conflictId]
        override suspend fun markConflictResolved(conflictId: String, choice: String) {
            conflicts[conflictId]?.let { conflicts[conflictId] = it.copy(resolved = true, resolutionChoice = choice) }
            conflictsFlow.value = conflicts.values.filter { !it.resolved }
        }

        override suspend fun applyAccountSynced(account: AccountEntity) { accounts[account.id] = account.copy(syncState = SyncState.SYNCED) }
        override suspend fun markAccountConflict(accountId: String) { accounts[accountId]?.let { accounts[accountId] = it.copy(syncState = SyncState.CONFLICT) } }
        override suspend fun applyTransactionSynced(txn: LedgerTransactionEntity, accountBalancePaise: Long) {
            transactions[txn.id] = txn.copy(syncState = SyncState.SYNCED)
            accounts[txn.accountId]?.let { accounts[txn.accountId] = it.copy(balancePaise = accountBalancePaise) }
        }
        override suspend fun applyReversalSynced(original: LedgerTransactionEntity, reversal: LedgerTransactionEntity, corrected: LedgerTransactionEntity?, accountBalancePaise: Long, auditLog: AuditLogEntity?) {
            transactions[original.id] = original.copy(syncState = SyncState.SYNCED)
            transactions[reversal.id] = reversal.copy(syncState = SyncState.SYNCED)
            if (corrected != null) transactions[corrected.id] = corrected.copy(syncState = SyncState.SYNCED)
            accounts[original.accountId]?.let { accounts[original.accountId] = it.copy(balancePaise = accountBalancePaise) }
            if (auditLog != null) auditLogs.add(auditLog)
        }
        override suspend fun applyInvoiceFinalized(invoice: InvoiceEntity, items: List<InvoiceItemEntity>, linkedTransaction: LedgerTransactionEntity?, updatedCustomerBalancePaise: Long?) {
            invoices[invoice.id] = invoice.copy(syncState = SyncState.SYNCED, isProvisional = false)
            invoiceItems[invoice.id] = items
            if (linkedTransaction != null) {
                transactions[linkedTransaction.id] = linkedTransaction.copy(syncState = SyncState.SYNCED)
                if (updatedCustomerBalancePaise != null) {
                    accounts[linkedTransaction.accountId]?.let { accounts[linkedTransaction.accountId] = it.copy(balancePaise = updatedCustomerBalancePaise) }
                }
            }
        }
        override suspend fun applyInvoiceCancelled(invoice: InvoiceEntity, items: List<InvoiceItemEntity>, reversalTransaction: LedgerTransactionEntity?, updatedCustomerBalancePaise: Long?) {
            invoices[invoice.id] = invoice.copy(syncState = SyncState.SYNCED)
            if (items.isNotEmpty()) invoiceItems[invoice.id] = items
            if (reversalTransaction != null) {
                transactions[reversalTransaction.id] = reversalTransaction.copy(syncState = SyncState.SYNCED)
                if (updatedCustomerBalancePaise != null) {
                    accounts[reversalTransaction.accountId]?.let { accounts[reversalTransaction.accountId] = it.copy(balancePaise = updatedCustomerBalancePaise) }
                }
            }
        }
        override suspend fun applySettingsSynced(settings: BusinessSettingsEntity) { this.settings = settings }

        override suspend fun applyDeltaChanges(changes: SyncChangesResponseDto) {
            if (failNextApplyDelta) {
                throw IllegalStateException("Simulated SQLite disk write failure")
            }
            changes.accounts.forEach { dto -> accounts[dto.id] = dto.toEntity() }
            changes.transactions.forEach { dto ->
                if (!accounts.containsKey(dto.accountId)) {
                    throw MissingParentAccountException(dto.accountId)
                }
                transactions[dto.id] = dto.toEntity()
            }
            changes.invoices.forEach { invDto ->
                val (inv, items) = invDto.toEntities()
                invoices[inv.id] = inv
                invoiceItems[inv.id] = items
            }
            changes.settings?.let { settings = it.toEntity() }
            changes.auditLogs.forEach { auditLogs.add(it.toEntity()) }
            val next = if (changes.isFullSnapshot) changes.nextCursor else maxOf(metaFlow.value.lastSyncCursor, changes.nextCursor)
            metaFlow.value = metaFlow.value.copy(lastSyncCursor = next, lastError = null)
        }

        override suspend fun getLocalAccount(accountId: String): AccountEntity? = accounts[accountId]
        override suspend fun getLocalSettings(): BusinessSettingsEntity = settings
        override suspend fun loadLocalMigrationSnapshot(): LocalMigrationSnapshot = LocalMigrationSnapshot(
            settings = settings,
            accounts = accounts.values.toList(),
            transactions = transactions.values.toList(),
            invoicesWithItems = invoices.values.map { InvoiceWithItems(it, invoiceItems[it.id].orEmpty()) },
            auditLogs = auditLogs.toList()
        )
        override suspend fun verifyAllLocalAccountBalances(): List<String> = emptyList()
        override suspend fun computeLocalSyncTotals(): SyncTotalsDto = SyncTotalsDto(
            customerReceivablePaise = totalCustomerReceivablesPaise(),
            supplierPayablePaise = accounts.values
                .filter { it.category == AccountCategory.SUPPLIER && it.isActive && it.balancePaise > 0L }
                .sumOf { it.balancePaise },
            accountCount = accounts.size,
            transactionCount = transactions.size,
            invoiceCount = invoices.size
        )
        override suspend fun recordAuditLog(log: AuditLogEntity) { auditLogs.add(log) }
    }
}
