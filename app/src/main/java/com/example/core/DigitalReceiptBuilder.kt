package com.example.core

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.Bill
import com.example.data.LoyaltyEvent
import com.example.data.RefundRecord
import com.example.data.ShopSettings
import com.example.data.SplitPaymentRecord
import com.example.data.decodeBillLine
import java.io.File
import java.io.FileOutputStream

/**
 * Pure Digital Receipt model + offline PDF/PNG generator (Wave 3).
 *
 * Guarantees:
 * - Reflects actual bill lines, discounts, coupons, loyalty points, tax, payments, and due balance.
 * - NEVER labels a payment as "bank-verified" unless real bank verification exists (always false
 *   for offline/local/notification-assisted records).
 * - Shares PDF/PNG files exclusively via the existing FileProvider (`dukan_media/receipts/`)
 *   with zero broad storage permissions.
 */
object DigitalReceiptBuilder {

    data class ReceiptLine(
        val name: String,
        val variant: String,
        val qty: Double,
        val unit: String,
        val unitPrice: Double,
        val lineTotal: Double,
        val gstPercent: Double
    )

    data class DigitalReceiptModel(
        val shopName: String,
        val shopAddress: String,
        val shopPhone: String,
        val shopGst: String,
        val shopUpiId: String,
        val billNumber: String,
        val dateLabel: String,
        val customerName: String,
        val status: String,
        val paymentMethodLabel: String,
        val lines: List<ReceiptLine>,
        val subtotal: Double,
        val discountTotal: Double,
        val couponCode: String,
        val couponDiscount: Double,
        val pointsRedeemed: Int,
        val pointsEarned: Int,
        val taxAmount: Double,
        val grandTotal: Double,
        val cashPaid: Double,
        val upiPaid: Double,
        val totalPaid: Double,
        val outstandingBalance: Double,
        val refundAmount: Double,
        val udhaarReversed: Double,
        val paymentReference: String,
        val verificationLabel: String,
        val bankVerified: Boolean = false
    )

    fun buildModel(
        bill: Bill,
        shop: ShopSettings,
        splitPayment: SplitPaymentRecord? = null,
        refundRecord: RefundRecord? = null,
        billLoyaltyEvents: List<LoyaltyEvent> = emptyList(),
        isSyncPending: Boolean = false,
        products: List<com.example.data.Product> = emptyList()
    ): DigitalReceiptModel {
        val productsById = products.associateBy { it.id }
        val methodLabel = if (splitPayment != null) {
            val m = CustomerKhataEngine.resolvePaymentMethodLabel(
                splitPayment.cashAmount,
                splitPayment.upiAmount,
                splitPayment.creditAmount,
                bill.paymentMode
            )
            CustomerKhataEngine.formatPaymentMethodDisplay(m)
        } else {
            bill.paymentMode.ifBlank { "CASH" }
        }

        val parsedLines = bill.itemsSummary.mapNotNull { raw ->
            val p = decodeBillLine(raw) ?: return@mapNotNull null
            val total = roundTwo(p.qty * p.price)
            val catalogProd = productsById[p.productId]
            ReceiptLine(
                name = p.name,
                variant = catalogProd?.variant.orEmpty(),
                qty = p.qty,
                unit = catalogProd?.unit?.ifBlank { "pcs" } ?: "pcs",
                unitPrice = p.price,
                lineTotal = total,
                gstPercent = p.gstPercent
            )
        }

        val cashPaid = when {
            splitPayment != null && (splitPayment.cashAmount > 0.0 || splitPayment.upiAmount > 0.0) ->
                roundTwo(splitPayment.cashAmount.coerceAtLeast(0.0))
            bill.paymentMode.equals("CASH", ignoreCase = true) -> roundTwo(bill.paidAmount.coerceAtLeast(0.0))
            else -> 0.0
        }
        val upiPaid = when {
            splitPayment != null && (splitPayment.cashAmount > 0.0 || splitPayment.upiAmount > 0.0) ->
                roundTwo(splitPayment.upiAmount.coerceAtLeast(0.0))
            bill.paymentMode.equals("UPI", ignoreCase = true) -> roundTwo(bill.paidAmount.coerceAtLeast(0.0))
            else -> 0.0
        }

        val earnedPts = billLoyaltyEvents
            .filter { it.type == "EARN" && it.pointsDelta > 0 }
            .sumOf { it.pointsDelta }
        val redeemedPts = maxOf(
            splitPayment?.pointsRedeemed ?: 0,
            billLoyaltyEvents.filter { it.type == "REDEEM" && it.pointsDelta < 0 }.sumOf { -it.pointsDelta }
        )

        // Never claim bank verification without genuine external bank verification
        val verificationLabel = when {
            bill.status == "RETURNED" || bill.status == "EXCHANGED" -> "Return/Exchange recorded • Not bank-verified"
            isSyncPending -> "Saved offline • Sync pending • Not bank-verified"
            bill.dueAmount > 0.01 && bill.paidAmount > 0.01 -> "Partial payment recorded • Not bank-verified"
            bill.dueAmount > 0.01 -> "Udhaar / unpaid balance • Not bank-verified"
            else -> "Payment recorded by shopkeeper • Not bank-verified"
        }

        return DigitalReceiptModel(
            shopName = shop.shopName.ifBlank { "Dukan" },
            shopAddress = shop.address,
            shopPhone = shop.phone,
            shopGst = shop.gstNumber,
            shopUpiId = shop.upiId,
            billNumber = bill.billNumber,
            dateLabel = formatDateShort(bill.createdAt),
            customerName = bill.customerName.ifBlank { "Walk-in" },
            status = bill.status.ifBlank { "PAID" },
            paymentMethodLabel = methodLabel,
            lines = parsedLines,
            subtotal = roundTwo(bill.subtotal.coerceAtLeast(0.0)),
            discountTotal = roundTwo(bill.discount.coerceAtLeast(0.0)),
            couponCode = splitPayment?.couponCode.orEmpty(),
            couponDiscount = roundTwo((splitPayment?.couponDiscount ?: 0.0).coerceAtLeast(0.0)),
            pointsRedeemed = redeemedPts,
            pointsEarned = earnedPts,
            taxAmount = roundTwo(bill.taxAmount.coerceAtLeast(0.0)),
            grandTotal = roundTwo(bill.totalAmount.coerceAtLeast(0.0)),
            cashPaid = cashPaid,
            upiPaid = upiPaid,
            totalPaid = roundTwo(bill.paidAmount.coerceAtLeast(0.0)),
            outstandingBalance = roundTwo(bill.dueAmount.coerceAtLeast(0.0)),
            refundAmount = roundTwo((refundRecord?.refundAmount ?: 0.0).coerceAtLeast(0.0)),
            udhaarReversed = roundTwo((refundRecord?.udhaarReduced ?: 0.0).coerceAtLeast(0.0)),
            paymentReference = splitPayment?.paymentReference.orEmpty(),
            verificationLabel = verificationLabel,
            bankVerified = false
        )
    }

