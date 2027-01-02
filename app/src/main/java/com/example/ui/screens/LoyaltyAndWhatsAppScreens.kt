package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingCartCheckout
import androidx.compose.material.icons.filled.Forum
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.LoyaltyEngine
import com.example.core.SyncStatus
import com.example.core.WhatsAppOrderEngine
import com.example.core.formatDateTimeIst
import com.example.core.formatInr
import com.example.core.formatQty
import com.example.core.shareTextMessage
import com.example.data.Customer
import com.example.data.LoyaltySettings
import com.example.data.Product
import com.example.data.RetailOpsSnapshot
import com.example.data.ShopSettings
import com.example.data.WhatsAppOrderItem
import com.example.data.WhatsAppOrderRecord
import com.example.data.WhatsAppOrderStatus
import com.example.ui.components.CardShape28
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.SoftCard
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.WhatsAppGreen

@Composable
fun LoyaltyRewardsScreen(
    customers: List<Customer>,
    retailOps: RetailOpsSnapshot,
    onSaveSettings: (LoyaltySettings) -> Unit,
    onConfirmPointChange: (Customer, Int, String, Boolean) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val settings = remember(retailOps.loyaltySettings) {
        LoyaltyEngine.sanitizeSettings(retailOps.loyaltySettings)
    }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var activeCustomer by remember { mutableStateOf<Customer?>(null) }

    val activeMembers = remember(customers) { customers.count { it.loyaltyPoints > 0 } }
    val totalActivePoints = remember(customers) { customers.sumOf { it.loyaltyPoints.coerceAtLeast(0) } }
    val totalRedeemed = remember(retailOps.loyaltyEvents) {
        retailOps.loyaltyEvents.filter { it.type == "REDEEM" && it.pointsDelta < 0 }.sumOf { -it.pointsDelta }
    }
    val totalReversed = remember(retailOps.loyaltyEvents) {
        retailOps.loyaltyEvents.filter { it.type == "REVERSAL_RETURN" }.sumOf { -it.pointsDelta }
    }
    val sortedCustomers = remember(customers) {
        customers.sortedByDescending { it.loyaltyPoints }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text("Loyalty & Rewards", style = MaterialTheme.typography.titleLarge)
            }
            IconButton(
                onClick = { showSettingsDialog = true },
                modifier = Modifier.testTag("loyalty_settings_button")
            ) {
                Icon(Icons.Default.Settings, contentDescription = "Loyalty settings")
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 132.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Program Rules", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    if (settings.enabled) {
                                        "${settings.earnPointsPer100Rs} pt / ₹100 • Min bill ${formatInr(settings.minBillAmountForEarn)} • 1 pt = ${formatInr(settings.pointValueInRupees, true)} • Max ${settings.maxRedeemPercentOfBill}% off"
                                    } else {
                                        "Loyalty program paused"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.enabled,
                                onCheckedChange = { onSaveSettings(settings.copy(enabled = it)) },
                                modifier = Modifier.testTag("loyalty_program_toggle")
                            )
                        }
                        HorizontalDivider()
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            LoyaltyMetric("Active Pts", "$totalActivePoints")
                            LoyaltyMetric("Members", "$activeMembers")
                            LoyaltyMetric("Redeemed", "$totalRedeemed")
                            LoyaltyMetric("Reversed", "$totalReversed")
                        }
                    }
                }
            }

            if (sortedCustomers.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Default.CardGiftcard,
                        title = "No customers yet",
                        description = "Add customers in Khata or link them to bills to start earning and redeeming loyalty points."
                    )
                }
            } else {
                item {
                    Text("Customer Balances (${sortedCustomers.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(sortedCustomers, key = { it.id }) { cust ->
                    val summary = remember(cust, retailOps.loyaltyEvents, settings) {
                        LoyaltyEngine.summarizeCustomer(cust, retailOps.loyaltyEvents, settings)
                    }
                    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(cust.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            summary.tier.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    "${summary.currentPoints} pts (worth ${formatInr(summary.rupeeValue, true)}) • Earned ${summary.lifetimeEarned} • Redeemed ${summary.lifetimeRedeemed}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                summary.nextTier?.let { nt ->
                                    Text(
                                        "${summary.pointsToNextTier} pts to ${nt.label}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = { activeCustomer = cust },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("loyalty_manage_${cust.id}")
                            ) {
                                Text("Manage")
                            }
                        }
                    }
                }
            }

            if (retailOps.loyaltyEvents.isNotEmpty()) {
                item {
                    Text("Recent Points Audit (${retailOps.loyaltyEvents.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(retailOps.loyaltyEvents.take(40), key = { it.id }) { ev ->
                    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${ev.customerName} • ${ev.type.replace('_', ' ')}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    ev.note.ifBlank { ev.billNumber } +
                                        if (ev.timestampMillis > 0L) " • ${formatDateTimeIst(ev.timestampMillis)}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (ev.syncStatus != SyncStatus.SYNCED) {
                                    Text(
                                        "Saved offline • sync pending",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                            Text(
                                text = if (ev.pointsDelta >= 0) "+${ev.pointsDelta} pts" else "${ev.pointsDelta} pts",
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = MonoFamily,
                                fontWeight = FontWeight.Bold,
                                color = if (ev.pointsDelta >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSettingsDialog) {
        var earnRate by remember { mutableStateOf(settings.earnPointsPer100Rs.toString()) }
        var minBill by remember { mutableStateOf(settings.minBillAmountForEarn.toInt().toString()) }
        var ptValue by remember { mutableStateOf(settings.pointValueInRupees.toString()) }
        var maxPct by remember { mutableStateOf(settings.maxRedeemPercentOfBill.toString()) }
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text("Loyalty Program Rules") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = earnRate,
                        onValueChange = { earnRate = it },
                        label = { Text("Points earned per ₹100") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = minBill,
                        onValueChange = { minBill = it },
                        label = { Text("Minimum bill amount (₹)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = ptValue,
                        onValueChange = { ptValue = it },
                        label = { Text("Value of 1 point (₹)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                    OutlinedTextField(
                        value = maxPct,
                        onValueChange = { maxPct = it },
                        label = { Text("Max % of bill redeemable") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSaveSettings(
                        settings.copy(
                            earnPointsPer100Rs = earnRate.toIntOrNull() ?: settings.earnPointsPer100Rs,
                            minBillAmountForEarn = minBill.toDoubleOrNull() ?: settings.minBillAmountForEarn,
                            pointValueInRupees = ptValue.toDoubleOrNull() ?: settings.pointValueInRupees,
                            maxRedeemPercentOfBill = maxPct.toIntOrNull() ?: settings.maxRedeemPercentOfBill
                        )
                    )
                    showSettingsDialog = false
                }) { Text("Save Rules") }
            },
            dismissButton = { TextButton(onClick = { showSettingsDialog = false }) { Text("Cancel") } }
        )
    }

    val managing = activeCustomer
    if (managing != null) {
        var isRedeem by remember { mutableStateOf(true) }
        var isAdd by remember { mutableStateOf(true) }
        var ptsText by remember { mutableStateOf("") }
        var reason by remember { mutableStateOf("") }
        val pts = ptsText.toIntOrNull() ?: 0
        val errorMsg = if (isRedeem && pts > managing.loyaltyPoints) {
            "Only ${managing.loyaltyPoints} pts available."
        } else if (pts <= 0 && ptsText.isNotBlank()) {
            "Enter points greater than 0."
        } else ""

        AlertDialog(
            onDismissRequest = { activeCustomer = null },
            title = { Text("${managing.name} (${managing.loyaltyPoints} pts)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = isRedeem,
                            onClick = { isRedeem = true },
                            label = { Text("Redeem Reward") }
                        )
                        FilterChip(
                            selected = !isRedeem,
                            onClick = { isRedeem = false },
                            label = { Text("Adjust Points") }
                        )
                    }
                    if (!isRedeem) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = isAdd, onClick = { isAdd = true }, label = { Text("Add (+)") })
                            FilterChip(selected = !isAdd, onClick = { isAdd = false }, label = { Text("Deduct (-)") })
                        }
                    }
                    OutlinedTextField(
                        value = ptsText,
                        onValueChange = { ptsText = it.filter(Char::isDigit) },
                        label = { Text(if (isRedeem) "Points to redeem" else "Points") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().testTag("loyalty_points_input")
                    )
                    if (isRedeem && pts > 0 && errorMsg.isEmpty()) {
                        Text(
                            "Reward value: ${formatInr(pts * settings.pointValueInRupees, true)} • Does not alter past bill totals.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (errorMsg.isNotEmpty()) {
                        Text(errorMsg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Reason / audit note") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = pts > 0 && errorMsg.isEmpty(),
                    onClick = {
                        val delta = if (isRedeem) -pts else if (isAdd) pts else -pts
                        onConfirmPointChange(managing, delta, reason, isRedeem)
                        activeCustomer = null
                    },
                    modifier = Modifier.testTag("loyalty_confirm_button")
                ) { Text(if (isRedeem) "Confirm Redeem" else "Confirm Adjust") }
            },
            dismissButton = { TextButton(onClick = { activeCustomer = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun LoyaltyMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontFamily = MonoFamily, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun WhatsAppOrdersScreen(
    shop: ShopSettings,
    products: List<Product>,
    customers: List<Customer>,
    orders: List<WhatsAppOrderRecord>,
    onCreateOrder: (String, String, String, List<WhatsAppOrderItem>, List<String>, String, String) -> Boolean,
    onUpdateStatus: (String, WhatsAppOrderStatus) -> Unit,
    onLoadIntoCart: (String) -> Pair<Int, List<String>>,
    onDeleteOrder: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var filterStatus by remember { mutableStateOf<WhatsAppOrderStatus?>(null) }
    var showNewOrderDialog by remember { mutableStateOf(false) }

    val filteredOrders = remember(orders, filterStatus) {
        if (filterStatus == null) orders else orders.filter { it.status == filterStatus }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text("WhatsApp Orders", style = MaterialTheme.typography.titleLarge)
            }
            TextButton(
                onClick = { showNewOrderDialog = true },
                modifier = Modifier.heightIn(min = 48.dp).testTag("add_whatsapp_order_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("New Order")
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            item {
                FilterChip(
                    selected = filterStatus == null,
                    onClick = { filterStatus = null },
                    label = { Text("All (${orders.size})") }
                )
            }
            items(WhatsAppOrderStatus.entries) { st ->
                val count = orders.count { it.status == st }
                FilterChip(
                    selected = filterStatus == st,
                    onClick = { filterStatus = st },
                    label = { Text("${st.label} ($count)") }
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 132.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Uses official Android share / wa.me links only. Paste customer messages to match against your live inventory — no automatic scraping or fabricated prices.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (filteredOrders.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Default.Forum,
                        title = "No WhatsApp orders here",
                        description = "Tap New Order to paste a customer's WhatsApp message, match real stock items, reply on WhatsApp, and load into POS."
                    )
                }
            } else {
                items(filteredOrders, key = { it.id }) { order ->
                    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth().testTag("wa_order_card_${order.orderNumber}")) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${order.orderNumber} • ${order.customerName}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        (if (order.customerPhone.isNotBlank()) "+91 ${order.customerPhone} • " else "") +
                                            formatDateTimeIst(order.createdAtMillis),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    color = when (order.status) {
                                        WhatsAppOrderStatus.COMPLETED -> MaterialTheme.colorScheme.primaryContainer
                                        WhatsAppOrderStatus.CANCELLED -> MaterialTheme.colorScheme.errorContainer
                                        else -> MaterialTheme.colorScheme.secondaryContainer
                                    },
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        order.status.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            if (order.items.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    order.items.forEach { item ->
                                        Text(
                                            "• ${item.name}${if (item.variant.isNotBlank()) " (${item.variant})" else ""} × ${formatQty(item.qty)} = ${formatInr(item.qty * item.unitPrice, true)}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    Text(
                                        "Est. Total: ${formatInr(WhatsAppOrderEngine.calculateOrderTotal(order.items), true)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = MonoFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (order.unmatchedLines.isNotEmpty()) {
                                Text(
                                    "Needs manual check: ${order.unmatchedLines.joinToString(", ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            if (order.linkedBillNumber.isNotBlank()) {
                                Text(
                                    "Linked Bill: ${order.linkedBillNumber}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            HorizontalDivider()
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = {
                                        val msg = WhatsAppOrderEngine.buildStatusReplyMessage(order, shop)
                                        shareTextMessage(context, "Order ${order.orderNumber}", msg, order.customerPhone.ifBlank { null })
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Reply")
                                }
                                if (order.items.isNotEmpty() && order.status != WhatsAppOrderStatus.COMPLETED && order.status != WhatsAppOrderStatus.CANCELLED) {
                                    OutlinedButton(
                                        onClick = { onLoadIntoCart(order.id) },
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("wa_load_cart_${order.orderNumber}")
                                    ) {
                                        Icon(Icons.Default.ShoppingCartCheckout, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("To POS")
                                    }
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (WhatsAppOrderEngine.canTransition(order.status, WhatsAppOrderStatus.CONFIRMED) && order.status == WhatsAppOrderStatus.PENDING) {
                                        TextButton(onClick = { onUpdateStatus(order.id, WhatsAppOrderStatus.CONFIRMED) }) {
                                            Text("Confirm")
                                        }
                                    }
                                    if (WhatsAppOrderEngine.canTransition(order.status, WhatsAppOrderStatus.PACKED) && (order.status == WhatsAppOrderStatus.PENDING || order.status == WhatsAppOrderStatus.CONFIRMED)) {
                                        TextButton(onClick = { onUpdateStatus(order.id, WhatsAppOrderStatus.PACKED) }) {
                                            Text("Mark Packed")
                                        }
                                    }
                                    if (WhatsAppOrderEngine.canTransition(order.status, WhatsAppOrderStatus.COMPLETED) && (order.status == WhatsAppOrderStatus.CONFIRMED || order.status == WhatsAppOrderStatus.PACKED)) {
                                        TextButton(onClick = { onUpdateStatus(order.id, WhatsAppOrderStatus.COMPLETED) }) {
                                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Done")
                                        }
                                    }
                                    if (WhatsAppOrderEngine.canTransition(order.status, WhatsAppOrderStatus.CANCELLED)) {
                                        TextButton(onClick = { onUpdateStatus(order.id, WhatsAppOrderStatus.CANCELLED) }) {
                                            Text("Cancel", color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                                IconButton(onClick = { onDeleteOrder(order.id) }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete order draft")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewOrderDialog) {
        var name by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("") }
        var rawText by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        var parsedPreview by remember { mutableStateOf<WhatsAppOrderEngine.ParseResult?>(null) }

        AlertDialog(
            onDismissRequest = { showNewOrderDialog = false },
            title = { Text("Log WhatsApp Order") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Customer name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("wa_order_name_input")
                    )
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text("WhatsApp number (10 digits)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth().testTag("wa_order_phone_input")
                    )
                    OutlinedTextField(
                        value = rawText,
                        onValueChange = {
                            rawText = it
                            parsedPreview = null
                        },
                        label = { Text("Paste customer message (one item per line)") },
                        placeholder = { Text("2 Tata Salt\n1 Sugar") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth().testTag("wa_order_text_input")
                    )
                    OutlinedButton(
                        onClick = {
                            parsedPreview = WhatsAppOrderEngine.parseOrderText(rawText, products)
                        },
                        enabled = rawText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text("Match Against Inventory")
                    }
                    parsedPreview?.let { p ->
                        Text(
                            "Matched: ${p.matchedItems.size} item(s) • Est. ${formatInr(p.estimatedTotal, true)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (p.unmatchedLines.isNotEmpty()) {
                            Text(
                                "Unmatched (${p.unmatchedLines.size}): ${p.unmatchedLines.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Delivery / pickup note (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = rawText.isNotBlank(),
                    onClick = {
                        val parsed = parsedPreview ?: WhatsAppOrderEngine.parseOrderText(rawText, products)
                        val cleanDigits = WhatsAppOrderEngine.sanitizePhoneDigits(phone)
                        val linkedCustId = customers.firstOrNull {
                            cleanDigits.isNotBlank() && WhatsAppOrderEngine.sanitizePhoneDigits(it.phone) == cleanDigits
                        }?.id.orEmpty()
                        val created = onCreateOrder(
                            name,
                            phone,
                            rawText,
                            parsed.matchedItems,
                            parsed.unmatchedLines,
                            notes,
                            linkedCustId
                        )
                        if (created) showNewOrderDialog = false
                        else onShowMessage("Duplicate WhatsApp order already logged.")
                    },
                    modifier = Modifier.testTag("wa_order_save_button")
                ) { Text("Save Order") }
            },
            dismissButton = { TextButton(onClick = { showNewOrderDialog = false }) { Text("Cancel") } }
        )
    }
}
