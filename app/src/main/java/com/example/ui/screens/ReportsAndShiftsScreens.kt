package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.DetailedBusinessAnalytics
import com.example.core.RetailReportEngine
import com.example.core.StaffOpsEngine
import com.example.core.formatDateShort
import com.example.core.formatInr
import com.example.data.Bill
import com.example.data.Expense
import com.example.data.ExpenseCategoryBudget
import com.example.data.Product
import com.example.data.RefundRecord
import com.example.data.SplitPaymentRecord
import com.example.data.StaffMember
import com.example.data.StaffShiftRecord
import com.example.ui.components.CardShape28
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.MonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun GstSummaryAndExportsCard(
    periodLabel: String,
    gstReport: RetailReportEngine.GstSummaryReport,
    detailed: DetailedBusinessAnalytics,
    bills: List<Bill>,
    splitPayments: List<SplitPaymentRecord>,
    expenses: List<Expense>,
    products: List<Product>,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isExporting by remember { mutableStateOf(false) }

    fun exportAndShare(baseName: String, subject: String, builder: () -> String) {
        if (isExporting) return
        scope.launch {
            isExporting = true
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val res = withContext(Dispatchers.IO) {
                val csv = builder()
                RetailReportEngine.saveReportCsvFile(context, "${baseName}_$stamp", csv)
            }
            isExporting = false
            res.onSuccess { file ->
                runCatching {
                    RetailReportEngine.shareCsvReportFile(context, file, subject)
                }.onFailure {
                    onShowMessage("No app available to open or share CSV file.")
                }
            }.onFailure {
                onShowMessage("Could not generate CSV report.")
            }
        }
    }

    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth().testTag("gst_reports_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(18.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("GST Summary ($periodLabel)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(
                "Calculated from local bills (${gstReport.billCount} active • ${gstReport.excludedReturnCount} returned/exchanged excluded). Not filed or bank-verified.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (gstReport.buckets.isEmpty()) {
                Text(
                    "No bills recorded in this period yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                gstReport.buckets.forEach { b ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "GST ${if (b.ratePercent % 1.0 == 0.0) b.ratePercent.toInt() else b.ratePercent}% (${b.lineCount} items)",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Taxable ${formatInr(b.taxableValue, true)} • CGST ${formatInr(b.cgst, true)} • SGST ${formatInr(b.sgst, true)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            formatInr(b.totalTax, true),
                            fontWeight = FontWeight.Bold,
                            fontFamily = MonoFamily,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Total Tax (CGST + SGST)", fontWeight = FontWeight.Bold)
                    Text(
                        formatInr(gstReport.totalTax, true),
                        fontWeight = FontWeight.Bold,
                        fontFamily = MonoFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            HorizontalDivider()
            Text("Export CSV Reports (Offline & Formula-Safe)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    OutlinedButton(
                        enabled = !isExporting,
                        onClick = { exportAndShare("sales_register", "Dukan Sales Register CSV") { RetailReportEngine.buildSalesRegisterCsv(bills, splitPayments) } },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("export_sales_csv_btn")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Sales CSV")
                    }
                }
                item {
                    OutlinedButton(
                        enabled = !isExporting,
                        onClick = { exportAndShare("gst_summary", "Dukan GST Summary CSV") { RetailReportEngine.buildGstSummaryCsv(gstReport) } },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("export_gst_csv_btn")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("GST CSV")
                    }
                }
                item {
                    OutlinedButton(
                        enabled = !isExporting,
                        onClick = { exportAndShare("profit_loss", "Dukan Profit & Loss CSV") { RetailReportEngine.buildProfitLossCsv(detailed) } },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("export_pl_csv_btn")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("P&L CSV")
                    }
                }
                item {
                    OutlinedButton(
                        enabled = !isExporting,
                        onClick = { exportAndShare("expenses", "Dukan Expenses CSV") { RetailReportEngine.buildExpensesCsv(expenses) } },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("export_expenses_csv_btn")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Expenses CSV")
                    }
                }
                item {
                    OutlinedButton(
                        enabled = !isExporting,
                        onClick = { exportAndShare("stock_valuation", "Dukan Stock Valuation CSV") { RetailReportEngine.buildStockValuationCsv(products) } },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("export_stock_csv_btn")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Stock CSV")
                    }
                }
            }
        }
    }
}

