package com.example.core

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.data.Bill
import com.example.data.Expense
import com.example.data.ExpenseCategoryBudget
import com.example.data.Product
import com.example.data.SplitPaymentRecord
import com.example.data.decodeBillLine
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure offline-first reporting, GST summary, expense budget, and formula-safe CSV export engine (Wave 4).
 *
 * Guarantees:
 * - Zero paid APIs, zero network calls, zero fabricated metrics.
 * - Returned/Exchanged bills are excluded from GST & sales totals.
 * - All CSV exports neutralize spreadsheet formula injection (`=`, `+`, `-`, `@`, `\t`, `\r`).
 * - Files save strictly under `filesDir/dukan_media/reports/` and share via existing FileProvider.
 */
object RetailReportEngine {

    private const val MAX_CACHED_REPORTS = 30

    val EXPENSE_CATEGORIES = listOf("RENT", "ELECTRICITY", "SALARY", "TRANSPORT", "PACKAGING", "MAINTENANCE", "OTHER")

    data class GstRateBucket(
        val ratePercent: Double,
        val taxableValue: Double,
        val cgst: Double,
        val sgst: Double,
        val totalTax: Double,
        val lineCount: Int
    )

    data class GstSummaryReport(
        val label: String,
        val buckets: List<GstRateBucket>,
        val totalTaxable: Double,
        val totalCgst: Double,
        val totalSgst: Double,
        val totalTax: Double,
        val billCount: Int,
        val excludedReturnCount: Int
    )

    enum class BudgetAlertState { OK, WARNING, EXCEEDED }

    data class ExpenseBudgetStatus(
        val category: String,
        val monthlyLimit: Double,
        val actualSpent: Double,
        val remaining: Double,
        val utilizationPercent: Double,
        val state: BudgetAlertState
    )

    fun buildGstSummary(
        bills: List<Bill>,
        label: String,
        startMillis: Long,
        endMillis: Long
    ): GstSummaryReport {
        val windowBills = bills.filter { b ->
            val ts = b.createdAt?.toDate()?.time ?: 0L
            ts in startMillis..endMillis
        }
        val excludedReturns = windowBills.count { it.status == "RETURNED" || it.status == "EXCHANGED" }
        val activeBills = windowBills.filterNot { it.status == "RETURNED" || it.status == "EXCHANGED" }

        data class Acc(var taxable: Double = 0.0, var tax: Double = 0.0, var lines: Int = 0)
        val byRate = mutableMapOf<Double, Acc>()

        activeBills.forEach { bill ->
            val subtotal = bill.subtotal.coerceAtLeast(0.0)
            val discount = bill.discount.coerceIn(0.0, subtotal)
            val taxableRatio = if (subtotal > 0.0) (subtotal - discount) / subtotal else 1.0
            val lines = bill.itemsSummary.mapNotNull(::decodeBillLine)
            if (lines.isEmpty()) {
                val taxable = roundTwo((subtotal - discount).coerceAtLeast(0.0))
                val tax = roundTwo(bill.taxAmount.coerceAtLeast(0.0))
                if (taxable > 0.0 || tax > 0.0) {
                    val acc = byRate.getOrPut(0.0) { Acc() }
                    acc.taxable += taxable
                    acc.tax += tax
                    acc.lines += 1
                }
            } else {
                lines.forEach { line ->
                    val rate = roundTwo(line.gstPercent.coerceAtLeast(0.0))
                    val taxable = roundTwo((line.qty * line.price * taxableRatio).coerceAtLeast(0.0))
                    val tax = roundTwo(taxable * (rate / 100.0))
                    val acc = byRate.getOrPut(rate) { Acc() }
                    acc.taxable += taxable
                    acc.tax += tax
                    acc.lines += 1
                }
            }
        }

        val buckets = byRate.entries
            .sortedBy { it.key }
            .map { (rate, acc) ->
                val totalTax = roundTwo(acc.tax)
                val half = roundTwo(totalTax / 2.0)
                GstRateBucket(
                    ratePercent = rate,
                    taxableValue = roundTwo(acc.taxable),
                    cgst = half,
                    sgst = roundTwo(totalTax - half),
                    totalTax = totalTax,
                    lineCount = acc.lines
                )
            }

        val totalTax = roundTwo(buckets.sumOf { it.totalTax })
        val totalCgst = roundTwo(buckets.sumOf { it.cgst })
        val totalSgst = roundTwo(buckets.sumOf { it.sgst })

        return GstSummaryReport(
            label = label,
            buckets = buckets,
            totalTaxable = roundTwo(buckets.sumOf { it.taxableValue }),
            totalCgst = totalCgst,
            totalSgst = totalSgst,
            totalTax = totalTax,
            billCount = activeBills.size,
            excludedReturnCount = excludedReturns
        )
    }