    fun buildWhatsAppReceiptText(model: DigitalReceiptModel): String = buildString {
        appendLine("*${model.shopName}* — Digital Receipt")
        if (model.shopAddress.isNotBlank()) appendLine(model.shopAddress)
        if (model.shopPhone.isNotBlank()) appendLine("Ph: ${model.shopPhone}")
        if (model.shopGst.isNotBlank()) appendLine("GSTIN: ${model.shopGst}")
        appendLine("--------------------------------")
        appendLine("Bill: *${model.billNumber}* (${model.status})")
        appendLine("Date: ${model.dateLabel}")
        appendLine("Customer: ${model.customerName}")
        appendLine("Payment: ${model.paymentMethodLabel}")
        appendLine("--------------------------------")
        model.lines.forEachIndexed { i, line ->
            val v = if (line.variant.isNotBlank()) " (${line.variant})" else ""
            appendLine("${i + 1}. ${line.name}$v")
            appendLine("   ${formatQty(line.qty)} ${line.unit} x ${formatInr(line.unitPrice, true)} = ${formatInr(line.lineTotal, true)}")
        }
        appendLine("--------------------------------")
        appendLine("Subtotal: ${formatInr(model.subtotal, true)}")
        if (model.discountTotal > 0.009) appendLine("Discount: -${formatInr(model.discountTotal, true)}")
        if (model.couponCode.isNotBlank() && model.couponDiscount > 0.009) {
            appendLine("  Coupon (${model.couponCode}): -${formatInr(model.couponDiscount, true)}")
        }
        if (model.pointsRedeemed > 0) appendLine("  Loyalty Redeemed: ${model.pointsRedeemed} pts")
        if (model.taxAmount > 0.009) appendLine("GST Tax: ${formatInr(model.taxAmount, true)}")
        appendLine("*TOTAL: ${formatInr(model.grandTotal, true)}*")
        if (model.cashPaid > 0.009) appendLine("Cash Paid: ${formatInr(model.cashPaid, true)}")
        if (model.upiPaid > 0.009) appendLine("UPI Paid: ${formatInr(model.upiPaid, true)}")
        if (model.cashPaid <= 0.009 && model.upiPaid <= 0.009) appendLine("Paid: ${formatInr(model.totalPaid, true)}")
        if (model.outstandingBalance > 0.009) appendLine("*Balance Due: ${formatInr(model.outstandingBalance, true)}*")
        if (model.refundAmount > 0.009 || model.udhaarReversed > 0.009) {
            appendLine("Refunded: ${formatInr(model.refundAmount, true)} • Udhaar Reversed: ${formatInr(model.udhaarReversed, true)}")
        }
        if (model.paymentReference.isNotBlank()) appendLine("Ref #: ${model.paymentReference}")
        if (model.pointsEarned > 0) appendLine("Loyalty Earned: +${model.pointsEarned} pts")
        if (model.shopUpiId.isNotBlank() && model.outstandingBalance > 0.009) {
            appendLine("Pay Balance via UPI: ${model.shopUpiId}")
        }
        appendLine("--------------------------------")
        appendLine(model.verificationLabel)
        appendLine("Thank you! Visit again.")
    }

