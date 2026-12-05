package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

class KhataTypeConverters {
    @TypeConverter fun fromAccountCategory(v: AccountCategory): String = v.name
    @TypeConverter fun toAccountCategory(v: String): AccountCategory = AccountCategory.valueOf(v)

    @TypeConverter fun fromTransactionType(v: TransactionType): String = v.name
    @TypeConverter fun toTransactionType(v: String): TransactionType = TransactionType.valueOf(v)

    @TypeConverter fun fromPaymentMethod(v: PaymentMethod): String = v.name
    @TypeConverter fun toPaymentMethod(v: String): PaymentMethod = PaymentMethod.valueOf(v)

    @TypeConverter fun fromSyncState(v: SyncState): String = v.name
    @TypeConverter fun toSyncState(v: String): SyncState = SyncState.valueOf(v)

    @TypeConverter fun fromInvoiceStatus(v: InvoiceStatus): String = v.name
    @TypeConverter fun toInvoiceStatus(v: String): InvoiceStatus = InvoiceStatus.valueOf(v)

    @TypeConverter fun fromSyncMode(v: SyncMode): String = v.name
    @TypeConverter fun toSyncMode(v: String): SyncMode = SyncMode.valueOf(v)

    @TypeConverter fun fromSyncOpEntityType(v: SyncOpEntityType): String = v.name
    @TypeConverter fun toSyncOpEntityType(v: String): SyncOpEntityType = SyncOpEntityType.valueOf(v)

    @TypeConverter fun fromSyncOpAction(v: SyncOpAction): String = v.name
    @TypeConverter fun toSyncOpAction(v: String): SyncOpAction = SyncOpAction.valueOf(v)

    @TypeConverter fun fromPendingSyncStatus(v: PendingSyncStatus): String = v.name
    @TypeConverter fun toPendingSyncStatus(v: String): PendingSyncStatus = PendingSyncStatus.valueOf(v)

    @TypeConverter fun fromAuditAction(v: AuditAction): String = v.name
    @TypeConverter fun toAuditAction(v: String): AuditAction = AuditAction.valueOf(v)

    @TypeConverter fun fromBackupType(v: BackupType): String = v.name
    @TypeConverter fun toBackupType(v: String): BackupType = BackupType.valueOf(v)
}

@Database(
    entities = [
        AccountEntity::class,
        LedgerTransactionEntity::class,
        InvoiceEntity::class,
        InvoiceItemEntity::class,
        BusinessSettingsEntity::class,
        AuditLogEntity::class,
        BackupHistoryEntity::class,
        PendingSyncOpEntity::class,
        SyncConflictEntity::class,
        SyncStateMetaEntity::class
    ],
    version = 3,
    exportSchema = false
)
@TypeConverters(KhataTypeConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun ledgerDao(): LedgerDao
    abstract fun invoiceDao(): InvoiceDao
    abstract fun settingsDao(): SettingsDao
    abstract fun auditDao(): AuditDao
    abstract fun backupHistoryDao(): BackupHistoryDao
    abstract fun pendingSyncDao(): PendingSyncDao
    abstract fun syncConflictDao(): SyncConflictDao
    abstract fun syncMetaDao(): SyncMetaDao

    companion object {
        private const val DB_NAME = "happy_pharmacy_khata.db"

        /**
         * Explicit non-destructive migration from Room v2 to v3.
         * Preserves all existing customer/supplier ledgers, invoices, settings, audit logs,
         * and backup history while adding sync version/revision metadata and offline queue tables.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Additive columns on existing tables
                db.execSQL("ALTER TABLE accounts ADD COLUMN recordVersion INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE accounts ADD COLUMN serverRevision INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE ledger_transactions ADD COLUMN serverRevision INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE invoices ADD COLUMN status TEXT NOT NULL DEFAULT 'FINAL'")
                db.execSQL("ALTER TABLE invoices ADD COLUMN isProvisional INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE invoices ADD COLUMN provisionalNumber TEXT")
                db.execSQL("ALTER TABLE invoices ADD COLUMN cancelledAtMs INTEGER")
                db.execSQL("ALTER TABLE invoices ADD COLUMN cancellationReason TEXT")
                db.execSQL("ALTER TABLE invoices ADD COLUMN reversalTransactionId TEXT")
                db.execSQL("ALTER TABLE invoices ADD COLUMN idempotencyKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE invoices ADD COLUMN serverRevision INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE invoices SET idempotencyKey = id WHERE idempotencyKey = ''")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_invoices_idempotencyKey ON invoices(idempotencyKey)")

                db.execSQL("ALTER TABLE business_settings ADD COLUMN recordVersion INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE business_settings ADD COLUMN serverRevision INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE audit_logs ADD COLUMN serverRevision INTEGER NOT NULL DEFAULT 0")

                // 2. Durable FIFO offline sync queue
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS pending_sync_ops (
                        opId TEXT NOT NULL PRIMARY KEY,
                        idempotencyKey TEXT NOT NULL,
                        entityType TEXT NOT NULL,
                        entityId TEXT NOT NULL,
                        operation TEXT NOT NULL,
                        payloadJson TEXT NOT NULL,
                        expectedVersion INTEGER,
                        status TEXT NOT NULL DEFAULT 'QUEUED',
                        attemptCount INTEGER NOT NULL DEFAULT 0,
                        nextRetryAtMs INTEGER NOT NULL DEFAULT 0,
                        lastError TEXT,
                        createdAtMs INTEGER NOT NULL,
                        updatedAtMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_pending_sync_ops_idempotencyKey ON pending_sync_ops(idempotencyKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_pending_sync_ops_status_createdAtMs ON pending_sync_ops(status, createdAtMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_pending_sync_ops_entityType_entityId ON pending_sync_ops(entityType, entityId)")

                // 3. Optimistic-concurrency conflict staging table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS sync_conflicts (
                        conflictId TEXT NOT NULL PRIMARY KEY,
                        entityType TEXT NOT NULL,
                        entityId TEXT NOT NULL,
                        entityLabel TEXT NOT NULL DEFAULT '',
                        localVersion INTEGER NOT NULL,
                        serverVersion INTEGER NOT NULL,
                        localPayloadJson TEXT NOT NULL,
                        serverPayloadJson TEXT NOT NULL,
                        detectedAtMs INTEGER NOT NULL,
                        resolved INTEGER NOT NULL DEFAULT 0,
                        resolutionChoice TEXT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_conflicts_resolved_detectedAtMs ON sync_conflicts(resolved, detectedAtMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_conflicts_entityType_entityId ON sync_conflicts(entityType, entityId)")

                // 4. Singleton sync & migration metadata
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS sync_state_meta (
                        id INTEGER NOT NULL PRIMARY KEY,
                        syncMode TEXT NOT NULL DEFAULT 'LOCAL_ONLY',
                        desktopDeviceId TEXT,
                        desktopName TEXT,
                        lastResolvedBaseUrl TEXT,
                        lastSyncCursor INTEGER NOT NULL DEFAULT 0,
                        lastSyncedAtMs INTEGER NOT NULL DEFAULT 0,
                        lastError TEXT,
                        certificateAlertMessage TEXT,
                        tokenRevoked INTEGER NOT NULL DEFAULT 0,
                        migrationBatchId TEXT,
                        migrationCompletedBatches INTEGER NOT NULL DEFAULT 0,
                        migrationTotalBatches INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("INSERT OR IGNORE INTO sync_state_meta (id, syncMode) VALUES (1, 'LOCAL_ONLY')")
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