    fun evaluateExpenseBudgets(
        expenses: List<Expense>,
        budgets: List<ExpenseCategoryBudget>,
        startMillis: Long,
        endMillis: Long
    ): List<ExpenseBudgetStatus> {
        val spentByCat = expenses
            .filter { (it.createdAt?.toDate()?.time ?: 0L) in startMillis..endMillis }
            .groupBy { it.category.trim().uppercase().ifBlank { "OTHER" } }
            .mapValues { (_, list) -> roundTwo(list.sumOf { it.amount.coerceAtLeast(0.0) }) }

        return budgets
            .filter { it.monthlyLimit > 0.0 }
            .map { b ->
                val cat = b.category.trim().uppercase().ifBlank { "OTHER" }
                val limit = roundTwo(b.monthlyLimit)
                val spent = spentByCat[cat] ?: 0.0
                val pct = if (limit > 0.0) roundTwo((spent / limit) * 100.0) else 0.0
                val state = when {
                    spent > limit + 0.009 -> BudgetAlertState.EXCEEDED
                    pct >= 80.0 -> BudgetAlertState.WARNING
                    else -> BudgetAlertState.OK
                }
                ExpenseBudgetStatus(
                    category = cat,
                    monthlyLimit = limit,
                    actualSpent = spent,
                    remaining = roundTwo(limit - spent),
                    utilizationPercent = pct,
                    state = state
                )
            }
            .sortedByDescending { it.utilizationPercent }
    }

    /** Neutralizes spreadsheet formula injection before escaping CSV cells. */
    fun safeCsvCell(value: String): String {
        val trimmed = if (value.isNotEmpty() && value[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
            "'$value"
        } else value
        return escapeCsvCell(trimmed)
    }

    private fun csvDate(millis: Long): String {
        if (millis <= 0L) return ""
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(millis))
    }

    fun buildSalesRegisterCsv(
        bills: List<Bill>,
        splitPayments: List<SplitPaymentRecord> = emptyList()
    ): String {
        val splitsByBillId = splitPayments.filter { it.billId.isNotBlank() }.associateBy { it.billId }
        val header = "BillNo,Date,Customer,PaymentMode,Subtotal,Discount,TaxGST,GrandTotal,CashPaid,UpiPaid,TotalPaid,UdhaarDue,Status,Coupon,PointsUsed,BankVerified"
        val rows = bills.map { b ->
            val split = splitsByBillId[b.id]
            val cashPaid = when {
                split != null -> split.cashAmount
                b.paymentMode.equals("CASH", true) -> b.paidAmount
                else -> 0.0
            }
            val upiPaid = when {
                split != null -> split.upiAmount
                b.paymentMode.equals("UPI", true) -> b.paidAmount
                else -> 0.0
            }
            listOf(
                b.billNumber,
                csvDate(b.createdAt?.toDate()?.time ?: 0L),
                b.customerName.ifBlank { "Walk-in" },
                b.paymentMode,
                formatCsvNum(b.subtotal),
                formatCsvNum(b.discount),
                formatCsvNum(b.taxAmount),
                formatCsvNum(b.totalAmount),
                formatCsvNum(cashPaid),
                formatCsvNum(upiPaid),
                formatCsvNum(b.paidAmount),
                formatCsvNum(b.dueAmount),
                b.status,
                split?.couponCode.orEmpty(),
                (split?.pointsRedeemed ?: 0).toString(),
                "NO (local record)"
            ).joinToString(",") { safeCsvCell(it) }
        }
        return (listOf(header) + rows).joinToString("\n")
    }

