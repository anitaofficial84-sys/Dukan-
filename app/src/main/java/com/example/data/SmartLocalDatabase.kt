package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface ProductPhotoDao {
    @Query("SELECT * FROM product_photos ORDER BY isPrimary DESC, createdAtMillis DESC")
    fun observeAllPhotos(): Flow<List<ProductPhotoEntity>>

    @Query("SELECT * FROM product_photos WHERE productId = :productId ORDER BY isPrimary DESC, createdAtMillis DESC")
    fun observePhotosForProduct(productId: String): Flow<List<ProductPhotoEntity>>

    @Query("SELECT * FROM product_photos WHERE productId = :productId ORDER BY isPrimary DESC, createdAtMillis DESC")
    suspend fun getPhotosForProduct(productId: String): List<ProductPhotoEntity>

    @Query("SELECT * FROM product_photos")
    suspend fun getAllPhotosOnce(): List<ProductPhotoEntity>

    @Query("SELECT * FROM product_photos WHERE productId = :productId AND sha256Hash = :sha256 LIMIT 1")
    suspend fun findDuplicateForProduct(productId: String, sha256: String): ProductPhotoEntity?

    @Query("SELECT * FROM product_photos WHERE sha256Hash = :sha256 LIMIT 1")
    suspend fun findByHash(sha256: String): ProductPhotoEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(photo: ProductPhotoEntity): Long

    @Query("UPDATE product_photos SET isPrimary = CASE WHEN id = :photoId THEN 1 ELSE 0 END WHERE productId = :productId")
    suspend fun setPrimaryPhoto(productId: String, photoId: String)

    @Query("DELETE FROM product_photos WHERE id = :photoId")
    suspend fun deleteById(photoId: String)

    @Query("SELECT COUNT(*) FROM product_photos WHERE relativePath = :relativePath")
    suspend fun countReferencesToPath(relativePath: String): Int

    @Transaction
    suspend fun replacePhotoAtomically(
        oldPhotoId: String,
        replacement: ProductPhotoEntity
    ) {
        deleteById(oldPhotoId)
        insert(replacement)
        if (replacement.isPrimary) {
            setPrimaryPhoto(replacement.productId, replacement.id)
        }
    }
}

@Dao
interface NotebookImportDao {
    @Query("SELECT * FROM notebook_import_batches ORDER BY createdAtMillis DESC")
    fun observeBatches(): Flow<List<NotebookImportBatchEntity>>

    @Query("SELECT * FROM notebook_import_batches")
    suspend fun getAllBatchesOnce(): List<NotebookImportBatchEntity>

    @Query("SELECT * FROM notebook_import_batches WHERE batchId = :batchId LIMIT 1")
    suspend fun getBatchById(batchId: String): NotebookImportBatchEntity?

    @Query("SELECT * FROM notebook_pages WHERE batchId = :batchId ORDER BY pageOrder ASC")
    fun observePagesForBatch(batchId: String): Flow<List<NotebookPageEntity>>

    @Query("SELECT * FROM notebook_pages")
    suspend fun getAllPagesOnce(): List<NotebookPageEntity>

    @Query("SELECT * FROM notebook_pages WHERE batchId = :batchId ORDER BY pageOrder ASC")
    suspend fun getPagesForBatch(batchId: String): List<NotebookPageEntity>

    @Query("SELECT * FROM notebook_import_entries WHERE batchId = :batchId ORDER BY entryId ASC")
    fun observeEntriesForBatch(batchId: String): Flow<List<NotebookImportEntryEntity>>

    @Query("SELECT * FROM notebook_import_entries")
    suspend fun getAllEntriesOnce(): List<NotebookImportEntryEntity>

