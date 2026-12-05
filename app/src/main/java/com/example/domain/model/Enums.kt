package com.example.domain.model

enum class AccountCategory {
    CUSTOMER,
    SUPPLIER
}

enum class TransactionType {
    CUSTOMER_CREDIT,    // Increases customer receivable (+)
    CUSTOMER_PAYMENT,   // Decreases customer receivable (-)
    SUPPLIER_CREDIT,    // Increases supplier payable (+)
    SUPPLIER_PAYMENT,   // Decreases supplier payable (-)
    REVERSAL            // Offsetting entry for an existing transaction
}

enum class PaymentMethod(val label: String) {
    CASH("Cash"),
    UPI("UPI"),
    CARD("Card"),
    BANK_TRANSFER("Bank Transfer"),
    CREDIT_BILL("Credit Bill")
}

enum class SyncState {
    LOCAL_ONLY,
    PENDING_SYNC,
    SYNCED,
    CONFLICT
}

enum class InvoiceStatus {
    PROVISIONAL,
    FINAL,
    CANCELLED
}

enum class SyncMode {
    LOCAL_ONLY,
    MIGRATION_IN_PROGRESS,
    SHARED_ACTIVE
}

enum class SyncOpEntityType {
    ACCOUNT,
    TRANSACTION,
    REVERSAL,
    INVOICE,
    INVOICE_CANCEL,
    SETTINGS
}

enum class SyncOpAction {
    CREATE,
    UPDATE,
    REVERSE,
    CANCEL
}

enum class PendingSyncStatus {
    QUEUED,
    IN_FLIGHT,
    FAILED_RETRY,
    CONFLICT
}

enum class AuditAction {
    TXN_CREATED,
    TXN_REVERSED,
    ACCOUNT_CREATED,
    ACCOUNT_UPDATED,
    INVOICE_CREATED,
    INVOICE_CANCELLED,
    SETTINGS_UPDATED,
    BACKUP_EXPORTED,
    BACKUP_RESTORED,
    SYNC_MIGRATED
}

enum class BackupType {
    EXPORT,
    RESTORE
}

enum class CommunicationTemplate(val title: String, val subtitle: String) {
    OUTSTANDING_REMINDER(
        "Outstanding Payment Reminder",
        "Polite reminder with current receivable balance"
    ),
    PAYMENT_RECEIVED(
        "Payment Received Confirmation",
        "Confirm payment received and updated balance"
    ),
    CUSTOMER_STATEMENT(
        "Customer Account Statement",
        "Summarized ledger statement with recent entries"
    ),
    NEW_TRANSACTION(
        "New Transaction Notification",
        "Notify customer or supplier of latest entry"
    ),
    SUPPLIER_PAYMENT_CONFIRM(
        "Supplier Payment Confirmation",
        "Confirm payment made and remaining payable"
    )
}
