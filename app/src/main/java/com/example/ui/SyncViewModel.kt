package com.example.ui

import android.content.Context
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.backup.EncryptedBackupResult
import com.example.data.local.PendingSyncOpEntity
import com.example.data.local.SyncConflictEntity
import com.example.data.local.SyncStateMetaEntity
import com.example.data.remote.BackupMetadataDto
import com.example.data.remote.DesktopSseClient
import com.example.data.remote.MigrationReconciliationReportDto
import com.example.data.remote.PinEncoding
import com.example.data.remote.PrivateLanGuard
import com.example.data.remote.ProbedServerCertificate
import com.example.data.remote.SseConnectionState
import com.example.data.repository.KhataRepository
import com.example.data.security.CredentialVault
import com.example.data.security.PairedCredentials
import com.example.data.sync.AppSyncGraph
import com.example.data.sync.DesktopRediscoveryProvider
import com.example.data.sync.DiscoveredDesktop
import com.example.data.sync.MigrationCoordinator
import com.example.data.sync.MigrationPreflightResult
import com.example.data.sync.MigrationProgressUpdate
import com.example.data.sync.MigrationSource
import com.example.data.sync.PairingOutcome
import com.example.data.sync.SyncCoordinator
import com.example.data.sync.SyncRunOutcome
import com.example.data.sync.SyncStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MigrationUiState(
    val preBackupCompleted: Boolean = false,
    val preBackupFileName: String? = null,
    val useEncryptedBackupSource: Boolean = false,
    val selectedBackupFileName: String? = null,
    val migrationSource: MigrationSource = MigrationSource.RoomLive,
    val isBusy: Boolean = false,
    val preflight: MigrationPreflightResult? = null,
    val progress: MigrationProgressUpdate? = null,
    val report: MigrationReconciliationReportDto? = null,
    val completedSwitch: Boolean = false,
    val error: String? = null
)

