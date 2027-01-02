package com.example.data

import android.graphics.Bitmap
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID

sealed interface AddProductPhotoResult {
    data class Added(val entity: ProductPhotoEntity) : AddProductPhotoResult
    data class Duplicate(val existing: ProductPhotoEntity) : AddProductPhotoResult
    data class Error(val message: String) : AddProductPhotoResult
}

data class NotebookBackupPayload(
    val batches: List<NotebookImportBatchEntity>,
    val pages: List<NotebookPageEntity>,
    val entries: List<NotebookImportEntryEntity>
)

data class SmartLocalMetadataSnapshot(
    val photos: List<ProductPhotoEntity>,
    val notebookBatches: List<NotebookImportBatchEntity>,
    val notebookPages: List<NotebookPageEntity>,
    val notebookEntries: List<NotebookImportEntryEntity>,
    val voiceAudits: List<VoiceCommandAuditEntity>,
    val operationAudits: List<SmartOperationAuditEntity>,
    val verifiedUdhaarRecords: List<VerifiedUdhaarRecordEntity> = emptyList(),
    val udhaarDisputes: List<UdhaarDisputeEntity> = emptyList(),
    val customerAckPins: List<CustomerAckPinEntity> = emptyList()
)

/**
 * Coordinates local Room metadata storage (SmartLocalDatabase) with app-private image files
 * (AppPrivateImageStore). Ensures zero SQLite image blobs, SHA-256 deduplication, safe file
 * deletion when reference counts hit 0, and immutable confirmed operation auditing.
 */
