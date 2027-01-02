package com.example.core

import com.example.data.CustomerAckPinEntity
import com.example.data.NotebookImportBatchEntity
import com.example.data.NotebookImportEntryEntity
import com.example.data.NotebookPageEntity
import com.example.data.ProductPhotoEntity
import com.example.data.ShopBackupBundle
import com.example.data.SmartLocalMetadataSnapshot
import com.example.data.SmartOperationAuditEntity
import com.example.data.UdhaarDisputeEntity
import com.example.data.VerifiedUdhaarRecordEntity
import com.example.data.VoiceCommandAuditEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class DecodedSmartArchive(
    val shopBundle: ShopBackupBundle,
    val metadata: SmartLocalMetadataSnapshot,
    val mediaFiles: Map<String, ByteArray>,
    val mediaSha256ByPath: Map<String, String> = emptyMap(),
    val metadataSchemaVersion: Int = 1
)

/**
 * Encodes/decodes portable encrypted `.dukanbak` archives containing:
 * 1) `shop_backup.json` — Existing Dukan Firestore/shop ledger backup (RetailBackupCodec)
 * 2) `smart_local_metadata.json` — Room metadata (photos, notebook scans, voice & operation audits)
 * 3) `media/...` — Referenced app-private product and notebook image bytes
 *
 * Entire ZIP payload is encrypted using AES-256-GCM with PBKDF2-HMAC-SHA256 (BackupCryptoEngine).
 */
object SmartBackupArchiveCodec {
    private const val ENTRY_SHOP_JSON = "shop_backup.json"
    private const val ENTRY_SMART_META = "smart_local_metadata.json"
    private const val ENTRY_MEDIA_MANIFEST = "media_manifest.json"
    private const val MEDIA_PREFIX = "media/"
    private const val CURRENT_META_SCHEMA_VERSION = 2
    private const val MAX_ARCHIVE_ENTRIES = 5_000
    private const val MAX_SINGLE_ENTRY_BYTES = 25L * 1024L * 1024L
    private const val MAX_TOTAL_BYTES = 250L * 1024L * 1024L

    private fun isSafeArchiveRelativePath(relPath: String): Boolean =
        relPath.isNotBlank() &&
            !relPath.startsWith("/") &&
            !relPath.contains("..") &&
            !relPath.contains('\\') &&
            !relPath.contains('\u0000')