    fun sanitizeReceiptFileName(billNumber: String, extension: String, epochSeconds: Long = System.currentTimeMillis() / 1000): String {
        val safeName = billNumber.replace(Regex("""[^A-Za-z0-9_-]"""), "_").take(32).ifBlank { "bill" }
        val safeExt = extension.lowercase().filter { it.isLetterOrDigit() }.ifBlank { "pdf" }
        return "receipt_${safeName}_$epochSeconds.$safeExt"
    }

    private fun receiptFile(context: Context, billNumber: String, extension: String): File {
        val dir = File(context.filesDir, "dukan_media/receipts").apply { mkdirs() }
        // Keep cached receipts bounded
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(40)?.forEach { runCatching { it.delete() } }
        return File(dir, sanitizeReceiptFileName(billNumber, extension))
    }

    internal fun wrapLines(rawLines: List<String>, maxChars: Int): List<String> {
        if (maxChars <= 0) return rawLines
        return rawLines.flatMap { line ->
            if (line.length <= maxChars) listOf(line)
            else {
                val out = mutableListOf<String>()
                var remaining = line
                while (remaining.length > maxChars) {
                    val splitAt = remaining.lastIndexOf(' ', maxChars).let { if (it > maxChars / 3) it else maxChars }
                    out += remaining.substring(0, splitAt).trimEnd()
                    remaining = remaining.substring(splitAt).trimStart()
                }
                if (remaining.isNotEmpty()) out += remaining
                out
            }
        }
    }

    fun generatePdfFile(context: Context, model: DigitalReceiptModel): Result<File> = runCatching {
        val lines = wrapLines(buildWhatsAppReceiptText(model).replace("*", "").lines(), maxChars = 46)
        val width = 380
        val lineHeight = 16
        val height = (60 + lines.size * lineHeight).coerceAtLeast(320)
        val doc = PdfDocument()
        try {
            val pageInfo = PdfDocument.PageInfo.Builder(width, height, 1).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1B1F23")
                textSize = 10.5f
                typeface = Typeface.MONOSPACE
            }
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F5132")
                textSize = 13f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            var y = 28f
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, 18f, y, if (idx == 0) titlePaint else paint)
                y += lineHeight
            }
            doc.finishPage(page)

            val file = receiptFile(context, model.billNumber, "pdf")
            FileOutputStream(file).use { doc.writeTo(it) }
            file
        } finally {
            runCatching { doc.close() }
        }
    }

    fun generatePngFile(context: Context, model: DigitalReceiptModel): Result<File> = runCatching {
        val lines = wrapLines(buildWhatsAppReceiptText(model).replace("*", "").lines(), maxChars = 48)
        val width = 760
        val lineHeight = 32
        val height = (110 + lines.size * lineHeight).coerceAtLeast(520)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)

            val borderPaint = Paint().apply {
                color = Color.parseColor("#D0D7DE")
                style = Paint.Style.STROKE
                strokeWidth = 3f
            }
            canvas.drawRect(16f, 16f, (width - 16).toFloat(), (height - 16).toFloat(), borderPaint)

            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1B1F23")
                textSize = 21f
                typeface = Typeface.MONOSPACE
            }
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F5132")
                textSize = 26f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            var y = 64f
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, 36f, y, if (idx == 0) titlePaint else textPaint)
                y += lineHeight
            }
            val file = receiptFile(context, model.billNumber, "png")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
            file
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    fun shareReceiptFile(context: Context, file: File, mimeType: String, title: String) {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }
}