class SmartMediaRepository(
    private val db: SmartLocalDatabase,
    private val imageStore: AppPrivateImageStore
) {
    private val photoDao = db.productPhotoDao()
    private val notebookDao = db.notebookImportDao()
    private val auditDao = db.smartAuditDao()
    private val udhaarDao = db.verifiedUdhaarDao()

    fun observeAllPhotos(): Flow<List<ProductPhotoEntity>> = photoDao.observeAllPhotos()
    fun observePhotosForProduct(productId: String): Flow<List<ProductPhotoEntity>> = photoDao.observePhotosForProduct(productId)
    fun observeNotebookBatches(): Flow<List<NotebookImportBatchEntity>> = notebookDao.observeBatches()
    fun observePagesForBatch(batchId: String): Flow<List<NotebookPageEntity>> = notebookDao.observePagesForBatch(batchId)
    fun observeEntriesForBatch(batchId: String): Flow<List<NotebookImportEntryEntity>> = notebookDao.observeEntriesForBatch(batchId)
    fun observeVoiceAudits(): Flow<List<VoiceCommandAuditEntity>> = auditDao.observeVoiceAudits()
    fun observeOperationAudits(): Flow<List<SmartOperationAuditEntity>> = auditDao.observeOperationAudits()

    fun resolvePhotoFile(relativePath: String) = imageStore.resolveSafeFile(relativePath)
    fun loadBitmap(relativePath: String): Bitmap? = imageStore.loadBitmap(relativePath)

    suspend fun getAllPhotosOnce(): List<ProductPhotoEntity> = withContext(Dispatchers.IO) {
        photoDao.getAllPhotosOnce()
    }

    suspend fun getPhotosForProduct(productId: String): List<ProductPhotoEntity> = withContext(Dispatchers.IO) {
        photoDao.getPhotosForProduct(productId)
    }

    suspend fun addProductPhoto(
        productId: String,
        bitmap: Bitmap,
        makePrimaryIfFirst: Boolean = true
    ): AddProductPhotoResult = withContext(Dispatchers.IO) {
        if (productId.isBlank()) {
            return@withContext AddProductPhotoResult.Error("Save the product first before attaching photos.")
        }
        runCatching {
            val saved = imageStore.saveProductBitmap(bitmap)
            val existingDup = photoDao.findDuplicateForProduct(productId, saved.sha256Hash)
            if (existingDup != null) {
                return@withContext AddProductPhotoResult.Duplicate(existingDup)
            }
            val currentPhotos = photoDao.getPhotosForProduct(productId)
            val isPrimary = makePrimaryIfFirst && currentPhotos.isEmpty()
            val entity = ProductPhotoEntity(
                id = "ph_${UUID.randomUUID().toString().take(12)}",
                productId = productId,
                relativePath = saved.relativePath,
                sha256Hash = saved.sha256Hash,
                visualSignature = saved.visualSignature,
                widthPx = saved.widthPx,
                heightPx = saved.heightPx,
                fileSizeBytes = saved.fileSizeBytes,
                isPrimary = isPrimary
            )
            val rowId = photoDao.insert(entity)
            if (rowId == -1L) {
                val dup = photoDao.findDuplicateForProduct(productId, saved.sha256Hash)
                if (dup != null) return@withContext AddProductPhotoResult.Duplicate(dup)
                return@withContext AddProductPhotoResult.Error("Could not save duplicate photo reference.")
            }
            auditDao.insertOperationAudit(
                SmartOperationAuditEntity(
                    opId = "op_${UUID.randomUUID().toString().take(12)}",
                    source = "PHOTO_CATALOG",
                    targetEntityType = "PRODUCT",
                    targetEntityId = productId,
                    summary = "Added product photo (${saved.widthPx}x${saved.heightPx})",
                    usedOnlineAi = false
                )
            )
            AddProductPhotoResult.Added(entity)
        }.getOrElse { AddProductPhotoResult.Error(it.message ?: "Failed to store product photo") }
    }

    suspend fun setPrimaryPhoto(productId: String, photoId: String) = withContext(Dispatchers.IO) {
        photoDao.setPrimaryPhoto(productId, photoId)
    }

    suspend fun replaceProductPhoto(
        oldPhoto: ProductPhotoEntity,
        newBitmap: Bitmap
    ): AddProductPhotoResult = withContext(Dispatchers.IO) {
        runCatching {
            val saved = imageStore.saveProductBitmap(newBitmap)
            val dup = photoDao.findDuplicateForProduct(oldPhoto.productId, saved.sha256Hash)
            if (dup != null && dup.id != oldPhoto.id) {
                return@withContext AddProductPhotoResult.Duplicate(dup)
            }
            val replacement = ProductPhotoEntity(
                id = "ph_${UUID.randomUUID().toString().take(12)}",
                productId = oldPhoto.productId,
                relativePath = saved.relativePath,
                sha256Hash = saved.sha256Hash,
                visualSignature = saved.visualSignature,
                widthPx = saved.widthPx,
                heightPx = saved.heightPx,
                fileSizeBytes = saved.fileSizeBytes,
                isPrimary = oldPhoto.isPrimary
            )
            photoDao.replacePhotoAtomically(oldPhoto.id, replacement)
            if (oldPhoto.relativePath != replacement.relativePath &&
                photoDao.countReferencesToPath(oldPhoto.relativePath) == 0
            ) {
                imageStore.deleteIfExists(oldPhoto.relativePath)
            }
            AddProductPhotoResult.Added(replacement)
        }.getOrElse { AddProductPhotoResult.Error(it.message ?: "Failed to replace photo") }
    }

    suspend fun deleteProductPhoto(photo: ProductPhotoEntity) = withContext(Dispatchers.IO) {
        photoDao.deleteById(photo.id)
        if (photo.isPrimary) {
            val remaining = photoDao.getPhotosForProduct(photo.productId)
            remaining.firstOrNull()?.let { nextPrimary ->
                photoDao.setPrimaryPhoto(photo.productId, nextPrimary.id)
            }
        }
        if (photoDao.countReferencesToPath(photo.relativePath) == 0) {
            imageStore.deleteIfExists(photo.relativePath)
        }
    }

    // --- Notebook Scanner Draft & Atomic Import ---

    suspend fun saveNotebookBatch(batch: NotebookImportBatchEntity) = withContext(Dispatchers.IO) {
        notebookDao.upsertBatch(batch)
    }

    suspend fun getNotebookBatch(batchId: String): NotebookImportBatchEntity? = withContext(Dispatchers.IO) {
        notebookDao.getBatchById(batchId)
    }

    suspend fun addNotebookPage(
        batchId: String,
        bitmap: Bitmap,
        pageOrder: Int
    ): NotebookPageEntity = withContext(Dispatchers.IO) {
        val original = imageStore.saveNotebookOriginalBitmap(bitmap)
        val page = NotebookPageEntity(
            pageId = "nbp_${UUID.randomUUID().toString().take(12)}",
            batchId = batchId,
            pageOrder = pageOrder,
            originalRelativePath = original.relativePath,
            processedRelativePath = original.relativePath,
            sha256Hash = original.sha256Hash
        )
        notebookDao.upsertPage(page)
        page
    }

    suspend fun saveProcessedNotebookPage(
        page: NotebookPageEntity,
        processedBitmap: Bitmap,
        rotationDegrees: Int,
        contrastLevel: Float
    ): NotebookPageEntity = withContext(Dispatchers.IO) {
        val saved = imageStore.saveNotebookProcessedBitmap(processedBitmap)
        val updated = page.copy(
            processedRelativePath = saved.relativePath,
            rotationDegrees = rotationDegrees,
            contrastLevel = contrastLevel
        )
        notebookDao.upsertPage(updated)
        updated
    }

    suspend fun updateNotebookPage(page: NotebookPageEntity) = withContext(Dispatchers.IO) {
        notebookDao.upsertPage(page)
    }

    suspend fun reorderNotebookPages(pages: List<NotebookPageEntity>) = withContext(Dispatchers.IO) {
        notebookDao.reorderPages(pages)
    }

    suspend fun deleteNotebookPage(page: NotebookPageEntity) = withContext(Dispatchers.IO) {
        notebookDao.deleteDraftEntriesForPage(page.batchId, page.pageId)
        notebookDao.deletePage(page.pageId)
        val remainingPaths = notebookDao.getAllPagesOnce()
            .flatMap { listOf(it.originalRelativePath, it.processedRelativePath) }
            .filter { it.isNotBlank() }
            .toSet()
        listOf(page.originalRelativePath, page.processedRelativePath)
            .distinct()
            .filter { it.isNotBlank() && it !in remainingPaths }
            .forEach { imageStore.deleteIfExists(it) }
    }

    suspend fun getPagesForBatch(batchId: String): List<NotebookPageEntity> = withContext(Dispatchers.IO) {
        notebookDao.getPagesForBatch(batchId)
    }

    suspend fun replaceDraftEntriesForPage(
        batchId: String,
        pageId: String,
        entries: List<NotebookImportEntryEntity>
    ) = withContext(Dispatchers.IO) {
        notebookDao.deleteDraftEntriesForPage(batchId, pageId)
        if (entries.isNotEmpty()) {
            notebookDao.upsertEntries(entries)
        }
    }

    suspend fun updateNotebookEntry(entry: NotebookImportEntryEntity) = withContext(Dispatchers.IO) {
        notebookDao.updateEntry(entry)
    }

    suspend fun getImportedNotebookFingerprints(): Set<String> = withContext(Dispatchers.IO) {
        notebookDao.getImportedFingerprints().toSet()
    }

    suspend fun commitNotebookImportAtomically(
        batch: NotebookImportBatchEntity,
        entries: List<NotebookImportEntryEntity>,
        usedOnlineAi: Boolean
    ) = withContext(Dispatchers.IO) {
        val confirmedAt = System.currentTimeMillis()
        val importedCount = entries.count { it.status == "IMPORTED" }
        val skippedCount = entries.count { it.status == "SKIPPED" || it.status == "EXCLUDED" }
        val finalBatch = batch.copy(
            status = "IMPORTED",
            entryCount = entries.size,
            importedCount = importedCount,
            skippedDuplicateCount = skippedCount,
            usedOnlineAi = usedOnlineAi,
            confirmedAtMillis = confirmedAt
        )
        val audit = SmartOperationAuditEntity(
            opId = "op_${UUID.randomUUID().toString().take(12)}",
            source = "NOTEBOOK_IMPORT",
            targetEntityType = "BATCH",
            targetEntityId = batch.batchId,
            summary = "Imported $importedCount notebook entries ($skippedCount skipped)",
            usedOnlineAi = usedOnlineAi,
            confirmedAtMillis = confirmedAt
        )
        notebookDao.commitImportAtomically(finalBatch, entries, audit, auditDao)
    }

    suspend fun cancelNotebookBatch(batch: NotebookImportBatchEntity) = withContext(Dispatchers.IO) {
        val pagesInBatch = notebookDao.getPagesForBatch(batch.batchId)
        pagesInBatch.forEach { page ->
            notebookDao.deleteDraftEntriesForPage(batch.batchId, page.pageId)
            notebookDao.deletePage(page.pageId)
        }
        val remainingPaths = notebookDao.getAllPagesOnce()
            .flatMap { listOf(it.originalRelativePath, it.processedRelativePath) }
            .filter { it.isNotBlank() }
            .toSet()
        pagesInBatch
            .flatMap { listOf(it.originalRelativePath, it.processedRelativePath) }
            .distinct()
            .filter { it.isNotBlank() && it !in remainingPaths }
            .forEach { imageStore.deleteIfExists(it) }
        notebookDao.upsertBatch(batch.copy(status = "CANCELLED"))
    }

    // --- Voice & Operation Audit ---

    suspend fun logVoiceAudit(audit: VoiceCommandAuditEntity) = withContext(Dispatchers.IO) {
        auditDao.upsertVoiceAudit(audit)
    }

    suspend fun isConfirmedVoiceFingerprintPresent(fingerprint: String): Boolean = withContext(Dispatchers.IO) {
        if (fingerprint.isBlank()) return@withContext false
        auditDao.findConfirmedVoiceByFingerprint(fingerprint) != null
    }

    suspend fun logOperationAudit(
        source: String,
        targetEntityType: String,
        targetEntityId: String,
        summary: String,
        usedOnlineAi: Boolean = false
    ) = withContext(Dispatchers.IO) {
        auditDao.insertOperationAudit(
            SmartOperationAuditEntity(
                opId = "op_${UUID.randomUUID().toString().take(12)}",
                source = source,
                targetEntityType = targetEntityType,
                targetEntityId = targetEntityId,
                summary = summary,
                usedOnlineAi = usedOnlineAi
            )
        )
    }

    // --- Verified Udhaar, Disputes, Customer ACK PINs & Signatures ---

    fun observeVerifiedUdhaar(userId: String): Flow<List<VerifiedUdhaarRecordEntity>> =
        udhaarDao.observeRecordsForUser(userId)

    fun observeDisputes(userId: String): Flow<List<UdhaarDisputeEntity>> =
        udhaarDao.observeDisputesForUser(userId)

    suspend fun getVerifiedUdhaarForUserOnce(userId: String): List<VerifiedUdhaarRecordEntity> = withContext(Dispatchers.IO) {
        udhaarDao.getRecordsForUserOnce(userId)
    }

    suspend fun getDisputesForUserOnce(userId: String): List<UdhaarDisputeEntity> = withContext(Dispatchers.IO) {
        udhaarDao.getDisputesForUserOnce(userId)
    }

    suspend fun saveVerifiedUdhaar(record: VerifiedUdhaarRecordEntity) = withContext(Dispatchers.IO) {
        udhaarDao.upsertRecord(record)
    }

    suspend fun supersedeAndSaveNewVersion(
        supersededOld: VerifiedUdhaarRecordEntity,
        newRecord: VerifiedUdhaarRecordEntity
    ) = withContext(Dispatchers.IO) {
        udhaarDao.supersedeAndInsertAtomically(supersededOld, newRecord)
    }

    suspend fun markVerifiedUdhaarSynced(ackId: String, status: String = "SYNCED") = withContext(Dispatchers.IO) {
        udhaarDao.markRecordSynced(ackId, status)
    }

    suspend fun saveDispute(dispute: UdhaarDisputeEntity) = withContext(Dispatchers.IO) {
        udhaarDao.upsertDispute(dispute)
    }

    suspend fun markDisputeSynced(disputeId: String) = withContext(Dispatchers.IO) {
        udhaarDao.markDisputeSynced(disputeId)
    }

    suspend fun getCustomerAckPin(userId: String, customerId: String): CustomerAckPinEntity? = withContext(Dispatchers.IO) {
        udhaarDao.getPinForCustomer(userId, customerId)
    }

    suspend fun saveCustomerAckPin(pin: CustomerAckPinEntity) = withContext(Dispatchers.IO) {
        udhaarDao.upsertPin(pin)
    }

    suspend fun deleteCustomerAckPin(userId: String, customerId: String) = withContext(Dispatchers.IO) {
        udhaarDao.deletePin(userId, customerId)
    }

    suspend fun saveSignatureBitmap(bitmap: Bitmap): StoredImageInfo = withContext(Dispatchers.IO) {
        imageStore.saveSignatureBitmap(bitmap)
    }

    // --- Backup Snapshot & Restore ---

    suspend fun exportMetadataSnapshot(): SmartLocalMetadataSnapshot = withContext(Dispatchers.IO) {
        SmartLocalMetadataSnapshot(
            photos = photoDao.getAllPhotosOnce(),
            notebookBatches = notebookDao.getAllBatchesOnce(),
            notebookPages = notebookDao.getAllPagesOnce(),
            notebookEntries = notebookDao.getAllEntriesOnce(),
            voiceAudits = auditDao.getAllVoiceAuditsOnce(),
            operationAudits = auditDao.getAllOperationAuditsOnce(),
            verifiedUdhaarRecords = udhaarDao.getAllRecordsOnce(),
            udhaarDisputes = udhaarDao.getAllDisputesOnce(),
            customerAckPins = udhaarDao.getAllPinsOnce()
        )
    }

    suspend fun restoreMetadataSnapshot(snapshot: SmartLocalMetadataSnapshot): Int = withContext(Dispatchers.IO) {
        var count = 0
        db.withTransaction {
            snapshot.photos.forEach { photo ->
                if (photoDao.insert(photo) != -1L) count++
            }
            snapshot.notebookBatches.forEach { batch ->
                notebookDao.upsertBatch(batch); count++
            }
            snapshot.notebookPages.forEach { page ->
                notebookDao.upsertPage(page); count++
            }
            if (snapshot.notebookEntries.isNotEmpty()) {
                notebookDao.upsertEntries(snapshot.notebookEntries)
                count += snapshot.notebookEntries.size
            }
            snapshot.voiceAudits.forEach { va ->
                auditDao.upsertVoiceAudit(va); count++
            }
            snapshot.operationAudits.forEach { op ->
                auditDao.insertOperationAudit(op); count++
            }
            snapshot.verifiedUdhaarRecords.forEach { rec ->
                udhaarDao.upsertRecord(rec); count++
            }
            snapshot.udhaarDisputes.forEach { disp ->
                udhaarDao.upsertDispute(disp); count++
            }
            snapshot.customerAckPins.forEach { pin ->
                udhaarDao.upsertPin(pin); count++
            }
        }
        count
    }

    suspend fun exportReferencedMediaPaths(snapshot: SmartLocalMetadataSnapshot): Set<String> = withContext(Dispatchers.IO) {
        buildSet {
            snapshot.photos.forEach { if (it.relativePath.isNotBlank()) add(it.relativePath) }
            snapshot.notebookPages.forEach {
                if (it.originalRelativePath.isNotBlank()) add(it.originalRelativePath)
                if (it.processedRelativePath.isNotBlank()) add(it.processedRelativePath)
            }
            snapshot.verifiedUdhaarRecords.forEach {
                if (it.signatureRelativePath.isNotBlank()) add(it.signatureRelativePath)
            }
        }
    }

    fun restoreMediaFile(relativePath: String, bytes: ByteArray): Boolean =
        imageStore.restoreRawBytes(relativePath, bytes)

    /**
     * Returns `true` if a new file was written, `false` if identical file already existed,
     * or `null` if rejected due to unsafe path, checksum mismatch, or I/O error.
     */
    fun restoreMediaFileVerified(
        relativePath: String,
        bytes: ByteArray,
        expectedSha256: String?
    ): Boolean? = imageStore.restoreRawBytesVerified(relativePath, bytes, expectedSha256)

    fun rollbackMediaFiles(newlyCreatedPaths: Collection<String>) {
        newlyCreatedPaths.forEach { rel ->
            runCatching { imageStore.deleteIfExists(rel) }
        }
    }
}
