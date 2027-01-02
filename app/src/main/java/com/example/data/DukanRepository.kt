package com.example.data

import com.example.core.BackupRestorePlanner
import com.example.core.MutationOpType
import com.example.core.OfflineMutationPayloadCodec
import com.example.core.OperationType
import com.example.core.RemoteDispatchOutcome
import com.example.core.RemoteMutationGateway
import com.example.core.dueMillisFromDays
import com.example.core.filterDuplicateSafeProducts
import com.example.core.formatDateIso
import com.example.core.handleFirestoreError
import com.example.core.roundTwo
import com.google.android.gms.tasks.Task
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger

class DukanRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : RemoteMutationGateway {
    private fun requireUserId(expectedUid: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google to sync your shop data.")
        check(uid == expectedUid) { "Active account changed. Please reopen the screen." }
        return uid
    }

    private fun userRoot(uid: String) = db.collection("users").document(uid)

    private suspend fun dispatchWriteTask(
        task: Task<Void>,
        waitMs: Long = 550L,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Boolean {
        val state = AtomicInteger(0) // 0=inline, 1=settled inline, 2=timed out async, 3=async resolved
        task.addOnSuccessListener {
            if (state.compareAndSet(0, 1)) return@addOnSuccessListener
            if (state.compareAndSet(2, 3)) {
                onLaterResolved(true, null)
            }
        }
        task.addOnFailureListener { err ->
            if (state.compareAndSet(0, 1)) return@addOnFailureListener
            if (state.compareAndSet(2, 3)) {
                onLaterResolved(false, err.localizedMessage ?: "Sync error")
            }
        }

        val completed = withTimeoutOrNull(waitMs) {
            task.await()
            Unit
        }
        if (completed != null) {
            state.set(1)
            return true
        }
        if (state.compareAndSet(0, 2)) {
            return false
        }
        return if (task.isSuccessful) {
            true
        } else {
            throw (task.exception ?: IllegalStateException("Remote write failed"))
        }
    }

    override suspend fun waitForPendingRemoteWrites(timeoutMs: Long): Boolean {
        return runCatching {
            withTimeoutOrNull(timeoutMs) {
                db.waitForPendingWrites().await()
                true
            } ?: false
        }.getOrDefault(false)
    }

    override suspend fun checkDocumentSyncedOnServer(
        uid: String,
        collection: String,
        docId: String
    ): Boolean? {
        if (uid.isBlank() || collection.isBlank() || docId.isBlank()) return null
        return try {
            requireUserId(uid)
            val snap = userRoot(uid).collection(collection).document(docId).get(Source.SERVER).await()
            snap.exists()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private inline fun <reified T> observeCollection(
        uid: String,
        collection: String,
        orderByField: String = "updatedAt"
    ): Flow<List<T>> {
        val path = "users/$uid/$collection"
        return userRoot(uid).collection(collection)
            .orderBy(orderByField, Query.Direction.DESCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(T::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == uid) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                }
                throw error
            }
    }

    fun observeProducts(uid: String): Flow<List<Product>> =
        observeCollection(uid, "products", "updatedAt")

    fun observeBills(uid: String): Flow<List<Bill>> =
        observeCollection(uid, "bills", "createdAt")

    fun observeCustomers(uid: String): Flow<List<Customer>> =
        observeCollection(uid, "customers", "updatedAt")

    fun observeLedger(uid: String): Flow<List<LedgerEntry>> =
        observeCollection(uid, "ledger", "createdAt")

    fun observeSuppliers(uid: String): Flow<List<Supplier>> =
        observeCollection(uid, "suppliers", "updatedAt")

    fun observePurchaseOrders(uid: String): Flow<List<PurchaseOrder>> =
        observeCollection(uid, "purchase_orders", "createdAt")

    fun observeExpenses(uid: String): Flow<List<Expense>> =
        observeCollection(uid, "expenses", "createdAt")

    fun observeStaff(uid: String): Flow<List<StaffMember>> =
        observeCollection(uid, "staff", "updatedAt")

    fun observeReminderLogs(uid: String): Flow<List<ReminderLog>> =
        observeCollection(uid, "reminder_logs", "createdAt")

    fun observeSettings(uid: String): Flow<ShopSettings?> {
        val path = "users/$uid/settings/shop_profile"
        return userRoot(uid).collection("settings").document("shop_profile")
            .snapshots()
            .map { snapshot ->
                if (snapshot.exists()) {
                    snapshot.toObject(ShopSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                } else {
                    null
                }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == uid) {
                    handleFirestoreError(firestoreError ?: error, OperationType.GET, path)
                }
                throw error
            }
    }

    suspend fun saveProduct(uid: String, product: Product): Result<String> =
        saveProductWithSync(uid, product).map { it.first }

    suspend fun saveProductWithSync(
        uid: String,
        product: Product,
        docIdOverride: String = "",
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<Pair<String, RemoteDispatchOutcome>> {
        var path = "users/$uid/products"
        return try {
            requireUserId(uid)
            val cleanName = product.name.trim().take(120)
            require(cleanName.isNotEmpty()) { "Product name is required." }
            val cleanCategory = product.category.trim().ifEmpty { "General" }.take(50)
            val cleanUnit = product.unit.trim().ifEmpty { "pcs" }.take(20)
            val priceTag = "${formatDateIso()}|Buy ${roundTwo(product.purchasePrice)}|Sell ${roundTwo(product.sellingPrice)}"
            val history = (listOf(priceTag) + product.priceHistory.filter { it != priceTag }).take(20)

            val resolvedId = product.id.ifBlank { docIdOverride }
            val docRef = if (resolvedId.isBlank()) {
                userRoot(uid).collection("products").document()
            } else {
                userRoot(uid).collection("products").document(resolvedId)
            }
            path = docRef.path

            val base = mapOf<String, Any>(
                "name" to cleanName,
                "sku" to product.sku.trim().take(40),
                "category" to cleanCategory,
                "brand" to product.brand.trim().take(60),
                "variant" to product.variant.trim().take(60),
                "unit" to cleanUnit,
                "purchasePrice" to roundTwo(product.purchasePrice.coerceAtLeast(0.0)),
                "sellingPrice" to roundTwo(product.sellingPrice.coerceAtLeast(0.0)),
                "mrp" to roundTwo(product.mrp.coerceAtLeast(product.sellingPrice).coerceAtLeast(0.0)),
                "gstPercent" to product.gstPercent.coerceIn(0.0, 100.0),
                "stockQty" to roundTwo(product.stockQty.coerceAtLeast(0.0)),
                "minStock" to roundTwo(product.minStock.coerceAtLeast(0.0)),
                "damagedQty" to roundTwo(product.damagedQty.coerceAtLeast(0.0)),
                "batchNo" to product.batchNo.trim().take(40),
                "expiryDate" to product.expiryDate.trim().take(20),
                "supplierId" to product.supplierId.trim().take(128),
                "supplierName" to product.supplierName.trim().take(100),
                "priceHistory" to history,
                "publishedOnline" to product.publishedOnline,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val existsOnServer = if (isReplay && product.id.isBlank()) {
                checkDocumentSyncedOnServer(uid, "products", docRef.id) == true
            } else {
                false
            }
            val writeTask = if (product.id.isBlank() && !existsOnServer) {
                docRef.set(base + ("createdAt" to FieldValue.serverTimestamp()))
            } else {
                docRef.update(base)
            }
            val synced = dispatchWriteTask(writeTask, waitMs, onLaterResolved)
            val outcome = RemoteDispatchOutcome(
                primaryDocId = docRef.id,
                dispatchedToCache = true,
                syncedToServer = synced
            )
            Result.success(docRef.id to outcome)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun bulkSaveProducts(
        uid: String,
        items: List<Product>,
        existingProducts: List<Product> = emptyList()
    ): Result<Pair<Int, Int>> = bulkSaveProductsWithSync(uid, items, existingProducts).map { it.first to it.second }

    suspend fun bulkSaveProductsWithSync(
        uid: String,
        items: List<Product>,
        existingProducts: List<Product> = emptyList(),
        docIdsOverride: List<String> = emptyList(),
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<Triple<Int, Int, RemoteDispatchOutcome>> {
        val path = "users/$uid/products"
        return try {
            requireUserId(uid)
            val filtered = if (existingProducts.isNotEmpty() || docIdsOverride.isEmpty()) {
                filterDuplicateSafeProducts(items, existingProducts)
            } else {
                com.example.core.DuplicateSafeImportResult(items, emptyList())
            }
            var saved = 0
            var allSynced = true
            val assignedIds = mutableListOf<String>()
            val indexedChunks = filtered.uniqueProductsToInsert.withIndex().toList().chunked(250)
            indexedChunks.forEachIndexed { chunkIdx, chunk ->
                val batch = db.batch()
                var opsInBatch = 0
                chunk.forEach { (idx, p) ->
                    val preId = docIdsOverride.getOrNull(idx).orEmpty()
                    val docRef = if (preId.isNotBlank()) {
                        userRoot(uid).collection("products").document(preId)
                    } else {
                        userRoot(uid).collection("products").document()
                    }
                    assignedIds += docRef.id
                    if (isReplay && preId.isNotBlank() && checkDocumentSyncedOnServer(uid, "products", preId) == true) {
                        saved++
                        return@forEach
                    }
                    val priceTag = "${formatDateIso()}|Buy ${roundTwo(p.purchasePrice)}|Sell ${roundTwo(p.sellingPrice)}"
                    val map = mapOf<String, Any>(
                        "name" to p.name.trim().take(120),
                        "sku" to p.sku.trim().take(40),
                        "category" to p.category.trim().ifEmpty { "General" }.take(50),
                        "brand" to p.brand.trim().take(60),
                        "variant" to p.variant.trim().take(60),
                        "unit" to p.unit.trim().ifEmpty { "pcs" }.take(20),
                        "purchasePrice" to roundTwo(p.purchasePrice.coerceAtLeast(0.0)),
                        "sellingPrice" to roundTwo(p.sellingPrice.coerceAtLeast(0.0)),
                        "mrp" to roundTwo(p.mrp.coerceAtLeast(p.sellingPrice).coerceAtLeast(0.0)),
                        "gstPercent" to p.gstPercent.coerceIn(0.0, 100.0),
                        "stockQty" to roundTwo(p.stockQty.coerceAtLeast(0.0)),
                        "minStock" to roundTwo(p.minStock.coerceAtLeast(0.0)),
                        "damagedQty" to roundTwo(p.damagedQty.coerceAtLeast(0.0)),
                        "batchNo" to p.batchNo.trim().take(40),
                        "expiryDate" to p.expiryDate.trim().take(20),
                        "supplierId" to p.supplierId.trim().take(128),
                        "supplierName" to p.supplierName.trim().take(100),
                        "priceHistory" to listOf(priceTag),
                        "publishedOnline" to p.publishedOnline,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    batch.set(docRef, map)
                    opsInBatch++
                    saved++
                }
                if (opsInBatch > 0) {
                    val synced = dispatchWriteTask(
                        task = batch.commit(),
                        waitMs = waitMs,
                        onLaterResolved = if (chunkIdx == indexedChunks.lastIndex) onLaterResolved else { _, _ -> }
                    )
                    if (!synced) allSynced = false
                }
            }
            val outcome = RemoteDispatchOutcome(
                primaryDocId = assignedIds.firstOrNull().orEmpty(),
                dispatchedToCache = true,
                syncedToServer = allSynced
            )
            Result.success(Triple(saved, filtered.skippedDuplicates.size, outcome))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun adjustStock(uid: String, product: Product, newStock: Double, addDamaged: Double = 0.0): Result<Unit> =
        adjustStockWithSync(uid, product, newStock, addDamaged).map { Unit }

    suspend fun adjustStockWithSync(
        uid: String,
        product: Product,
        newStock: Double,
        addDamaged: Double = 0.0,
        waitMs: Long = 550L,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<RemoteDispatchOutcome> {
        val path = "users/$uid/products/${product.id}"
        return try {
            requireUserId(uid)
            require(product.id.isNotBlank())
            val task = userRoot(uid).collection("products").document(product.id).update(
                mapOf(
                    "stockQty" to roundTwo(newStock.coerceAtLeast(0.0)),
                    "damagedQty" to roundTwo((product.damagedQty + addDamaged).coerceAtLeast(0.0)),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val synced = dispatchWriteTask(task, waitMs, onLaterResolved)
            Result.success(
                RemoteDispatchOutcome(
                    primaryDocId = product.id,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleProductOnline(uid: String, product: Product): Result<Unit> =
        toggleProductOnlineWithSync(uid, product).map { Unit }

    suspend fun toggleProductOnlineWithSync(
        uid: String,
        product: Product,
        waitMs: Long = 550L,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<RemoteDispatchOutcome> {
        val path = "users/$uid/products/${product.id}"
        return try {
            requireUserId(uid)
            require(product.id.isNotBlank())
            val task = userRoot(uid).collection("products").document(product.id).update(
                mapOf(
                    "publishedOnline" to !product.publishedOnline,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val synced = dispatchWriteTask(task, waitMs, onLaterResolved)
            Result.success(
                RemoteDispatchOutcome(
                    primaryDocId = product.id,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteProduct(uid: String, productId: String): Result<Unit> =
        deleteProductWithSync(uid, productId).map { Unit }

    suspend fun deleteProductWithSync(
        uid: String,
        productId: String,
        waitMs: Long = 550L,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<RemoteDispatchOutcome> {
        val path = "users/$uid/products/$productId"
        return try {
            requireUserId(uid)
            require(productId.isNotBlank())
            val task = userRoot(uid).collection("products").document(productId).delete()
            val synced = dispatchWriteTask(task, waitMs, onLaterResolved)
            Result.success(
                RemoteDispatchOutcome(
                    primaryDocId = productId,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun createBill(
        uid: String,
        cart: List<CartItem>,
        customer: Customer?,
        paymentMode: String,
        discountAmount: Double,
        paidAmountInput: Double,
        notes: String,
        billSequence: Int,
        dueDays: Int = 7,
        pointsRedeemed: Int = 0,
        nextBatchByProductId: Map<String, Pair<String, String>> = emptyMap()
    ): Result<Bill> = createBillWithSync(
        uid = uid,
        cart = cart,
        customer = customer,
        paymentMode = paymentMode,
        discountAmount = discountAmount,
        paidAmountInput = paidAmountInput,
        notes = notes,
        billSequence = billSequence,
        dueDays = dueDays,
        pointsRedeemed = pointsRedeemed,
        nextBatchByProductId = nextBatchByProductId
    ).map { it.first }

    suspend fun createBillWithSync(
        uid: String,
        cart: List<CartItem>,
        customer: Customer?,
        paymentMode: String,
        discountAmount: Double,
        paidAmountInput: Double,
        notes: String,
        billSequence: Int,
        dueDays: Int = 7,
        pointsRedeemed: Int = 0,
        nextBatchByProductId: Map<String, Pair<String, String>> = emptyMap(),
        billIdOverride: String = "",
        ledgerIdOverride: String = "",
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        loyaltyPointsEarnedOverride: Int? = null,
        totalCostOverride: Double? = null,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<Pair<Bill, RemoteDispatchOutcome>> {
        val path = "users/$uid/bills"
        return try {
            requireUserId(uid)
            require(cart.isNotEmpty()) { "Add at least one item to bill." }

            val subtotal = roundTwo(cart.sumOf { it.effectiveSellingPrice * it.qty })
            val totalCost = roundTwo(totalCostOverride ?: cart.sumOf { it.product.purchasePrice * it.qty })
            val safeDiscount = roundTwo(discountAmount.coerceIn(0.0, subtotal))
            val taxableRatio = if (subtotal > 0) (subtotal - safeDiscount) / subtotal else 1.0
            val taxAmount = roundTwo(cart.sumOf { (it.effectiveSellingPrice * it.qty * taxableRatio) * (it.product.gstPercent / 100.0) })
            val totalAmount = roundTwo((subtotal - safeDiscount + taxAmount).coerceAtLeast(0.0))
            val grossProfit = roundTwo((subtotal - safeDiscount) - totalCost)

            val firestorePaymentMode = when (paymentMode.uppercase()) {
                "CASH", "UPI", "CREDIT", "PARTIAL" -> paymentMode.uppercase()
                else -> "PARTIAL"
            }
            val paidAmount = when (firestorePaymentMode) {
                "CREDIT" -> 0.0
                "PARTIAL" -> roundTwo(paidAmountInput.coerceIn(0.0, totalAmount))
                else -> totalAmount
            }
            val dueAmount = roundTwo((totalAmount - paidAmount).coerceAtLeast(0.0))
            val status = if (dueAmount > 0.01) "PARTIAL_PAID" else "COMPLETED"
            val billNumber = "INV-${1000 + billSequence}"
            val summaries = cart.take(100).map { encodeBillLine(it.product, it.qty, it.effectiveSellingPrice) }

            val billRef = if (billIdOverride.isNotBlank()) {
                userRoot(uid).collection("bills").document(billIdOverride)
            } else {
                userRoot(uid).collection("bills").document()
            }
            val expectedBill = Bill(
                id = billRef.id,
                billNumber = billNumber,
                customerId = customer?.id ?: "",
                customerName = customer?.name ?: "Walk-in",
                paymentMode = firestorePaymentMode,
                status = status,
                subtotal = subtotal,
                discount = safeDiscount,
                taxAmount = taxAmount,
                totalAmount = totalAmount,
                paidAmount = paidAmount,
                dueAmount = dueAmount,
                totalCost = totalCost,
                grossProfit = grossProfit,
                itemCount = cart.sumOf { it.qty.toInt().coerceAtLeast(1) },
                itemsSummary = summaries,
                notes = notes.trim()
            )

            // Replay idempotency guard: if the bill already reached server, NEVER re-decrement stock or re-post udhaar.
            if (isReplay && billIdOverride.isNotBlank()) {
                if (checkDocumentSyncedOnServer(uid, "bills", billRef.id) == true) {
                    return Result.success(
                        expectedBill to RemoteDispatchOutcome(
                            primaryDocId = billRef.id,
                            dispatchedToCache = true,
                            syncedToServer = true
                        )
                    )
                }
            }

            val batch = db.batch()
            val billPayload = mapOf<String, Any>(
                "billNumber" to billNumber,
                "customerId" to (customer?.id ?: ""),
                "customerName" to (customer?.name?.take(100) ?: "Walk-in"),
                "paymentMode" to firestorePaymentMode,
                "status" to status,
                "subtotal" to subtotal,
                "discount" to safeDiscount,
                "taxAmount" to taxAmount,
                "totalAmount" to totalAmount,
                "paidAmount" to paidAmount,
                "dueAmount" to dueAmount,
                "totalCost" to totalCost,
                "grossProfit" to grossProfit,
                "itemCount" to cart.sumOf { it.qty.toInt().coerceAtLeast(1) },
                "itemsSummary" to summaries,
                "notes" to notes.trim().take(200),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            batch.set(billRef, billPayload)

            // Decrement cumulative stock exactly once per billed product (+ FEFO next batch/expiry)
            val qtyByProductId = mutableMapOf<String, Double>()
            val latestProductById = mutableMapOf<String, Product>()
            cart.forEach { item ->
                val pid = item.product.id
                if (pid.isNotBlank()) {
                    qtyByProductId[pid] = roundTwo((qtyByProductId[pid] ?: 0.0) + item.qty)
                    latestProductById[pid] = item.product
                }
            }
            qtyByProductId.forEach { (pid, totalQtySold) ->
                val prod = latestProductById[pid] ?: return@forEach
                val newStock = roundTwo((prod.stockQty - totalQtySold).coerceAtLeast(0.0))
                val pRef = userRoot(uid).collection("products").document(pid)
                val updates = mutableMapOf<String, Any>(
                    "stockQty" to newStock,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                nextBatchByProductId[pid]?.let { (nextBatch, nextExpiry) ->
                    updates["batchNo"] = nextBatch.take(40)
                    updates["expiryDate"] = nextExpiry.take(20)
                }
                batch.update(pRef, updates)
            }

            var createdLedgerId = ""
            // Update customer khata + loyalty points
            if (customer != null && customer.id.isNotBlank()) {
                val pointsEarned = (loyaltyPointsEarnedOverride ?: (totalAmount / 100.0).toInt()).coerceAtLeast(0)
                val safeRedeemed = pointsRedeemed.coerceIn(0, customer.loyaltyPoints)
                val finalPoints = (customer.loyaltyPoints - safeRedeemed + pointsEarned).coerceAtLeast(0)
                val safeDueDays = dueDays.coerceIn(1, 365)
                val cRef = userRoot(uid).collection("customers").document(customer.id)
                val customerUpdates = mutableMapOf<String, Any>(
                    "totalPurchased" to roundTwo(customer.totalPurchased + totalAmount),
                    "udhaarBalance" to roundTwo(customer.udhaarBalance + dueAmount),
                    "loyaltyPoints" to finalPoints,
                    "lastPurchaseNote" to "$billNumber • ₹${totalAmount.toInt()}".take(120),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (dueAmount > 0.01) {
                    customerUpdates["dueDateMillis"] = dueMillisFromDays(safeDueDays)
                    customerUpdates["duePeriodDays"] = safeDueDays
                }
                batch.update(cRef, customerUpdates)
                if (dueAmount > 0.01) {
                    val ledRef = if (ledgerIdOverride.isNotBlank()) {
                        userRoot(uid).collection("ledger").document(ledgerIdOverride)
                    } else {
                        userRoot(uid).collection("ledger").document()
                    }
                    createdLedgerId = ledRef.id
                    batch.set(
                        ledRef,
                        mapOf<String, Any>(
                            "customerId" to customer.id,
                            "customerName" to customer.name.take(100),
                            "entryType" to "UDHAAR",
                            "amount" to dueAmount,
                            "paymentMode" to "CREDIT",
                            "note" to "Credit from $billNumber".take(200),
                            "dueDays" to safeDueDays,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            val synced = dispatchWriteTask(batch.commit(), waitMs, onLaterResolved)
            val outcome = RemoteDispatchOutcome(
                primaryDocId = billRef.id,
                secondaryIds = if (createdLedgerId.isNotBlank()) mapOf("ledgerId" to createdLedgerId) else emptyMap(),
                dispatchedToCache = true,
                syncedToServer = synced
            )
            Result.success(expectedBill to outcome)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun recordBillPayment(
        uid: String,
        bill: Bill,
        customer: Customer?,
        amountReceived: Double,
        paymentMethod: String,
        note: String
    ): Result<Pair<String, Double>> = recordBillPaymentWithSync(
        uid = uid,
        bill = bill,
        customer = customer,
        amountReceived = amountReceived,
        paymentMethod = paymentMethod,
        note = note
    ).map { it.first to it.second }

    suspend fun recordBillPaymentWithSync(
        uid: String,
        bill: Bill,
        customer: Customer?,
        amountReceived: Double,
        paymentMethod: String,
        note: String,
        ledgerIdOverride: String = "",
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<Triple<String, Double, RemoteDispatchOutcome>> {
        val path = "users/$uid/bills/${bill.id}"
        return try {
            requireUserId(uid)
            require(bill.id.isNotBlank()) { "Bill ID is missing." }
            require(bill.status != "RETURNED" && bill.status != "EXCHANGED") {
                "Cannot record payment on returned or exchanged bill."
            }
            val safeAmt = roundTwo(amountReceived.coerceAtMost(bill.dueAmount.coerceAtLeast(0.0)))
            require(safeAmt > 0.009) { "Received amount must be greater than ₹0." }
            val mode = if (paymentMethod.equals("UPI", ignoreCase = true)) "UPI" else "CASH"
            val newPaid = roundTwo((bill.paidAmount + safeAmt).coerceAtMost(bill.totalAmount))
            val newDue = roundTwo((bill.dueAmount - safeAmt).coerceAtLeast(0.0))
            val newStatus = if (newDue <= 0.01) "COMPLETED" else "PARTIAL_PAID"

            val bRef = userRoot(uid).collection("bills").document(bill.id)
            var createdLedgerId = if (customer != null && customer.id.isNotBlank()) ledgerIdOverride else ""

            if (isReplay) {
                val ledgerAlreadyOnServer = createdLedgerId.isNotBlank() &&
                    checkDocumentSyncedOnServer(uid, "ledger", createdLedgerId) == true
                val billAlreadyApplied = runCatching {
                    val serverSnap = bRef.get(Source.SERVER).await()
                    serverSnap.exists() && (serverSnap.getDouble("paidAmount") ?: 0.0) >= newPaid - 0.01
                }.getOrDefault(false)
                if (ledgerAlreadyOnServer || (createdLedgerId.isBlank() && billAlreadyApplied)) {
                    return Result.success(
                        Triple(
                            createdLedgerId,
                            newDue,
                            RemoteDispatchOutcome(
                                primaryDocId = bill.id,
                                secondaryIds = if (createdLedgerId.isNotBlank()) mapOf("ledgerId" to createdLedgerId) else emptyMap(),
                                dispatchedToCache = true,
                                syncedToServer = true
                            )
                        )
                    )
                }
            }

            val batch = db.batch()
            batch.update(
                bRef,
                mapOf(
                    "paidAmount" to newPaid,
                    "dueAmount" to newDue,
                    "status" to newStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            if (customer != null && customer.id.isNotBlank()) {
                val ledRef = if (ledgerIdOverride.isNotBlank()) {
                    userRoot(uid).collection("ledger").document(ledgerIdOverride)
                } else {
                    userRoot(uid).collection("ledger").document()
                }
                createdLedgerId = ledRef.id
                batch.set(
                    ledRef,
                    mapOf<String, Any>(
                        "customerId" to customer.id,
                        "customerName" to customer.name.take(100),
                        "entryType" to "PAYMENT",
                        "amount" to safeAmt,
                        "paymentMode" to mode,
                        "note" to note.trim().ifBlank { "Payment for ${bill.billNumber}" }.take(200),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                val newBalance = roundTwo((customer.udhaarBalance - safeAmt).coerceAtLeast(0.0))
                val cRef = userRoot(uid).collection("customers").document(customer.id)
                val custUpdates = mutableMapOf<String, Any>(
                    "udhaarBalance" to newBalance,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (newBalance <= 0.01) {
                    custUpdates["dueDateMillis"] = 0L
                }
                batch.update(cRef, custUpdates)
            }

            val synced = dispatchWriteTask(batch.commit(), waitMs, onLaterResolved)
            val outcome = RemoteDispatchOutcome(
                primaryDocId = bill.id,
                secondaryIds = if (createdLedgerId.isNotBlank()) mapOf("ledgerId" to createdLedgerId) else emptyMap(),
                dispatchedToCache = true,
                syncedToServer = synced
            )
            Result.success(Triple(createdLedgerId, newDue, outcome))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun returnOrExchangeBill(
        uid: String,
        bill: Bill,
        productsById: Map<String, Product>,
        customer: Customer?,
        exchange: Boolean,
        note: String
    ): Result<Unit> = returnOrExchangeBillWithSync(
        uid = uid,
        bill = bill,
        productsById = productsById,
        customer = customer,
        exchange = exchange,
        note = note
    ).map { Unit }

    suspend fun returnOrExchangeBillWithSync(
        uid: String,
        bill: Bill,
        productsById: Map<String, Product>,
        customer: Customer?,
        exchange: Boolean,
        note: String,
        ledgerIdOverride: String = "",
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        loyaltyPointsDeltaOverride: Int = 0,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<RemoteDispatchOutcome> {
        val path = "users/$uid/bills/${bill.id}"
        return try {
            requireUserId(uid)
            require(bill.id.isNotBlank())
            require(bill.status != "RETURNED" && bill.status != "EXCHANGED") { "Already processed." }
            val nextStatus = if (exchange) "EXCHANGED" else "RETURNED"
            val bRef = userRoot(uid).collection("bills").document(bill.id)

            if (isReplay) {
                val alreadyProcessedOnServer = runCatching {
                    val serverSnap = bRef.get(Source.SERVER).await()
                    val s = serverSnap.getString("status")
                    s == "RETURNED" || s == "EXCHANGED"
                }.getOrDefault(false)
                if (alreadyProcessedOnServer) {
                    return Result.success(
                        RemoteDispatchOutcome(
                            primaryDocId = bill.id,
                            dispatchedToCache = true,
                            syncedToServer = true
                        )
                    )
                }
            }

            val batch = db.batch()
            batch.update(
                bRef,
                mapOf(
                    "status" to nextStatus,
                    "dueAmount" to 0.0,
                    "notes" to note.trim().take(200),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            // Restore stock across unique products cleanly
            val qtyRestoredByProduct = mutableMapOf<String, Double>()
            bill.itemsSummary.forEach { raw ->
                val line = decodeBillLine(raw) ?: return@forEach
                if (line.productId.isNotBlank()) {
                    qtyRestoredByProduct[line.productId] =
                        (qtyRestoredByProduct[line.productId] ?: 0.0) + line.qty
                }
            }
            qtyRestoredByProduct.forEach { (prodId, restoreQty) ->
                val prod = productsById[prodId] ?: return@forEach
                val pRef = userRoot(uid).collection("products").document(prod.id)
                batch.update(
                    pRef,
                    mapOf(
                        "stockQty" to roundTwo(prod.stockQty + restoreQty),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            var createdLedgerId = ""
            // Reconcile customer khata & ledger if customer was linked
            if (customer != null && customer.id.isNotBlank()) {
                val udhaarReversal = roundTwo(bill.dueAmount.coerceAtMost(customer.udhaarBalance).coerceAtLeast(0.0))
                val newUdhaar = roundTwo((customer.udhaarBalance - udhaarReversal).coerceAtLeast(0.0))
                val newTotalPurchased = roundTwo((customer.totalPurchased - bill.totalAmount).coerceAtLeast(0.0))
                val cRef = userRoot(uid).collection("customers").document(customer.id)
                val custUpdates = mutableMapOf<String, Any>(
                    "udhaarBalance" to newUdhaar,
                    "totalPurchased" to newTotalPurchased,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (loyaltyPointsDeltaOverride != 0) {
                    custUpdates["loyaltyPoints"] = (customer.loyaltyPoints + loyaltyPointsDeltaOverride).coerceAtLeast(0)
                }
                if (newUdhaar <= 0.01) {
                    custUpdates["dueDateMillis"] = 0L
                }
                batch.update(cRef, custUpdates)

                if (udhaarReversal > 0.01) {
                    val ledRef = if (ledgerIdOverride.isNotBlank()) {
                        userRoot(uid).collection("ledger").document(ledgerIdOverride)
                    } else {
                        userRoot(uid).collection("ledger").document()
                    }
                    createdLedgerId = ledRef.id
                    batch.set(
                        ledRef,
                        mapOf<String, Any>(
                            "customerId" to customer.id,
                            "customerName" to customer.name.take(100),
                            "entryType" to "PAYMENT",
                            "amount" to udhaarReversal,
                            "paymentMode" to "CASH",
                            "note" to "Reversal for $nextStatus ${bill.billNumber}".take(200),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            val synced = dispatchWriteTask(batch.commit(), waitMs, onLaterResolved)
            Result.success(
                RemoteDispatchOutcome(
                    primaryDocId = bill.id,
                    secondaryIds = if (createdLedgerId.isNotBlank()) mapOf("ledgerId" to createdLedgerId) else emptyMap(),
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveCustomer(uid: String, customer: Customer): Result<String> =
        saveCustomerWithSync(uid, customer).map { it.first }

    suspend fun saveCustomerWithSync(
        uid: String,
        customer: Customer,
        docIdOverride: String = "",
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<Pair<String, RemoteDispatchOutcome>> {
        var path = "users/$uid/customers"
        return try {
            requireUserId(uid)
            val name = customer.name.trim().take(100)
            require(name.isNotEmpty()) { "Customer name is required." }
            val resolvedId = customer.id.ifBlank { docIdOverride }
            val docRef = if (resolvedId.isBlank()) {
                userRoot(uid).collection("customers").document()
            } else {
                userRoot(uid).collection("customers").document(resolvedId)
            }
            path = docRef.path
            val base = mapOf<String, Any>(
                "name" to name,
                "phone" to customer.phone.trim().take(25),
                "groupName" to customer.groupName.ifBlank { "REGULAR" },
                "discountPercent" to customer.discountPercent.coerceIn(0.0, 50.0),
                "totalPurchased" to roundTwo(customer.totalPurchased.coerceAtLeast(0.0)),
                "udhaarBalance" to roundTwo(customer.udhaarBalance.coerceAtLeast(0.0)),
                "loyaltyPoints" to customer.loyaltyPoints.coerceAtLeast(0),
                "lastReminderNote" to customer.lastReminderNote.take(160),
                "lastPurchaseNote" to customer.lastPurchaseNote.take(120),
                "autoReminderEnabled" to customer.autoReminderEnabled,
                "dueDateMillis" to customer.dueDateMillis.coerceAtLeast(0L),
                "duePeriodDays" to customer.duePeriodDays.coerceIn(1, 365),
                "lastAutoReminderAtMillis" to customer.lastAutoReminderAtMillis.coerceAtLeast(0L),
                "reminderMessageTemplate" to customer.reminderMessageTemplate.trim().take(320),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val existsOnServer = if (isReplay && customer.id.isBlank()) {
                checkDocumentSyncedOnServer(uid, "customers", docRef.id) == true
            } else {
                false
            }
            val writeTask = if (customer.id.isBlank() && !existsOnServer) {
                docRef.set(base + ("createdAt" to FieldValue.serverTimestamp()))
            } else {
                docRef.update(base)
            }
            val synced = dispatchWriteTask(writeTask, waitMs, onLaterResolved)
            Result.success(
                docRef.id to RemoteDispatchOutcome(
                    primaryDocId = docRef.id,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun recordKhataEntry(
        uid: String,
        customer: Customer,
        entryType: String,
        amount: Double,
        paymentMode: String,
        note: String,
        dueDays: Int = 7
    ): Result<String> = recordKhataEntryWithSync(
        uid = uid,
        customer = customer,
        entryType = entryType,
        amount = amount,
        paymentMode = paymentMode,
        note = note,
        dueDays = dueDays
    ).map { it.first }

    suspend fun recordKhataEntryWithSync(
        uid: String,
        customer: Customer,
        entryType: String,
        amount: Double,
        paymentMode: String,
        note: String,
        dueDays: Int = 7,
        ledgerIdOverride: String = "",
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<Pair<String, RemoteDispatchOutcome>> {
        val path = "users/$uid/ledger"
        return try {
            requireUserId(uid)
            require(amount > 0.0) { "Amount must be greater than 0." }
            val safeAmt = roundTwo(amount)
            val safeDueDays = dueDays.coerceIn(1, 365)
            val ledRef = if (ledgerIdOverride.isNotBlank()) {
                userRoot(uid).collection("ledger").document(ledgerIdOverride)
            } else {
                userRoot(uid).collection("ledger").document()
            }

            if (isReplay && ledgerIdOverride.isNotBlank()) {
                if (checkDocumentSyncedOnServer(uid, "ledger", ledRef.id) == true) {
                    return Result.success(
                        ledRef.id to RemoteDispatchOutcome(
                            primaryDocId = customer.id,
                            secondaryIds = mapOf("ledgerId" to ledRef.id),
                            dispatchedToCache = true,
                            syncedToServer = true
                        )
                    )
                }
            }

            val batch = db.batch()
            val ledMap = mutableMapOf<String, Any>(
                "customerId" to customer.id,
                "customerName" to customer.name.take(100),
                "entryType" to entryType,
                "amount" to safeAmt,
                "paymentMode" to paymentMode,
                "note" to note.trim().take(200),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (entryType == "UDHAAR") {
                ledMap["dueDays"] = safeDueDays
            }
            batch.set(ledRef, ledMap)

            val newBalance = if (entryType == "UDHAAR") {
                roundTwo(customer.udhaarBalance + safeAmt)
            } else {
                roundTwo((customer.udhaarBalance - safeAmt).coerceAtLeast(0.0))
            }
            val cRef = userRoot(uid).collection("customers").document(customer.id)
            val custUpdates = mutableMapOf<String, Any>(
                "udhaarBalance" to newBalance,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (entryType == "UDHAAR") {
                custUpdates["dueDateMillis"] = dueMillisFromDays(safeDueDays)
                custUpdates["duePeriodDays"] = safeDueDays
            } else if (newBalance <= 0.01) {
                custUpdates["dueDateMillis"] = 0L
            }
            batch.update(cRef, custUpdates)
            val synced = dispatchWriteTask(batch.commit(), waitMs, onLaterResolved)
            Result.success(
                ledRef.id to RemoteDispatchOutcome(
                    primaryDocId = customer.id,
                    secondaryIds = mapOf("ledgerId" to ledRef.id),
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    /**
     * Atomically commits confirmed Physical Khata Notebook import rows to the existing ledger.
     * - Historical CASH / UPI rows are preserved with entryType = HISTORICAL_PAID and add 0.0 debt.
     * - OPENING_BALANCE and CREDIT / PARTIAL rows increase customer udhaarBalance by net debt delta only.
     * - When replaying after offline queueing/force-stop, already-synced ledger docs are skipped cleanly
     *   so ledger allow update: if false is respected and customer debt is never double-counted.
     */
    suspend fun commitNotebookImportEntries(
        uid: String,
        batchId: String,
        rows: List<NotebookImportEntryEntity>,
        customersById: Map<String, Customer>
    ): Result<Map<String, String>> = commitNotebookImportEntriesWithSync(
        uid = uid,
        batchId = batchId,
        rows = rows,
        customersById = customersById
    ).map { it.first }

    suspend fun commitNotebookImportEntriesWithSync(
        uid: String,
        batchId: String,
        rows: List<NotebookImportEntryEntity>,
        customersById: Map<String, Customer>,
        preallocatedLedgerIds: Map<String, String> = emptyMap(),
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<Pair<Map<String, String>, RemoteDispatchOutcome>> {
        val path = "users/$uid/ledger"
        return try {
            requireUserId(uid)
            val eligible = rows.filter { it.status != "EXCLUDED" && it.totalAmount > 0.0 }
            if (eligible.isEmpty()) {
                return Result.success(
                    emptyMap<String, String>() to RemoteDispatchOutcome(
                        primaryDocId = batchId,
                        dispatchedToCache = true,
                        syncedToServer = true
                    )
                )
            }

            val batch = db.batch()
            val linkedIds = linkedMapOf<String, String>()
            val debtDeltaByCustomer = linkedMapOf<String, Double>()
            var writeCount = 0

            eligible.forEach { row ->
                val resolvedCustomer = customersById[row.customerId]
                val custId = resolvedCustomer?.id ?: ""
                val custName = resolvedCustomer?.name ?: row.customerNameRaw
                if (resolvedCustomer == null || custId.isBlank()) {
                    throw IllegalArgumentException(
                        "Link an existing customer for ₹${row.totalAmount} (${custName.ifBlank { "Unassigned" }}) before importing."
                    )
                }
                val deterministicId = preallocatedLedgerIds[row.entryId].orEmpty()
                    .ifBlank { row.linkedLedgerId }
                val ledRef = if (deterministicId.isNotBlank()) {
                    userRoot(uid).collection("ledger").document(deterministicId)
                } else {
                    userRoot(uid).collection("ledger").document()
                }
                linkedIds[row.entryId] = ledRef.id

                if (isReplay && deterministicId.isNotBlank() &&
                    checkDocumentSyncedOnServer(uid, "ledger", ledRef.id) == true
                ) {
                    return@forEach
                }

                val entryType = com.example.core.NotebookOcrParser.toLedgerEntryType(row)
                val delta = com.example.core.NotebookOcrParser.computeNetDebtDelta(row)
                val noteSummary = buildString {
                    append("[NOTEBOOK_IMPORT:$batchId] ")
                    append(if (row.entryKind == "OPENING_BALANCE") "Opening Balance" else row.productNameRaw.ifBlank { "Paper Khata Entry" })
                    if (row.dateIso.isNotBlank()) append(" (${row.dateIso})")
                    if (row.paymentMode == "CASH" || row.paymentMode == "UPI") append(" [Paid ${row.paymentMode}]")
                    if (row.paymentMode == "PARTIAL") append(" [Paid ₹${roundTwo(row.paidAmount)}]")
                }.take(200)

                val historicalTs = parseHistoricalDateIso(row.dateIso)?.let { Timestamp(it) }
                val ledMap = mapOf(
                    "customerId" to custId,
                    "customerName" to custName.take(100),
                    "entryType" to entryType,
                    "amount" to roundTwo(row.totalAmount),
                    "paymentMode" to row.paymentMode,
                    "note" to noteSummary,
                    "dueDays" to 0,
                    "createdAt" to (historicalTs ?: FieldValue.serverTimestamp()),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                batch.set(ledRef, ledMap)
                writeCount++

                if (delta > 0.0) {
                    debtDeltaByCustomer[custId] = roundTwo((debtDeltaByCustomer[custId] ?: 0.0) + delta)
                }
            }

            if (writeCount == 0) {
                return Result.success(
                    linkedIds to RemoteDispatchOutcome(
                        primaryDocId = batchId,
                        secondaryIds = linkedIds,
                        dispatchedToCache = true,
                        syncedToServer = true
                    )
                )
            }

            debtDeltaByCustomer.forEach { (custId, addDebt) ->
                val customer = customersById[custId] ?: return@forEach
                val newBal = roundTwo(customer.udhaarBalance + addDebt)
                val cRef = userRoot(uid).collection("customers").document(custId)
                batch.update(
                    cRef,
                    mapOf(
                        "udhaarBalance" to newBal,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            val synced = dispatchWriteTask(batch.commit(), waitMs, onLaterResolved)
            Result.success(
                linkedIds to RemoteDispatchOutcome(
                    primaryDocId = batchId,
                    secondaryIds = linkedIds,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun setCustomerAutoReminder(uid: String, customer: Customer, enabled: Boolean): Result<Unit> =
        setCustomerAutoReminderWithSync(uid, customer, enabled).map { Unit }

    suspend fun setCustomerAutoReminderWithSync(
        uid: String,
        customer: Customer,
        enabled: Boolean,
        waitMs: Long = 550L,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<RemoteDispatchOutcome> {
        val path = "users/$uid/customers/${customer.id}"
        return try {
            requireUserId(uid)
            require(customer.id.isNotBlank())
            val task = userRoot(uid).collection("customers").document(customer.id).update(
                mapOf(
                    "autoReminderEnabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val synced = dispatchWriteTask(task, waitMs, onLaterResolved)
            Result.success(
                RemoteDispatchOutcome(
                    primaryDocId = customer.id,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markReminderSent(
        uid: String,
        customer: Customer,
        note: String,
        channel: String = "WHATSAPP",
        status: String = "SENT",
        message: String = ""
    ): Result<Unit> = markReminderSentWithSync(uid, customer, note, channel, status, message).map { Unit }

    suspend fun markReminderSentWithSync(
        uid: String,
        customer: Customer,
        note: String,
        channel: String = "WHATSAPP",
        status: String = "SENT",
        message: String = "",
        logIdOverride: String = "",
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<RemoteDispatchOutcome> {
        val path = "users/$uid/customers/${customer.id}"
        return try {
            requireUserId(uid)
            val batch = db.batch()
            val cRef = userRoot(uid).collection("customers").document(customer.id)
            batch.update(
                cRef,
                mapOf(
                    "lastReminderNote" to note.take(160),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            var createdLogId = ""
            if (message.isNotBlank()) {
                val logRef = if (logIdOverride.isNotBlank()) {
                    userRoot(uid).collection("reminder_logs").document(logIdOverride)
                } else {
                    userRoot(uid).collection("reminder_logs").document()
                }
                createdLogId = logRef.id
                val skipLogCreate = isReplay && logIdOverride.isNotBlank() &&
                    checkDocumentSyncedOnServer(uid, "reminder_logs", logRef.id) == true
                if (!skipLogCreate) {
                    batch.set(
                        logRef,
                        mapOf<String, Any>(
                            "customerId" to customer.id,
                            "customerName" to customer.name.take(100),
                            "phone" to customer.phone.take(25),
                            "amount" to roundTwo(customer.udhaarBalance.coerceAtLeast(0.0)),
                            "channel" to if (channel == "SMS") "SMS" else "WHATSAPP",
                            "status" to status,
                            "message" to message.take(500),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            val synced = dispatchWriteTask(batch.commit(), waitMs, onLaterResolved)
            Result.success(
                RemoteDispatchOutcome(
                    primaryDocId = customer.id,
                    secondaryIds = if (createdLogId.isNotBlank()) mapOf("logId" to createdLogId) else emptyMap(),
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveSupplier(uid: String, supplier: Supplier): Result<String> =
        saveSupplierWithSync(uid, supplier).map { it.first }

    suspend fun saveSupplierWithSync(
        uid: String,
        supplier: Supplier,
        docIdOverride: String = "",
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<Pair<String, RemoteDispatchOutcome>> {
        var path = "users/$uid/suppliers"
        return try {
            requireUserId(uid)
            val name = supplier.name.trim().take(100)
            require(name.isNotEmpty()) { "Supplier name is required." }
            val resolvedId = supplier.id.ifBlank { docIdOverride }
            val docRef = if (resolvedId.isBlank()) {
                userRoot(uid).collection("suppliers").document()
            } else {
                userRoot(uid).collection("suppliers").document(resolvedId)
            }
            path = docRef.path
            val base = mapOf<String, Any>(
                "name" to name,
                "phone" to supplier.phone.trim().take(25),
                "category" to supplier.category.trim().take(60),
                "address" to supplier.address.trim().take(160),
                "outstandingBalance" to roundTwo(supplier.outstandingBalance.coerceAtLeast(0.0)),
                "notes" to supplier.notes.trim().take(200),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val existsOnServer = if (isReplay && supplier.id.isBlank()) {
                checkDocumentSyncedOnServer(uid, "suppliers", docRef.id) == true
            } else {
                false
            }
            val writeTask = if (supplier.id.isBlank() && !existsOnServer) {
                docRef.set(base + ("createdAt" to FieldValue.serverTimestamp()))
            } else {
                docRef.update(base)
            }
            val synced = dispatchWriteTask(writeTask, waitMs, onLaterResolved)
            Result.success(
                docRef.id to RemoteDispatchOutcome(
                    primaryDocId = docRef.id,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun createPurchaseOrder(
        uid: String,
        supplierId: String,
        supplierName: String,
        lines: List<PoLineParsed>,
        paidAmount: Double,
        invoiceRef: String,
        notes: String,
        poSequence: Int
    ): Result<Unit> = createPurchaseOrderWithSync(
        uid = uid,
        supplierId = supplierId,
        supplierName = supplierName,
        lines = lines,
        paidAmount = paidAmount,
        invoiceRef = invoiceRef,
        notes = notes,
        poSequence = poSequence
    ).map { Unit }

    suspend fun createPurchaseOrderWithSync(
        uid: String,
        supplierId: String,
        supplierName: String,
        lines: List<PoLineParsed>,
        paidAmount: Double,
        invoiceRef: String,
        notes: String,
        poSequence: Int,
        poIdOverride: String = "",
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<Pair<String, RemoteDispatchOutcome>> {
        val path = "users/$uid/purchase_orders"
        return try {
            requireUserId(uid)
            require(lines.isNotEmpty()) { "Select at least one product for PO." }
            val total = roundTwo(lines.sumOf { it.qty * it.unitCost })
            val paid = roundTwo(paidAmount.coerceIn(0.0, total))
            val due = roundTwo((total - paid).coerceAtLeast(0.0))
            val docRef = if (poIdOverride.isNotBlank()) {
                userRoot(uid).collection("purchase_orders").document(poIdOverride)
            } else {
                userRoot(uid).collection("purchase_orders").document()
            }
            if (isReplay && poIdOverride.isNotBlank() && checkDocumentSyncedOnServer(uid, "purchase_orders", docRef.id) == true) {
                return Result.success(
                    docRef.id to RemoteDispatchOutcome(
                        primaryDocId = docRef.id,
                        dispatchedToCache = true,
                        syncedToServer = true
                    )
                )
            }
            val task = docRef.set(
                mapOf<String, Any>(
                    "poNumber" to "PO-${2000 + poSequence}",
                    "supplierId" to supplierId,
                    "supplierName" to supplierName.take(100),
                    "status" to "ORDERED",
                    "totalAmount" to total,
                    "paidAmount" to paid,
                    "dueAmount" to due,
                    "itemCount" to lines.sumOf { it.qty.toInt().coerceAtLeast(1) },
                    "itemsSummary" to lines.take(100).map { encodePoLine(it.productId, it.name, it.qty, it.unitCost) },
                    "invoiceRef" to invoiceRef.trim().take(60),
                    "notes" to notes.trim().take(200),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val synced = dispatchWriteTask(task, waitMs, onLaterResolved)
            Result.success(
                docRef.id to RemoteDispatchOutcome(
                    primaryDocId = docRef.id,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updatePurchaseOrderStatus(
        uid: String,
        po: PurchaseOrder,
        newStatus: String,
        productsById: Map<String, Product>,
        supplier: Supplier?
    ): Result<Unit> = updatePurchaseOrderStatusWithSync(uid, po, newStatus, productsById, supplier).map { Unit }

    suspend fun updatePurchaseOrderStatusWithSync(
        uid: String,
        po: PurchaseOrder,
        newStatus: String,
        productsById: Map<String, Product>,
        supplier: Supplier?,
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<RemoteDispatchOutcome> {
        val path = "users/$uid/purchase_orders/${po.id}"
        return try {
            requireUserId(uid)
            val poRef = userRoot(uid).collection("purchase_orders").document(po.id)
            if (isReplay) {
                val alreadyUpdated = runCatching {
                    val serverPo = poRef.get(Source.SERVER).await()
                    serverPo.exists() && serverPo.getString("status") == newStatus
                }.getOrDefault(false)
                if (alreadyUpdated) {
                    return Result.success(
                        RemoteDispatchOutcome(
                            primaryDocId = po.id,
                            dispatchedToCache = true,
                            syncedToServer = true
                        )
                    )
                }
            }
            val batch = db.batch()
            batch.update(
                poRef,
                mapOf(
                    "status" to newStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            // Goods Received -> aggregate qty per product before batch update + priceHistory update + supplier due
            if (newStatus == "RECEIVED" && po.status == "ORDERED") {
                val receivedByProd = mutableMapOf<String, Pair<Double, Double>>()
                po.itemsSummary.forEach { raw ->
                    val line = decodePoLine(raw) ?: return@forEach
                    if (line.productId.isBlank() || productsById[line.productId] == null) return@forEach
                    val prev = receivedByProd[line.productId]
                    val sumQty = roundTwo((prev?.first ?: 0.0) + line.qty)
                    val newCost = roundTwo(line.unitCost.coerceAtLeast(0.0))
                    receivedByProd[line.productId] = sumQty to newCost
                }
                receivedByProd.forEach { (pid, qtyAndCost) ->
                    val prod = productsById[pid] ?: return@forEach
                    val (sumQty, newCost) = qtyAndCost
                    val pRef = userRoot(uid).collection("products").document(prod.id)
                    val priceTag = "${formatDateIso()}|Buy $newCost|Sell ${roundTwo(prod.sellingPrice)}"
                    val history = (listOf(priceTag) + prod.priceHistory.filter { it != priceTag }).take(20)
                    batch.update(
                        pRef,
                        mapOf(
                            "stockQty" to roundTwo(prod.stockQty + sumQty),
                            "purchasePrice" to newCost,
                            "priceHistory" to history,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                if (supplier != null && supplier.id.isNotBlank() && po.dueAmount > 0.0) {
                    val sRef = userRoot(uid).collection("suppliers").document(supplier.id)
                    batch.update(
                        sRef,
                        mapOf(
                            "outstandingBalance" to roundTwo(supplier.outstandingBalance + po.dueAmount),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            // Purchase return -> aggregate qty per product before batch update AND reconcile supplier outstanding balance
            if (newStatus == "RETURNED" && po.status == "RECEIVED") {
                val returnedQtyByProd = mutableMapOf<String, Double>()
                po.itemsSummary.forEach { raw ->
                    val line = decodePoLine(raw) ?: return@forEach
                    if (line.productId.isBlank() || productsById[line.productId] == null) return@forEach
                    returnedQtyByProd[line.productId] = roundTwo((returnedQtyByProd[line.productId] ?: 0.0) + line.qty)
                }
                returnedQtyByProd.forEach { (pid, sumQty) ->
                    val prod = productsById[pid] ?: return@forEach
                    val pRef = userRoot(uid).collection("products").document(prod.id)
                    batch.update(
                        pRef,
                        mapOf(
                            "stockQty" to roundTwo((prod.stockQty - sumQty).coerceAtLeast(0.0)),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                if (supplier != null && supplier.id.isNotBlank() && po.dueAmount > 0.0) {
                    val sRef = userRoot(uid).collection("suppliers").document(supplier.id)
                    val updatedDue = roundTwo((supplier.outstandingBalance - po.dueAmount).coerceAtLeast(0.0))
                    batch.update(
                        sRef,
                        mapOf(
                            "outstandingBalance" to updatedDue,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            val synced = dispatchWriteTask(batch.commit(), waitMs, onLaterResolved)
            Result.success(
                RemoteDispatchOutcome(
                    primaryDocId = po.id,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun recordSupplierPayment(
        uid: String,
        supplier: Supplier,
        amount: Double
    ): Result<Unit> = recordSupplierPaymentWithSync(uid, supplier, amount).map { Unit }

    suspend fun recordSupplierPaymentWithSync(
        uid: String,
        supplier: Supplier,
        amount: Double,
        waitMs: Long = 550L,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<RemoteDispatchOutcome> {
        val path = "users/$uid/suppliers/${supplier.id}"
        return try {
            requireUserId(uid)
            require(supplier.id.isNotBlank())
            require(amount > 0.0) { "Payment amount must be positive." }
            val nextBalance = roundTwo((supplier.outstandingBalance - amount).coerceAtLeast(0.0))
            val task = userRoot(uid).collection("suppliers").document(supplier.id).update(
                mapOf(
                    "outstandingBalance" to nextBalance,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val synced = dispatchWriteTask(task, waitMs, onLaterResolved)
            Result.success(
                RemoteDispatchOutcome(
                    primaryDocId = supplier.id,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    data class RestoreBackupOutcome(
        val restoredCount: Int,
        val productIdMap: Map<String, String> = emptyMap(),
        val customerIdMap: Map<String, String> = emptyMap(),
        val supplierIdMap: Map<String, String> = emptyMap(),
        val billIdMap: Map<String, String> = emptyMap(),
        val ledgerIdMap: Map<String, String> = emptyMap(),
        val poIdMap: Map<String, String> = emptyMap(),
        val staffIdMap: Map<String, String> = emptyMap(),
        val skippedDuplicateCount: Int = 0,
        val collisionCount: Int = 0,
        val pendingSyncRecordsPreserved: Int = 0,
        val unrecoverableReferences: List<String> = emptyList(),
        val warnings: List<String> = emptyList()
    )

    private fun parseHistoricalDateIso(dateIso: String): Date? {
        if (dateIso.isBlank()) return null
        return runCatching {
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { isLenient = false }
            val parsed = fmt.parse(dateIso.trim()) ?: return null
            val safeMs = BackupRestorePlanner.safeHistoricalMillis(parsed.time) ?: return null
            Date(safeMs)
        }.getOrNull()
    }

    private fun preservedTimestampOrServer(
        rawTimestamp: Timestamp?,
        nowMillis: Long
    ): Any {
        val ms = BackupRestorePlanner.safeHistoricalMillis(rawTimestamp?.toDate()?.time ?: 0L, nowMillis)
        return if (ms != null) Timestamp(Date(ms)) else FieldValue.serverTimestamp()
    }

    suspend fun restoreBackupToFirestore(
        uid: String,
        bundle: ShopBackupBundle,
        existingProducts: List<Product>,
        existingBills: List<Bill>,
        existingCustomers: List<Customer>,
        existingSuppliers: List<Supplier>,
        existingLedger: List<LedgerEntry> = emptyList(),
        existingPurchaseOrders: List<PurchaseOrder> = emptyList(),
        currentShopSettings: ShopSettings? = null
    ): Result<Int> = restoreBackupWithMapping(
        uid = uid,
        bundle = bundle,
        existingProducts = existingProducts,
        existingBills = existingBills,
        existingCustomers = existingCustomers,
        existingSuppliers = existingSuppliers,
        existingLedger = existingLedger,
        existingPurchaseOrders = existingPurchaseOrders,
        currentShopSettings = currentShopSettings
    ).map { it.restoredCount }

    suspend fun restoreBackupWithMapping(
        uid: String,
        bundle: ShopBackupBundle,
        existingProducts: List<Product>,
        existingBills: List<Bill>,
        existingCustomers: List<Customer>,
        existingSuppliers: List<Supplier>,
        existingLedger: List<LedgerEntry> = emptyList(),
        existingPurchaseOrders: List<PurchaseOrder> = emptyList(),
        existingExpenses: List<Expense> = emptyList(),
        existingStaff: List<StaffMember> = emptyList(),
        currentShopSettings: ShopSettings? = null
    ): Result<RestoreBackupOutcome> {
        val path = "users/$uid"
        val nowMillis = System.currentTimeMillis()
        var restoredCount = 0
        return try {
            requireUserId(uid)
            val unrecoverable = mutableListOf<String>()
            val warnings = mutableListOf<String>()
            var skippedCount = 0
            var collisionCount = 0

            // 1. Suppliers first so Products & POs can remap supplierId accurately
            val supPlan = BackupRestorePlanner.planSuppliersRestore(bundle.suppliers, existingSuppliers)
            val knownSupplierIds = existingSuppliers.map { it.id }.toSet() + supPlan.supplierIdMap.values
            skippedCount += supPlan.skippedDuplicateCount
            supPlan.toInsert.chunked(200).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { planned ->
                    val s = planned.supplier
                    val ref = userRoot(uid).collection("suppliers").document(planned.docId)
                    batch.set(
                        ref,
                        mapOf<String, Any>(
                            "name" to s.name.trim().take(100),
                            "phone" to s.phone.trim().take(25),
                            "category" to s.category.trim().take(60),
                            "address" to s.address.trim().take(160),
                            "outstandingBalance" to roundTwo(s.outstandingBalance.coerceAtLeast(0.0)),
                            "notes" to s.notes.trim().take(200),
                            "createdAt" to preservedTimestampOrServer(s.createdAt, nowMillis),
                            "updatedAt" to preservedTimestampOrServer(s.updatedAt ?: s.createdAt, nowMillis)
                        )
                    )
                }
                batch.commit().await()
                restoredCount += chunk.size
            }

            // 2. Customers before Bills & Ledger so customerId links survive cross-account restore
            val custPlan = BackupRestorePlanner.planCustomersRestore(bundle.customers, existingCustomers)
            val knownCustomerIds = existingCustomers.map { it.id }.toSet() + custPlan.customerIdMap.values
            skippedCount += custPlan.skippedDuplicateCount
            custPlan.toInsert.chunked(200).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { planned ->
                    val c = planned.customer
                    val ref = userRoot(uid).collection("customers").document(planned.docId)
                    val safeGroup = if (c.groupName in listOf("REGULAR", "VIP", "WHOLESALE")) c.groupName else "REGULAR"
                    batch.set(
                        ref,
                        mapOf<String, Any>(
                            "name" to c.name.trim().take(100),
                            "phone" to c.phone.trim().take(25),
                            "groupName" to safeGroup,
                            "discountPercent" to c.discountPercent.coerceIn(0.0, 50.0),
                            "totalPurchased" to roundTwo(c.totalPurchased.coerceAtLeast(0.0)),
                            "udhaarBalance" to roundTwo(c.udhaarBalance.coerceAtLeast(0.0)),
                            "loyaltyPoints" to c.loyaltyPoints.coerceAtLeast(0),
                            "lastReminderNote" to c.lastReminderNote.take(160),
                            "lastPurchaseNote" to c.lastPurchaseNote.take(120),
                            "autoReminderEnabled" to c.autoReminderEnabled,
                            "dueDateMillis" to c.dueDateMillis.coerceAtLeast(0L),
                            "duePeriodDays" to c.duePeriodDays.coerceIn(1, 365),
                            "lastAutoReminderAtMillis" to c.lastAutoReminderAtMillis.coerceAtLeast(0L),
                            "reminderMessageTemplate" to c.reminderMessageTemplate.take(320),
                            "createdAt" to preservedTimestampOrServer(c.createdAt, nowMillis),
                            "updatedAt" to preservedTimestampOrServer(c.updatedAt ?: c.createdAt, nowMillis)
                        )
                    )
                }
                batch.commit().await()
                restoredCount += chunk.size
            }

            // 3. Products with remapped supplierId and preserved priceHistory + timestamps
            val prodPlan = BackupRestorePlanner.planProductsRestore(
                backupProducts = bundle.products,
                existingProducts = existingProducts,
                supplierIdMap = supPlan.supplierIdMap,
                knownSupplierIds = knownSupplierIds
            )
            skippedCount += prodPlan.skippedDuplicateCount
            unrecoverable += prodPlan.unrecoverableReferences
            prodPlan.toInsert.chunked(200).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { planned ->
                    val p = planned.product
                    val docRef = userRoot(uid).collection("products").document(planned.docId)
                    val safeHistory = if (p.priceHistory.isNotEmpty()) {
                        p.priceHistory.takeLast(20)
                    } else {
                        listOf("${formatDateIso()}|Buy ${roundTwo(p.purchasePrice)}|Sell ${roundTwo(p.sellingPrice)}")
                    }
                    batch.set(
                        docRef,
                        mapOf<String, Any>(
                            "name" to p.name.trim().take(120),
                            "sku" to p.sku.trim().take(40),
                            "category" to p.category.trim().ifEmpty { "General" }.take(50),
                            "brand" to p.brand.trim().take(60),
                            "variant" to p.variant.trim().take(60),
                            "unit" to p.unit.trim().ifEmpty { "pcs" }.take(20),
                            "purchasePrice" to roundTwo(p.purchasePrice.coerceAtLeast(0.0)),
                            "sellingPrice" to roundTwo(p.sellingPrice.coerceAtLeast(0.0)),
                            "mrp" to roundTwo(p.mrp.coerceAtLeast(p.sellingPrice).coerceAtLeast(0.0)),
                            "gstPercent" to p.gstPercent.coerceIn(0.0, 100.0),
                            "stockQty" to roundTwo(p.stockQty.coerceAtLeast(0.0)),
                            "minStock" to roundTwo(p.minStock.coerceAtLeast(0.0)),
                            "damagedQty" to roundTwo(p.damagedQty.coerceAtLeast(0.0)),
                            "batchNo" to p.batchNo.trim().take(40),
                            "expiryDate" to p.expiryDate.trim().take(20),
                            "supplierId" to p.supplierId.trim().take(128),
                            "supplierName" to p.supplierName.trim().take(100),
                            "priceHistory" to safeHistory,
                            "publishedOnline" to p.publishedOnline,
                            "createdAt" to preservedTimestampOrServer(p.createdAt, nowMillis),
                            "updatedAt" to preservedTimestampOrServer(p.updatedAt ?: p.createdAt, nowMillis)
                        )
                    )
                }
                batch.commit().await()
                restoredCount += chunk.size
            }

            // 4. Bills with remapped customerId, remapped itemsSummary productIds, collision safety & original timestamps
            val billPlan = BackupRestorePlanner.planBillsRestore(
                backupBills = bundle.bills,
                existingBills = existingBills,
                customerIdMap = custPlan.customerIdMap,
                productIdMap = prodPlan.productIdMap,
                knownCustomerIds = knownCustomerIds
            )
            skippedCount += billPlan.skippedDuplicateCount
            collisionCount += billPlan.collisionCount
            unrecoverable += billPlan.unrecoverableReferences
            warnings += billPlan.warnings
            billPlan.toInsert.chunked(200).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { planned ->
                    val b = planned.bill
                    val ref = userRoot(uid).collection("bills").document(planned.docId)
                    batch.set(
                        ref,
                        mapOf<String, Any>(
                            "billNumber" to b.billNumber.take(40),
                            "customerId" to b.customerId.take(128),
                            "customerName" to b.customerName.ifBlank { "Walk-in" }.take(100),
                            "paymentMode" to if (b.paymentMode in listOf("CASH", "UPI", "CREDIT", "PARTIAL")) b.paymentMode else "CASH",
                            "status" to if (b.status in listOf("COMPLETED", "PARTIAL_PAID", "RETURNED", "EXCHANGED")) b.status else "COMPLETED",
                            "subtotal" to roundTwo(b.subtotal.coerceAtLeast(0.0)),
                            "discount" to roundTwo(b.discount.coerceAtLeast(0.0)),
                            "taxAmount" to roundTwo(b.taxAmount.coerceAtLeast(0.0)),
                            "totalAmount" to roundTwo(b.totalAmount.coerceAtLeast(0.0)),
                            "paidAmount" to roundTwo(b.paidAmount.coerceAtLeast(0.0)),
                            "dueAmount" to roundTwo(b.dueAmount.coerceAtLeast(0.0)),
                            "totalCost" to roundTwo(b.totalCost.coerceAtLeast(0.0)),
                            "grossProfit" to roundTwo(b.grossProfit),
                            "itemCount" to b.itemCount.coerceAtLeast(0),
                            "itemsSummary" to b.itemsSummary.take(100),
                            "notes" to b.notes.take(200),
                            "createdAt" to preservedTimestampOrServer(b.createdAt, nowMillis),
                            "updatedAt" to preservedTimestampOrServer(b.updatedAt ?: b.createdAt, nowMillis)
                        )
                    )
                }
                batch.commit().await()
                restoredCount += chunk.size
            }

            // 5. Ledger entries — non-lossy dedup with remapped customerId & preserved timestamps
            val ledgerPlan = BackupRestorePlanner.planLedgerRestore(
                backupLedger = bundle.ledger,
                existingLedger = existingLedger,
                customerIdMap = custPlan.customerIdMap,
                knownCustomerIds = knownCustomerIds
            )
            skippedCount += ledgerPlan.skippedDuplicateCount
            unrecoverable += ledgerPlan.unrecoverableReferences
            ledgerPlan.toInsert.chunked(200).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { planned ->
                    val le = planned.entry
                    val ref = userRoot(uid).collection("ledger").document(planned.docId)
                    batch.set(
                        ref,
                        mapOf<String, Any>(
                            "customerId" to le.customerId.take(128),
                            "customerName" to le.customerName.ifBlank { "Customer" }.take(100),
                            "entryType" to le.entryType,
                            "amount" to roundTwo(le.amount),
                            "paymentMode" to le.paymentMode,
                            "note" to le.note.trim().take(200),
                            "dueDays" to le.dueDays.coerceIn(0, 365),
                            "createdAt" to preservedTimestampOrServer(le.createdAt, nowMillis),
                            "updatedAt" to preservedTimestampOrServer(le.updatedAt ?: le.createdAt, nowMillis)
                        )
                    )
                }
                batch.commit().await()
                restoredCount += chunk.size
            }

            // 6. Purchase Orders with remapped supplierId, remapped itemsSummary productIds & collision safety
            val poPlan = BackupRestorePlanner.planPurchaseOrdersRestore(
                backupPos = bundle.purchaseOrders,
                existingPos = existingPurchaseOrders,
                supplierIdMap = supPlan.supplierIdMap,
                productIdMap = prodPlan.productIdMap,
                knownSupplierIds = knownSupplierIds
            )
            skippedCount += poPlan.skippedDuplicateCount
            collisionCount += poPlan.collisionCount
            unrecoverable += poPlan.unrecoverableReferences
            warnings += poPlan.warnings
            poPlan.toInsert.chunked(200).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { planned ->
                    val po = planned.po
                    val ref = userRoot(uid).collection("purchase_orders").document(planned.docId)
                    batch.set(
                        ref,
                        mapOf<String, Any>(
                            "poNumber" to po.poNumber.take(40),
                            "supplierId" to po.supplierId.take(128),
                            "supplierName" to po.supplierName.ifBlank { "Supplier" }.take(100),
                            "status" to po.status,
                            "totalAmount" to roundTwo(po.totalAmount.coerceAtLeast(0.0)),
                            "paidAmount" to roundTwo(po.paidAmount.coerceAtLeast(0.0)),
                            "dueAmount" to roundTwo(po.dueAmount.coerceAtLeast(0.0)),
                            "itemCount" to po.itemCount.coerceAtLeast(0),
                            "itemsSummary" to po.itemsSummary.take(100),
                            "invoiceRef" to po.invoiceRef.take(60),
                            "notes" to po.notes.take(200),
                            "createdAt" to preservedTimestampOrServer(po.createdAt, nowMillis),
                            "updatedAt" to preservedTimestampOrServer(po.updatedAt ?: po.createdAt, nowMillis)
                        )
                    )
                }
                batch.commit().await()
                restoredCount += chunk.size
            }

            // 7. Expenses — deterministic idempotent IDs with preserved timestamps
            val expPlan = BackupRestorePlanner.planExpensesRestore(bundle.expenses, existingExpenses)
            skippedCount += expPlan.skippedDuplicateCount
            expPlan.toInsert.chunked(200).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { planned ->
                    val e = planned.expense
                    val ref = userRoot(uid).collection("expenses").document(planned.docId)
                    batch.set(
                        ref,
                        mapOf<String, Any>(
                            "title" to e.title.take(100),
                            "category" to e.category,
                            "amount" to roundTwo(e.amount),
                            "paymentMode" to e.paymentMode,
                            "notes" to e.notes.trim().take(200),
                            "createdAt" to preservedTimestampOrServer(e.createdAt, nowMillis),
                            "updatedAt" to preservedTimestampOrServer(e.updatedAt ?: e.createdAt, nowMillis)
                        )
                    )
                }
                batch.commit().await()
                restoredCount += chunk.size
            }

            // 8. Staff — deterministic idempotent IDs with preserved timestamps
            val staffPlan = BackupRestorePlanner.planStaffRestore(bundle.staff, existingStaff)
            skippedCount += staffPlan.skippedDuplicateCount
            staffPlan.toInsert.chunked(200).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { planned ->
                    val st = planned.staff
                    val ref = userRoot(uid).collection("staff").document(planned.docId)
                    batch.set(
                        ref,
                        mapOf<String, Any>(
                            "name" to st.name.take(100),
                            "phone" to st.phone.trim().take(25),
                            "role" to st.role,
                            "permissions" to st.permissions.take(120),
                            "attendanceStatus" to st.attendanceStatus,
                            "monthlySalary" to roundTwo(st.monthlySalary.coerceAtLeast(0.0)),
                            "salesTotal" to roundTwo(st.salesTotal.coerceAtLeast(0.0)),
                            "createdAt" to preservedTimestampOrServer(st.createdAt, nowMillis),
                            "updatedAt" to preservedTimestampOrServer(st.updatedAt ?: st.createdAt, nowMillis)
                        )
                    )
                }
                batch.commit().await()
                restoredCount += chunk.size
            }

            // 9. Shop settings — only fill in when shop profile is still unconfigured
            if (bundle.shop.shopName.isNotBlank() &&
                (currentShopSettings == null || (currentShopSettings.shopName == "My Dukan" && currentShopSettings.upiId.isBlank()))
            ) {
                val docRef = userRoot(uid).collection("settings").document("shop_profile")
                val base = mapOf<String, Any>(
                    "shopName" to bundle.shop.shopName.trim().ifEmpty { "My Dukan" }.take(100),
                    "ownerName" to bundle.shop.ownerName.trim().take(80),
                    "phone" to bundle.shop.phone.trim().take(25),
                    "address" to bundle.shop.address.trim().take(200),
                    "upiId" to bundle.shop.upiId.trim().take(80),
                    "gstNumber" to bundle.shop.gstNumber.trim().take(30),
                    "printerWidth" to if (bundle.shop.printerWidth == "80mm") "80mm" else "58mm",
                    "reminderTemplate" to bundle.shop.reminderTemplate.trim().take(320),
                    "updatedAt" to preservedTimestampOrServer(bundle.shop.updatedAt ?: bundle.shop.createdAt, nowMillis)
                )
                if (currentShopSettings == null) {
                    docRef.set(base + ("createdAt" to preservedTimestampOrServer(bundle.shop.createdAt, nowMillis))).await()
                } else {
                    docRef.update(base).await()
                }
                restoredCount++
            }

            Result.success(
                RestoreBackupOutcome(
                    restoredCount = restoredCount,
                    productIdMap = prodPlan.productIdMap,
                    customerIdMap = custPlan.customerIdMap,
                    supplierIdMap = supPlan.supplierIdMap,
                    billIdMap = billPlan.billIdMap,
                    ledgerIdMap = ledgerPlan.ledgerIdMap,
                    poIdMap = poPlan.poIdMap,
                    staffIdMap = staffPlan.staffIdMap,
                    skippedDuplicateCount = skippedCount,
                    collisionCount = collisionCount,
                    unrecoverableReferences = unrecoverable.distinct(),
                    warnings = warnings.distinct()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            val recoveryNote = if (restoredCount > 0) {
                "Restore interrupted after $restoredCount cloud write(s). Safe to retry — deterministic IDs prevent duplicates."
            } else {
                "Restore failed before committing records: ${e.localizedMessage ?: "unknown error"}"
            }
            Result.failure(IllegalStateException(recoveryNote, e))
        }
    }

    suspend fun saveExpense(uid: String, expense: Expense): Result<Unit> =
        saveExpenseWithSync(uid, expense).map { Unit }

    suspend fun saveExpenseWithSync(
        uid: String,
        expense: Expense,
        docIdOverride: String = "",
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<Pair<String, RemoteDispatchOutcome>> {
        var path = "users/$uid/expenses"
        return try {
            requireUserId(uid)
            val title = expense.title.trim().take(100)
            require(title.isNotEmpty()) { "Expense title is required." }
            require(expense.amount > 0.0) { "Amount must be greater than 0." }
            val docRef = if (docIdOverride.isNotBlank()) {
                userRoot(uid).collection("expenses").document(docIdOverride)
            } else {
                userRoot(uid).collection("expenses").document()
            }
            path = docRef.path
            if (isReplay && docIdOverride.isNotBlank() && checkDocumentSyncedOnServer(uid, "expenses", docRef.id) == true) {
                return Result.success(
                    docRef.id to RemoteDispatchOutcome(
                        primaryDocId = docRef.id,
                        dispatchedToCache = true,
                        syncedToServer = true
                    )
                )
            }
            val task = docRef.set(
                mapOf<String, Any>(
                    "title" to title,
                    "category" to expense.category,
                    "amount" to roundTwo(expense.amount),
                    "paymentMode" to expense.paymentMode,
                    "notes" to expense.notes.trim().take(200),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val synced = dispatchWriteTask(task, waitMs, onLaterResolved)
            Result.success(
                docRef.id to RemoteDispatchOutcome(
                    primaryDocId = docRef.id,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveStaff(uid: String, member: StaffMember): Result<Unit> =
        saveStaffWithSync(uid, member).map { Unit }

    suspend fun saveStaffWithSync(
        uid: String,
        member: StaffMember,
        docIdOverride: String = "",
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<Pair<String, RemoteDispatchOutcome>> {
        var path = "users/$uid/staff"
        return try {
            requireUserId(uid)
            val name = member.name.trim().take(100)
            require(name.isNotEmpty()) { "Staff name is required." }
            val resolvedId = member.id.ifBlank { docIdOverride }
            val docRef = if (resolvedId.isBlank()) {
                userRoot(uid).collection("staff").document()
            } else {
                userRoot(uid).collection("staff").document(resolvedId)
            }
            path = docRef.path
            val base = mapOf<String, Any>(
                "name" to name,
                "phone" to member.phone.trim().take(25),
                "role" to member.role,
                "permissions" to member.permissions.take(120),
                "attendanceStatus" to member.attendanceStatus,
                "monthlySalary" to roundTwo(member.monthlySalary.coerceAtLeast(0.0)),
                "salesTotal" to roundTwo(member.salesTotal.coerceAtLeast(0.0)),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val existsOnServer = if (isReplay && member.id.isBlank()) {
                checkDocumentSyncedOnServer(uid, "staff", docRef.id) == true
            } else {
                false
            }
            val writeTask = if (member.id.isBlank() && !existsOnServer) {
                docRef.set(base + ("createdAt" to FieldValue.serverTimestamp()))
            } else {
                docRef.update(base)
            }
            val synced = dispatchWriteTask(writeTask, waitMs, onLaterResolved)
            Result.success(
                docRef.id to RemoteDispatchOutcome(
                    primaryDocId = docRef.id,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun saveShopSettings(uid: String, settings: ShopSettings, exists: Boolean): Result<Unit> =
        saveShopSettingsWithSync(uid, settings, exists).map { Unit }

    suspend fun saveShopSettingsWithSync(
        uid: String,
        settings: ShopSettings,
        exists: Boolean,
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<RemoteDispatchOutcome> {
        val path = "users/$uid/settings/shop_profile"
        return try {
            requireUserId(uid)
            val name = settings.shopName.trim().ifEmpty { "My Dukan" }.take(100)
            val docRef = userRoot(uid).collection("settings").document("shop_profile")
            val base = mapOf<String, Any>(
                "shopName" to name,
                "ownerName" to settings.ownerName.trim().take(80),
                "phone" to settings.phone.trim().take(25),
                "address" to settings.address.trim().take(200),
                "upiId" to settings.upiId.trim().take(80),
                "gstNumber" to settings.gstNumber.trim().take(30),
                "printerWidth" to if (settings.printerWidth == "80mm") "80mm" else "58mm",
                "reminderTemplate" to settings.reminderTemplate.trim().take(320),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val effectiveExists = if (isReplay) {
                checkDocumentSyncedOnServer(uid, "settings", "shop_profile") ?: exists
            } else {
                exists
            }
            val writeTask = if (!effectiveExists) {
                docRef.set(base + ("createdAt" to FieldValue.serverTimestamp()))
            } else {
                docRef.update(base)
            }
            val synced = dispatchWriteTask(writeTask, waitMs, onLaterResolved)
            Result.success(
                RemoteDispatchOutcome(
                    primaryDocId = "shop_profile",
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun saveVerifiedUdhaarWithSync(
        uid: String,
        record: VerifiedUdhaarRecordEntity,
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        forceUpdate: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<RemoteDispatchOutcome> {
        val docId = record.ackId
        val path = "users/$uid/udhaar_acknowledgements/$docId"
        return try {
            requireUserId(uid)
            require(docId.isNotBlank()) { "Acknowledgement ID is required." }
            val docRef = userRoot(uid).collection("udhaar_acknowledgements").document(docId)

            val mutableFields = mapOf<String, Any>(
                "status" to record.status,
                "ackMethod" to record.ackMethod,
                "signatureRelativePath" to record.signatureRelativePath.take(160),
                "signatureSha256" to record.signatureSha256.take(64),
                "customerAckAtMillis" to record.customerAckAtMillis.coerceAtLeast(0L),
                "shopkeeperUid" to record.shopkeeperUid.take(128),
                "shopkeeperEmail" to record.shopkeeperEmail.take(160),
                "shopkeeperConfirmedAtMillis" to record.shopkeeperConfirmedAtMillis.coerceAtLeast(0L),
                "supersededByAckId" to record.supersededByAckId.take(128),
                "supersededReason" to record.supersededReason.take(200),
                "notes" to record.notes.take(240),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val fullPayload = mutableFields + mapOf<String, Any>(
                "billId" to record.billId.take(128),
                "billNumber" to record.billNumber.ifBlank { "DRAFT" }.take(40),
                "billVersion" to record.billVersion.coerceAtLeast(1),
                "customerId" to record.customerId.take(128),
                "customerName" to record.customerName.ifBlank { "Customer" }.take(100),
                "customerPhone" to record.customerPhone.take(25),
                "itemsSnapshotJson" to record.itemsSnapshotJson.take(16000),
                "subtotal" to roundTwo(record.subtotal.coerceAtLeast(0.0)),
                "discountAmount" to roundTwo(record.discountAmount.coerceAtLeast(0.0)),
                "taxAmount" to roundTwo(record.taxAmount.coerceAtLeast(0.0)),
                "totalBillAmount" to roundTwo(record.totalBillAmount.coerceAtLeast(0.0)),
                "paidAtBillTime" to roundTwo(record.paidAtBillTime.coerceAtLeast(0.0)),
                "previousOutstandingBalance" to roundTwo(record.previousOutstandingBalance.coerceAtLeast(0.0)),
                "newCreditAmount" to roundTwo(record.newCreditAmount.coerceAtLeast(0.0)),
                "consentStatement" to record.consentStatement.ifBlank { "Confirmed" }.take(300),
                "supersedesAckId" to record.supersedesAckId.take(128),
                "receiptNumber" to record.receiptNumber.ifBlank { "ACK" }.take(60),
                "idempotencyKey" to record.idempotencyKey.ifBlank { docId }.take(128),
                "createdAt" to FieldValue.serverTimestamp()
            )

            val existsOnServer = if (isReplay || forceUpdate) {
                checkDocumentSyncedOnServer(uid, "udhaar_acknowledgements", docId)
            } else null

            val task = when {
                existsOnServer == true -> docRef.update(mutableFields)
                forceUpdate && existsOnServer == null -> docRef.update(mutableFields)
                else -> docRef.set(fullPayload)
            }
            val synced = dispatchWriteTask(task, waitMs, onLaterResolved)
            Result.success(
                RemoteDispatchOutcome(
                    primaryDocId = docId,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun saveUdhaarDisputeWithSync(
        uid: String,
        dispute: UdhaarDisputeEntity,
        waitMs: Long = 550L,
        isReplay: Boolean = false,
        forceUpdate: Boolean = false,
        onLaterResolved: (Boolean, String?) -> Unit = { _, _ -> }
    ): Result<RemoteDispatchOutcome> {
        val docId = dispute.disputeId
        val path = "users/$uid/udhaar_disputes/$docId"
        return try {
            requireUserId(uid)
            require(docId.isNotBlank()) { "Dispute ID is required." }
            val docRef = userRoot(uid).collection("udhaar_disputes").document(docId)

            val mutableFields = mapOf<String, Any>(
                "status" to dispute.status,
                "resolutionNotes" to dispute.resolutionNotes.take(400),
                "resolvedAtMillis" to dispute.resolvedAtMillis.coerceAtLeast(0L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val fullPayload = mutableFields + mapOf<String, Any>(
                "ackId" to dispute.ackId.take(128),
                "billId" to dispute.billId.take(128),
                "billNumber" to dispute.billNumber.ifBlank { "BILL" }.take(40),
                "billVersion" to dispute.billVersion.coerceAtLeast(1),
                "customerId" to dispute.customerId.take(128),
                "customerName" to dispute.customerName.ifBlank { "Customer" }.take(100),
                "category" to dispute.category,
                "description" to dispute.description.take(400),
                "openedAtMillis" to dispute.openedAtMillis.coerceAtLeast(0L),
                "idempotencyKey" to dispute.idempotencyKey.ifBlank { docId }.take(128),
                "createdAt" to FieldValue.serverTimestamp()
            )

            val existsOnServer = if (isReplay || forceUpdate) {
                checkDocumentSyncedOnServer(uid, "udhaar_disputes", docId)
            } else null

            val task = when {
                existsOnServer == true -> docRef.update(mutableFields)
                forceUpdate && existsOnServer == null -> docRef.update(mutableFields)
                else -> docRef.set(fullPayload)
            }
            val synced = dispatchWriteTask(task, waitMs, onLaterResolved)
            Result.success(
                RemoteDispatchOutcome(
                    primaryDocId = docId,
                    dispatchedToCache = true,
                    syncedToServer = synced
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun replayMutation(
        uid: String,
        mutation: PendingSyncMutationEntity
    ): Result<RemoteDispatchOutcome> {
        return try {
            val o = JSONObject(mutation.payloadJson)
            when (mutation.operationType) {
                MutationOpType.CREATE_BILL -> {
                    val cartArr = o.optJSONArray("cart") ?: JSONArray()
                    val cart = buildList {
                        for (i in 0 until cartArr.length()) {
                            val itemObj = cartArr.optJSONObject(i) ?: continue
                            val prod = OfflineMutationPayloadCodec.decodeProduct(itemObj.getJSONObject("product"))
                            val customPrice = if (itemObj.has("customSellingPrice")) {
                                itemObj.optDouble("customSellingPrice")
                            } else null
                            add(CartItem(product = prod, qty = itemObj.optDouble("qty", 1.0), customSellingPrice = customPrice))
                        }
                    }
                    val customer = o.optJSONObject("customer")?.let { OfflineMutationPayloadCodec.decodeCustomer(it) }
                    val batchesObj = o.optJSONObject("nextBatches") ?: JSONObject()
                    val nextBatches = buildMap {
                        batchesObj.keys().forEach { pid ->
                            val b = batchesObj.optJSONObject(pid)
                            if (b != null) put(pid, b.optString("batchNo") to b.optString("expiryDate"))
                        }
                    }
                    createBillWithSync(
                        uid = uid,
                        cart = cart,
                        customer = customer,
                        paymentMode = o.optString("paymentMode", "CASH"),
                        discountAmount = o.optDouble("discountAmount", 0.0),
                        paidAmountInput = o.optDouble("paidAmountInput", 0.0),
                        notes = o.optString("notes"),
                        billSequence = o.optInt("billSequence", 1),
                        dueDays = o.optInt("dueDays", 7),
                        pointsRedeemed = o.optInt("pointsRedeemed", 0),
                        nextBatchByProductId = nextBatches,
                        billIdOverride = o.optString("billId").ifBlank { mutation.targetEntityId },
                        ledgerIdOverride = o.optString("ledgerId"),
                        waitMs = 2_500L,
                        isReplay = true,
                        loyaltyPointsEarnedOverride = if (o.has("loyaltyPointsEarnedOverride")) o.optInt("loyaltyPointsEarnedOverride") else null,
                        totalCostOverride = if (o.has("totalCostOverride")) o.optDouble("totalCostOverride") else null
                    ).map { it.second }
                }

                MutationOpType.RECORD_BILL_PAYMENT -> {
                    val bill = OfflineMutationPayloadCodec.decodeBill(o.getJSONObject("bill"))
                    val customer = o.optJSONObject("customer")?.let { OfflineMutationPayloadCodec.decodeCustomer(it) }
                    recordBillPaymentWithSync(
                        uid = uid,
                        bill = bill,
                        customer = customer,
                        amountReceived = o.optDouble("amountReceived", 0.0),
                        paymentMethod = o.optString("paymentMethod", "CASH"),
                        note = o.optString("note"),
                        ledgerIdOverride = o.optString("ledgerId"),
                        waitMs = 2_500L,
                        isReplay = true
                    ).map { it.third }
                }

                MutationOpType.RETURN_EXCHANGE_BILL -> {
                    val bill = OfflineMutationPayloadCodec.decodeBill(o.getJSONObject("bill"))
                    val customer = o.optJSONObject("customer")?.let { OfflineMutationPayloadCodec.decodeCustomer(it) }
                    val prodArr = o.optJSONArray("products") ?: JSONArray()
                    val prodMap = buildMap {
                        for (i in 0 until prodArr.length()) {
                            val p = OfflineMutationPayloadCodec.decodeProduct(prodArr.getJSONObject(i))
                            if (p.id.isNotBlank()) put(p.id, p)
                        }
                    }
                    returnOrExchangeBillWithSync(
                        uid = uid,
                        bill = bill,
                        productsById = prodMap,
                        customer = customer,
                        exchange = o.optBoolean("exchange", false),
                        note = o.optString("note"),
                        ledgerIdOverride = o.optString("ledgerId"),
                        waitMs = 2_500L,
                        isReplay = true,
                        loyaltyPointsDeltaOverride = o.optInt("loyaltyPointsDeltaOverride", 0)
                    )
                }

                MutationOpType.KHATA_ENTRY -> {
                    val customer = OfflineMutationPayloadCodec.decodeCustomer(o.getJSONObject("customer"))
                    recordKhataEntryWithSync(
                        uid = uid,
                        customer = customer,
                        entryType = o.optString("entryType", "UDHAAR"),
                        amount = o.optDouble("amount", 0.0),
                        paymentMode = o.optString("paymentMode", "CREDIT"),
                        note = o.optString("note"),
                        dueDays = o.optInt("dueDays", 7),
                        ledgerIdOverride = o.optString("ledgerId"),
                        waitMs = 2_500L,
                        isReplay = true
                    ).map { it.second }
                }

                MutationOpType.NOTEBOOK_IMPORT -> {
                    val batchId = o.optString("batchId").ifBlank { mutation.targetEntityId }
                    val rowsArr = o.optJSONArray("rows") ?: JSONArray()
                    val preallocated = mutableMapOf<String, String>()
                    val rows = buildList {
                        for (i in 0 until rowsArr.length()) {
                            val r = rowsArr.getJSONObject(i)
                            val eid = r.optString("entryId")
                            val lid = r.optString("linkedLedgerId")
                            if (lid.isNotBlank()) preallocated[eid] = lid
                            add(
                                NotebookImportEntryEntity(
                                    entryId = eid,
                                    batchId = r.optString("batchId", batchId),
                                    pageId = r.optString("pageId"),
                                    entryKind = r.optString("entryKind", "TRANSACTION"),
                                    customerId = r.optString("customerId"),
                                    customerNameRaw = r.optString("customerNameRaw"),
                                    dateIso = r.optString("dateIso"),
                                    productNameRaw = r.optString("productNameRaw"),
                                    qty = r.optDouble("qty", 0.0),
                                    unit = r.optString("unit"),
                                    totalAmount = r.optDouble("totalAmount", 0.0),
                                    paidAmount = r.optDouble("paidAmount", 0.0),
                                    paymentMode = r.optString("paymentMode", "CREDIT"),
                                    balanceHint = r.optDouble("balanceHint", 0.0),
                                    status = r.optString("status", "REVIEW"),
                                    duplicateFingerprint = r.optString("duplicateFingerprint"),
                                    linkedLedgerId = lid
                                )
                            )
                        }
                    }
                    val custArr = o.optJSONArray("customers") ?: JSONArray()
                    val custMap = buildMap {
                        for (i in 0 until custArr.length()) {
                            val c = OfflineMutationPayloadCodec.decodeCustomer(custArr.getJSONObject(i))
                            if (c.id.isNotBlank()) put(c.id, c)
                        }
                    }
                    commitNotebookImportEntriesWithSync(
                        uid = uid,
                        batchId = batchId,
                        rows = rows,
                        customersById = custMap,
                        preallocatedLedgerIds = preallocated,
                        waitMs = 2_500L,
                        isReplay = true
                    ).map { it.second }
                }

                MutationOpType.SAVE_PRODUCT -> {
                    val product = OfflineMutationPayloadCodec.decodeProduct(o)
                    saveProductWithSync(
                        uid = uid,
                        product = product,
                        docIdOverride = mutation.targetEntityId,
                        waitMs = 2_500L,
                        isReplay = true
                    ).map { it.second }
                }

                MutationOpType.BULK_SAVE_PRODUCTS -> {
                    val itemsArr = o.optJSONArray("items") ?: JSONArray()
                    val items = buildList {
                        for (i in 0 until itemsArr.length()) {
                            add(OfflineMutationPayloadCodec.decodeProduct(itemsArr.getJSONObject(i)))
                        }
                    }
                    val docIdsArr = o.optJSONArray("docIds") ?: JSONArray()
                    val docIds = buildList {
                        for (i in 0 until docIdsArr.length()) add(docIdsArr.optString(i))
                    }
                    bulkSaveProductsWithSync(
                        uid = uid,
                        items = items,
                        existingProducts = emptyList(),
                        docIdsOverride = docIds,
                        waitMs = 2_500L,
                        isReplay = true
                    ).map { it.third }
                }

                MutationOpType.ADJUST_STOCK -> {
                    val product = OfflineMutationPayloadCodec.decodeProduct(o.getJSONObject("product"))
                    adjustStockWithSync(
                        uid = uid,
                        product = product,
                        newStock = o.optDouble("newStock", product.stockQty),
                        addDamaged = o.optDouble("addDamaged", 0.0),
                        waitMs = 2_500L
                    )
                }

                MutationOpType.TOGGLE_PRODUCT_ONLINE -> {
                    val product = OfflineMutationPayloadCodec.decodeProduct(o)
                    toggleProductOnlineWithSync(uid = uid, product = product, waitMs = 2_500L)
                }

                MutationOpType.DELETE_PRODUCT -> {
                    deleteProductWithSync(uid = uid, productId = mutation.targetEntityId, waitMs = 2_500L)
                }

                MutationOpType.SAVE_CUSTOMER -> {
                    val customer = OfflineMutationPayloadCodec.decodeCustomer(o)
                    saveCustomerWithSync(
                        uid = uid,
                        customer = customer,
                        docIdOverride = mutation.targetEntityId,
                        waitMs = 2_500L,
                        isReplay = true
                    ).map { it.second }
                }

                MutationOpType.SET_AUTO_REMINDER -> {
                    val customer = OfflineMutationPayloadCodec.decodeCustomer(o.getJSONObject("customer"))
                    setCustomerAutoReminderWithSync(
                        uid = uid,
                        customer = customer,
                        enabled = o.optBoolean("enabled", true),
                        waitMs = 2_500L
                    )
                }

                MutationOpType.MARK_REMINDER_SENT -> {
                    val customer = OfflineMutationPayloadCodec.decodeCustomer(o.getJSONObject("customer"))
                    markReminderSentWithSync(
                        uid = uid,
                        customer = customer,
                        note = o.optString("note"),
                        channel = o.optString("channel", "WHATSAPP"),
                        status = o.optString("status", "SENT"),
                        message = o.optString("message"),
                        logIdOverride = o.optString("logId"),
                        waitMs = 2_500L,
                        isReplay = true
                    )
                }

                MutationOpType.SAVE_SUPPLIER -> {
                    val supplier = OfflineMutationPayloadCodec.decodeSupplier(o)
                    saveSupplierWithSync(
                        uid = uid,
                        supplier = supplier,
                        docIdOverride = mutation.targetEntityId,
                        waitMs = 2_500L,
                        isReplay = true
                    ).map { it.second }
                }

                MutationOpType.CREATE_PO -> {
                    val lines = OfflineMutationPayloadCodec.decodePoLines(o.optJSONArray("lines") ?: JSONArray())
                    createPurchaseOrderWithSync(
                        uid = uid,
                        supplierId = o.optString("supplierId"),
                        supplierName = o.optString("supplierName"),
                        lines = lines,
                        paidAmount = o.optDouble("paidAmount", 0.0),
                        invoiceRef = o.optString("invoiceRef"),
                        notes = o.optString("notes"),
                        poSequence = o.optInt("poSequence", 1),
                        poIdOverride = o.optString("poId").ifBlank { mutation.targetEntityId },
                        waitMs = 2_500L,
                        isReplay = true
                    ).map { it.second }
                }

                MutationOpType.UPDATE_PO_STATUS -> {
                    val po = OfflineMutationPayloadCodec.decodePurchaseOrder(o.getJSONObject("po"))
                    val supplier = o.optJSONObject("supplier")?.let { OfflineMutationPayloadCodec.decodeSupplier(it) }
                    val prodArr = o.optJSONArray("products") ?: JSONArray()
                    val prodMap = buildMap {
                        for (i in 0 until prodArr.length()) {
                            val p = OfflineMutationPayloadCodec.decodeProduct(prodArr.getJSONObject(i))
                            if (p.id.isNotBlank()) put(p.id, p)
                        }
                    }
                    updatePurchaseOrderStatusWithSync(
                        uid = uid,
                        po = po,
                        newStatus = o.optString("newStatus"),
                        productsById = prodMap,
                        supplier = supplier,
                        waitMs = 2_500L,
                        isReplay = true
                    )
                }

                MutationOpType.SUPPLIER_PAYMENT -> {
                    val supplier = OfflineMutationPayloadCodec.decodeSupplier(o.getJSONObject("supplier"))
                    recordSupplierPaymentWithSync(
                        uid = uid,
                        supplier = supplier,
                        amount = o.optDouble("amount", 0.0),
                        waitMs = 2_500L
                    )
                }

                MutationOpType.SAVE_EXPENSE -> {
                    val expense = OfflineMutationPayloadCodec.decodeExpense(o)
                    saveExpenseWithSync(
                        uid = uid,
                        expense = expense,
                        docIdOverride = mutation.targetEntityId,
                        waitMs = 2_500L,
                        isReplay = true
                    ).map { it.second }
                }

                MutationOpType.SAVE_STAFF -> {
                    val member = OfflineMutationPayloadCodec.decodeStaff(o)
                    saveStaffWithSync(
                        uid = uid,
                        member = member,
                        docIdOverride = mutation.targetEntityId,
                        waitMs = 2_500L,
                        isReplay = true
                    ).map { it.second }
                }

                MutationOpType.SAVE_SETTINGS -> {
                    val settings = OfflineMutationPayloadCodec.decodeSettings(o.getJSONObject("settings"))
                    saveShopSettingsWithSync(
                        uid = uid,
                        settings = settings,
                        exists = o.optBoolean("exists", false),
                        waitMs = 2_500L,
                        isReplay = true
                    )
                }

                MutationOpType.SAVE_UDHAAR_ACK -> {
                    val record = OfflineMutationPayloadCodec.decodeVerifiedUdhaarRecord(o)
                    saveVerifiedUdhaarWithSync(
                        uid = uid,
                        record = record,
                        waitMs = 2_500L,
                        isReplay = true,
                        forceUpdate = o.optBoolean("forceUpdate", false)
                    )
                }

                MutationOpType.SAVE_UDHAAR_DISPUTE -> {
                    val dispute = OfflineMutationPayloadCodec.decodeUdhaarDispute(o)
                    saveUdhaarDisputeWithSync(
                        uid = uid,
                        dispute = dispute,
                        waitMs = 2_500L,
                        isReplay = true,
                        forceUpdate = o.optBoolean("forceUpdate", false)
                    )
                }

                else -> Result.failure(IllegalArgumentException("Unsupported mutation operation: ${mutation.operationType}"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
