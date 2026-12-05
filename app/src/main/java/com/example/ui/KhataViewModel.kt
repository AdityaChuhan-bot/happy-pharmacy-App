package com.example.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.backup.EncryptedBackupResult
import com.example.data.local.AccountEntity
import com.example.data.local.AppDatabase
import com.example.data.local.AuditLogEntity
import com.example.data.local.BackupHistoryEntity
import com.example.data.local.BusinessSettingsEntity
import com.example.data.local.InvoiceWithItems
import com.example.data.local.LedgerTransactionEntity
import com.example.data.local.TransactionWithAccount
import com.example.data.repository.FinancialReport
import com.example.data.repository.KhataRepository
import com.example.data.sync.AppSyncGraph
import com.example.domain.model.AccountCategory
import com.example.domain.model.InvoiceLineInput
import com.example.domain.model.PaymentMethod
import com.example.domain.model.TransactionType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.UUID

data class ReportUiState(
    val isLoading: Boolean = false,
    val report: FinancialReport? = null,
    val error: String? = null
)

class KhataViewModel(
    private val repository: KhataRepository
) : ViewModel() {

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _reportState = MutableStateFlow(ReportUiState())
    val reportState: StateFlow<ReportUiState> = _reportState.asStateFlow()

    val businessSettings: StateFlow<BusinessSettingsEntity> = repository.observeSettings()
        .map { it ?: BusinessSettingsEntity() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BusinessSettingsEntity())

    val customers: StateFlow<List<AccountEntity>> = repository.observeAccounts(AccountCategory.CUSTOMER)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val suppliers: StateFlow<List<AccountEntity>> = repository.observeAccounts(AccountCategory.SUPPLIER)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allAccounts: StateFlow<List<AccountEntity>> = repository.observeAllAccounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val totalReceivablesPaise: StateFlow<Long> = repository.observeTotalReceivables()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    val totalPayablesPaise: StateFlow<Long> = repository.observeTotalPayables()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    val todayTransactions: StateFlow<List<TransactionWithAccount>> = repository.observeTodayTransactions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentCustomerActivity: StateFlow<List<TransactionWithAccount>> =
        repository.observeRecentCustomerActivity(8)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentSupplierActivity: StateFlow<List<TransactionWithAccount>> =
        repository.observeRecentSupplierActivity(8)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val invoices: StateFlow<List<InvoiceWithItems>> = repository.observeInvoices()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val auditLogs: StateFlow<List<AuditLogEntity>> = repository.observeAuditLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val backupHistory: StateFlow<List<BackupHistoryEntity>> = repository.observeBackupHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            repository.ensureInitialized()
        }
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun postMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun observeAccount(accountId: String): Flow<AccountEntity?> = repository.observeAccount(accountId)

    fun observeAccountTransactions(accountId: String): Flow<List<LedgerTransactionEntity>> =
        repository.observeAccountTransactions(accountId)

    fun observeInvoice(invoiceId: String): Flow<InvoiceWithItems?> = repository.observeInvoice(invoiceId)

    fun createAccount(
        category: AccountCategory,
        name: String,
        phone: String,
        address: String,
        gstin: String,
        notes: String,
        onCreated: (AccountEntity) -> Unit = {}
    ) {
        viewModelScope.launch {
            runCatching {
                repository.createAccount(category, name, phone, address, gstin, notes)
            }.onSuccess { acc ->
                _snackbarMessage.value = "${acc.name} added"
                onCreated(acc)
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Unable to add account"
            }
        }
    }

    fun updateAccount(
        accountId: String,
        name: String,
        phone: String,
        address: String,
        gstin: String,
        notes: String,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            runCatching {
                repository.updateAccount(accountId, name, phone, address, gstin, notes)
            }.onSuccess {
                _snackbarMessage.value = "Account updated"
                onSuccess()
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Unable to update account"
            }
        }
    }

    fun postTransaction(
        accountId: String,
        type: TransactionType,
        amountPaise: Long,
        paymentMethod: PaymentMethod,
        description: String,
        transactionDateMs: Long,
        idempotencyKey: String,
        onResult: (Result<LedgerTransactionEntity>) -> Unit
    ) {
        viewModelScope.launch {
            val result = runCatching {
                repository.postLedgerTransaction(
                    accountId = accountId,
                    type = type,
                    amountPaise = amountPaise,
                    paymentMethod = paymentMethod,
                    description = description,
                    transactionDateMs = transactionDateMs,
                    idempotencyKey = idempotencyKey
                )
            }
            result.onSuccess {
                _snackbarMessage.value = "Transaction recorded"
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Transaction failed"
            }
            onResult(result)
        }
    }

    fun reverseTransaction(
        transactionId: String,
        reason: String,
        correctedAmountPaise: Long?,
        correctedDescription: String?,
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            runCatching {
                repository.reverseTransaction(
                    transactionId = transactionId,
                    reason = reason,
                    correctedAmountPaise = correctedAmountPaise,
                    correctedDescription = correctedDescription
                )
            }.onSuccess {
                _snackbarMessage.value = if (correctedAmountPaise != null) {
                    "Entry reversed and corrected with audit trail"
                } else {
                    "Entry reversed with audit trail"
                }
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Reversal failed"
            }
        }
    }

    fun createInvoice(
        customerAccountId: String?,
        patientName: String,
        patientAddress: String,
        patientPhone: String,
        doctorName: String,
        doctorRegNo: String,
        invoiceDateMs: Long,
        remark: String,
        lines: List<InvoiceLineInput>,
        postToCustomerKhata: Boolean,
        idempotencyKey: String = UUID.randomUUID().toString(),
        onCreated: (InvoiceWithItems) -> Unit
    ) {
        viewModelScope.launch {
            runCatching {
                repository.createInvoice(
                    customerAccountId = customerAccountId,
                    patientName = patientName,
                    patientAddress = patientAddress,
                    patientPhone = patientPhone,
                    doctorName = doctorName,
                    doctorRegNo = doctorRegNo,
                    invoiceDateMs = invoiceDateMs,
                    remark = remark,
                    lines = lines,
                    postToCustomerKhata = postToCustomerKhata,
                    idempotencyKey = idempotencyKey
                )
            }.onSuccess { created ->
                _snackbarMessage.value = "Invoice ${created.invoice.invoiceNumber} saved"
                onCreated(created)
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Unable to save invoice"
            }
        }
    }

    fun cancelInvoice(
        invoiceId: String,
        reason: String,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            runCatching {
                repository.cancelInvoice(invoiceId, reason)
            }.onSuccess { cancelled ->
                _snackbarMessage.value = "Invoice ${cancelled.invoice.invoiceNumber} cancelled with audit trail"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Unable to cancel invoice"
            }
        }
    }

    fun updateSettings(settings: BusinessSettingsEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            runCatching {
                repository.updateBusinessSettings(settings)
            }.onSuccess {
                _snackbarMessage.value = "Business settings saved"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Unable to save settings"
            }
        }
    }

    fun loadFinancialReport(daysBack: Int = 30) {
        viewModelScope.launch {
            _reportState.value = ReportUiState(isLoading = true)
            val now = System.currentTimeMillis()
            val fromMs = Calendar.getInstance().apply {
                timeInMillis = now
                add(Calendar.DAY_OF_YEAR, -daysBack)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            runCatching {
                repository.generateFinancialReport(fromMs, now)
            }.onSuccess { report ->
                _reportState.value = ReportUiState(isLoading = false, report = report)
            }.onFailure { err ->
                _reportState.value = ReportUiState(
                    isLoading = false,
                    error = err.message ?: "Unable to load report"
                )
            }
        }
    }

    fun exportEncryptedBackup(
        passphrase: String,
        fileName: String,
        onReady: (Result<EncryptedBackupResult>) -> Unit
    ) {
        viewModelScope.launch {
            val result = runCatching {
                repository.exportEncryptedBackup(passphrase, fileName)
            }
            result.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Backup export failed"
            }
            onReady(result)
        }
    }

    fun restoreEncryptedBackup(
        encryptedBytes: ByteArray,
        passphrase: String,
        fileName: String,
        onComplete: (Result<Int>) -> Unit
    ) {
        viewModelScope.launch {
            val result = runCatching {
                repository.restoreEncryptedBackup(encryptedBytes, passphrase, fileName)
            }
            result.onSuccess { count ->
                _snackbarMessage.value = "Restored $count records safely"
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Backup restore failed"
            }
            onComplete(result)
        }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val graph = AppSyncGraph.getInstance(context)
                    return KhataViewModel(graph.repository) as T
                }
            }
        }
    }
}
