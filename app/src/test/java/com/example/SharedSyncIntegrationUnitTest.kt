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
import com.example.data.remote.HealthResponseDto
import com.example.data.remote.InvoiceDto
import com.example.data.remote.InvoiceItemDto
import com.example.data.remote.InvoiceItemInputDto
import com.example.data.remote.InvoiceWithItemsDto
import com.example.data.remote.LedgerTransactionDto
import com.example.data.remote.MigrationBatchResponseDto
import com.example.data.remote.MigrationEntityCountsDto
import com.example.data.remote.MigrationPreflightResponseDto
import com.example.data.remote.MigrationReconciliationReportDto
import com.example.data.remote.MigrationTotalsDto
import com.example.data.remote.PairClaimResponseDto
import com.example.data.remote.PairingQrPayload
import com.example.data.remote.PinEncoding
import com.example.data.remote.PinnedTlsOkHttpFactory
import com.example.data.remote.PrivateLanGuard
import com.example.data.remote.SyncChangesResponseDto
import com.example.data.remote.TransactionMutationResponseDto
import com.example.data.remote.UnsafeTransportException
import com.example.data.remote.UpdateAccountRequestDto
import com.example.data.security.InMemoryCredentialVault
import com.example.data.security.PairedCredentials
import com.example.data.sync.DesktopRediscoveryProvider
import com.example.data.sync.DiscoveredDesktop
import com.example.data.sync.LocalMigrationSnapshot
import com.example.data.sync.MigrationCoordinator
import com.example.data.sync.MigrationSource
import com.example.data.sync.PairingOutcome
import com.example.data.sync.SyncCoordinator
import com.example.data.sync.SyncMappers.toEntities
import com.example.data.sync.SyncMappers.toEntity
import com.example.data.sync.SyncRunOutcome
import com.example.data.sync.SyncScheduler
import com.example.data.sync.SyncStore
import com.example.domain.model.AccountCategory
import com.example.domain.model.InvoiceStatus
import com.example.domain.model.PaymentMethod
import com.example.domain.model.PendingSyncStatus
import com.example.domain.model.SyncMode
import com.example.domain.model.SyncOpAction
import com.example.domain.model.SyncOpEntityType
import com.example.domain.model.SyncState
import com.example.domain.model.TransactionType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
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
import java.util.UUID

/**
 * Automated JVM + real local TLS MockWebServer integration test suite verifying scenarios #1-#13
 * of the Happy Pharmacy Khata Android Shared Database Integration Plan.
 */
class SharedSyncIntegrationUnitTest {

    private val moshi = DesktopApiClientFactory.createMoshi()

    private fun startTlsServer(
        heldCert: HeldCertificate = buildLocalHeldCert(),
        dispatcher: Dispatcher? = null
    ): Triple<MockWebServer, String, String> {
        val serverCerts = HandshakeCertificates.Builder()
            .heldCertificate(heldCert)
            .build()
        val server = MockWebServer()
        server.useHttps(serverCerts.sslSocketFactory(), false)
        if (dispatcher != null) server.dispatcher = dispatcher
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val baseUrl = "https://127.0.0.1:${server.port}"
        val pin = PinEncoding.computeSpkiPinSha256(heldCert.certificate)
        return Triple(server, baseUrl, pin)
    }

    private fun buildLocalHeldCert(commonName: String = "HappyPharmacyDesktop"): HeldCertificate {
        return HeldCertificate.Builder()
            .commonName(commonName)
            .addSubjectAlternativeName("127.0.0.1")
            .addSubjectAlternativeName("localhost")
            .build()
    }

    private fun healthJson(desktopId: String, pin: String, nextPin: String? = null): String {
        return moshi.adapter(HealthResponseDto::class.java).toJson(
            HealthResponseDto(
                service = "happy-pharmacy-khata",
                apiVersion = 1,
                desktopId = desktopId,
                desktopName = "Counter-PC",
                certPinSha256 = pin,
                nextCertPinSha256 = nextPin,
                serverTimeMs = System.currentTimeMillis()
            )
        )
    }

    // -----------------------------------------------------------------------
    // Scenario 1 & 2: Android -> Desktop & Desktop -> Android Customer Sync
    // -----------------------------------------------------------------------