    private fun readEntryBytesBounded(
        zis: ZipInputStream,
        entryName: String,
        runningTotal: Long
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var entryBytes = 0L
        while (true) {
            val read = zis.read(buf)
            if (read < 0) break
            entryBytes += read
            if (entryBytes > MAX_SINGLE_ENTRY_BYTES) {
                throw SecurityException("Archive entry exceeds safe size limit: $entryName")
            }
            if (runningTotal + entryBytes > MAX_TOTAL_BYTES) {
                throw SecurityException("Backup archive exceeds safe size limit.")
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    fun encodeEncryptedArchive(
        passphrase: String,
        shopBundle: ShopBackupBundle,
        metadata: SmartLocalMetadataSnapshot,
        mediaBytesByRelativePath: Map<String, ByteArray>
    ): Result<ByteArray> = runCatching {
        val shopJson = RetailBackupCodec.encodeBackupBundle(shopBundle)
        val metaJson = encodeMetadataJson(metadata)
        val mediaManifest = JSONObject()

        val zipBytes = ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { zos ->
                zos.putNextEntry(ZipEntry(ENTRY_SHOP_JSON))
                zos.write(shopJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry(ENTRY_SMART_META))
                zos.write(metaJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                mediaBytesByRelativePath.forEach { (relPath, bytes) ->
                    if (isSafeArchiveRelativePath(relPath)) {
                        zos.putNextEntry(ZipEntry("$MEDIA_PREFIX$relPath"))
                        zos.write(bytes)
                        zos.closeEntry()
                        mediaManifest.put(relPath, IdempotencyKeys.sha256Hex(bytes))
                    }
                }

                zos.putNextEntry(ZipEntry(ENTRY_MEDIA_MANIFEST))
                zos.write(mediaManifest.toString().toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            out.toByteArray()
        }

        BackupCryptoEngine.encryptWithPassphrase(zipBytes, passphrase).getOrThrow()
    }

    fun decodeEncryptedArchive(
        encryptedBytes: ByteArray,
        passphrase: String
    ): Result<DecodedSmartArchive> = runCatching {
        val zipBytes = BackupCryptoEngine.decryptWithPassphrase(encryptedBytes, passphrase).getOrThrow()
        var shopJson = ""
        var metaJson = ""
        var manifestJson = ""
        val media = linkedMapOf<String, ByteArray>()

        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            var totalBytes = 0L
            var entryCount = 0
            while (entry != null) {
                entryCount++
                if (entryCount > MAX_ARCHIVE_ENTRIES) {
                    throw SecurityException("Backup archive contains too many entries.")
                }
                val name = entry.name
                if (!isSafeArchiveRelativePath(name)) {
                    throw SecurityException("Unsafe archive entry path detected: $name")
                }
                val content = readEntryBytesBounded(zis, name, totalBytes)
                totalBytes += content.size
                when {
                    name == ENTRY_SHOP_JSON -> shopJson = content.toString(Charsets.UTF_8)
                    name == ENTRY_SMART_META -> metaJson = content.toString(Charsets.UTF_8)
                    name == ENTRY_MEDIA_MANIFEST -> manifestJson = content.toString(Charsets.UTF_8)
                    name.startsWith(MEDIA_PREFIX) && !entry.isDirectory -> {
                        val rel = name.removePrefix(MEDIA_PREFIX)
                        if (isSafeArchiveRelativePath(rel)) {
                            media[rel] = content
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        require(shopJson.isNotBlank()) { "Archive is missing $ENTRY_SHOP_JSON." }
        val shopBundle = RetailBackupCodec.parseAndValidateBackup(shopJson).getOrThrow()
        val (metaVersion, metadata) = decodeAndValidateMetadataJson(metaJson.ifBlank { "{}" })

        val shaManifest = linkedMapOf<String, String>()
        if (manifestJson.isNotBlank()) {
            val manifestObj = runCatching { JSONObject(manifestJson) }
                .getOrElse { throw IllegalArgumentException("Corrupt $ENTRY_MEDIA_MANIFEST in archive.") }
            val keys = manifestObj.keys()
            while (keys.hasNext()) {
                val rel = keys.next()
                val expectedHash = manifestObj.optString(rel).lowercase()
                if (isSafeArchiveRelativePath(rel) && expectedHash.isNotBlank()) {
                    shaManifest[rel] = expectedHash
                    val actualBytes = media[rel]
                    if (actualBytes != null) {
                        val actualHash = IdempotencyKeys.sha256Hex(actualBytes)
                        if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                            throw IllegalStateException("Corrupted image file in backup archive: $rel")
                        }
                    }
                }
            }
        }

        DecodedSmartArchive(
            shopBundle = shopBundle,
            metadata = metadata,
            mediaFiles = media,
            mediaSha256ByPath = shaManifest,
            metadataSchemaVersion = metaVersion
        )
    }

    fun encodeMetadataJson(snapshot: SmartLocalMetadataSnapshot): String {
        val root = JSONObject()
        root.put("schemaVersion", CURRENT_META_SCHEMA_VERSION)

        root.put("photos", JSONArray().apply {
            snapshot.photos.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id)
                    put("productId", p.productId)
                    put("relativePath", p.relativePath)
                    put("sha256Hash", p.sha256Hash)
                    put("visualSignature", p.visualSignature)
                    put("widthPx", p.widthPx)
                    put("heightPx", p.heightPx)
                    put("fileSizeBytes", p.fileSizeBytes)
                    put("isPrimary", p.isPrimary)
                    put("createdAtMillis", p.createdAtMillis)
                })
            }
        })

        root.put("notebookBatches", JSONArray().apply {
            snapshot.notebookBatches.forEach { b ->
                put(JSONObject().apply {
                    put("batchId", b.batchId)
                    put("title", b.title)
                    put("status", b.status)
                    put("pageCount", b.pageCount)
                    put("entryCount", b.entryCount)
                    put("importedCount", b.importedCount)
                    put("skippedDuplicateCount", b.skippedDuplicateCount)
                    put("usedOnlineAi", b.usedOnlineAi)
                    put("createdAtMillis", b.createdAtMillis)
                    put("confirmedAtMillis", b.confirmedAtMillis)
                    put("notes", b.notes)
                })
            }
        })

        root.put("notebookPages", JSONArray().apply {
            snapshot.notebookPages.forEach { pg ->
                put(JSONObject().apply {
                    put("pageId", pg.pageId)
                    put("batchId", pg.batchId)
                    put("pageOrder", pg.pageOrder)
                    put("originalRelativePath", pg.originalRelativePath)
                    put("processedRelativePath", pg.processedRelativePath)
                    put("sha256Hash", pg.sha256Hash)
                    put("rotationDegrees", pg.rotationDegrees)
                    put("contrastLevel", pg.contrastLevel.toDouble())
                    put("ocrSource", pg.ocrSource)
                    put("ocrConfidence", pg.ocrConfidence)
                    put("ocrTextHash", pg.ocrTextHash)
                    put("createdAtMillis", pg.createdAtMillis)
                })
            }
        })

        root.put("notebookEntries", JSONArray().apply {
            snapshot.notebookEntries.forEach { e ->
                put(JSONObject().apply {
                    put("entryId", e.entryId)
                    put("batchId", e.batchId)
                    put("pageId", e.pageId)
                    put("entryKind", e.entryKind)
                    put("customerId", e.customerId)
                    put("customerNameRaw", e.customerNameRaw)
                    put("dateIso", e.dateIso)
                    put("productNameRaw", e.productNameRaw)
                    put("qty", e.qty)
                    put("unit", e.unit)
                    put("totalAmount", e.totalAmount)
                    put("paidAmount", e.paidAmount)
                    put("paymentMode", e.paymentMode)
                    put("balanceHint", e.balanceHint)
                    put("confidence", e.confidence)
                    put("uncertaintyFlags", e.uncertaintyFlags)
                    put("duplicateFingerprint", e.duplicateFingerprint)
                    put("isDuplicateFlagged", e.isDuplicateFlagged)
                    put("duplicateReason", e.duplicateReason)
                    put("status", e.status)
                    put("linkedLedgerId", e.linkedLedgerId)
                    put("notes", e.notes)
                })
            }
        })

        root.put("voiceAudits", JSONArray().apply {
            snapshot.voiceAudits.forEach { v ->
                put(JSONObject().apply {
                    put("auditId", v.auditId)
                    put("commandFingerprint", v.commandFingerprint)
                    put("transcriptText", v.transcriptText)
                    put("locale", v.locale)
                    put("triggerMode", v.triggerMode)
                    put("intentType", v.intentType)
                    put("resolvedEntitySummary", v.resolvedEntitySummary)
                    put("status", v.status)
                    put("resultMessage", v.resultMessage)
                    put("createdAtMillis", v.createdAtMillis)
                    put("confirmedAtMillis", v.confirmedAtMillis)
                })
            }
        })

        root.put("operationAudits", JSONArray().apply {
            snapshot.operationAudits.forEach { o ->
                put(JSONObject().apply {
                    put("opId", o.opId)
                    put("source", o.source)
                    put("targetEntityType", o.targetEntityType)
                    put("targetEntityId", o.targetEntityId)
                    put("summary", o.summary)
                    put("usedOnlineAi", o.usedOnlineAi)
                    put("confirmedAtMillis", o.confirmedAtMillis)
                })
            }
        })

        root.put("verifiedUdhaarRecords", JSONArray().apply {
            snapshot.verifiedUdhaarRecords.forEach { r ->
                put(JSONObject().apply {
                    put("ackId", r.ackId)
                    put("userId", r.userId)
                    put("billId", r.billId)
                    put("billNumber", r.billNumber)
                    put("billVersion", r.billVersion)
                    put("customerId", r.customerId)
                    put("customerName", r.customerName)
                    put("customerPhone", r.customerPhone)
                    put("status", r.status)
                    put("ackMethod", r.ackMethod)
                    put("itemsSnapshotJson", r.itemsSnapshotJson)
                    put("subtotal", r.subtotal)
                    put("discountAmount", r.discountAmount)
                    put("taxAmount", r.taxAmount)
                    put("totalBillAmount", r.totalBillAmount)
                    put("paidAtBillTime", r.paidAtBillTime)
                    put("previousOutstandingBalance", r.previousOutstandingBalance)
                    put("newCreditAmount", r.newCreditAmount)
                    put("consentStatement", r.consentStatement)
                    put("signatureRelativePath", r.signatureRelativePath)
                    put("signatureSha256", r.signatureSha256)
                    put("customerAckAtMillis", r.customerAckAtMillis)
                    put("shopkeeperUid", r.shopkeeperUid)
                    put("shopkeeperEmail", r.shopkeeperEmail)
                    put("shopkeeperConfirmedAtMillis", r.shopkeeperConfirmedAtMillis)
                    put("supersedesAckId", r.supersedesAckId)
                    put("supersededByAckId", r.supersededByAckId)
                    put("supersededReason", r.supersededReason)
                    put("receiptNumber", r.receiptNumber)
                    put("notes", r.notes)
                    put("syncStatus", r.syncStatus)
                    put("idempotencyKey", r.idempotencyKey)
                    put("createdAtMillis", r.createdAtMillis)
                    put("updatedAtMillis", r.updatedAtMillis)
                })
            }
        })

        root.put("udhaarDisputes", JSONArray().apply {
            snapshot.udhaarDisputes.forEach { d ->
                put(JSONObject().apply {
                    put("disputeId", d.disputeId)
                    put("userId", d.userId)
                    put("ackId", d.ackId)
                    put("billId", d.billId)
                    put("billNumber", d.billNumber)
                    put("billVersion", d.billVersion)
                    put("customerId", d.customerId)
                    put("customerName", d.customerName)
                    put("category", d.category)
                    put("status", d.status)
                    put("description", d.description)
                    put("resolutionNotes", d.resolutionNotes)
                    put("openedAtMillis", d.openedAtMillis)
                    put("updatedAtMillis", d.updatedAtMillis)
                    put("resolvedAtMillis", d.resolvedAtMillis)
                    put("syncStatus", d.syncStatus)
                    put("idempotencyKey", d.idempotencyKey)
                })
            }
        })

        root.put("customerAckPins", JSONArray().apply {
            snapshot.customerAckPins.forEach { p ->
                put(JSONObject().apply {
                    put("customerId", p.customerId)
                    put("userId", p.userId)
                    put("pinSaltBase64", p.pinSaltBase64)
                    put("pinHashBase64", p.pinHashBase64)
                    put("failedAttempts", p.failedAttempts)
                    put("lockedUntilMillis", p.lockedUntilMillis)
                    put("createdAtMillis", p.createdAtMillis)
                    put("updatedAtMillis", p.updatedAtMillis)
                })
            }
        })

        return root.toString()
    }

    private fun decodeAndValidateMetadataJson(raw: String): Pair<Int, SmartLocalMetadataSnapshot> {
        val trimmed = raw.trim().ifBlank { "{}" }
        require(trimmed.startsWith("{")) { "Corrupt smart metadata JSON: expected object." }
        val root = JSONObject(trimmed)
        val version = if (root.has("schemaVersion")) root.optInt("schemaVersion", 0) else 1
        require(version in 1..CURRENT_META_SCHEMA_VERSION) {
            "Unsupported smart metadata schema version ($version)."
        }
        listOf(
            "photos",
            "notebookBatches",
            "notebookPages",
            "notebookEntries",
            "voiceAudits",
            "operationAudits",
            "verifiedUdhaarRecords",
            "udhaarDisputes",
            "customerAckPins"
        ).forEach { key ->
            if (root.has(key) && !root.isNull(key)) {
                require(root.opt(key) is JSONArray) {
                    "Corrupt smart metadata section '$key': expected array."
                }
            }
        }
        return version to decodeMetadataJson(trimmed)
    }

    fun decodeMetadataJson(raw: String): SmartLocalMetadataSnapshot {
        val root = JSONObject(raw.ifBlank { "{}" })

        val photos = buildList {
            val arr = root.optJSONArray("photos") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    ProductPhotoEntity(
                        id = o.optString("id"),
                        productId = o.optString("productId"),
                        relativePath = o.optString("relativePath"),
                        sha256Hash = o.optString("sha256Hash"),
                        visualSignature = o.optString("visualSignature"),
                        widthPx = o.optInt("widthPx"),
                        heightPx = o.optInt("heightPx"),
                        fileSizeBytes = o.optLong("fileSizeBytes"),
                        isPrimary = o.optBoolean("isPrimary"),
                        createdAtMillis = o.optLong("createdAtMillis")
                    )
                )
            }
        }

        val batches = buildList {
            val arr = root.optJSONArray("notebookBatches") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    NotebookImportBatchEntity(
                        batchId = o.optString("batchId"),
                        title = o.optString("title"),
                        status = o.optString("status", "IMPORTED"),
                        pageCount = o.optInt("pageCount"),
                        entryCount = o.optInt("entryCount"),
                        importedCount = o.optInt("importedCount"),
                        skippedDuplicateCount = o.optInt("skippedDuplicateCount"),
                        usedOnlineAi = o.optBoolean("usedOnlineAi"),
                        createdAtMillis = o.optLong("createdAtMillis"),
                        confirmedAtMillis = o.optLong("confirmedAtMillis"),
                        notes = o.optString("notes")
                    )
                )
            }
        }

        val pages = buildList {
            val arr = root.optJSONArray("notebookPages") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    NotebookPageEntity(
                        pageId = o.optString("pageId"),
                        batchId = o.optString("batchId"),
                        pageOrder = o.optInt("pageOrder"),
                        originalRelativePath = o.optString("originalRelativePath"),
                        processedRelativePath = o.optString("processedRelativePath"),
                        sha256Hash = o.optString("sha256Hash"),
                        rotationDegrees = o.optInt("rotationDegrees"),
                        contrastLevel = o.optDouble("contrastLevel", 1.0).toFloat(),
                        ocrSource = o.optString("ocrSource", "MLKIT_ON_DEVICE"),
                        ocrConfidence = o.optString("ocrConfidence", "MEDIUM"),
                        ocrTextHash = o.optString("ocrTextHash"),
                        createdAtMillis = o.optLong("createdAtMillis")
                    )
                )
            }
        }

        val entries = buildList {
            val arr = root.optJSONArray("notebookEntries") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    NotebookImportEntryEntity(
                        entryId = o.optString("entryId"),
                        batchId = o.optString("batchId"),
                        pageId = o.optString("pageId"),
                        entryKind = o.optString("entryKind", "TRANSACTION"),
                        customerId = o.optString("customerId"),
                        customerNameRaw = o.optString("customerNameRaw"),
                        dateIso = o.optString("dateIso"),
                        productNameRaw = o.optString("productNameRaw"),
                        qty = o.optDouble("qty"),
                        unit = o.optString("unit"),
                        totalAmount = o.optDouble("totalAmount"),
                        paidAmount = o.optDouble("paidAmount"),
                        paymentMode = o.optString("paymentMode", "CREDIT"),
                        balanceHint = o.optDouble("balanceHint"),
                        confidence = o.optString("confidence", "LOW"),
                        uncertaintyFlags = o.optString("uncertaintyFlags"),
                        duplicateFingerprint = o.optString("duplicateFingerprint"),
                        isDuplicateFlagged = o.optBoolean("isDuplicateFlagged"),
                        duplicateReason = o.optString("duplicateReason"),
                        status = o.optString("status", "IMPORTED"),
                        linkedLedgerId = o.optString("linkedLedgerId"),
                        notes = o.optString("notes")
                    )
                )
            }
        }

        val voiceAudits = buildList {
            val arr = root.optJSONArray("voiceAudits") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    VoiceCommandAuditEntity(
                        auditId = o.optString("auditId"),
                        commandFingerprint = o.optString("commandFingerprint"),
                        transcriptText = o.optString("transcriptText"),
                        locale = o.optString("locale", "hi-IN"),
                        triggerMode = o.optString("triggerMode", "TAP_TO_TALK"),
                        intentType = o.optString("intentType", "UNKNOWN"),
                        resolvedEntitySummary = o.optString("resolvedEntitySummary"),
                        status = o.optString("status", "INFO"),
                        resultMessage = o.optString("resultMessage"),
                        createdAtMillis = o.optLong("createdAtMillis"),
                        confirmedAtMillis = o.optLong("confirmedAtMillis")
                    )
                )
            }
        }

        val opAudits = buildList {
            val arr = root.optJSONArray("operationAudits") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    SmartOperationAuditEntity(
                        opId = o.optString("opId"),
                        source = o.optString("source"),
                        targetEntityType = o.optString("targetEntityType"),
                        targetEntityId = o.optString("targetEntityId"),
                        summary = o.optString("summary"),
                        usedOnlineAi = o.optBoolean("usedOnlineAi"),
                        confirmedAtMillis = o.optLong("confirmedAtMillis")
                    )
                )
            }
        }

        val udhaarRecords = buildList {
            val arr = root.optJSONArray("verifiedUdhaarRecords") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    VerifiedUdhaarRecordEntity(
                        ackId = o.optString("ackId"),
                        userId = o.optString("userId"),
                        billId = o.optString("billId"),
                        billNumber = o.optString("billNumber"),
                        billVersion = o.optInt("billVersion", 1),
                        customerId = o.optString("customerId"),
                        customerName = o.optString("customerName"),
                        customerPhone = o.optString("customerPhone"),
                        status = o.optString("status", UdhaarAckStatus.PENDING),
                        ackMethod = o.optString("ackMethod", UdhaarAckMethod.NONE),
                        itemsSnapshotJson = o.optString("itemsSnapshotJson", "[]"),
                        subtotal = o.optDouble("subtotal", 0.0),
                        discountAmount = o.optDouble("discountAmount", 0.0),
                        taxAmount = o.optDouble("taxAmount", 0.0),
                        totalBillAmount = o.optDouble("totalBillAmount", 0.0),
                        paidAtBillTime = o.optDouble("paidAtBillTime", 0.0),
                        previousOutstandingBalance = o.optDouble("previousOutstandingBalance", 0.0),
                        newCreditAmount = o.optDouble("newCreditAmount", 0.0),
                        consentStatement = o.optString("consentStatement"),
                        signatureRelativePath = o.optString("signatureRelativePath"),
                        signatureSha256 = o.optString("signatureSha256"),
                        customerAckAtMillis = o.optLong("customerAckAtMillis", 0L),
                        shopkeeperUid = o.optString("shopkeeperUid"),
                        shopkeeperEmail = o.optString("shopkeeperEmail"),
                        shopkeeperConfirmedAtMillis = o.optLong("shopkeeperConfirmedAtMillis", 0L),
                        supersedesAckId = o.optString("supersedesAckId"),
                        supersededByAckId = o.optString("supersededByAckId"),
                        supersededReason = o.optString("supersededReason"),
                        receiptNumber = o.optString("receiptNumber"),
                        notes = o.optString("notes"),
                        syncStatus = o.optString("syncStatus", SyncStatus.LOCAL_QUEUED),
                        idempotencyKey = o.optString("idempotencyKey"),
                        createdAtMillis = o.optLong("createdAtMillis", 0L),
                        updatedAtMillis = o.optLong("updatedAtMillis", 0L)
                    )
                )
            }
        }

        val disputes = buildList {
            val arr = root.optJSONArray("udhaarDisputes") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    UdhaarDisputeEntity(
                        disputeId = o.optString("disputeId"),
                        userId = o.optString("userId"),
                        ackId = o.optString("ackId"),
                        billId = o.optString("billId"),
                        billNumber = o.optString("billNumber"),
                        billVersion = o.optInt("billVersion", 1),
                        customerId = o.optString("customerId"),
                        customerName = o.optString("customerName"),
                        category = o.optString("category", UdhaarDisputeCategory.OTHER_CLARIFICATION),
                        status = o.optString("status", UdhaarDisputeStatus.OPEN),
                        description = o.optString("description"),
                        resolutionNotes = o.optString("resolutionNotes"),
                        openedAtMillis = o.optLong("openedAtMillis", 0L),
                        updatedAtMillis = o.optLong("updatedAtMillis", 0L),
                        resolvedAtMillis = o.optLong("resolvedAtMillis", 0L),
                        syncStatus = o.optString("syncStatus", SyncStatus.LOCAL_QUEUED),
                        idempotencyKey = o.optString("idempotencyKey")
                    )
                )
            }
        }

        val pins = buildList {
            val arr = root.optJSONArray("customerAckPins") ?: return@buildList
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    CustomerAckPinEntity(
                        customerId = o.optString("customerId"),
                        userId = o.optString("userId"),
                        pinSaltBase64 = o.optString("pinSaltBase64"),
                        pinHashBase64 = o.optString("pinHashBase64"),
                        failedAttempts = o.optInt("failedAttempts", 0),
                        lockedUntilMillis = o.optLong("lockedUntilMillis", 0L),
                        createdAtMillis = o.optLong("createdAtMillis", 0L),
                        updatedAtMillis = o.optLong("updatedAtMillis", 0L)
                    )
                )
            }
        }

        return SmartLocalMetadataSnapshot(
            photos = photos,
            notebookBatches = batches,
            notebookPages = pages,
            notebookEntries = entries,
            voiceAudits = voiceAudits,
            operationAudits = opAudits,
            verifiedUdhaarRecords = udhaarRecords,
            udhaarDisputes = disputes,
            customerAckPins = pins
        )
    }
}
