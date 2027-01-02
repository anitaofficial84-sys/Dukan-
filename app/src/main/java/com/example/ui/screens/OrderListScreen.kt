package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.PersonAddAlt1
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.formatQty
import com.example.data.OrderListItem
import com.example.data.OrderListSnapshot
import com.example.data.Product
import com.example.data.ShopSettings
import com.example.data.Supplier
import com.example.data.buildSupplierWhatsAppIntent
import com.example.data.formatSupplierOrderMessage
import com.example.ui.components.CardShape28
import com.example.ui.components.CircularIconBadge
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.WhatsAppGreen

private data class SupplierOrderGroup(
    val key: String,
    val supplierName: String,
    val supplierPhone: String,
    val isUnassigned: Boolean,
    val items: List<OrderListItem>
)

@Composable
fun OrderListScreen(
    shop: ShopSettings,
    orderList: OrderListSnapshot,
    products: List<Product>,
    suppliers: List<Supplier>,
    onBack: () -> Unit,
    onUpdateQty: (String, Double) -> Unit,
    onSetMaintainQty: (String, Double, Double) -> Unit,
    onRemoveItem: (String) -> Unit,
    onAddManualItem: (
        name: String,
        unit: String,
        qty: Double,
        productId: String,
        currentStock: Double,
        minStock: Double,
        supplierId: String,
        supplierName: String,
        supplierPhone: String
    ) -> Unit,
    onAssignSupplier: (OrderListItem, Supplier?, String, String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var showAddDialog by remember { mutableStateOf(false) }
    var assignTarget by remember { mutableStateOf<OrderListItem?>(null) }
    var maintainTarget by remember { mutableStateOf<OrderListItem?>(null) }

    val groups = remember(orderList.items, suppliers) {
        val suppliersById = suppliers.associateBy { it.id }
        val grouped = orderList.items.groupBy { item ->
            val supName = item.supplierName.trim()
            if (supName.isBlank()) "__UNASSIGNED__" else supName.lowercase()
        }
        grouped.entries.map { (k, items) ->
            val isUnassigned = k == "__UNASSIGNED__"
            val first = items.first()
            val phone = if (isUnassigned) "" else {
                first.supplierPhone.ifBlank {
                    suppliersById[first.supplierId]?.phone.orEmpty()
                }
            }
            SupplierOrderGroup(
                key = k,
                supplierName = if (isUnassigned) "No Supplier" else first.supplierName,
                supplierPhone = phone,
                isUnassigned = isUnassigned,
                items = items.sortedBy { it.name.lowercase() }
            )
        }.sortedWith(compareBy<SupplierOrderGroup> { it.isUnassigned }.thenBy { it.supplierName.lowercase() })
    }

    val namedSupplierCount = groups.count { !it.isUnassigned }
    val unassignedCount = groups.firstOrNull { it.isUnassigned }?.items?.size ?: 0

    Column(modifier = Modifier.fillMaxSize()) {
        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 16.dp, top = 10.dp, bottom = 8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("order_list_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Order List",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Offline-saved • Low stock grouped by supplier",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = { showAddDialog = true },
                shape = RoundedCornerShape(50.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("order_list_add_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add", fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }

        // Summary pills
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                StatusPill(
                    text = "${orderList.items.size} items",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.primary
                )
            }
            item {
                StatusPill(
                    text = "$namedSupplierCount suppliers",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.primary
                )
            }
            if (unassignedCount > 0) {
                item {
                    StatusPill(
                        text = "$unassignedCount unassigned",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }

        if (groups.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Default.Inventory2,
                title = "All items are stocked up!",
                description = "Low-stock items appear here automatically after sales or edits. You can also add an item manually.",
                primaryActionLabel = "Add Item Manually",
                onPrimaryAction = { showAddDialog = true }
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 140.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(groups, key = { it.key }) { group ->
                    SoftCard(
                        shape = CardShape28,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    CircularIconBadge(
                                        icon = if (group.isUnassigned) Icons.Default.PersonAddAlt1 else Icons.Default.LocalShipping,
                                        containerColor = if (group.isUnassigned) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
                                        iconTint = if (group.isUnassigned) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                        size = 42.dp,
                                        iconSize = 20.dp
                                    )
                                    Column {
                                        Text(
                                            text = group.supplierName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = when {
                                                group.isUnassigned -> "${group.items.size} items • Assign supplier to send"
                                                group.supplierPhone.isNotBlank() -> "${group.supplierPhone} • ${group.items.size} items"
                                                else -> "No WhatsApp number • ${group.items.size} items"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            HorizontalDivider()

                            group.items.forEach { item ->
                                val maintainTargetVal = orderList.maintainQtyByProductId[item.productId]
                                OrderItemRow(
                                    item = item,
                                    isUnassigned = group.isUnassigned,
                                    maintainTarget = maintainTargetVal,
                                    onUpdateQty = { onUpdateQty(item.id, it) },
                                    onOpenMaintain = if (item.productId.isNotBlank()) {
                                        { maintainTarget = item }
                                    } else null,
                                    onAssignSupplier = { assignTarget = item },
                                    onRemove = { onRemoveItem(item.id) }
                                )
                            }

                            if (!group.isUnassigned) {
                                Button(
                                    onClick = {
                                        val activeItems = group.items.filter { it.orderQty > 0.0 }
                                        if (activeItems.isEmpty()) {
                                            onShowMessage("Set order quantity (> 0) for at least one item first.")
                                            return@Button
                                        }
                                        if (group.supplierPhone.filter { it.isDigit() }.length < 10) {
                                            onShowMessage("Add a 10-digit WhatsApp number for ${group.supplierName}.")
                                            assignTarget = group.items.first()
                                            return@Button
                                        }
                                        val message = formatSupplierOrderMessage(
                                            supplierName = group.supplierName,
                                            items = activeItems,
                                            shopName = shop.shopName
                                        )
                                        val intent = buildSupplierWhatsAppIntent(context, group.supplierPhone, message)
                                        runCatching {
                                            context.startActivity(intent)
                                        }.onFailure {
                                            onShowMessage("Could not open WhatsApp on this device.")
                                        }
                                    },
                                    shape = RoundedCornerShape(50.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = WhatsAppGreen,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("whatsapp_order_${group.key}")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Send on WhatsApp", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddManualOrderItemDialog(
            products = products,
            suppliers = suppliers,
            onDismiss = { showAddDialog = false },
            onAdd = { name, unit, qty, productId, curStock, minStock, sId, sName, sPhone ->
                onAddManualItem(name, unit, qty, productId, curStock, minStock, sId, sName, sPhone)
                showAddDialog = false
            }
        )
    }

    if (assignTarget != null) {
        val target = assignTarget!!
        AssignSupplierDialog(
            item = target,
            suppliers = suppliers,
            onDismiss = { assignTarget = null },
            onAssign = { existing, newName, newPhone ->
                onAssignSupplier(target, existing, newName, newPhone)
                assignTarget = null
            }
        )
    }

    if (maintainTarget != null) {
        val target = maintainTarget!!
        val existingMaintain = orderList.maintainQtyByProductId[target.productId] ?: 0.0
        MaintainLevelDialog(
            item = target,
            currentMaintain = existingMaintain,
            onDismiss = { maintainTarget = null },
            onSave = { newMaintain ->
                onSetMaintainQty(target.productId, newMaintain, target.currentStock)
                maintainTarget = null
            }
        )
    }
}

@Composable
private fun OrderItemRow(
    item: OrderListItem,
    isUnassigned: Boolean,
    maintainTarget: Double?,
    onUpdateQty: (Double) -> Unit,
    onOpenMaintain: (() -> Unit)?,
    onAssignSupplier: () -> Unit,
    onRemove: () -> Unit
) {
    var qtyText by remember(item.id, item.orderQty) {
        mutableStateOf(if (item.orderQty > 0.0) formatQty(item.orderQty) else "")
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (item.isManual) {
                            "Manual item • ${item.unit}"
                        } else {
                            "Stock: ${formatQty(item.currentStock)} / Min: ${formatQty(item.minStock)} ${item.unit}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.testTag("remove_order_item_${item.id}")
                ) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Remove from order list",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 6.dp)
            ) {
                IconButton(
                    onClick = {
                        val next = (item.orderQty - 1.0).coerceAtLeast(0.0)
                        onUpdateQty(next)
                    }
                ) {
                    Icon(Icons.Default.Remove, contentDescription = "Decrease order quantity")
                }
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { raw ->
                        if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                            qtyText = raw
                            onUpdateQty(raw.toDoubleOrNull() ?: 0.0)
                        }
                    },
                    label = { Text("Order Qty", style = MaterialTheme.typography.labelSmall) },
                    placeholder = { Text("0") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.width(104.dp)
                )
                IconButton(
                    onClick = {
                        val next = item.orderQty + 1.0
                        onUpdateQty(next)
                    }
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Increase order quantity")
                }
                Spacer(Modifier.weight(1f))
                if (onOpenMaintain != null) {
                    TextButton(
                        onClick = onOpenMaintain,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = if (maintainTarget != null && maintainTarget > 0) {
                                "Keep ${formatQty(maintainTarget)}"
                            } else {
                                "Maintain"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                }
            }

            if (isUnassigned) {
                OutlinedButton(
                    onClick = onAssignSupplier,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 6.dp)
                        .heightIn(min = 48.dp)
                        .testTag("assign_supplier_button_${item.id}")
                ) {
                    Icon(Icons.Default.PersonAddAlt1, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Assign Supplier", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun AddManualOrderItemDialog(
    products: List<Product>,
    suppliers: List<Supplier>,
    onDismiss: () -> Unit,
    onAdd: (
        name: String,
        unit: String,
        qty: Double,
        productId: String,
        currentStock: Double,
        minStock: Double,
        supplierId: String,
        supplierName: String,
        supplierPhone: String
    ) -> Unit
) {
    var modeCustom by remember { mutableStateOf(products.isEmpty()) }
    var selectedProduct by remember { mutableStateOf<Product?>(null) }
    var customName by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("pcs") }
    var qtyText by remember { mutableStateOf("10") }
    var selectedSupplier by remember { mutableStateOf<Supplier?>(null) }
    var newSupplierName by remember { mutableStateOf("") }
    var newSupplierPhone by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to Order List") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !modeCustom,
                        onClick = { modeCustom = false },
                        enabled = products.isNotEmpty(),
                        label = { Text("From Stock") }
                    )
                    FilterChip(
                        selected = modeCustom,
                        onClick = { modeCustom = true },
                        label = { Text("Custom Item") }
                    )
                }

                if (!modeCustom && products.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(products.take(30), key = { it.id }) { prod ->
                            FilterChip(
                                selected = selectedProduct?.id == prod.id,
                                onClick = {
                                    selectedProduct = prod
                                    unit = prod.unit.ifBlank { "pcs" }
                                    selectedSupplier = suppliers.firstOrNull { it.id == prod.supplierId }
                                },
                                label = { Text(prod.name, maxLines = 1) }
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("Item Name *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text("Order Qty") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Unit") },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f)
                    )
                }

                if (suppliers.isNotEmpty()) {
                    Text("Supplier (Optional)", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(suppliers, key = { it.id }) { sup ->
                            FilterChip(
                                selected = selectedSupplier?.id == sup.id,
                                onClick = {
                                    selectedSupplier = if (selectedSupplier?.id == sup.id) null else sup
                                },
                                label = { Text(sup.name, maxLines = 1) }
                            )
                        }
                    }
                }

                if (selectedSupplier == null) {
                    OutlinedTextField(
                        value = newSupplierName,
                        onValueChange = { newSupplierName = it },
                        label = { Text("Supplier Name (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newSupplierPhone,
                        onValueChange = { newSupplierPhone = it },
                        label = { Text("WhatsApp Number (10 digit)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            val targetName = if (modeCustom) customName.trim() else selectedProduct?.name.orEmpty()
            Button(
                onClick = {
                    val qty = qtyText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    val sId = selectedSupplier?.id.orEmpty()
                    val sName = selectedSupplier?.name ?: newSupplierName.trim()
                    val sPhone = selectedSupplier?.phone ?: newSupplierPhone.trim()
                    val prod = if (modeCustom) null else selectedProduct
                    onAdd(
                        targetName,
                        unit.ifBlank { "pcs" },
                        qty,
                        prod?.id.orEmpty(),
                        prod?.stockQty ?: 0.0,
                        prod?.minStock ?: 5.0,
                        sId,
                        sName,
                        sPhone
                    )
                },
                enabled = targetName.isNotBlank()
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AssignSupplierDialog(
    item: OrderListItem,
    suppliers: List<Supplier>,
    onDismiss: () -> Unit,
    onAssign: (Supplier?, String, String) -> Unit
) {
    var selected by remember { mutableStateOf<Supplier?>(null) }
    var newName by remember { mutableStateOf(item.supplierName) }
    var newPhone by remember { mutableStateOf(item.supplierPhone) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Assign Supplier") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "For ${item.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (suppliers.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(suppliers, key = { it.id }) { sup ->
                            FilterChip(
                                selected = selected?.id == sup.id,
                                onClick = {
                                    selected = if (selected?.id == sup.id) null else sup
                                },
                                label = { Text(sup.name, maxLines = 1) }
                            )
                        }
                    }
                }
                if (selected == null) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Supplier Name *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPhone,
                        onValueChange = { newPhone = it },
                        label = { Text("WhatsApp Number (10 digit)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAssign(selected, newName.trim(), newPhone.trim()) },
                enabled = selected != null || newName.isNotBlank()
            ) {
                Text("Save Supplier")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun MaintainLevelDialog(
    item: OrderListItem,
    currentMaintain: Double,
    onDismiss: () -> Unit,
    onSave: (Double) -> Unit
) {
    var targetText by remember {
        mutableStateOf(if (currentMaintain > 0.0) formatQty(currentMaintain) else "")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Maintain Stock Level") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Set how much ${item.name} you like to keep in stock. Current stock: ${formatQty(item.currentStock)} ${item.unit}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = targetText,
                    onValueChange = { targetText = it },
                    label = { Text("Target Maintain Qty (${item.unit})") },
                    placeholder = { Text("e.g. 20") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val v = targetText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    onSave(v)
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