    @Query("SELECT duplicateFingerprint FROM notebook_import_entries WHERE status = 'IMPORTED' AND duplicateFingerprint != ''")
    suspend fun getImportedFingerprints(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBatch(batch: NotebookImportBatchEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPage(page: NotebookPageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntries(entries: List<NotebookImportEntryEntity>)

    @Update
    suspend fun updateEntry(entry: NotebookImportEntryEntity)

    @Query("DELETE FROM notebook_pages WHERE pageId = :pageId")
    suspend fun deletePage(pageId: String)

    @Query("DELETE FROM notebook_import_entries WHERE batchId = :batchId AND pageId = :pageId AND status != 'IMPORTED'")
    suspend fun deleteDraftEntriesForPage(batchId: String, pageId: String)

    @Transaction
    suspend fun reorderPages(pages: List<NotebookPageEntity>) {
        pages.forEachIndexed { idx, page ->
            upsertPage(page.copy(pageOrder = idx))
        }
    }

    @Transaction
    suspend fun commitImportAtomically(
        batch: NotebookImportBatchEntity,
        entries: List<NotebookImportEntryEntity>,
        audit: SmartOperationAuditEntity,
        auditDao: SmartAuditDao
    ) {
        upsertBatch(batch)
        upsertEntries(entries)
        auditDao.insertOperationAudit(audit)
    }
}

@Dao
interface SmartAuditDao {
    @Query("SELECT * FROM voice_command_audits ORDER BY createdAtMillis DESC LIMIT 200")
    fun observeVoiceAudits(): Flow<List<VoiceCommandAuditEntity>>

    @Query("SELECT * FROM voice_command_audits ORDER BY createdAtMillis DESC")
    suspend fun getAllVoiceAuditsOnce(): List<VoiceCommandAuditEntity>

    @Query("SELECT * FROM smart_operation_audits ORDER BY confirmedAtMillis DESC LIMIT 300")
    fun observeOperationAudits(): Flow<List<SmartOperationAuditEntity>>

    @Query("SELECT * FROM smart_operation_audits ORDER BY confirmedAtMillis DESC")
    suspend fun getAllOperationAuditsOnce(): List<SmartOperationAuditEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVoiceAudit(audit: VoiceCommandAuditEntity)

    @Query("SELECT * FROM voice_command_audits WHERE commandFingerprint = :fp AND status = 'CONFIRMED' LIMIT 1")
    suspend fun findConfirmedVoiceByFingerprint(fp: String): VoiceCommandAuditEntity?

    // Append-only: never overwrite existing confirmed smart operation audit records
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOperationAudit(audit: SmartOperationAuditEntity)
}

@Dao
interface PendingSyncDao {
    @Query("SELECT * FROM pending_sync_mutations WHERE userId = :userId AND syncStatus != 'SYNCED' ORDER BY createdAtMillis ASC")
    fun observePendingForUser(userId: String): Flow<List<PendingSyncMutationEntity>>

    @Query("SELECT * FROM pending_sync_mutations WHERE userId = :userId ORDER BY createdAtMillis DESC LIMIT 250")
    fun observeAllForUser(userId: String): Flow<List<PendingSyncMutationEntity>>

    @Query("SELECT * FROM pending_sync_mutations WHERE userId = :userId AND syncStatus IN ('LOCAL_QUEUED', 'SYNCING', 'FAILED') ORDER BY createdAtMillis ASC")
    suspend fun getPendingForUserOnce(userId: String): List<PendingSyncMutationEntity>

    @Query("SELECT * FROM pending_sync_mutations WHERE idempotencyKey = :key LIMIT 1")
    suspend fun getByKey(key: String): PendingSyncMutationEntity?

    @Query("SELECT * FROM pending_sync_mutations WHERE userId = :userId AND operationType = :opType AND targetEntityId = :targetId LIMIT 1")
    suspend fun findByOperationAndTarget(userId: String, opType: String, targetId: String): PendingSyncMutationEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(entity: PendingSyncMutationEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PendingSyncMutationEntity)

    @Query(
        """
        UPDATE pending_sync_mutations
        SET firestoreDispatched = :dispatched,
            syncStatus = :status,
            attemptCount = :attemptCount,
            lastAttemptAtMillis = :lastAttemptAtMillis,
            nextRetryAtMillis = :nextRetryAtMillis,
            lastError = :lastError
        WHERE idempotencyKey = :key AND syncStatus != 'SYNCED'
        """
    )
    suspend fun updateAttemptState(
        key: String,
        dispatched: Boolean,
        status: String,
        attemptCount: Int,
        lastAttemptAtMillis: Long,
        nextRetryAtMillis: Long,
        lastError: String
    )

    @Query(
        """
        UPDATE pending_sync_mutations
        SET syncStatus = 'SYNCED',
            firestoreDispatched = 1,
            syncedAtMillis = :syncedAtMillis,
            lastError = ''
        WHERE idempotencyKey = :key
        """
    )
    suspend fun markSynced(key: String, syncedAtMillis: Long)
}

@Dao
interface VerifiedUdhaarDao {
    @Query("SELECT * FROM verified_udhaar_records WHERE userId = :userId ORDER BY createdAtMillis DESC")
    fun observeRecordsForUser(userId: String): Flow<List<VerifiedUdhaarRecordEntity>>

    @Query("SELECT * FROM verified_udhaar_records WHERE userId = :userId ORDER BY createdAtMillis DESC")
    suspend fun getRecordsForUserOnce(userId: String): List<VerifiedUdhaarRecordEntity>

    @Query("SELECT * FROM verified_udhaar_records ORDER BY createdAtMillis DESC")
    suspend fun getAllRecordsOnce(): List<VerifiedUdhaarRecordEntity>

    @Query("SELECT * FROM verified_udhaar_records WHERE ackId = :ackId LIMIT 1")
    suspend fun getRecordById(ackId: String): VerifiedUdhaarRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecord(record: VerifiedUdhaarRecordEntity)

    @Transaction
    suspend fun supersedeAndInsertAtomically(
        supersededOld: VerifiedUdhaarRecordEntity,
        newRecord: VerifiedUdhaarRecordEntity
    ) {
        upsertRecord(supersededOld)
        upsertRecord(newRecord)
    }

    @Query("UPDATE verified_udhaar_records SET syncStatus = :status WHERE ackId = :ackId")
    suspend fun markRecordSynced(ackId: String, status: String = "SYNCED")

    @Query("SELECT * FROM udhaar_disputes WHERE userId = :userId ORDER BY openedAtMillis DESC")
    fun observeDisputesForUser(userId: String): Flow<List<UdhaarDisputeEntity>>

    @Query("SELECT * FROM udhaar_disputes WHERE userId = :userId ORDER BY openedAtMillis DESC")
    suspend fun getDisputesForUserOnce(userId: String): List<UdhaarDisputeEntity>

    @Query("SELECT * FROM udhaar_disputes ORDER BY openedAtMillis DESC")
    suspend fun getAllDisputesOnce(): List<UdhaarDisputeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDispute(dispute: UdhaarDisputeEntity)

    @Query("UPDATE udhaar_disputes SET syncStatus = 'SYNCED' WHERE disputeId = :disputeId")
    suspend fun markDisputeSynced(disputeId: String)

    @Query("SELECT * FROM customer_ack_pins WHERE userId = :userId AND customerId = :customerId LIMIT 1")
    suspend fun getPinForCustomer(userId: String, customerId: String): CustomerAckPinEntity?

    @Query("SELECT * FROM customer_ack_pins")
    suspend fun getAllPinsOnce(): List<CustomerAckPinEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPin(pin: CustomerAckPinEntity)

    @Query("DELETE FROM customer_ack_pins WHERE userId = :userId AND customerId = :customerId")
    suspend fun deletePin(userId: String, customerId: String)
}

@Database(
    entities = [
        ProductPhotoEntity::class,
        NotebookImportBatchEntity::class,
        NotebookPageEntity::class,
        NotebookImportEntryEntity::class,
        VoiceCommandAuditEntity::class,
        SmartOperationAuditEntity::class,
        PendingSyncMutationEntity::class,
        VerifiedUdhaarRecordEntity::class,
        UdhaarDisputeEntity::class,
        CustomerAckPinEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class SmartLocalDatabase : RoomDatabase() {
    abstract fun productPhotoDao(): ProductPhotoDao
    abstract fun notebookImportDao(): NotebookImportDao
    abstract fun smartAuditDao(): SmartAuditDao
    abstract fun pendingSyncDao(): PendingSyncDao
    abstract fun verifiedUdhaarDao(): VerifiedUdhaarDao

    companion object {
        const val DB_NAME = "dukan_smart_local.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_sync_mutations` (
                        `idempotencyKey` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `operationType` TEXT NOT NULL,
                        `targetEntityType` TEXT NOT NULL,
                        `targetEntityId` TEXT NOT NULL,
                        `secondaryEntityIdsJson` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        `firestoreDispatched` INTEGER NOT NULL,
                        `bankVerified` INTEGER NOT NULL,
                        `attemptCount` INTEGER NOT NULL,
                        `lastAttemptAtMillis` INTEGER NOT NULL,
                        `nextRetryAtMillis` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `syncedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`idempotencyKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_sync_mutations_userId_syncStatus` ON `pending_sync_mutations` (`userId`, `syncStatus`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_sync_mutations_createdAtMillis` ON `pending_sync_mutations` (`createdAtMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_sync_mutations_operationType_targetEntityId` ON `pending_sync_mutations` (`operationType`, `targetEntityId`)"
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `verified_udhaar_records` (
                        `ackId` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `billId` TEXT NOT NULL,
                        `billNumber` TEXT NOT NULL,
                        `billVersion` INTEGER NOT NULL,
                        `customerId` TEXT NOT NULL,
                        `customerName` TEXT NOT NULL,
                        `customerPhone` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `ackMethod` TEXT NOT NULL,
                        `itemsSnapshotJson` TEXT NOT NULL,
                        `subtotal` REAL NOT NULL,
                        `discountAmount` REAL NOT NULL,
                        `taxAmount` REAL NOT NULL,
                        `totalBillAmount` REAL NOT NULL,
                        `paidAtBillTime` REAL NOT NULL,
                        `previousOutstandingBalance` REAL NOT NULL,
                        `newCreditAmount` REAL NOT NULL,
                        `consentStatement` TEXT NOT NULL,
                        `signatureRelativePath` TEXT NOT NULL,
                        `signatureSha256` TEXT NOT NULL,
                        `customerAckAtMillis` INTEGER NOT NULL,
                        `shopkeeperUid` TEXT NOT NULL,
                        `shopkeeperEmail` TEXT NOT NULL,
                        `shopkeeperConfirmedAtMillis` INTEGER NOT NULL,
                        `supersedesAckId` TEXT NOT NULL,
                        `supersededByAckId` TEXT NOT NULL,
                        `supersededReason` TEXT NOT NULL,
                        `receiptNumber` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        `idempotencyKey` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`ackId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_verified_udhaar_records_userId` ON `verified_udhaar_records` (`userId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_verified_udhaar_records_billId` ON `verified_udhaar_records` (`billId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_verified_udhaar_records_customerId` ON `verified_udhaar_records` (`customerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_verified_udhaar_records_status` ON `verified_udhaar_records` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_verified_udhaar_records_createdAtMillis` ON `verified_udhaar_records` (`createdAtMillis`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_verified_udhaar_records_billId_billVersion` ON `verified_udhaar_records` (`billId`, `billVersion`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `udhaar_disputes` (
                        `disputeId` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `ackId` TEXT NOT NULL,
                        `billId` TEXT NOT NULL,
                        `billNumber` TEXT NOT NULL,
                        `billVersion` INTEGER NOT NULL,
                        `customerId` TEXT NOT NULL,
                        `customerName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `resolutionNotes` TEXT NOT NULL,
                        `openedAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        `resolvedAtMillis` INTEGER NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        `idempotencyKey` TEXT NOT NULL,
                        PRIMARY KEY(`disputeId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_udhaar_disputes_userId` ON `udhaar_disputes` (`userId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_udhaar_disputes_ackId` ON `udhaar_disputes` (`ackId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_udhaar_disputes_billId` ON `udhaar_disputes` (`billId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_udhaar_disputes_customerId` ON `udhaar_disputes` (`customerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_udhaar_disputes_status` ON `udhaar_disputes` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_udhaar_disputes_openedAtMillis` ON `udhaar_disputes` (`openedAtMillis`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `customer_ack_pins` (
                        `customerId` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `pinSaltBase64` TEXT NOT NULL,
                        `pinHashBase64` TEXT NOT NULL,
                        `failedAttempts` INTEGER NOT NULL,
                        `lockedUntilMillis` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`userId`, `customerId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customer_ack_pins_userId` ON `customer_ack_pins` (`userId`)")
            }
        }

        /**
         * Explicit non-destructive migration registry.
         * Never call fallbackToDestructiveMigration().
         */
        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3
        )

        @Volatile
        private var INSTANCE: SmartLocalDatabase? = null

        fun getInstance(context: Context): SmartLocalDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SmartLocalDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

