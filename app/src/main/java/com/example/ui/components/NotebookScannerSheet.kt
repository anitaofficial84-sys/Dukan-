package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.core.CameraCaptureHelper
import com.example.core.LocalOcrEngine
import com.example.core.NotebookOcrParser
import com.example.data.AppPrivateImageStore
import com.example.data.Bill
import com.example.data.Customer
import com.example.data.LedgerEntry
import com.example.data.NotebookAiPageDraft
import com.example.data.NotebookImportBatchEntity
import com.example.data.NotebookImportEntryEntity
import com.example.data.NotebookPageEntity
import com.example.core.roundTwo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Module 3: Physical Khata Notebook Scanner dialog.
 * - Multi-page capture (Camera or Photo Picker — zero broad storage permission)
 * - Reorder pages, rotate 90°, crop margins, enhance readability contrast
 * - On-device ML Kit Devanagari + Latin OCR first
 * - Optional AI handwriting fallback gated by a SEPARATE explicit financial-data privacy dialog
 * - Manual review with uncertainty highlights, Opening Balance vs Transaction toggle, Cash/UPI/Credit selector
 * - Duplicate warnings & atomic import into Customer Khata ledger (`source = NOTEBOOK_IMPORT`)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotebookScannerSheet(
    customers: List<Customer>,
    existingLedger: List<LedgerEntry>,
    existingBills: List<Bill>,
    resolvePhotoFile: (String) -> File?,
    loadBitmap: (String) -> Bitmap?,
    decodeUri: (Uri) -> Bitmap?,
    onCreateDraftBatch: suspend (NotebookImportBatchEntity) -> Unit,
    onAddPage: suspend (batchId: String, bitmap: Bitmap, order: Int) -> NotebookPageEntity,
    onSaveProcessedPage: suspend (NotebookPageEntity, Bitmap, Int, Float) -> NotebookPageEntity,
    onReorderPages: suspend (List<NotebookPageEntity>) -> Unit,
    onDeletePage: suspend (NotebookPageEntity) -> Unit,
    onReplaceDraftEntries: suspend (batchId: String, pageId: String, List<NotebookImportEntryEntity>) -> Unit,
    onGetImportedFingerprints: suspend () -> Set<String>,
    onRequestNotebookAiFallback: suspend (Bitmap) -> Result<NotebookAiPageDraft>,
    onCommitImport: suspend (NotebookImportBatchEntity, List<NotebookImportEntryEntity>, Boolean) -> Result<String>,
    onCancelBatch: suspend (NotebookImportBatchEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var batch by remember {
        mutableStateOf(
            NotebookImportBatchEntity(
                batchId = "nb_${UUID.randomUUID().toString().take(10)}",
                title = "Khata Notebook Import"
            )
        )
    }
    var pages by remember { mutableStateOf<List<NotebookPageEntity>>(emptyList()) }
    var selectedPageId by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<NotebookImportEntryEntity>>(emptyList()) }
    var usedOnlineAi by remember { mutableStateOf(false) }

    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Add 1 or more photos of your paper Khata notebook.") }
    var errorText by remember { mutableStateOf("") }
    var showFinancialAiConsent by remember { mutableStateOf(false) }
    var showCropControls by remember { mutableStateOf(false) }
    var cropMarginByPage by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    var contrastLevelByPage by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    var pendingRotation by remember { mutableIntStateOf(0) }

    var importedFingerprints by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(Unit) {
        onCreateDraftBatch(batch)
        importedFingerprints = runCatching { onGetImportedFingerprints() }.getOrDefault(emptySet())
    }

    val selectedPage = pages.firstOrNull { it.pageId == selectedPageId } ?: pages.firstOrNull()

    fun appendPageFromBitmap(bmp: Bitmap) {
        scope.launch {
            isProcessing = true
            errorText = ""
            val page = onAddPage(batch.batchId, bmp, pages.size)
            val updated = pages + page
            pages = updated
            selectedPageId = page.pageId
            statusText = "Page ${updated.size} saved privately. Crop/rotate if needed, then tap Run Local OCR."
            isProcessing = false
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { ok ->
        val uri = pendingCaptureUri
        pendingCaptureUri = null
        if (ok && uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    decodeUri(uri).also { CameraCaptureHelper.deleteTempCaptureUri(context, uri) }
                }
                if (bmp != null) appendPageFromBitmap(bmp) else errorText = "Could not open photo."
            }
        } else {
            CameraCaptureHelper.deleteTempCaptureUri(context, uri)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = CameraCaptureHelper.createTempCaptureUri(context, "notebook")
            pendingCaptureUri = uri
            takePictureLauncher.launch(uri)
        } else {
            errorText = "Camera permission is required to capture notebook pages."
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { decodeUri(uri) }
                if (bmp != null) appendPageFromBitmap(bmp) else errorText = "Could not read selected image."
            }
        }
    }

    fun launchCamera() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            val uri = CameraCaptureHelper.createTempCaptureUri(context, "notebook")
            pendingCaptureUri = uri
            takePictureLauncher.launch(uri)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val selectedCropMargin = selectedPage?.let { cropMarginByPage[it.pageId] } ?: 0f
    val selectedContrastLevel = selectedPage?.let { contrastLevelByPage[it.pageId] } ?: 1.25f

    fun applyEditsToSelectedPage(rotateDelta: Int = 0, applyContrast: Boolean = false) {
        val page = selectedPage ?: return
        val cropMargin = cropMarginByPage[page.pageId] ?: 0f
        val contrastLevel = contrastLevelByPage[page.pageId] ?: 1.25f
        scope.launch {
            isProcessing = true
            errorText = ""
            val newRotation = ((page.rotationDegrees + rotateDelta) % 360 + 360) % 360
            pendingRotation = newRotation
            val working = withContext(Dispatchers.IO) {
                val orig = loadBitmap(page.originalRelativePath) ?: return@withContext null
                var bmp = AppPrivateImageStore.rotateBitmap(orig, newRotation)
                if (bmp !== orig && !orig.isRecycled) orig.recycle()
                if (cropMargin > 0.01f) {
                    val cropped = AppPrivateImageStore.cropNormalized(
                        bmp,
                        cropMargin,
                        cropMargin,
                        1f - cropMargin,
                        1f - cropMargin
                    )
                    if (cropped !== bmp && !bmp.isRecycled) bmp.recycle()
                    bmp = cropped
                }
                if (applyContrast || contrastLevel != 1.0f) {
                    val enhanced = AppPrivateImageStore.enhanceNotebookReadability(bmp, contrast = contrastLevel)
                    if (enhanced !== bmp && !bmp.isRecycled) bmp.recycle()
                    bmp = enhanced
                }
                bmp
            }
            if (working == null) {
                errorText = "Original page image could not be loaded."
                isProcessing = false
                return@launch
            }
            val saved = try {
                onSaveProcessedPage(page, working, newRotation, contrastLevel)
            } finally {
                if (!working.isRecycled) working.recycle()
            }
            pages = pages.map { if (it.pageId == saved.pageId) saved else it }
            statusText = "Updated page ${saved.pageOrder + 1} (original photo preserved)."
            isProcessing = false
        }
    }

    fun runLocalOcrOnPage(page: NotebookPageEntity) {
        scope.launch {
            isProcessing = true
            errorText = ""
            statusText = "Reading Devanagari + English text on device..."
            val bmp = withContext(Dispatchers.IO) {
                loadBitmap(page.processedRelativePath.ifBlank { page.originalRelativePath })
            }
            if (bmp == null) {
                errorText = "Page image missing."
                isProcessing = false
                return@launch
            }
            val ocrRes = LocalOcrEngine.extractMixedScriptText(bmp)
            ocrRes.onSuccess { result ->
                val fingerprints = onGetImportedFingerprints()
                importedFingerprints = fingerprints
                val parsed = withContext(Dispatchers.Default) {
                    NotebookOcrParser.parseOcrLines(
                        batchId = batch.batchId,
                        pageId = page.pageId,
                        lines = result.lines,
                        existingCustomers = customers,
                        existingLedger = existingLedger,
                        existingBills = existingBills,
                        existingImportedFingerprints = fingerprints
                    )
                }
                onReplaceDraftEntries(batch.batchId, page.pageId, parsed)
                entries = entries.filterNot { it.pageId == page.pageId } + parsed
                statusText = if (parsed.isEmpty()) {
                    "Local OCR (${result.scriptSummary}) found no clear ledger rows. Try Enhance Readability, or use optional AI fallback."
                } else {
                    "Found ${parsed.size} draft row(s) (${result.scriptSummary}). Review highlighted fields carefully."
                }
            }.onFailure { err ->
                errorText = err.message ?: "Local OCR failed."
            }
            isProcessing = false
        }
    }

    fun runConsentedNotebookAi(page: NotebookPageEntity) {
        scope.launch {
            isProcessing = true
            errorText = ""
            statusText = "Reading cropped notebook page with consented AI..."
            val bmp = withContext(Dispatchers.IO) {
                loadBitmap(page.processedRelativePath.ifBlank { page.originalRelativePath })
            }
            if (bmp == null) {
                errorText = "Page image missing."
                isProcessing = false
                return@launch
            }
            val aiRes = onRequestNotebookAiFallback(bmp)
            aiRes.onSuccess { draft ->
                usedOnlineAi = true
                val fingerprints = onGetImportedFingerprints()
                importedFingerprints = fingerprints
                val parsed = withContext(Dispatchers.Default) {
                    NotebookOcrParser.fromAiDraft(
                        batchId = batch.batchId,
                        pageId = page.pageId,
                        draft = draft,
                        existingCustomers = customers,
                        existingLedger = existingLedger,
                        existingBills = existingBills,
                        existingImportedFingerprints = fingerprints
                    )
                }
                onReplaceDraftEntries(batch.batchId, page.pageId, parsed)
                entries = entries.filterNot { it.pageId == page.pageId } + parsed
                statusText = "AI extracted ${parsed.size} suggestion(s) (${draft.overallConfidence}). Check every amount & customer before importing."
            }.onFailure { err ->
                errorText = err.message ?: "AI notebook reading unavailable right now."
            }
            isProcessing = false
        }
    }

    // Separate explicit financial-data consent dialog for notebook pages
    if (showFinancialAiConsent && selectedPage != null) {
        AlertDialog(
            onDismissRequest = { showFinancialAiConsent = false },
            icon = { Icon(Icons.Rounded.WarningAmber, contentDescription = null) },
            title = { Text("Financial Data Privacy Consent") },
            text = {
                Text(
                    "Your Khata notebook page contains customer names and financial ledger records. " +
                        "If you allow this, ONLY the cropped/processed image of Page ${selectedPage.pageOrder + 1} " +
                        "will be sent to Firebase AI Logic to suggest rows for review. " +
                        "Nothing is imported or added to customer balances without your confirmation."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFinancialAiConsent = false
                        runConsentedNotebookAi(selectedPage)
                    },
                    modifier = Modifier.testTag("notebook_ai_consent_confirm")
                ) { Text("I Consent — Read Page") }
            },
            dismissButton = {
                TextButton(onClick = { showFinancialAiConsent = false }) { Text("Cancel (Stay Offline)") }
            }
        )
    }

    val activeEntries = entries.filter { it.status != "EXCLUDED" }
    val blockedDuplicateCount = activeEntries.count { it.isDuplicateFlagged }
    val unlinkedCustomerCount = activeEntries.count { it.totalAmount > 0.0 && it.customerId.isBlank() && !it.isDuplicateFlagged }
    val validForImport = activeEntries.filter {
        it.totalAmount > 0.0 && it.customerId.isNotBlank() && !it.isDuplicateFlagged
    }
    val netDebtAdded = roundTwo(validForImport.sumOf { NotebookOcrParser.computeNetDebtDelta(it) })

    Dialog(
        onDismissRequest = {
            scope.launch(kotlinx.coroutines.NonCancellable) { onCancelBatch(batch) }
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .heightIn(max = 760.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Scan Paper Khata",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Devanagari + English OCR • Duplicate check • Originals kept",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = {
                        scope.launch(kotlinx.coroutines.NonCancellable) { onCancelBatch(batch) }
                        onDismiss()
                    }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close scanner")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Capture & import page actions
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { launchCamera() },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("notebook_add_camera_btn")
                    ) {
                        Icon(Icons.Rounded.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Page")
                    }
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("notebook_add_gallery_btn")
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("From Gallery")
                    }
                }

                if (pages.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(pages, key = { _, p -> p.pageId }) { index, page ->
                            val isSel = selectedPage?.pageId == page.pageId
                            val imgFile = remember(page.processedRelativePath, page.originalRelativePath) {
                                resolvePhotoFile(page.processedRelativePath.ifBlank { page.originalRelativePath })
                            }
                            Card(
                                onClick = { selectedPageId = page.pageId },
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
                                ),
                                modifier = Modifier.width(126.dp)
                            ) {
                                Column {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(74.dp)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                            .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                                    ) {
                                        if (imgFile != null && imgFile.exists()) {
                                            AsyncImage(
                                                model = imgFile,
                                                contentDescription = "Notebook page ${index + 1}",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(bottomEnd = 8.dp),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.align(Alignment.TopStart)
                                        ) {
                                            Text(
                                                text = "P${index + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        IconButton(
                                            enabled = index > 0,
                                            onClick = {
                                                val list = pages.toMutableList()
                                                val tmp = list[index - 1]
                                                list[index - 1] = list[index]
                                                list[index] = tmp
                                                pages = list.mapIndexed { i, p -> p.copy(pageOrder = i) }
                                                scope.launch { onReorderPages(pages) }
                                            }
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Move page left", modifier = Modifier.size(16.dp))
                                        }
                                        IconButton(
                                            onClick = {
                                                scope.launch { onDeletePage(page) }
                                                pages = pages.filterNot { it.pageId == page.pageId }
                                                    .mapIndexed { i, p -> p.copy(pageOrder = i) }
                                                entries = entries.filterNot { it.pageId == page.pageId }
                                            }
                                        ) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete page", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                        }
                                        IconButton(
                                            enabled = index < pages.lastIndex,
                                            onClick = {
                                                val list = pages.toMutableList()
                                                val tmp = list[index + 1]
                                                list[index + 1] = list[index]
                                                list[index] = tmp
                                                pages = list.mapIndexed { i, p -> p.copy(pageOrder = i) }
                                                scope.launch { onReorderPages(pages) }
                                            }
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Move page right", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Page editing + OCR toolbar
                    selectedPage?.let { page ->
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            AssistChip(
                                onClick = { applyEditsToSelectedPage(rotateDelta = 90) },
                                label = { Text("Rotate 90°") },
                                leadingIcon = { Icon(Icons.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                            AssistChip(
                                onClick = { showCropControls = !showCropControls },
                                label = { Text("Crop / Contrast") },
                                leadingIcon = { Icon(Icons.Rounded.Crop, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                            AssistChip(
                                onClick = { runLocalOcrOnPage(page) },
                                label = { Text("Run Local OCR") },
                                modifier = Modifier.testTag("notebook_run_local_ocr_btn")
                            )
                            AssistChip(
                                onClick = { showFinancialAiConsent = true },
                                label = { Text("AI Read (Consent)") },
                                leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                modifier = Modifier.testTag("notebook_ai_read_btn")
                            )
                        }

                        if (showCropControls) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp)
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text("Crop Margin: ${(selectedCropMargin * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                                    Slider(
                                        value = selectedCropMargin,
                                        onValueChange = { v ->
                                            cropMarginByPage = cropMarginByPage + (page.pageId to v)
                                        },
                                        valueRange = 0f..0.25f
                                    )
                                    Text("Contrast Boost: ${"%.2f".format(selectedContrastLevel)}x", style = MaterialTheme.typography.labelSmall)
                                    Slider(
                                        value = selectedContrastLevel,
                                        onValueChange = { v ->
                                            contrastLevelByPage = contrastLevelByPage + (page.pageId to v)
                                        },
                                        valueRange = 0.8f..2.0f
                                    )
                                    Button(onClick = { applyEditsToSelectedPage(applyContrast = true) }) {
                                        Text("Apply Crop & Contrast")
                                    }
                                }
                            }
                        }
                    }
                }

                if (isProcessing) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(statusText, style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = errorText.ifBlank { statusText },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (errorText.isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Editable review rows
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(entries, key = { it.entryId }) { entry ->
                        NotebookEntryReviewCard(
                            entry = entry,
                            customers = customers,
                            onChange = { updated ->
                                val reflagged = NotebookOcrParser.flagDuplicates(
                                    entry = updated,
                                    existingLedger = existingLedger,
                                    existingBills = existingBills,
                                    existingImportedFingerprints = importedFingerprints
                                )
                                entries = entries.map { if (it.entryId == reflagged.entryId) reflagged else it }
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Summary & atomic import action
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Ready: ${validForImport.size} row(s) • Net Khata debt added: ₹$netDebtAdded (Cash/UPI rows add ₹0 debt)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (blockedDuplicateCount > 0 || unlinkedCustomerCount > 0) {
                            Text(
                                text = buildString {
                                    if (blockedDuplicateCount > 0) append("$blockedDuplicateCount duplicate row(s) blocked from import. ")
                                    if (unlinkedCustomerCount > 0) append("$unlinkedCustomerCount row(s) need an existing customer selected.")
                                }.trim(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch(kotlinx.coroutines.NonCancellable) { onCancelBatch(batch) }
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Cancel") }
                            Button(
                                onClick = {
                                    if (isProcessing) return@Button
                                    isProcessing = true
                                    scope.launch {
                                        val commitRows = entries.map { row ->
                                            if (row.status != "EXCLUDED" && (row.isDuplicateFlagged || row.customerId.isBlank() || row.totalAmount <= 0.0)) {
                                                row.copy(status = "EXCLUDED")
                                            } else row
                                        }
                                        val res = onCommitImport(batch, commitRows, usedOnlineAi)
                                        res.onSuccess { msg ->
                                            statusText = msg
                                            isProcessing = false
                                            onDismiss()
                                        }.onFailure { err ->
                                            errorText = err.message ?: "Import failed — rolled back safely."
                                            isProcessing = false
                                        }
                                    }
                                },
                                enabled = validForImport.isNotEmpty() && !isProcessing,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("notebook_confirm_import_btn")
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Confirm Import")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotebookEntryReviewCard(
    entry: NotebookImportEntryEntity,
    customers: List<Customer>,
    onChange: (NotebookImportEntryEntity) -> Unit
) {
    var customerMenuOpen by remember { mutableStateOf(false) }
    val excluded = entry.status == "EXCLUDED"
    val flags = entry.uncertaintyFlags.split(",").filter { it.isNotBlank() }.toSet()
    val netDebt = NotebookOcrParser.computeNetDebtDelta(entry)

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                excluded -> MaterialTheme.colorScheme.surfaceContainerLowest
                entry.isDuplicateFlagged -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                flags.isNotEmpty() -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = !excluded,
                        onCheckedChange = { include ->
                            onChange(entry.copy(status = if (include) "REVIEW" else "EXCLUDED"))
                        }
                    )
                    Text(
                        text = if (entry.entryKind == "OPENING_BALANCE") "Opening Balance" else "Transaction",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "Debt +₹$netDebt",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (netDebt > 0.0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }

            if (entry.isDuplicateFlagged) {
                Text(
                    text = "Duplicate warning: ${entry.duplicateReason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (flags.isNotEmpty()) {
                Text(
                    text = "Please verify: ${flags.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            // Entry kind & payment mode chips
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = entry.entryKind == "OPENING_BALANCE",
                    onClick = { onChange(entry.copy(entryKind = "OPENING_BALANCE", paymentMode = "CREDIT")) },
                    label = { Text("Opening Bal") }
                )
                FilterChip(
                    selected = entry.entryKind == "TRANSACTION" && entry.paymentMode == "CREDIT",
                    onClick = { onChange(entry.copy(entryKind = "TRANSACTION", paymentMode = "CREDIT", paidAmount = 0.0)) },
                    label = { Text("Udhaar") }
                )
                FilterChip(
                    selected = entry.entryKind == "TRANSACTION" && entry.paymentMode == "CASH",
                    onClick = { onChange(entry.copy(entryKind = "TRANSACTION", paymentMode = "CASH", paidAmount = entry.totalAmount)) },
                    label = { Text("Paid Cash") }
                )
                FilterChip(
                    selected = entry.entryKind == "TRANSACTION" && entry.paymentMode == "UPI",
                    onClick = { onChange(entry.copy(entryKind = "TRANSACTION", paymentMode = "UPI", paidAmount = entry.totalAmount)) },
                    label = { Text("Paid UPI") }
                )
            }

            // Customer picker
            Box {
                OutlinedButton(
                    onClick = { customerMenuOpen = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val label = entry.customerNameRaw.ifBlank { "Pick customer..." }
                    Text(label)
                }
                DropdownMenu(
                    expanded = customerMenuOpen,
                    onDismissRequest = { customerMenuOpen = false }
                ) {
                    customers.forEach { cust ->
                        DropdownMenuItem(
                            text = { Text("${cust.name} (Due ₹${roundTwo(cust.udhaarBalance)})") },
                            onClick = {
                                customerMenuOpen = false
                                onChange(entry.copy(customerId = cust.id, customerNameRaw = cust.name))
                            }
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = if (entry.totalAmount > 0.0) entry.totalAmount.toString() else "",
                    onValueChange = { raw ->
                        val amt = raw.toDoubleOrNull() ?: 0.0
                        onChange(
                            entry.copy(
                                totalAmount = amt,
                                paidAmount = if (entry.paymentMode == "CASH" || entry.paymentMode == "UPI") amt else entry.paidAmount
                            )
                        )
                    },
                    label = { Text("Amount ₹") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = entry.dateIso,
                    onValueChange = { onChange(entry.copy(dateIso = it)) },
                    label = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = entry.productNameRaw,
                onValueChange = { onChange(entry.copy(productNameRaw = it)) },
                label = { Text("Item / Description") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