class SyncViewModel(
    private val syncStore: SyncStore,
    private val vault: CredentialVault,
    private val discovery: DesktopRediscoveryProvider,
    private val syncCoordinator: SyncCoordinator,
    private val migrationCoordinator: MigrationCoordinator,
    private val repository: KhataRepository,
    private val sseClient: DesktopSseClient? = null
) : ViewModel() {

    val syncMeta: StateFlow<SyncStateMetaEntity> = syncStore.observeMeta()
        .map { it ?: SyncStateMetaEntity() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SyncStateMetaEntity())

    val pendingCount: StateFlow<Int> = syncStore.observePendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val pendingOps: StateFlow<List<PendingSyncOpEntity>> = syncStore.observePendingOps()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val openConflicts: StateFlow<List<SyncConflictEntity>> = syncStore.observeOpenConflicts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val isSyncing: StateFlow<Boolean> = syncCoordinator.isSyncing

    val sseConnectionState: StateFlow<SseConnectionState> =
        sseClient?.connectionState ?: MutableStateFlow(SseConnectionState.DISCONNECTED)

    private val _pairedCredentials = MutableStateFlow(vault.getPairedCredentials())
    val pairedCredentials: StateFlow<PairedCredentials?> = _pairedCredentials.asStateFlow()

    private val _discoveredDesktops = MutableStateFlow<List<DiscoveredDesktop>>(emptyList())
    val discoveredDesktops: StateFlow<List<DiscoveredDesktop>> = _discoveredDesktops.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _probedCertificate = MutableStateFlow<ProbedServerCertificate?>(null)
    val probedCertificate: StateFlow<ProbedServerCertificate?> = _probedCertificate.asStateFlow()

    private val _pairingBusy = MutableStateFlow(false)
    val pairingBusy: StateFlow<Boolean> = _pairingBusy.asStateFlow()

    private val _pairingError = MutableStateFlow<String?>(null)
    val pairingError: StateFlow<String?> = _pairingError.asStateFlow()

    private val _scanResetCounter = MutableStateFlow(0)
    val scanResetCounter: StateFlow<Int> = _scanResetCounter.asStateFlow()

    private val _justPaired = MutableStateFlow<PairingOutcome.Paired?>(null)
    val justPaired: StateFlow<PairingOutcome.Paired?> = _justPaired.asStateFlow()

    private val _desktopBackups = MutableStateFlow<List<BackupMetadataDto>>(emptyList())
    val desktopBackups: StateFlow<List<BackupMetadataDto>> = _desktopBackups.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _migrationState = MutableStateFlow(MigrationUiState())
    val migrationState: StateFlow<MigrationUiState> = _migrationState.asStateFlow()

    private val deviceDisplayName: String
        get() = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android Pharmacy Device" }

    private val appVersionName: String
        get() = BuildConfig.VERSION_NAME.ifBlank { "1.0" }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun clearPairingTransientState() {
        _probedCertificate.value = null
        _pairingError.value = null
        _justPaired.value = null
    }

    fun getVisualFingerprint(): String? {
        val pin = _pairedCredentials.value?.activeCertPinSha256 ?: return null
        return PinEncoding.formatPinAsVisualHex(pin)
    }

    fun triggerSyncNow(silent: Boolean = false) {
        viewModelScope.launch {
            val outcome = syncCoordinator.syncNow()
            _pairedCredentials.value = vault.getPairedCredentials()
            if (!silent) {
                _statusBanner.value = when (outcome) {
                    is SyncRunOutcome.Success ->
                        if (outcome.pushedCount > 0) "Synced ${outcome.pushedCount} pending item(s) with desktop"
                        else "Up to date with desktop"
                    is SyncRunOutcome.Skipped -> outcome.reason
                    is SyncRunOutcome.ConflictDetected -> "${outcome.conflictCount} profile conflict(s) require review"
                    is SyncRunOutcome.CertificateChanged -> outcome.message
                    is SyncRunOutcome.TokenRevoked -> outcome.message
                    is SyncRunOutcome.RetryableFailure -> outcome.message
                }
            }
        }
    }

    fun discoverDesktopsOnWifi() {
        viewModelScope.launch {
            _isDiscovering.value = true
            _pairingError.value = null
            runCatching {
                discovery.discoverDesktops(timeoutMs = 3_500L)
            }.onSuccess { found ->
                _discoveredDesktops.value = found
            }.onFailure { err ->
                _pairingError.value = err.message ?: "Unable to scan local Wi-Fi network"
            }
            _isDiscovering.value = false
        }
    }

    fun probeManualDesktopCertificate(baseUrl: String) {
        viewModelScope.launch {
            _pairingBusy.value = true
            _pairingError.value = null
            _probedCertificate.value = null
            runCatching {
                val normalized = PrivateLanGuard.normalizeManualHttpsUrl(baseUrl)
                syncCoordinator.probeManualServerCertificate(normalized)
            }.onSuccess { cert ->
                _probedCertificate.value = cert
            }.onFailure { err ->
                _pairingError.value = err.message ?: "Unable to verify desktop HTTPS certificate"
            }
            _pairingBusy.value = false
        }
    }

    fun pairWithQrCode(rawQrJson: String) {
        viewModelScope.launch {
            _pairingBusy.value = true
            _pairingError.value = null
            when (val res = syncCoordinator.pairWithQrPayload(rawQrJson, deviceDisplayName, appVersionName)) {
                is PairingOutcome.Paired -> {
                    _pairedCredentials.value = res.credentials
                    _justPaired.value = res
                    _statusBanner.value = "Paired with ${res.credentials.desktopName}"
                }
                is PairingOutcome.Failed -> {
                    _pairingError.value = res.message
                    _scanResetCounter.value += 1
                }
            }
            _pairingBusy.value = false
        }
    }

    fun pairWithVerifiedManualCode(baseUrl: String, verifiedPinSha256: String, pairingCode: String) {
        viewModelScope.launch {
            _pairingBusy.value = true
            _pairingError.value = null
            when (
                val res = syncCoordinator.pairWithVerifiedManualCode(
                    baseUrl = baseUrl,
                    verifiedPinSha256 = verifiedPinSha256,
                    pairingCode = pairingCode,
                    deviceName = deviceDisplayName,
                    appVersion = appVersionName
                )
            ) {
                is PairingOutcome.Paired -> {
                    _pairedCredentials.value = res.credentials
                    _justPaired.value = res
                    _statusBanner.value = "Paired with ${res.credentials.desktopName}"
                }
                is PairingOutcome.Failed -> {
                    _pairingError.value = res.message
                }
            }
            _pairingBusy.value = false
        }
    }

    fun activateSharedModeDirectly(initialCursor: Long = 0L, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            // Always start initial pull at cursor 0 (or server-recommended 0) so existing desktop records load
            syncCoordinator.activateSharedModeWithoutMigration(initialCursor.coerceAtLeast(0L))
            val outcome = syncCoordinator.syncNow()
            sseClient?.start()
            _pairedCredentials.value = vault.getPairedCredentials()
            _statusBanner.value = when (outcome) {
                is SyncRunOutcome.Success -> "Connected and synced with desktop (cursor #${outcome.newCursor})"
                is SyncRunOutcome.RetryableFailure -> "Shared mode enabled; sync will retry: ${outcome.message}"
                is SyncRunOutcome.CertificateChanged -> outcome.message
                is SyncRunOutcome.TokenRevoked -> outcome.message
                is SyncRunOutcome.ConflictDetected -> "Connected with ${outcome.conflictCount} conflict(s) to review"
                is SyncRunOutcome.Skipped -> "Connected to shared desktop database"
            }
            onDone()
        }
    }

    fun triggerFullResync() {
        viewModelScope.launch {
            val outcome = syncCoordinator.resetCursorAndFullResync()
            sseClient?.reconnectNow()
            _pairedCredentials.value = vault.getPairedCredentials()
            _statusBanner.value = when (outcome) {
                is SyncRunOutcome.Success -> "Full re-sync complete (cursor #${outcome.newCursor})"
                is SyncRunOutcome.RetryableFailure -> "Full re-sync failed: ${outcome.message}"
                is SyncRunOutcome.CertificateChanged -> outcome.message
                is SyncRunOutcome.TokenRevoked -> outcome.message
                is SyncRunOutcome.ConflictDetected -> "Full re-sync completed with ${outcome.conflictCount} conflict(s)"
                is SyncRunOutcome.Skipped -> outcome.reason
            }
        }
    }

    fun updateDesktopAddress(newAddress: String, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            syncCoordinator.updateDesktopBaseUrl(newAddress)
                .onSuccess { normalized ->
                    _pairedCredentials.value = vault.getPairedCredentials()
                    sseClient?.reconnectNow()
                    val outcome = syncCoordinator.syncNow()
                    _statusBanner.value = when (outcome) {
                        is SyncRunOutcome.Success -> "Desktop address updated to $normalized and synced"
                        is SyncRunOutcome.RetryableFailure -> "Desktop address updated to $normalized; sync error: ${outcome.message}"
                        else -> "Desktop address updated to $normalized"
                    }
                    onDone(true)
                }
                .onFailure { err ->
                    _statusBanner.value = err.message ?: "Unable to verify desktop at that IP address"
                    onDone(false)
                }
        }
    }

    fun rotateDeviceToken() {
        viewModelScope.launch {
            syncCoordinator.rotateDeviceToken()
                .onSuccess {
                    _pairedCredentials.value = vault.getPairedCredentials()
                    sseClient?.reconnectNow()
                    _statusBanner.value = "Device security token rotated"
                }
                .onFailure { err ->
                    _statusBanner.value = err.message ?: "Token rotation failed"
                }
        }
    }

    fun unpairDesktop(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            sseClient?.stop()
            syncCoordinator.unpairDevice()
                .onSuccess {
                    _pairedCredentials.value = null
                    _desktopBackups.value = emptyList()
                    _statusBanner.value = "Disconnected from desktop (local data preserved)"
                    onDone()
                }
                .onFailure { err ->
                    _statusBanner.value = err.message ?: "Unable to disconnect"
                }
        }
    }

    fun resolveConflictKeepServer(conflictId: String) {
        viewModelScope.launch {
            syncCoordinator.resolveConflictKeepServer(conflictId)
                .onSuccess { _statusBanner.value = "Applied desktop version" }
                .onFailure { err -> _statusBanner.value = err.message ?: "Failed to resolve conflict" }
        }
    }

    fun resolveConflictKeepLocal(conflictId: String) {
        viewModelScope.launch {
            syncCoordinator.resolveConflictKeepLocal(conflictId)
                .onSuccess { _statusBanner.value = "Re-queued phone version for sync" }
                .onFailure { err -> _statusBanner.value = err.message ?: "Failed to resolve conflict" }
        }
    }

    fun refreshDesktopBackups() {
        viewModelScope.launch {
            syncCoordinator.fetchDesktopBackups()
                .onSuccess { _desktopBackups.value = it }
        }
    }

    fun triggerDesktopBackup() {
        viewModelScope.launch {
            syncCoordinator.triggerDesktopBackup()
                .onSuccess { meta ->
                    _statusBanner.value = "Desktop backup created (${meta.recordCount} records)"
                    refreshDesktopBackups()
                }
                .onFailure { err ->
                    _statusBanner.value = err.message ?: "Desktop backup failed"
                }
        }
    }

    // -----------------------------------------------------------------------
    // Guided Resumable Migration Wizard Actions
    // -----------------------------------------------------------------------

    fun preparePreMigrationBackup(
        passphrase: String,
        fileName: String,
        onReady: (Result<EncryptedBackupResult>) -> Unit
    ) {
        viewModelScope.launch {
            val result = runCatching {
                repository.exportEncryptedBackup(passphrase, fileName)
            }
            result.onSuccess {
                _migrationState.value = _migrationState.value.copy(
                    preBackupCompleted = true,
                    preBackupFileName = fileName,
                    error = null
                )
            }.onFailure { err ->
                _migrationState.value = _migrationState.value.copy(
                    error = err.message ?: "Pre-migration backup failed"
                )
            }
            onReady(result)
        }
    }

    fun selectLiveRoomMigrationSource() {
        _migrationState.value = _migrationState.value.copy(
            useEncryptedBackupSource = false,
            selectedBackupFileName = null,
            migrationSource = MigrationSource.RoomLive,
            preflight = null,
            report = null,
            error = null
        )
    }

    fun loadEncryptedBackupMigrationSource(bytes: ByteArray, passphrase: String, fileName: String) {
        viewModelScope.launch {
            _migrationState.value = _migrationState.value.copy(isBusy = true, error = null)
            runCatching {
                repository.decryptBackupSnapshot(bytes, passphrase)
            }.onSuccess { snapshot ->
                _migrationState.value = _migrationState.value.copy(
                    isBusy = false,
                    useEncryptedBackupSource = true,
                    selectedBackupFileName = fileName,
                    migrationSource = MigrationSource.EncryptedBackup(snapshot, fileName),
                    preflight = null,
                    report = null,
                    error = null
                )
                _statusBanner.value = "Verified backup snapshot (${snapshot.totalRecordCount()} records)"
            }.onFailure { err ->
                _migrationState.value = _migrationState.value.copy(
                    isBusy = false,
                    error = err.message ?: "Unable to decrypt backup file"
                )
            }
        }
    }

    fun runMigrationPreflight() {
        viewModelScope.launch {
            val current = _migrationState.value
            _migrationState.value = current.copy(isBusy = true, error = null)
            runCatching {
                migrationCoordinator.runPreflight(current.migrationSource)
            }.onSuccess { result ->
                _migrationState.value = _migrationState.value.copy(
                    isBusy = false,
                    preflight = result,
                    error = null
                )
            }.onFailure { err ->
                _migrationState.value = _migrationState.value.copy(
                    isBusy = false,
                    error = err.message ?: "Preflight check failed"
                )
            }
        }
    }

    fun startOrResumeMigrationTransfer(duplicateResolutions: Map<String, String>) {
        viewModelScope.launch {
            val current = _migrationState.value
            val batchId = current.preflight?.migrationBatchId
                ?: syncMeta.value.migrationBatchId
                ?: return@launch
            _migrationState.value = current.copy(isBusy = true, error = null)
            runCatching {
                migrationCoordinator.executeResumableTransfer(
                    source = current.migrationSource,
                    migrationBatchId = batchId,
                    duplicateResolutions = duplicateResolutions,
                    onProgress = { progress ->
                        _migrationState.value = _migrationState.value.copy(progress = progress)
                    }
                )
            }.onSuccess { report ->
                _migrationState.value = _migrationState.value.copy(
                    isBusy = false,
                    report = report,
                    error = null
                )
            }.onFailure { err ->
                _migrationState.value = _migrationState.value.copy(
                    isBusy = false,
                    error = "${err.message ?: "Transfer interrupted"}. Tap Resume to continue without duplicates."
                )
            }
        }
    }

    fun confirmMigrationSwitchToSharedMode(onDone: () -> Unit) {
        viewModelScope.launch {
            val report = _migrationState.value.report ?: return@launch
            _migrationState.value = _migrationState.value.copy(isBusy = true, error = null)
            runCatching {
                migrationCoordinator.confirmSwitchToSharedMode(report)
            }.onSuccess {
                _migrationState.value = _migrationState.value.copy(
                    isBusy = false,
                    completedSwitch = true
                )
                _statusBanner.value = "Switched to shared desktop database cleanly"
                syncCoordinator.syncNow()
                sseClient?.start()
                onDone()
            }.onFailure { err ->
                _migrationState.value = _migrationState.value.copy(
                    isBusy = false,
                    error = err.message ?: "Unable to finalize mode switch"
                )
            }
        }
    }

    fun resetMigrationWizard() {
        viewModelScope.launch {
            migrationCoordinator.resetInterruptedMigration()
            _migrationState.value = MigrationUiState()
        }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val graph = AppSyncGraph.getInstance(context)
                    return SyncViewModel(
                        syncStore = graph.syncStore,
                        vault = graph.credentialVault,
                        discovery = graph.discoveryManager,
                        syncCoordinator = graph.syncCoordinator,
                        migrationCoordinator = graph.migrationCoordinator,
                        repository = graph.repository,
                        sseClient = graph.sseClient
                    ) as T
                }
            }
        }
    }
}