    @Test
    fun scenario1_and_2_bidirectionalCustomerSyncWithAuthHeaders() = runTest {
        val desktopId = "desk-001"
        val (server, baseUrl, pin) = startTlsServer()
        try {
            val store = FakeSyncStore(SyncStateMetaEntity(syncMode = SyncMode.SHARED_ACTIVE, desktopDeviceId = desktopId))
            val vault = InMemoryCredentialVault(
                deviceId = "android-dev-1",
                initialCredentials = PairedCredentials(
                    androidDeviceId = "android-dev-1",
                    desktopDeviceId = desktopId,
                    desktopName = "Counter-PC",
                    baseUrl = baseUrl,
                    deviceToken = "hpk_dev_secret_token_abc",
                    activeCertPinSha256 = pin
                )
            )
            // Verify token redaction in toString()
            assertFalse(vault.getPairedCredentials().toString().contains("hpk_dev_secret_token_abc"))

            val custId = UUID.randomUUID().toString()
            val reqDto = CreateAccountRequestDto(
                id = custId,
                idempotencyKey = "idem-cust-1",
                category = "CUSTOMER",
                name = "Ajay Chauhan",
                phone = "9876543210",
                address = "Gulistanpur"
            )
            store.enqueueOp(
                PendingSyncOpEntity(
                    opId = "op-1",
                    idempotencyKey = "idem-cust-1",
                    entityType = SyncOpEntityType.ACCOUNT,
                    entityId = custId,
                    operation = SyncOpAction.CREATE,
                    payloadJson = moshi.adapter(CreateAccountRequestDto::class.java).toJson(reqDto),
                    createdAtMs = 1000L,
                    updatedAtMs = 1000L
                )
            )

            // Queue server responses: /health -> POST /accounts -> GET /sync/changes (with desktop-created customer)
            server.enqueue(MockResponse().setResponseCode(200).setBody(healthJson(desktopId, pin)))
            server.enqueue(
                MockResponse().setResponseCode(201).setBody(
                    moshi.adapter(AccountMutationResponseDto::class.java).toJson(
                        AccountMutationResponseDto(
                            account = AccountDto(
                                id = custId,
                                category = "CUSTOMER",
                                name = "Ajay Chauhan",
                                phone = "9876543210",
                                address = "Gulistanpur",
                                balancePaise = 0L,
                                recordVersion = 1,
                                serverRevision = 10L,
                                createdAtMs = 1000L,
                                updatedAtMs = 1000L
                            ),
                            serverRevision = 10L
                        )
                    )
                )
            )
            val desktopCustId = "desk-cust-99"
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                        SyncChangesResponseDto(
                            fromCursor = 0L,
                            nextCursor = 11L,
                            hasMore = false,
                            accounts = listOf(
                                AccountDto(
                                    id = desktopCustId,
                                    category = "CUSTOMER",
                                    name = "Ramesh Sharma",
                                    phone = "9999888877",
                                    balancePaise = 0L,
                                    recordVersion = 1,
                                    serverRevision = 11L,
                                    createdAtMs = 2000L,
                                    updatedAtMs = 2000L
                                )
                            )
                        )
                    )
                )
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"acknowledged":true,"ackedCursor":11,"latestCursor":11,"pendingChanges":0}"""))

            val coordinator = SyncCoordinator(store = store, vault = vault, allowLoopbackForTests = true)
            val outcome = coordinator.syncNow()

            assertTrue(outcome is SyncRunOutcome.Success)
            val ok = outcome as SyncRunOutcome.Success
            assertEquals(1, ok.pushedCount)
            assertEquals(11L, ok.newCursor)
            assertEquals(0, store.getDrainableOpsFifo().size)
            assertEquals(SyncState.SYNCED, store.accounts[custId]?.syncState)
            assertEquals("Ramesh Sharma", store.accounts[desktopCustId]?.name)

            // Verify headers on POST /api/v1/accounts
            server.takeRequest() // health
            val postReq = server.takeRequest()
            assertEquals("POST", postReq.method)
            assertEquals("/api/v1/accounts", postReq.path)
            assertEquals("Bearer hpk_dev_secret_token_abc", postReq.getHeader("Authorization"))
            assertEquals("android-dev-1", postReq.getHeader("X-Device-Id"))
            assertEquals("idem-cust-1", postReq.getHeader("Idempotency-Key"))
        } finally {
            server.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Scenario 3: Offline Provisional Invoice -> Official Number, Zero Duplicate Credit
    // -----------------------------------------------------------------------

    @Test
    fun scenario3_provisionalInvoiceFinalizesWithoutDuplicateKhataCredit() = runTest {
        val desktopId = "desk-001"
        val (server, baseUrl, pin) = startTlsServer()
        try {
            val custId = "cust-ajay"
            val invId = "inv-1"
            val linkedTxnId = "txn-inv-1"
            val store = FakeSyncStore(SyncStateMetaEntity(syncMode = SyncMode.SHARED_ACTIVE, desktopDeviceId = desktopId))
            store.accounts[custId] = AccountEntity(
                id = custId,
                category = AccountCategory.CUSTOMER,
                name = "Ajay Chauhan",
                balancePaise = 105200L,
                createdAtMs = 1000L,
                updatedAtMs = 1000L
            )
            // Local provisional invoice + single local Khata credit
            store.invoices[invId] = InvoiceEntity(
                id = invId,
                invoiceNumber = "DRAFT-8A2F1C",
                invoiceDateMs = 5000L,
                customerAccountId = custId,
                patientName = "AJAY CHAUHAN",
                subTotalPaise = 123750L,
                discountTotalPaise = 18563L,
                taxableTotalPaise = 100179L,
                sgstTotalPaise = 2504L,
                cgstTotalPaise = 2504L,
                roundOffPaise = 13L,
                grandTotalPaise = 105200L,
                amountInWords = "Rs. One Thousand and Fifty Two only",
                postedToLedger = true,
                ledgerTransactionId = linkedTxnId,
                createdAtMs = 5000L,
                syncState = SyncState.PENDING_SYNC,
                status = InvoiceStatus.PROVISIONAL,
                isProvisional = true,
                provisionalNumber = "DRAFT-8A2F1C",
                idempotencyKey = "idem-inv-1"
            )
            // Enqueue ONLY ONE INVOICE/CREATE op carrying ledgerTransactionId & ledgerIdempotencyKey
            val createInvReq = CreateInvoiceRequestDto(
                id = invId,
                idempotencyKey = "idem-inv-1",
                provisionalNumber = "DRAFT-8A2F1C",
                invoiceDateMs = 5000L,
                customerAccountId = custId,
                patientName = "AJAY CHAUHAN",
                postToCustomerKhata = true,
                ledgerTransactionId = linkedTxnId,
                ledgerIdempotencyKey = "INV-TXN-idem-inv-1",
                items = listOf(
                    InvoiceItemInputDto(
                        productName = "DIRON 500 INJ",
                        quantity = 1,
                        mrpPaise = 123750L,
                        discountBps = 1500,
                        sgstBps = 250,
                        cgstBps = 250
                    )
                )
            )
            store.enqueueOp(
                PendingSyncOpEntity(
                    opId = "op-inv-1",
                    idempotencyKey = "idem-inv-1",
                    entityType = SyncOpEntityType.INVOICE,
                    entityId = invId,
                    operation = SyncOpAction.CREATE,
                    payloadJson = moshi.adapter(CreateInvoiceRequestDto::class.java).toJson(createInvReq),
                    createdAtMs = 5000L,
                    updatedAtMs = 5000L
                )
            )

            val vault = InMemoryCredentialVault(
                deviceId = "android-dev-1",
                initialCredentials = PairedCredentials("android-dev-1", desktopId, "Counter-PC", baseUrl, "tok", pin)
            )

            server.enqueue(MockResponse().setResponseCode(200).setBody(healthJson(desktopId, pin)))
            server.enqueue(
                MockResponse().setResponseCode(201).setBody(
                    moshi.adapter(CreateInvoiceResponseDto::class.java).toJson(
                        CreateInvoiceResponseDto(
                            invoice = InvoiceWithItemsDto(
                                invoice = InvoiceDto(
                                    id = invId,
                                    idempotencyKey = "idem-inv-1",
                                    invoiceNumber = "A023935",
                                    provisionalNumber = "DRAFT-8A2F1C",
                                    status = "FINAL",
                                    isProvisional = false,
                                    invoiceDateMs = 5000L,
                                    customerAccountId = custId,
                                    patientName = "AJAY CHAUHAN",
                                    subTotalPaise = 123750L,
                                    discountTotalPaise = 18563L,
                                    taxableTotalPaise = 100179L,
                                    sgstTotalPaise = 2504L,
                                    cgstTotalPaise = 2504L,
                                    roundOffPaise = 13L,
                                    grandTotalPaise = 105200L,
                                    amountInWords = "Rs. One Thousand and Fifty Two only",
                                    postedToLedger = true,
                                    ledgerTransactionId = linkedTxnId,
                                    serverRevision = 20L,
                                    createdAtMs = 5000L
                                ),
                                items = listOf(
                                    InvoiceItemDto(
                                        id = "item-1", invoiceId = invId, serialNo = 1, productName = "DIRON 500 INJ",
                                        quantity = 1, mrpPaise = 123750L, discountBps = 1500, sgstBps = 250, cgstBps = 250,
                                        grossPaise = 123750L, discountPaise = 18563L, netAmountPaise = 105187L,
                                        taxablePaise = 100179L, sgstPaise = 2504L, cgstPaise = 2504L
                                    )
                                )
                            ),
                            linkedTransaction = LedgerTransactionDto(
                                id = linkedTxnId,
                                idempotencyKey = "INV-TXN-idem-inv-1",
                                accountId = custId,
                                accountCategory = "CUSTOMER",
                                type = "CUSTOMER_CREDIT",
                                signedDeltaPaise = 105200L,
                                amountPaise = 105200L,
                                transactionDateMs = 5000L,
                                description = "Invoice A023935",
                                paymentMethod = "CREDIT_BILL",
                                invoiceId = invId,
                                invoiceNumber = "A023935",
                                serverRevision = 20L,
                                createdAtMs = 5000L,
                                updatedAtMs = 5000L
                            ),
                            updatedCustomerBalancePaise = 105200L,
                            serverRevision = 20L
                        )
                    )
                )
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                        SyncChangesResponseDto(fromCursor = 0L, nextCursor = 20L, hasMore = false)
                    )
                )
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"acknowledged":true,"ackedCursor":20,"latestCursor":20,"pendingChanges":0}"""))

            val coordinator = SyncCoordinator(store = store, vault = vault, allowLoopbackForTests = true)
            val outcome = coordinator.syncNow()

            assertTrue(outcome is SyncRunOutcome.Success)
            // Verify provisional invoice upgraded to official sequential number
            val finalized = store.invoices[invId]!!
            assertEquals("A023935", finalized.invoiceNumber)
            assertEquals("DRAFT-8A2F1C", finalized.provisionalNumber)
            assertFalse(finalized.isProvisional)
            assertEquals(InvoiceStatus.FINAL, finalized.status)
            assertEquals(SyncState.SYNCED, finalized.syncState)
            // Verify customer balance was credited EXACTLY ONCE (zero duplicate credit)
            assertEquals(105200L, store.accounts[custId]?.balancePaise)
            assertEquals(1, store.transactions.size)
            assertEquals("A023935", store.transactions[linkedTxnId]?.invoiceNumber)
        } finally {
            server.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Scenario 4 & 5: Desktop Payment Pull, Concurrent Dual-Device Balance & 409 Conflict Staging
    // -----------------------------------------------------------------------

    @Test
    fun scenario4_and_5_concurrentTransactionsAnd409ProfileConflictStaging() = runTest {
        val desktopId = "desk-001"
        val (server, baseUrl, pin) = startTlsServer()
        try {
            val custId = "cust-1"
            val store = FakeSyncStore(SyncStateMetaEntity(syncMode = SyncMode.SHARED_ACTIVE, desktopDeviceId = desktopId))
            store.accounts[custId] = AccountEntity(
                id = custId,
                category = AccountCategory.CUSTOMER,
                name = "Neha Verma",
                phone = "9811111111",
                balancePaise = 100000L, // ₹1000.00
                recordVersion = 2,
                createdAtMs = 1000L,
                updatedAtMs = 1000L
            )
            // Queue 1: stale profile edit (will hit 409 conflict on server!)
            val updateReq = UpdateAccountRequestDto(
                expectedVersion = 2,
                name = "Neha Verma (Phone Edit)",
                phone = "9822222222"
            )
            store.enqueueOp(
                PendingSyncOpEntity(
                    opId = "op-conflict",
                    idempotencyKey = "idem-upd-1",
                    entityType = SyncOpEntityType.ACCOUNT,
                    entityId = custId,
                    operation = SyncOpAction.UPDATE,
                    payloadJson = moshi.adapter(UpdateAccountRequestDto::class.java).toJson(updateReq),
                    expectedVersion = 2,
                    createdAtMs = 1000L,
                    updatedAtMs = 1000L
                )
            )
            // Queue 2: Android-side credit entry (+300.00) must still succeed despite profile conflict!
            val txnReq = CreateTransactionRequestDto(
                id = "txn-android-credit",
                idempotencyKey = "idem-txn-android",
                accountId = custId,
                type = "CUSTOMER_CREDIT",
                amountPaise = 30000L,
                paymentMethod = "CASH",
                description = "OTC Medicines",
                transactionDateMs = 2000L
            )
            store.enqueueOp(
                PendingSyncOpEntity(
                    opId = "op-txn",
                    idempotencyKey = "idem-txn-android",
                    entityType = SyncOpEntityType.TRANSACTION,
                    entityId = "txn-android-credit",
                    operation = SyncOpAction.CREATE,
                    payloadJson = moshi.adapter(CreateTransactionRequestDto::class.java).toJson(txnReq),
                    createdAtMs = 2000L,
                    updatedAtMs = 2000L
                )
            )

            val vault = InMemoryCredentialVault(
                deviceId = "android-dev-1",
                initialCredentials = PairedCredentials("android-dev-1", desktopId, "Counter-PC", baseUrl, "tok", pin)
            )

            // Response 1: health
            server.enqueue(MockResponse().setResponseCode(200).setBody(healthJson(desktopId, pin)))
            // Response 2: 409 conflict on PUT /accounts/cust-1 with authoritative serverRecord
            val conflictBody = """
                {
                  "error": {
                    "code": "VERSION_CONFLICT",
                    "message": "Account modified on desktop since version 2.",
                    "retryable": false,
                    "details": {
                      "expectedVersion": 2,
                      "currentVersion": 3,
                      "serverRecord": {
                        "id": "cust-1",
                        "category": "CUSTOMER",
                        "name": "Neha Verma (Desktop Edit)",
                        "phone": "9833333333",
                        "address": "",
                        "gstin": "",
                        "notes": "",
                        "balancePaise": 80000,
                        "isActive": true,
                        "recordVersion": 3,
                        "serverRevision": 30,
                        "createdAtMs": 1000,
                        "updatedAtMs": 1500
                      }
                    }
                  }
                }
            """.trimIndent()
            server.enqueue(MockResponse().setResponseCode(409).setBody(conflictBody))
            // Response 3: POST /ledger/transactions succeeds; server already had desktop payment -20000 -> 100000 - 20000 + 30000 = 110000
            server.enqueue(
                MockResponse().setResponseCode(201).setBody(
                    moshi.adapter(TransactionMutationResponseDto::class.java).toJson(
                        TransactionMutationResponseDto(
                            transaction = LedgerTransactionDto(
                                id = "txn-android-credit",
                                idempotencyKey = "idem-txn-android",
                                accountId = custId,
                                accountCategory = "CUSTOMER",
                                type = "CUSTOMER_CREDIT",
                                signedDeltaPaise = 30000L,
                                amountPaise = 30000L,
                                transactionDateMs = 2000L,
                                description = "OTC Medicines",
                                paymentMethod = "CASH",
                                serverRevision = 31L,
                                createdAtMs = 2000L,
                                updatedAtMs = 2000L
                            ),
                            accountBalancePaise = 110000L,
                            serverRevision = 31L
                        )
                    )
                )
            )
            // Response 4: Delta pull brings desktop's concurrent payment (-20000) & authoritative account balance (110000)
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                        SyncChangesResponseDto(
                            fromCursor = 0L,
                            nextCursor = 31L,
                            hasMore = false,
                            transactions = listOf(
                                LedgerTransactionDto(
                                    id = "txn-desktop-payment",
                                    idempotencyKey = "idem-desk-pay",
                                    accountId = custId,
                                    accountCategory = "CUSTOMER",
                                    type = "CUSTOMER_PAYMENT",
                                    signedDeltaPaise = -20000L,
                                    amountPaise = 20000L,
                                    transactionDateMs = 1500L,
                                    description = "UPI Counter Payment",
                                    paymentMethod = "UPI",
                                    serverRevision = 29L,
                                    createdAtMs = 1500L,
                                    updatedAtMs = 1500L
                                )
                            ),
                            accounts = listOf(
                                AccountDto(
                                    id = custId,
                                    category = "CUSTOMER",
                                    name = "Neha Verma (Desktop Edit)",
                                    phone = "9833333333",
                                    balancePaise = 110000L,
                                    recordVersion = 3,
                                    serverRevision = 31L,
                                    createdAtMs = 1000L,
                                    updatedAtMs = 2000L
                                )
                            )
                        )
                    )
                )
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"acknowledged":true,"ackedCursor":31,"latestCursor":31,"pendingChanges":0}"""))

            val coordinator = SyncCoordinator(store = store, vault = vault, allowLoopbackForTests = true)
            val outcome = coordinator.syncNow()

            assertTrue(outcome is SyncRunOutcome.ConflictDetected)
            val cd = outcome as SyncRunOutcome.ConflictDetected
            assertEquals(1, cd.conflictCount)
            assertEquals(1, cd.pushedCount)
            // Both transactions present, exact authoritative balance preserved (110000 paise)
            assertEquals(110000L, store.accounts[custId]?.balancePaise)
            assertNotNull(store.transactions["txn-desktop-payment"])
            assertNotNull(store.transactions["txn-android-credit"])
            // Conflict preserved both versions without silent overwrite
            assertEquals(1, store.conflicts.values.count { !it.resolved })
            val conflict = store.conflicts.values.first()
            assertTrue(conflict.localPayloadJson.contains("Phone Edit"))
            assertTrue(conflict.serverPayloadJson.contains("Desktop Edit"))

            // Resolve conflict keeping desktop version
            server.enqueue(MockResponse().setResponseCode(200).setBody(healthJson(desktopId, pin)))
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                        SyncChangesResponseDto(fromCursor = 31L, nextCursor = 31L, hasMore = false)
                    )
                )
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"acknowledged":true,"ackedCursor":31,"latestCursor":31,"pendingChanges":0}"""))
            coordinator.resolveConflictKeepServer(conflict.conflictId)
            assertEquals("Neha Verma (Desktop Edit)", store.accounts[custId]?.name)
            assertEquals(0, store.conflicts.values.count { !it.resolved })
        } finally {
            server.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Scenario 6, 7 & 8: Disconnect During Submit, Idempotent Retry (Zero Duplicates), Cold Restart
    // -----------------------------------------------------------------------

    @Test
    fun scenario6_7_and_8_disconnectIdempotentRetryAndAppRestartQueueDrain() = runTest {
        val desktopId = "desk-001"
        val seenIdempotencyKeys = mutableListOf<String>()
        var serverAppliedBalance = 0L
        var dropFirstTransactionResponse = true
        val heldCert = buildLocalHeldCert()
        val pin = PinEncoding.computeSpkiPinSha256(heldCert.certificate)

        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path?.substringBefore('?')) {
                    "/api/v1/health" -> MockResponse().setResponseCode(200).setBody(healthJson(desktopId, pin))
                    "/api/v1/ledger/transactions" -> {
                        val key = request.getHeader("Idempotency-Key").orEmpty()
                        val alreadyProcessed = key in seenIdempotencyKeys
                        if (!alreadyProcessed) {
                            seenIdempotencyKeys.add(key)
                            serverAppliedBalance += 50000L
                        }
                        if (dropFirstTransactionResponse) {
                            dropFirstTransactionResponse = false
                            // Server committed, then Wi-Fi dropped before response reached Android!
                            return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                        }
                        val resp = TransactionMutationResponseDto(
                            transaction = LedgerTransactionDto(
                                id = "txn-retry-1",
                                idempotencyKey = key,
                                accountId = "cust-1",
                                accountCategory = "CUSTOMER",
                                type = "CUSTOMER_CREDIT",
                                signedDeltaPaise = 50000L,
                                amountPaise = 50000L,
                                transactionDateMs = 3000L,
                                description = "Credit",
                                paymentMethod = "CASH",
                                serverRevision = 40L,
                                createdAtMs = 3000L,
                                updatedAtMs = 3000L
                            ),
                            accountBalancePaise = serverAppliedBalance,
                            serverRevision = 40L
                        )
                        MockResponse().setResponseCode(if (alreadyProcessed) 200 else 201)
                            .setBody(moshi.adapter(TransactionMutationResponseDto::class.java).toJson(resp))
                    }
                    "/api/v1/sync/changes" -> MockResponse().setResponseCode(200).setBody(
                        moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                            SyncChangesResponseDto(fromCursor = 0L, nextCursor = 40L, hasMore = false)
                        )
                    )
                    "/api/v1/sync/ack" -> MockResponse().setResponseCode(200).setBody(
                        """{"acknowledged":true,"ackedCursor":40,"latestCursor":40,"pendingChanges":0}"""
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (server, baseUrl, _) = startTlsServer(heldCert, dispatcher)
        try {
            val store = FakeSyncStore(SyncStateMetaEntity(syncMode = SyncMode.SHARED_ACTIVE, desktopDeviceId = desktopId))
            store.accounts["cust-1"] = AccountEntity(
                id = "cust-1", category = AccountCategory.CUSTOMER, name = "Suresh",
                balancePaise = 50000L, createdAtMs = 1000L, updatedAtMs = 1000L
            )
            val txnReq = CreateTransactionRequestDto(
                id = "txn-retry-1",
                idempotencyKey = "idem-fixed-key-99",
                accountId = "cust-1",
                type = "CUSTOMER_CREDIT",
                amountPaise = 50000L,
                paymentMethod = "CASH",
                description = "Credit",
                transactionDateMs = 3000L
            )
            store.enqueueOp(
                PendingSyncOpEntity(
                    opId = "op-retry-1",
                    idempotencyKey = "idem-fixed-key-99",
                    entityType = SyncOpEntityType.TRANSACTION,
                    entityId = "txn-retry-1",
                    operation = SyncOpAction.CREATE,
                    payloadJson = moshi.adapter(CreateTransactionRequestDto::class.java).toJson(txnReq),
                    createdAtMs = 3000L,
                    updatedAtMs = 3000L
                )
            )
            val vault = InMemoryCredentialVault(
                deviceId = "android-dev-1",
                initialCredentials = PairedCredentials("android-dev-1", desktopId, "Counter-PC", baseUrl, "tok", pin)
            )
            var scheduledRetries = 0
            val trackingScheduler = object : SyncScheduler {
                override fun scheduleBackgroundRetry() { scheduledRetries++ }
                override fun cancelBackgroundSync() = Unit
            }

            // Attempt 1: Wi-Fi disconnects mid-response
            val coordinatorBeforeRestart = SyncCoordinator(
                store = store,
                vault = vault,
                scheduler = trackingScheduler,
                allowLoopbackForTests = true
            )
            val firstOutcome = coordinatorBeforeRestart.syncNow()
            assertTrue(firstOutcome is SyncRunOutcome.RetryableFailure)
            assertTrue(scheduledRetries >= 1)
            // Queue op MUST still be persisted for retry across restart
            assertEquals(1, store.getDrainableOpsFifo().size)

            // Simulate full app closure / phone restart: instantiate a brand-new SyncCoordinator over the same durable store
            val coordinatorAfterRestart = SyncCoordinator(
                store = store,
                vault = vault,
                scheduler = trackingScheduler,
                allowLoopbackForTests = true
            )
            val secondOutcome = coordinatorAfterRestart.syncNow()
            assertTrue(secondOutcome is SyncRunOutcome.Success)
            assertEquals(0, store.getDrainableOpsFifo().size)
            // Server & Android balance MUST be 50000L (applied exactly once despite retry!)
            assertEquals(50000L, serverAppliedBalance)
            assertEquals(50000L, store.accounts["cust-1"]?.balancePaise)
        } finally {
            server.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Scenario 9: Desktop Restart & IP Address Change Auto-Failover via mDNS
    // -----------------------------------------------------------------------

    @Test
    fun scenario9_desktopRestartAndIpAddressChangeAutoReconnects() = runTest {
        val desktopId = "desk-001"
        val sharedCert = buildLocalHeldCert()
        val pin = PinEncoding.computeSpkiPinSha256(sharedCert.certificate)

        // Start server at old port, then shut it down to simulate desktop reboot + DHCP IP change
        val (oldServer, oldBaseUrl, _) = startTlsServer(sharedCert)
        oldServer.shutdown()

        // Start desktop at new port with same persistent TLS certificate
        val (newServer, newBaseUrl, _) = startTlsServer(sharedCert)
        try {
            newServer.enqueue(MockResponse().setResponseCode(200).setBody(healthJson(desktopId, pin)))
            newServer.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    moshi.adapter(SyncChangesResponseDto::class.java).toJson(
                        SyncChangesResponseDto(fromCursor = 0L, nextCursor = 55L, hasMore = false)
                    )
                )
            )
            newServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"acknowledged":true,"ackedCursor":55,"latestCursor":55,"pendingChanges":0}"""))

            val store = FakeSyncStore(
                SyncStateMetaEntity(
                    syncMode = SyncMode.SHARED_ACTIVE,
                    desktopDeviceId = desktopId,
                    lastResolvedBaseUrl = oldBaseUrl
                )
            )
            val vault = InMemoryCredentialVault(
                deviceId = "android-dev-1",
                initialCredentials = PairedCredentials("android-dev-1", desktopId, "Counter-PC", oldBaseUrl, "tok", pin)
            )
            val fakeMdns = object : DesktopRediscoveryProvider {
                override suspend fun discoverDesktops(timeoutMs: Long): List<DiscoveredDesktop> = emptyList()
                override suspend fun rediscoverVerifiedBaseUrl(
                    desktopDeviceId: String,
                    allowedPins: Set<String>
                ): String? {
                    return if (desktopDeviceId == desktopId && allowedPins.contains(pin)) newBaseUrl else null
                }
            }

            val coordinator = SyncCoordinator(
                store = store,
                vault = vault,
                rediscoveryProvider = fakeMdns,
                allowLoopbackForTests = true
            )
            val outcome = coordinator.syncNow()

            assertTrue(outcome is SyncRunOutcome.Success)
            assertEquals(newBaseUrl, vault.getPairedCredentials()?.baseUrl)
            assertEquals(newBaseUrl, store.getMeta().lastResolvedBaseUrl)
            assertEquals(55L, store.getMeta().lastSyncCursor)
        } finally {
            newServer.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Scenario 10: Certificate Validation, Mismatched Cert Rejection, HTTP & Public IP Guard
    // -----------------------------------------------------------------------

    @Test
    fun scenario10_certificatePinningValidationFailureAndLanGuard() = runTest {
        // 1. Cleartext HTTP & public internet IPs must be rejected unconditionally
        try {
            PrivateLanGuard.validateLocalHttpsUrl("http://192.168.1.42:8443", allowLoopback = false)
            fail("Expected UnsafeTransportException for HTTP URL")
        } catch (_: UnsafeTransportException) {
            // expected
        }
        try {
            PrivateLanGuard.validateLocalHttpsUrl("https://8.8.8.8:8443", allowLoopback = false)
            fail("Expected UnsafeTransportException for public IP")
        } catch (_: UnsafeTransportException) {
            // expected
        }
        // Valid RFC-1918 private LAN HTTPS URL passes
        val okUrl = PrivateLanGuard.validateLocalHttpsUrl("https://192.168.1.42:8443", allowLoopback = false)
        assertEquals("192.168.1.42", okUrl.host)

        // 2. Manual fingerprint probe extracts exact SPKI SHA-256 visual fingerprint BEFORE sending any code
        val certA = buildLocalHeldCert("DesktopA")
        val certB = buildLocalHeldCert("DesktopB-RogueOrReinstalled")
        val pinA = PinEncoding.computeSpkiPinSha256(certA.certificate)
        val (serverWithNewCertB, baseUrl, pinB) = startTlsServer(certB)
        try {
            val probed = PinnedTlsOkHttpFactory.probeServerCertificateFingerprint(
                baseUrl = baseUrl,
                allowLoopbackForTests = true
            )
            assertEquals(pinB, probed.spkiPinSha256)
            assertEquals(PinEncoding.formatPinAsVisualHex(pinB), probed.visualFingerprintHex)

            // 3. Paired client expecting certA MUST fail loudly with CertificateChanged when server presents certB
            val store = FakeSyncStore(SyncStateMetaEntity(syncMode = SyncMode.SHARED_ACTIVE, desktopDeviceId = "desk-1"))
            val vault = InMemoryCredentialVault(
                deviceId = "android-dev-1",
                initialCredentials = PairedCredentials("android-dev-1", "desk-1", "Counter-PC", baseUrl, "tok", pinA)
            )
            var cancelledBackground = false
            val scheduler = object : SyncScheduler {
                override fun scheduleBackgroundRetry() = Unit
                override fun cancelBackgroundSync() { cancelledBackground = true }
            }
            // Note: checkCertificateRotation ignores exceptions, so enqueue a real op or delta pull that hits the socket directly
            val coordinator = SyncCoordinator(
                store = store,
                vault = vault,
                scheduler = scheduler,
                allowLoopbackForTests = true
            )
            val outcome = coordinator.syncNow()

            assertTrue("Expected CertificateChanged, got $outcome", outcome is SyncRunOutcome.CertificateChanged)
            assertNotNull(store.getMeta().certificateAlertMessage)
            assertTrue(cancelledBackground)
        } finally {
            serverWithNewCertB.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Scenario 11: Pairing Code Expiration (410), Reuse (409), Rate Limit (429) & Expired QR
    // -----------------------------------------------------------------------

    @Test
    fun scenario11_pairingCodeExpirationReuseRateLimitAndSuccess() = runTest {
        val desktopId = "desk-001"
        val (server, baseUrl, pin) = startTlsServer()
        try {
            val store = FakeSyncStore()
            val vault = InMemoryCredentialVault(deviceId = "android-dev-1")
            val coordinator = SyncCoordinator(store = store, vault = vault, allowLoopbackForTests = true)

            // 1. Expired QR rejected locally before any network call
            val expiredQr = moshi.adapter(PairingQrPayload::class.java).toJson(
                PairingQrPayload(
                    v = 1,
                    desktopId = desktopId,
                    urls = listOf(baseUrl),
                    code = "123456",
                    pin = pin,
                    exp = System.currentTimeMillis() - 5_000L
                )
            )
            val expiredQrRes = coordinator.pairWithQrPayload(expiredQr, "Pixel", "1.0")
            assertTrue(expiredQrRes is PairingOutcome.Failed)
            assertNull(vault.getPairedCredentials())

            // 2. Server returns 410 PAIRING_CODE_EXPIRED
            server.enqueue(
                MockResponse().setResponseCode(410).setBody(
                    """{"error":{"code":"PAIRING_CODE_EXPIRED","message":"Pairing code expired."}}"""
                )
            )
            val r410 = coordinator.pairWithVerifiedManualCode(baseUrl, pin, "111111", "Pixel", "1.0")
            assertTrue(r410 is PairingOutcome.Failed && r410.code == "PAIRING_CODE_EXPIRED")
            assertNull(vault.getPairedCredentials())

            // 3. Server returns 409 PAIRING_CODE_USED
            server.enqueue(
                MockResponse().setResponseCode(409).setBody(
                    """{"error":{"code":"PAIRING_CODE_USED","message":"Pairing code already used."}}"""
                )
            )
            val r409 = coordinator.pairWithVerifiedManualCode(baseUrl, pin, "222222", "Pixel", "1.0")
            assertTrue(r409 is PairingOutcome.Failed && r409.code == "PAIRING_CODE_USED")
            assertNull(vault.getPairedCredentials())

            // 4. Server returns 429 RATE_LIMITED
            server.enqueue(
                MockResponse().setResponseCode(429).setBody(
                    """{"error":{"code":"RATE_LIMITED","message":"Too many attempts."}}"""
                )
            )
            val r429 = coordinator.pairWithVerifiedManualCode(baseUrl, pin, "333333", "Pixel", "1.0")
            assertTrue(r429 is PairingOutcome.Failed && r429.code == "RATE_LIMITED")
            assertNull(vault.getPairedCredentials())

            // 5. Valid QR pairing succeeds & stores credentials
            val validQr = moshi.adapter(PairingQrPayload::class.java).toJson(
                PairingQrPayload(
                    v = 1,
                    desktopId = desktopId,
                    urls = listOf(baseUrl),
                    code = "482913",
                    pin = pin,
                    exp = System.currentTimeMillis() + 60_000L
                )
            )
            server.enqueue(
                MockResponse().setResponseCode(201).setBody(
                    moshi.adapter(PairClaimResponseDto::class.java).toJson(
                        PairClaimResponseDto(
                            deviceToken = "hpk_dev_live_token",
                            tokenIssuedAtMs = System.currentTimeMillis(),
                            desktopId = desktopId,
                            desktopName = "Counter-PC",
                            certPinSha256 = pin,
                            currentCursor = 77L
                        )
                    )
                )
            )
            val okPair = coordinator.pairWithQrPayload(validQr, "Pixel", "1.0")
            assertTrue(okPair is PairingOutcome.Paired)
            assertEquals("hpk_dev_live_token", vault.getPairedCredentials()?.deviceToken)
        } finally {
            server.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Scenario 12 & 13: Migration Interruption, Resume Without Duplicates & Exact Paise Reconciliation
    // -----------------------------------------------------------------------

    @Test
    fun scenario12_and_13_resumableMigrationAndExactPaiseReconciliation() = runTest {
        val desktopId = "desk-001"
        val receivedBatchIndices = mutableListOf<Int>()
        var failBatchOneOnce = true
        val heldCert = buildLocalHeldCert()
        val pin = PinEncoding.computeSpkiPinSha256(heldCert.certificate)

        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path?.substringBefore('?')) {
                    "/api/v1/migration/preflight" -> MockResponse().setResponseCode(200).setBody(
                        moshi.adapter(MigrationPreflightResponseDto::class.java).toJson(
                            MigrationPreflightResponseDto(canProceed = true)
                        )
                    )
                    "/api/v1/migration/batch" -> {
                        val bodyStr = request.body.readUtf8()
                        val req = moshi.adapter(com.example.data.remote.MigrationBatchRequestDto::class.java)
                            .fromJson(bodyStr)!!
                        if (req.batchIndex == 1 && failBatchOneOnce) {
                            failBatchOneOnce = false
                            return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                        }
                        receivedBatchIndices.add(req.batchIndex)
                        MockResponse().setResponseCode(200).setBody(
                            moshi.adapter(MigrationBatchResponseDto::class.java).toJson(
                                MigrationBatchResponseDto(
                                    batchIndex = req.batchIndex,
                                    importedCount = req.accounts.size + req.transactions.size + req.invoices.size,
                                    skippedCount = 0,
                                    conflictCount = 0,
                                    acknowledgedBatches = receivedBatchIndices.toList()
                                )
                            )
                        )
                    }
                    "/api/v1/migration/finalize" -> MockResponse().setResponseCode(200).setBody(
                        moshi.adapter(MigrationReconciliationReportDto::class.java).toJson(
                            MigrationReconciliationReportDto(
                                migrationBatchId = "batch-ok",
                                imported = MigrationEntityCountsDto(accounts = 2, transactions = 2, invoices = 0),
                                skipped = MigrationEntityCountsDto(),
                                beforeLocalTotals = MigrationTotalsDto(105200L, 45050L, 2, 2, 0),
                                afterDesktopTotals = MigrationTotalsDto(105200L, 45050L, 2, 2, 0),
                                exactBalanceMatch = true,
                                newSyncCursor = 200L
                            )
                        )
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val (server, baseUrl, _) = startTlsServer(heldCert, dispatcher)
        try {
            val store = FakeSyncStore(SyncStateMetaEntity(syncMode = SyncMode.LOCAL_ONLY, desktopDeviceId = desktopId))
            // Populate exact local data: 1 customer (₹1052.00) + 1 supplier (₹450.50) + 2 transactions (produces 2 chunks: chunk 0 accounts, chunk 1 transactions)
            store.accounts["c1"] = AccountEntity(
                id = "c1", category = AccountCategory.CUSTOMER, name = "Ajay",
                balancePaise = 105200L, createdAtMs = 1000L, updatedAtMs = 1000L
            )
            store.accounts["s1"] = AccountEntity(
                id = "s1", category = AccountCategory.SUPPLIER, name = "MedDist",
                balancePaise = 45050L, createdAtMs = 1000L, updatedAtMs = 1000L
            )
            store.transactions["t1"] = LedgerTransactionEntity(
                id = "t1", idempotencyKey = "k1", accountId = "c1", accountCategory = AccountCategory.CUSTOMER,
                type = TransactionType.CUSTOMER_CREDIT, signedDeltaPaise = 105200L, amountPaise = 105200L,
                transactionDateMs = 1000L, createdAtMs = 1000L, updatedAtMs = 1000L
            )
            store.transactions["t2"] = LedgerTransactionEntity(
                id = "t2", idempotencyKey = "k2", accountId = "s1", accountCategory = AccountCategory.SUPPLIER,
                type = TransactionType.SUPPLIER_CREDIT, signedDeltaPaise = 45050L, amountPaise = 45050L,
                transactionDateMs = 1000L, createdAtMs = 1000L, updatedAtMs = 1000L
            )

            val vault = InMemoryCredentialVault(
                deviceId = "android-dev-1",
                initialCredentials = PairedCredentials("android-dev-1", desktopId, "Counter-PC", baseUrl, "tok", pin)
            )
            val migration = MigrationCoordinator(store = store, vault = vault, allowLoopbackForTests = true)

            // Step 1: Preflight verifies exact local totals & zero integrity errors
            val preflight = migration.runPreflight(MigrationSource.RoomLive)
            assertTrue(preflight.localIntegrityErrors.isEmpty())
            assertEquals(105200L, preflight.localTotals.customerReceivablePaise)
            assertEquals(45050L, preflight.localTotals.supplierPayablePaise)

            // Step 2: First transfer attempt interrupts mid-way on chunk 1
            try {
                migration.executeResumableTransfer(MigrationSource.RoomLive, preflight.migrationBatchId)
                fail("Expected IOException on interrupted chunk 1")
            } catch (_: Exception) {
                // expected interruption after chunk 0 succeeded
            }
            assertEquals(1, store.getMeta().migrationCompletedBatches)
            assertEquals(listOf(0), receivedBatchIndices)

            // Step 3: Resume transfer -> MUST start at chunk 1 (never re-upload chunk 0!) and reconcile exact paise totals
            val report = migration.executeResumableTransfer(MigrationSource.RoomLive, preflight.migrationBatchId)
            assertEquals(listOf(0, 1), receivedBatchIndices)
            assertTrue(report.exactBalanceMatch)
            assertEquals(105200L, report.afterDesktopTotals.customerReceivablePaise)
            assertEquals(45050L, report.afterDesktopTotals.supplierPayablePaise)
            // Mode must NOT switch until explicit user confirmation!
            assertEquals(SyncMode.MIGRATION_IN_PROGRESS, store.getMeta().syncMode)

            // Step 4: Explicit operator confirmation switches to SHARED_ACTIVE without deleting local records
            migration.confirmSwitchToSharedMode(report)
            assertEquals(SyncMode.SHARED_ACTIVE, store.getMeta().syncMode)
            assertEquals(200L, store.getMeta().lastSyncCursor)
            assertEquals(2, store.accounts.size)
            assertEquals(2, store.transactions.size)
        } finally {
            server.shutdown()
        }
    }

    // -----------------------------------------------------------------------
    // Deterministic In-Memory SyncStore for pure-JVM testing
    // -----------------------------------------------------------------------

    private class FakeSyncStore(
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
        override suspend fun setLastError(error: String?) {
            metaFlow.value = metaFlow.value.copy(lastError = error)
        }
        override suspend fun setCertificateAlert(alert: String?) {
            metaFlow.value = metaFlow.value.copy(certificateAlertMessage = alert, lastError = alert)
        }
        override suspend fun setTokenRevoked(revoked: Boolean, error: String?) {
            metaFlow.value = metaFlow.value.copy(tokenRevoked = revoked, lastError = error)
        }
        override suspend fun updateBaseUrl(baseUrl: String) {
            metaFlow.value = metaFlow.value.copy(lastResolvedBaseUrl = baseUrl)
        }
        override suspend fun activateSharedMode(cursor: Long) {
            metaFlow.value = metaFlow.value.copy(
                syncMode = SyncMode.SHARED_ACTIVE,
                lastSyncCursor = cursor,
                migrationBatchId = null,
                migrationCompletedBatches = 0,
                migrationTotalBatches = 0
            )
        }
        override suspend fun updateMigrationProgress(mode: SyncMode, batchId: String?, completed: Int, total: Int) {
            metaFlow.value = metaFlow.value.copy(
                syncMode = mode,
                migrationBatchId = batchId,
                migrationCompletedBatches = completed,
                migrationTotalBatches = total
            )
        }

        override suspend fun getDrainableOpsFifo(): List<PendingSyncOpEntity> =
            pendingFlow.value.filter { it.status != PendingSyncStatus.CONFLICT }.sortedBy { it.createdAtMs }

        override fun observePendingCount(): Flow<Int> = pendingFlow.map { list ->
            list.count { it.status != PendingSyncStatus.CONFLICT }
        }
        override fun observePendingOps(): Flow<List<PendingSyncOpEntity>> = pendingFlow
        override suspend fun enqueueOp(op: PendingSyncOpEntity) {
            if (pendingFlow.value.none { it.idempotencyKey == op.idempotencyKey }) {
                pendingFlow.value = pendingFlow.value + op
            }
        }
        override suspend fun updateOpAttempt(
            opId: String,
            status: PendingSyncStatus,
            attemptCount: Int,
            nextRetryAtMs: Long,
            lastError: String?,
            updatedAtMs: Long
        ) {
            pendingFlow.value = pendingFlow.value.map {
                if (it.opId == opId) it.copy(
                    status = status,
                    attemptCount = attemptCount,
                    nextRetryAtMs = nextRetryAtMs,
                    lastError = lastError,
                    updatedAtMs = updatedAtMs
                ) else it
            }
        }
        override suspend fun deleteOp(opId: String) {
            pendingFlow.value = pendingFlow.value.filterNot { it.opId == opId }
        }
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
            conflicts[conflictId]?.let {
                conflicts[conflictId] = it.copy(resolved = true, resolutionChoice = choice)
            }
            conflictsFlow.value = conflicts.values.filter { !it.resolved }
        }

        override suspend fun applyAccountSynced(account: AccountEntity) {
            accounts[account.id] = account.copy(syncState = SyncState.SYNCED)
        }
        override suspend fun markAccountConflict(accountId: String) {
            accounts[accountId]?.let { accounts[accountId] = it.copy(syncState = SyncState.CONFLICT) }
        }
        override suspend fun applyTransactionSynced(txn: LedgerTransactionEntity, accountBalancePaise: Long) {
            transactions[txn.id] = txn.copy(syncState = SyncState.SYNCED)
            accounts[txn.accountId]?.let { accounts[txn.accountId] = it.copy(balancePaise = accountBalancePaise) }
        }
        override suspend fun applyReversalSynced(
            original: LedgerTransactionEntity,
            reversal: LedgerTransactionEntity,
            corrected: LedgerTransactionEntity?,
            accountBalancePaise: Long,
            auditLog: AuditLogEntity?
        ) {
            transactions[original.id] = original.copy(syncState = SyncState.SYNCED)
            transactions[reversal.id] = reversal.copy(syncState = SyncState.SYNCED)
            if (corrected != null) transactions[corrected.id] = corrected.copy(syncState = SyncState.SYNCED)
            accounts[original.accountId]?.let { accounts[original.accountId] = it.copy(balancePaise = accountBalancePaise) }
            if (auditLog != null) auditLogs.add(auditLog)
        }
        override suspend fun applyInvoiceFinalized(
            invoice: InvoiceEntity,
            items: List<InvoiceItemEntity>,
            linkedTransaction: LedgerTransactionEntity?,
            updatedCustomerBalancePaise: Long?
        ) {
            invoices[invoice.id] = invoice.copy(syncState = SyncState.SYNCED, isProvisional = false)
            invoiceItems[invoice.id] = items
            if (linkedTransaction != null) {
                transactions[linkedTransaction.id] = linkedTransaction.copy(syncState = SyncState.SYNCED)
                if (updatedCustomerBalancePaise != null) {
                    accounts[linkedTransaction.accountId]?.let {
                        accounts[linkedTransaction.accountId] = it.copy(balancePaise = updatedCustomerBalancePaise)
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
            invoices[invoice.id] = invoice.copy(syncState = SyncState.SYNCED)
            if (items.isNotEmpty()) invoiceItems[invoice.id] = items
            if (reversalTransaction != null) {
                transactions[reversalTransaction.id] = reversalTransaction.copy(syncState = SyncState.SYNCED)
                if (updatedCustomerBalancePaise != null) {
                    accounts[reversalTransaction.accountId]?.let {
                        accounts[reversalTransaction.accountId] = it.copy(balancePaise = updatedCustomerBalancePaise)
                    }
                }
            }
        }
        override suspend fun applySettingsSynced(settings: BusinessSettingsEntity) {
            this.settings = settings
        }
        override suspend fun applyDeltaChanges(changes: SyncChangesResponseDto) {
            changes.accounts.forEach { dto ->
                if (!hasPendingOpForEntity(SyncOpEntityType.ACCOUNT, dto.id)) {
                    accounts[dto.id] = dto.toEntity()
                } else {
                    accounts[dto.id]?.let { accounts[dto.id] = it.copy(balancePaise = dto.balancePaise) }
                }
            }
            changes.transactions.forEach { dto ->
                transactions[dto.id] = dto.toEntity()
            }
            changes.invoices.forEach { invDto ->
                val (inv, items) = invDto.toEntities()
                invoices[inv.id] = inv
                invoiceItems[inv.id] = items
            }
            changes.settings?.let {
                if (!hasPendingOpForEntity(SyncOpEntityType.SETTINGS, "1")) settings = it.toEntity()
            }
            changes.auditLogs.forEach { auditLogs.add(it.toEntity()) }
            metaFlow.value = metaFlow.value.copy(lastSyncCursor = maxOf(metaFlow.value.lastSyncCursor, changes.nextCursor))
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
        override suspend fun recordAuditLog(log: AuditLogEntity) { auditLogs.add(log) }
    }
}
