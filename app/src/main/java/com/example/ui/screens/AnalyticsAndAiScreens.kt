package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.DetailedBusinessAnalytics
import com.example.core.formatDateShort
import com.example.core.formatInr
import com.example.core.formatQty
import com.example.data.Expense
import com.example.ui.components.CardShape28
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.debug.DebugAppCheckInlineButton
import com.example.ui.debug.DebugAppCheckOverlay
import com.example.ui.theme.MonoFamily
import com.example.viewmodel.AiTextState
import com.example.viewmodel.BusinessAnalytics

@Composable
fun ProfitAnalyticsScreen(
    analytics: BusinessAnalytics,
    detailed: DetailedBusinessAnalytics = DetailedBusinessAnalytics(),
    expenses: List<Expense>,
    bills: List<com.example.data.Bill> = emptyList(),
    products: List<com.example.data.Product> = emptyList(),
    splitPayments: List<com.example.data.SplitPaymentRecord> = emptyList(),
    expenseBudgets: List<com.example.data.ExpenseCategoryBudget> = emptyList(),
    onSaveExpenseBudget: (String, Double) -> Unit = { _, _ -> },
    onShowMessage: (String) -> Unit = {},
    onBack: () -> Unit,
    onSaveExpense: (Expense) -> Unit
) {
    BackHandler(onBack = onBack)
    var showExpenseDialog by remember { mutableStateOf(false) }
    var periodIdx by remember { mutableIntStateOf(0) } // 0 = Today, 1 = 7d, 2 = 30d
    val barColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh

    val nowMs = remember { System.currentTimeMillis() }
    val (gstStartMs, gstEndMs) = remember(periodIdx, nowMs) {
        val startToday = com.example.core.istStartOfDayMillis(nowMs)
        val endToday = startToday + 86_400_000L
        when (periodIdx) {
            0 -> startToday to endToday
            1 -> (startToday - 6L * 86_400_000L) to endToday
            else -> (startToday - 29L * 86_400_000L) to endToday
        }
    }
    val monthStartMs = remember(nowMs) {
        java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Kolkata")).apply {
            timeInMillis = nowMs
            set(java.util.Calendar.DAY_OF_MONTH, 1)
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val gstReport = remember(bills, periodIdx, gstStartMs, gstEndMs) {
        com.example.core.RetailReportEngine.buildGstSummary(
            bills = bills,
            label = when (periodIdx) { 0 -> "Today"; 1 -> "7 Days"; else -> "30 Days" },
            startMillis = gstStartMs,
            endMillis = gstEndMs
        )
    }

    val selectedReport = when (periodIdx) {
        0 -> detailed.todayReport
        1 -> detailed.weekReport
        else -> detailed.monthReport
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text("Profit & Business Intelligence", style = MaterialTheme.typography.titleLarge)
            }
            TextButton(onClick = { showExpenseDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Expense")
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 132.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Period selector & P&L Breakdown (Revenue vs Gross Profit vs Net Profit)
            item {
                SoftCard(
                    shape = CardShape28,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(18.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf("Today", "7 Days", "30 Days").forEachIndexed { idx, label ->
                                FilterChip(
                                    selected = periodIdx == idx,
                                    onClick = { periodIdx = idx },
                                    label = { Text(label) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Text("${selectedReport.label} Profit & Loss", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Sales Revenue (${selectedReport.billCount} bills)")
                            Text(formatInr(selectedReport.revenue, true), fontWeight = FontWeight.Bold, fontFamily = MonoFamily)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Cost of Goods (COGS)")
                            Text("-${formatInr(selectedReport.costOfGoods, true)}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = MonoFamily)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Gross Profit (Margin)")
                            Text(formatInr(selectedReport.grossProfit, true), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, fontFamily = MonoFamily)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Operating Expenses")
                            Text("-${formatInr(selectedReport.expenses, true)}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error, fontFamily = MonoFamily)
                        }
                        HorizontalDivider()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Net Profit", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(
                                formatInr(selectedReport.netProfit, true),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                fontFamily = MonoFamily,
                                color = if (selectedReport.netProfit >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                        val prevRev = when (periodIdx) {
                            1 -> detailed.prevWeekRevenue
                            2 -> detailed.prevMonthRevenue
                            else -> null
                        }
                        if (prevRev != null) {
                            val diff = selectedReport.revenue - prevRev
                            Text(
                                "Vs previous ${selectedReport.label.lowercase()}: ${if (diff >= 0) "+" else ""}${formatInr(diff)} (${formatInr(prevRev)} prior)",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (diff >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // 30-Day Cash Flow Summary
            item {
                val cf = detailed.cashFlow30Days
                SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(18.dp)) {
                        Text("30-Day Cash Flow Summary", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Cash Inflows (Bills + Khata)")
                            Text(formatInr(cf.totalCashIn, true), fontFamily = MonoFamily)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("UPI Inflows (Bills + Khata)")
                            Text(formatInr(cf.totalUpiIn, true), fontFamily = MonoFamily)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Outflows (Exp + Supplier + Refunds)")
                            Text("-${formatInr(cf.totalOutflow, true)}", color = MaterialTheme.colorScheme.error, fontFamily = MonoFamily)
                        }
                        HorizontalDivider()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Net Cash Flow", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                formatInr(cf.netCashFlow, true),
                                fontWeight = FontWeight.Bold,
                                fontFamily = MonoFamily,
                                color = if (cf.netCashFlow >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // Wave 4: GST Summary & Formula-Safe CSV Exports
            item {
                GstSummaryAndExportsCard(
                    periodLabel = when (periodIdx) { 0 -> "Today"; 1 -> "7 Days"; else -> "30 Days" },
                    gstReport = gstReport,
                    detailed = detailed,
                    bills = bills,
                    splitPayments = splitPayments,
                    expenses = expenses,
                    products = products,
                    onShowMessage = onShowMessage
                )
            }

            // Wave 4: Monthly Expense Budgets vs Actual
            item {
                ExpenseBudgetsCard(
                    expenses = expenses,
                    budgets = expenseBudgets,
                    monthStartMillis = monthStartMs,
                    monthEndMillis = nowMs + 86_400_000L,
                    onSaveBudget = onSaveExpenseBudget
                )
            }

            // Custom Canvas 7-day sales trend chart
            item {
                SoftCard(
                    shape = CardShape28,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text("Last 7 Days Sales Trend", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(14.dp))
                        val data = analytics.last7DaysSales
                        val maxVal = maxOf(data.maxOfOrNull { it.second } ?: 1.0, 1.0)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                        ) {
                            if (data.isEmpty()) return@Canvas
                            val slotW = size.width / data.size
                            val barW = slotW * 0.54f
                            data.forEachIndexed { idx, (_, value) ->
                                val x = idx * slotW + (slotW - barW) / 2f
                                drawRoundRect(
                                    color = trackColor,
                                    topLeft = Offset(x, 0f),
                                    size = Size(barW, size.height),
                                    cornerRadius = CornerRadius(14f, 14f)
                                )
                                val h = ((value / maxVal) * size.height).toFloat().coerceAtLeast(if (value > 0) 10f else 0f)
                                drawRoundRect(
                                    color = barColor,
                                    topLeft = Offset(x, size.height - h),
                                    size = Size(barW, h),
                                    cornerRadius = CornerRadius(14f, 14f)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                            data.forEach { (day, _) ->
                                Text(day, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // Product-Wise Margin & Fast Movers
            if (detailed.productMargins.isNotEmpty()) {
                item {
                    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(18.dp)) {
                            Text("Product-Wise Profit Margins", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            detailed.productMargins.take(8).forEachIndexed { idx, row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${idx + 1}. ${row.name}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        Text("${formatQty(row.soldQty)} sold • Rev ${formatInr(row.revenue)} (${row.marginPercent.toInt()}% margin)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(formatInr(row.profit, true), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }

            // Dead Stock (0 sales in 30d) + Expiring Stock
            if (detailed.deadStock.isNotEmpty() || detailed.expiringProducts.isNotEmpty()) {
                item {
                    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(18.dp)) {
                            if (detailed.deadStock.isNotEmpty()) {
                                Text("Dead Stock (0 Sales in 30 Days)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                detailed.deadStock.take(6).forEach { prod ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(prod.name, style = MaterialTheme.typography.bodySmall)
                                        Text("${formatQty(prod.stockQty)} ${prod.unit} • ${formatInr(prod.stockQty * prod.purchasePrice)}", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            if (detailed.expiringProducts.isNotEmpty()) {
                                if (detailed.deadStock.isNotEmpty()) HorizontalDivider()
                                Text("Expiring / Expired Stock Alerts", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                                detailed.expiringProducts.take(6).forEach { prod ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(prod.name, style = MaterialTheme.typography.bodySmall)
                                        Text("Exp ${prod.expiryDate} (${formatQty(prod.stockQty)} left)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Customer-wise Sales & Supplier Performance
            if (detailed.customerSales.isNotEmpty() || detailed.supplierPerformance.isNotEmpty()) {
                item {
                    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(18.dp)) {
                            if (detailed.customerSales.isNotEmpty()) {
                                Text("Top Customers by Sales", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                detailed.customerSales.take(5).forEach { c ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${c.customer.name} (${c.billCount} bills)", style = MaterialTheme.typography.bodySmall)
                                        Text(formatInr(c.totalBilled), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                            if (detailed.supplierPerformance.isNotEmpty()) {
                                if (detailed.customerSales.isNotEmpty()) HorizontalDivider()
                                Text("Supplier Performance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                detailed.supplierPerformance.take(5).forEach { s ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${s.supplier.name} (${s.poCount} POs)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                            Text("Purchased ${formatInr(s.totalPurchased)} • Avg ${formatInr(s.avgCostPerUnit)}/u", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Text("Due ${formatInr(s.supplier.outstandingBalance)}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = if (s.supplier.outstandingBalance > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Expense Breakdown by Category
            if (detailed.expenseByCategory.isNotEmpty()) {
                item {
                    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(18.dp)) {
                            Text("Expenses by Category", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            detailed.expenseByCategory.entries.sortedByDescending { it.value }.forEach { (cat, amt) ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(cat, style = MaterialTheme.typography.bodySmall)
                                    Text(formatInr(amt, true), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text("Shop Expenses (${expenses.size})", style = MaterialTheme.typography.titleLarge)
            }
            if (expenses.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Default.Payments,
                        title = "No expenses logged",
                        description = "Track rent, electricity, transport, and salaries to see your true net profit.",
                        primaryActionLabel = "Add Expense",
                        onPrimaryAction = { showExpenseDialog = true }
                    )
                }
            } else {
                items(expenses, key = { it.id }) { exp ->
                    SoftCard(
                        shape = CardShape28,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Column {
                                Text(exp.title, style = MaterialTheme.typography.titleMedium)
                                Text("${exp.category} • ${formatDateShort(exp.createdAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(formatInr(exp.amount), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    if (showExpenseDialog) {
        var title by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("RENT") }
        var amount by remember { mutableStateOf("") }
        var mode by remember { mutableStateOf("CASH") }
        AlertDialog(
            onDismissRequest = { showExpenseDialog = false },
            title = { Text("Add Expense") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Expense Title *") }, singleLine = true)
                    OutlinedTextField(amount, { amount = it }, label = { Text("Amount ₹ *") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("RENT", "ELECTRICITY", "SALARY", "TRANSPORT", "PACKAGING", "MAINTENANCE", "OTHER").forEach { c ->
                            item {
                                FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c, style = MaterialTheme.typography.labelSmall) })
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("CASH", "UPI").forEach { m ->
                            FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveExpense(Expense(title = title.trim(), category = category, amount = amount.toDoubleOrNull() ?: 0.0, paymentMode = mode))
                        showExpenseDialog = false
                    },
                    enabled = title.isNotBlank() && (amount.toDoubleOrNull() ?: 0.0) > 0
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showExpenseDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun AiBusinessAssistantScreen(
    aiState: AiTextState,
    isOnline: Boolean = true,
    onAsk: (String) -> Unit,
    onCancel: () -> Unit = {},
    onRetry: () -> Unit = {},
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    var prompt by remember { mutableStateOf("") }
    var lastPrompt by remember { mutableStateOf("") }
    var showDebugAppCheck by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Smart Business Assistant", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Read-only insights grounded in your live records",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!isOnline) {
                StatusPill(
                    text = "Offline",
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.error
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Give me today's sales & profit summary",
                        "Which items are dead stock or expiring soon?",
                        "Which supplier offers the best buying prices?",
                        "Who are my top overdue udhaar customers?"
                    ).forEach { q ->
                        item {
                            FilterChip(
                                selected = false,
                                onClick = {
                                    lastPrompt = q
                                    onAsk(q)
                                },
                                label = { Text(q, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }
                }
            }

            item {
                when (aiState) {
                    is AiTextState.Idle -> EmptyStatePanel(
                        icon = Icons.Default.AutoAwesome,
                        title = "Ask anything about your dukaan",
                        description = "Get read-only sales, profit, cash flow, expiring stock, dead stock, and supplier price comparisons grounded strictly in your real shop records."
                    )
                    is AiTextState.Loading -> Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                                Spacer(Modifier.width(12.dp))
                                Text("Analyzing live shop records…", style = MaterialTheme.typography.bodyMedium)
                            }
                            TextButton(
                                onClick = onCancel,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("ai_cancel_button")
                            ) {
                                Text("Cancel")
                            }
                        }
                    }
                    is AiTextState.Streaming -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AiResponseCard(text = aiState.text, streaming = true)
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Stop Generating")
                            }
                        }
                    }
                    is AiTextState.Success -> AiResponseCard(text = aiState.text, streaming = false)
                    is AiTextState.Error -> Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_error_card")
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Couldn't get a reply",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            Text(
                                text = aiState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Row(
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                DebugAppCheckInlineButton(onClick = { showDebugAppCheck = true })
                                if (lastPrompt.isNotBlank()) {
                                    TextButton(
                                        onClick = { onRetry() },
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("ai_retry_button")
                                    ) {
                                        Text(
                                            text = "Try again",
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 116.dp)
        ) {
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                placeholder = { Text("Ask about stock, profit, udhaar…") },
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f).testTag("ai_prompt_input")
            )
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(24.dp),
                onClick = {
                    val trimmed = prompt.trim()
                    if (trimmed.isNotEmpty() && aiState !is AiTextState.Loading) {
                        lastPrompt = trimmed
                        onAsk(trimmed)
                        prompt = ""
                    }
                },
                modifier = Modifier.size(52.dp).testTag("ai_send_button")
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Ask AI",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }

    DebugAppCheckOverlay(
        visible = showDebugAppCheck,
        onDismiss = { showDebugAppCheck = false }
    )
}

@Composable
private fun AiResponseCard(text: String, streaming: Boolean) {
    SoftCard(
        shape = CardShape28,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Dukan Assistant", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
                if (streaming) {
                    StatusPill("Live", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary)
                }
            }
            Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
