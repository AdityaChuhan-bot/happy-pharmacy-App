package com.example.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.AppDatabase
import com.example.data.remote.DesktopApiClientFactory
import com.example.data.remote.DesktopSseClient
import com.example.data.repository.RoomKhataRepository
import com.example.data.security.AndroidKeystoreCredentialVault
import com.example.domain.model.SyncMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Background synchronization worker scheduled via WorkManager.
 * Persists across app closures and device reboots with exponential backoff when offline
 * or when the desktop server is temporarily unreachable on pharmacy Wi-Fi.
 */
class KhataSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val graph = AppSyncGraph.getInstance(applicationContext)
        return when (graph.syncCoordinator.syncNow()) {
            is SyncRunOutcome.Success,
            is SyncRunOutcome.Skipped,
            is SyncRunOutcome.ConflictDetected,
            is SyncRunOutcome.CertificateChanged,
            is SyncRunOutcome.TokenRevoked -> Result.success()
            is SyncRunOutcome.RetryableFailure -> Result.retry()
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "happy_pharmacy_khata_sync_retry"
    }
}

class WorkManagerSyncScheduler(
    private val context: Context
) : SyncScheduler {

    override fun scheduleBackgroundRetry() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<KhataSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                15L,
                TimeUnit.SECONDS
            )
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                KhataSyncWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
    }

    override fun cancelBackgroundSync() {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(KhataSyncWorker.UNIQUE_WORK_NAME)
    }
}

/**
 * Shared singleton dependency graph connecting Room, Keystore Vault, mDNS Discovery,
 * WorkManager retry scheduler, pinned-TLS SSE client, SyncCoordinator, MigrationCoordinator,
 * and KhataRepository.
 */
class AppSyncGraph private constructor(appContext: Context) {

    val database: AppDatabase = AppDatabase.getInstance(appContext)
    val moshi = DesktopApiClientFactory.createMoshi()
    val credentialVault = AndroidKeystoreCredentialVault(appContext, moshi)
    val syncStore = RoomSyncStore(database)
    val discoveryManager = AndroidNsdDiscoveryManager(appContext)
    val syncScheduler = WorkManagerSyncScheduler(appContext)

    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val syncCoordinator = SyncCoordinator(
        store = syncStore,
        vault = credentialVault,
        rediscoveryProvider = discoveryManager,
        scheduler = syncScheduler,
        moshi = moshi
    )

    val sseClient = DesktopSseClient(
        vault = credentialVault,
        cursorProvider = { syncStore.getMeta().lastSyncCursor },
        isSharedModeEnabled = { syncStore.getMeta().syncMode == SyncMode.SHARED_ACTIVE },
        moshi = moshi,
        onSyncRequested = {
            syncCoordinator.syncNow()
        },
        onFullResyncRequested = {
            syncCoordinator.resetCursorAndFullResync()
        },
        onRevoked = { reason ->
            syncCoordinator.handleRemoteRevocation(reason)
        },
        onCertificateMismatch = { err ->
            syncCoordinator.handleCertificateMismatch(
                err.message ?: "Desktop Security Certificate Changed — Re-Pair Required"
            )
        },
        onLastError = { err ->
            if (err != null) {
                syncStore.setLastError(err)
            }
        }
    )

    val migrationCoordinator = MigrationCoordinator(
        store = syncStore,
        vault = credentialVault,
        moshi = moshi
    )

    val repository = RoomKhataRepository(
        db = database,
        moshi = moshi,
        onLocalSyncOpQueued = {
            syncScheduler.scheduleBackgroundRetry()
            backgroundScope.launch {
                syncCoordinator.syncNow()
            }
        }
    )

    fun triggerForegroundSync() {
        backgroundScope.launch {
            syncCoordinator.syncNow()
        }
    }

    fun onAppForeground() {
        backgroundScope.launch {
            val meta = syncStore.getMeta()
            if (credentialVault.getPairedCredentials() != null && meta.syncMode == SyncMode.SHARED_ACTIVE) {
                syncCoordinator.syncNow()
                sseClient.start()
            }
        }
    }

    fun onAppBackground() {
        sseClient.stop()
    }

    fun onWifiAvailable() {
        backgroundScope.launch {
            val meta = syncStore.getMeta()
            if (credentialVault.getPairedCredentials() != null && meta.syncMode == SyncMode.SHARED_ACTIVE) {
                syncCoordinator.syncNow()
                sseClient.reconnectNow()
            }
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: AppSyncGraph? = null

        fun getInstance(context: Context): AppSyncGraph {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AppSyncGraph(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