    fun buildGstSummaryCsv(report: GstSummaryReport): String {
        val header = "Period,GSTRatePercent,LineCount,TaxableValue,CGST,SGST,TotalTax"
        val rows = report.buckets.map { b ->
            listOf(
                report.label,
                formatCsvNum(b.ratePercent),
                b.lineCount.toString(),
                formatCsvNum(b.taxableValue),
                formatCsvNum(b.cgst),
                formatCsvNum(b.sgst),
                formatCsvNum(b.totalTax)
            ).joinToString(",") { safeCsvCell(it) }
        }
        val totalRow = listOf(
            "${report.label} TOTAL",
            "",
            report.billCount.toString(),
            formatCsvNum(report.totalTaxable),
            formatCsvNum(report.totalCgst),
            formatCsvNum(report.totalSgst),
            formatCsvNum(report.totalTax)
        ).joinToString(",") { safeCsvCell(it) }
        return (listOf(header) + rows + totalRow).joinToString("\n")
    }

    fun buildProfitLossCsv(detailed: DetailedBusinessAnalytics): String {
        val header = "Period,Bills,SalesRevenue,COGS,GrossProfit,OperatingExpenses,NetProfit"
        val reports = listOf(detailed.todayReport, detailed.weekReport, detailed.monthReport)
        val rows = reports.map { r ->
            listOf(
                r.label,
                r.billCount.toString(),
                formatCsvNum(r.revenue),
                formatCsvNum(r.costOfGoods),
                formatCsvNum(r.grossProfit),
                formatCsvNum(r.expenses),
                formatCsvNum(r.netProfit)
            ).joinToString(",") { safeCsvCell(it) }
        }
        return (listOf(header) + rows).joinToString("\n")
    }

    fun buildExpensesCsv(expenses: List<Expense>): String {
        val header = "Title,Category,Amount,PaymentMode,Date,Notes"
        val rows = expenses.map { e ->
            listOf(
                e.title,
                e.category,
                formatCsvNum(e.amount),
                e.paymentMode,
                csvDate(e.createdAt?.toDate()?.time ?: 0L),
                e.notes
            ).joinToString(",") { safeCsvCell(it) }
        }
        return (listOf(header) + rows).joinToString("\n")
    }

    fun buildStockValuationCsv(products: List<Product>): String {
        val header = "Product,SKU,Category,Unit,StockQty,PurchasePrice,SellingPrice,CostValue,RetailValue,ExpiryDate"
        val rows = products.map { p ->
            val costVal = roundTwo(p.stockQty.coerceAtLeast(0.0) * p.purchasePrice.coerceAtLeast(0.0))
            val retailVal = roundTwo(p.stockQty.coerceAtLeast(0.0) * p.sellingPrice.coerceAtLeast(0.0))
            listOf(
                p.name,
                p.sku,
                p.category,
                p.unit,
                formatCsvNum(p.stockQty),
                formatCsvNum(p.purchasePrice),
                formatCsvNum(p.sellingPrice),
                formatCsvNum(costVal),
                formatCsvNum(retailVal),
                p.expiryDate
            ).joinToString(",") { safeCsvCell(it) }
        }
        return (listOf(header) + rows).joinToString("\n")
    }

    private fun formatCsvNum(v: Double): String = String.format(Locale.US, "%.2f", if (v.isFinite()) v else 0.0)

    fun sanitizeReportFileName(raw: String): String {
        return raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .ifBlank { "dukan_report" }
            .take(64)
    }

    fun saveReportCsvFile(context: Context, baseName: String, csvContent: String): Result<File> = runCatching {
        val dir = File(context.filesDir, "dukan_media/reports").apply { mkdirs() }
        pruneOldReports(dir)
        val safeName = sanitizeReportFileName(baseName)
        val file = File(dir, "$safeName.csv")
        file.writeText(csvContent, Charsets.UTF_8)
        file
    }

    private fun pruneOldReports(dir: File) {
        val existing = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
        if (existing.size >= MAX_CACHED_REPORTS) {
            existing.drop(MAX_CACHED_REPORTS - 1).forEach { runCatching { it.delete() } }
        }
    }

    fun shareCsvReportFile(context: Context, file: File, subject: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, subject))
    }
}