@Composable
fun ExpenseBudgetsCard(
    expenses: List<Expense>,
    budgets: List<ExpenseCategoryBudget>,
    monthStartMillis: Long,
    monthEndMillis: Long,
    onSaveBudget: (String, Double) -> Unit
) {
    var showBudgetDialog by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf("RENT") }
    var editingAmount by remember { mutableStateOf("") }

    val statuses = remember(expenses, budgets, monthStartMillis, monthEndMillis) {
        RetailReportEngine.evaluateExpenseBudgets(expenses, budgets, monthStartMillis, monthEndMillis)
    }

    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth().testTag("expense_budgets_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(18.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Monthly Expense Budgets", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(
                    onClick = {
                        editingCategory = "RENT"
                        editingAmount = budgets.firstOrNull { it.category == "RENT" }?.monthlyLimit?.toInt()?.toString().orEmpty()
                        showBudgetDialog = true
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("edit_expense_budget_btn")
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Set Limit")
                }
            }

            if (statuses.isEmpty()) {
                Text(
                    "Set monthly spending limits for Rent, Electricity, Salary, or Transport to spot budget overruns early.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                statuses.forEach { st ->
                    val (pillBg, pillFg, pillText) = when (st.state) {
                        RetailReportEngine.BudgetAlertState.EXCEEDED -> Triple(
                            MaterialTheme.colorScheme.errorContainer,
                            MaterialTheme.colorScheme.error,
                            "OVER ${st.utilizationPercent.toInt()}%"
                        )
                        RetailReportEngine.BudgetAlertState.WARNING -> Triple(
                            MaterialTheme.colorScheme.secondaryContainer,
                            MaterialTheme.colorScheme.secondary,
                            "${st.utilizationPercent.toInt()}%"
                        )
                        RetailReportEngine.BudgetAlertState.OK -> Triple(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.primary,
                            "${st.utilizationPercent.toInt()}%"
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(st.category, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${formatInr(st.actualSpent)} / ${formatInr(st.monthlyLimit)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFamily
                                )
                                StatusPill(text = pillText, containerColor = pillBg, contentColor = pillFg)
                            }
                        }
                        LinearProgressIndicator(
                            progress = { (st.utilizationPercent / 100.0).toFloat().coerceIn(0f, 1f) },
                            color = pillFg,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }

    if (showBudgetDialog) {
        AlertDialog(
            onDismissRequest = { showBudgetDialog = false },
            title = { Text("Set Monthly Budget") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(RetailReportEngine.EXPENSE_CATEGORIES) { cat ->
                            FilterChip(
                                selected = editingCategory == cat,
                                onClick = {
                                    editingCategory = cat
                                    editingAmount = budgets.firstOrNull { it.category == cat }?.monthlyLimit?.toInt()?.toString().orEmpty()
                                },
                                label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = editingAmount,
                        onValueChange = { editingAmount = it },
                        label = { Text("Monthly Limit ₹ (0 to remove)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth().testTag("expense_budget_amount_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveBudget(editingCategory, editingAmount.toDoubleOrNull() ?: 0.0)
                        showBudgetDialog = false
                    },
                    modifier = Modifier.testTag("save_expense_budget_btn")
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showBudgetDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun CashDrawerShiftsScreen(
    staff: List<StaffMember>,
    shifts: List<StaffShiftRecord>,
    bills: List<Bill>,
    splitPayments: List<SplitPaymentRecord>,
    refunds: List<RefundRecord>,
    expenses: List<Expense>,
    onOpenShift: (String, String, Double, String) -> Boolean,
    onCloseShift: (String, Double, String) -> Boolean,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    var showOpenDialog by remember { mutableStateOf(false) }
    var shiftToClose by remember { mutableStateOf<StaffShiftRecord?>(null) }

    val activeShift = remember(shifts) { shifts.firstOrNull { it.status == "OPEN" } }
    val liveBreakdown = remember(activeShift, bills, splitPayments, refunds, expenses) {
        activeShift?.let {
            StaffOpsEngine.computeExpectedShiftCash(
                openingCash = it.openingCash,
                bills = bills,
                splitPayments = splitPayments,
                refunds = refunds,
                expenses = expenses,
                openedAtMillis = it.openedAtMillis
            )
        }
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
                Text("Cash Drawer Shifts", style = MaterialTheme.typography.titleLarge)
            }
            if (activeShift == null) {
                TextButton(
                    onClick = { showOpenDialog = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("open_shift_button")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Open Shift")
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 132.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    "Reconciles cash drawer from recorded CASH bills, refunds & expenses. Variances are logged for audit only — never silently adjusted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (activeShift != null && liveBreakdown != null) {
                item {
                    SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth().testTag("active_shift_card")) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(18.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Active Shift • ${activeShift.staffName}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                StatusPill(
                                    text = "OPEN",
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text("Opened ${activeShift.dateIso} • ${SimpleDateFormat("hh:mm a", Locale.US).format(Date(activeShift.openedAtMillis))}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Opening Cash")
                                Text(formatInr(activeShift.openingCash, true), fontFamily = MonoFamily)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("+ Cash Sales")
                                Text(formatInr(liveBreakdown.cashSalesIn, true), color = MaterialTheme.colorScheme.primary, fontFamily = MonoFamily)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("- Cash Refunds")
                                Text(formatInr(liveBreakdown.cashRefundsOut, true), color = MaterialTheme.colorScheme.error, fontFamily = MonoFamily)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("- Cash Expenses")
                                Text(formatInr(liveBreakdown.cashExpensesOut, true), color = MaterialTheme.colorScheme.error, fontFamily = MonoFamily)
                            }
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Expected Drawer Cash", fontWeight = FontWeight.Bold)
                                Text(formatInr(liveBreakdown.expectedClosingCash, true), fontWeight = FontWeight.Bold, fontFamily = MonoFamily, color = MaterialTheme.colorScheme.primary)
                            }
                            Button(
                                onClick = { shiftToClose = activeShift },
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("close_shift_button")
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Count Cash & Close Shift")
                            }
                        }
                    }
                }
            }

            if (shifts.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Default.AccountBalanceWallet,
                        title = "No shifts recorded",
                        description = "Open a shift with your morning cash float to catch till shortages or excesses at closing.",
                        primaryActionLabel = "Open First Shift",
                        onPrimaryAction = { showOpenDialog = true }
                    )
                }
            } else {
                val closed = shifts.filter { it.status == "CLOSED" }
                if (closed.isNotEmpty()) {
                    item {
                        Text("Closed Shift History (${closed.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    items(closed, key = { it.id }) { s ->
                        val (bg, fg) = when {
                            s.variance < -0.01 -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.error
                            s.variance > 0.01 -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.primary
                        }
                        SoftCard(shape = CardShape28, modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(16.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("${s.dateIso} • ${s.staffName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    StatusPill(text = StaffOpsEngine.varianceLabel(s.variance), containerColor = bg, contentColor = fg)
                                }
                                Text(
                                    "Open ${formatInr(s.openingCash)} • Expected ${formatInr(s.expectedClosingCash)} • Counted ${formatInr(s.actualClosingCash)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (s.note.isNotBlank()) {
                                    Text(s.note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showOpenDialog) {
        var selectedStaffId by remember { mutableStateOf(staff.firstOrNull()?.id.orEmpty()) }
        var selectedStaffName by remember { mutableStateOf(staff.firstOrNull()?.name ?: "Owner") }
        var openingText by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showOpenDialog = false },
            title = { Text("Open Cash Drawer Shift") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (staff.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedStaffId.isBlank(),
                                    onClick = { selectedStaffId = ""; selectedStaffName = "Owner" },
                                    label = { Text("Owner") }
                                )
                            }
                            items(staff, key = { it.id }) { m ->
                                FilterChip(
                                    selected = selectedStaffId == m.id,
                                    onClick = { selectedStaffId = m.id; selectedStaffName = m.name },
                                    label = { Text(m.name) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = openingText,
                        onValueChange = { openingText = it },
                        label = { Text("Opening Cash Float ₹ *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth().testTag("opening_cash_input")
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Note (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = openingText.toDoubleOrNull()?.let { it >= 0.0 } == true,
                    onClick = {
                        if (onOpenShift(selectedStaffId, selectedStaffName, openingText.toDoubleOrNull() ?: 0.0, note)) {
                            showOpenDialog = false
                        }
                    },
                    modifier = Modifier.testTag("confirm_open_shift_btn")
                ) { Text("Start Shift") }
            },
            dismissButton = { TextButton(onClick = { showOpenDialog = false }) { Text("Cancel") } }
        )
    }

    val closingTarget = shiftToClose
    if (closingTarget != null && liveBreakdown != null) {
        var countedText by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        val countedVal = countedText.toDoubleOrNull()
        val previewVar = countedVal?.let { it - liveBreakdown.expectedClosingCash }
        AlertDialog(
            onDismissRequest = { shiftToClose = null },
            title = { Text("Close Cash Drawer Shift") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Expected drawer cash: ${formatInr(liveBreakdown.expectedClosingCash, true)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        fontFamily = MonoFamily
                    )
                    OutlinedTextField(
                        value = countedText,
                        onValueChange = { countedText = it },
                        label = { Text("Actual Counted Cash ₹ *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth().testTag("closing_cash_input")
                    )
                    if (previewVar != null) {
                        Text(
                            "Variance: ${StaffOpsEngine.varianceLabel(previewVar)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = if (previewVar < -0.01) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Closing note / explanation") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = countedVal != null && countedVal >= 0.0,
                    onClick = {
                        if (onCloseShift(closingTarget.id, countedVal ?: 0.0, note)) {
                            shiftToClose = null
                        }
                    },
                    modifier = Modifier.testTag("confirm_close_shift_btn")
                ) { Text("Confirm Close") }
            },
            dismissButton = { TextButton(onClick = { shiftToClose = null }) { Text("Cancel") } }
        )
    }
}
