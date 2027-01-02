package com.example.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.firebase.Timestamp
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToLong

private val inrLocale = Locale("en", "IN")
val IST_TIME_ZONE: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

fun formatInr(amount: Double, showDecimals: Boolean = false): String {
    val nf = NumberFormat.getNumberInstance(inrLocale).apply {
        minimumFractionDigits = if (showDecimals) 2 else 0
        maximumFractionDigits = if (showDecimals) 2 else 0
    }
    val prefix = if (amount < 0) "-₹" else "₹"
    return "$prefix${nf.format(abs(amount))}"
}

fun formatQty(qty: Double): String {
    return if (qty == qty.roundToLong().toDouble()) {
        qty.roundToLong().toString()
    } else {
        String.format(Locale.US, "%.2f", qty).trimEnd('0').trimEnd('.')
    }
}

fun formatDateShort(ts: Timestamp?): String {
    val millis = ts?.toDate()?.time ?: System.currentTimeMillis()
    return formatDateTimeIst(millis)
}

fun formatDateTimeIst(millis: Long): String {
    return SimpleDateFormat("dd MMM yyyy, hh:mm:ss a", inrLocale).apply {
        timeZone = IST_TIME_ZONE
    }.format(Date(millis))
}

fun formatDateOnlyIst(millis: Long): String {
    return SimpleDateFormat("dd MMM yyyy", inrLocale).apply {
        timeZone = IST_TIME_ZONE
    }.format(Date(millis))
}

fun formatTimeIst(millis: Long): String {
    return SimpleDateFormat("hh:mm a", inrLocale).apply {
        timeZone = IST_TIME_ZONE
    }.format(Date(millis))
}

fun formatDateIso(ts: Timestamp? = null): String {
    val millis = ts?.toDate()?.time ?: System.currentTimeMillis()
    return formatIsoDateIst(millis)
}

fun formatIsoDateIst(millis: Long): String {
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = IST_TIME_ZONE
    }.format(Date(millis))
}

fun formatDayMonth(ts: Timestamp?): String {
    val date = ts?.toDate() ?: Date()
    return SimpleDateFormat("dd MMM", inrLocale).apply {
        timeZone = IST_TIME_ZONE
    }.format(date)
}

fun istStartOfDayMillis(anchorMillis: Long = System.currentTimeMillis()): Long {
    return Calendar.getInstance(IST_TIME_ZONE).apply {
        timeInMillis = anchorMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

fun istEndOfDayMillis(anchorMillis: Long = System.currentTimeMillis()): Long {
    return Calendar.getInstance(IST_TIME_ZONE).apply {
        timeInMillis = anchorMillis
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59)
        set(Calendar.MILLISECOND, 999)
    }.timeInMillis
}

fun parseIstIsoDateStartMillis(isoDate: String): Long? {
    val clean = isoDate.trim()
    if (clean.length < 10) return null
    val parsed = runCatching {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            isLenient = false
            timeZone = IST_TIME_ZONE
        }.parse(clean.take(10))
    }.getOrNull() ?: return null
    return istStartOfDayMillis(parsed.time)
}

fun parseIstIsoDateEndMillis(isoDate: String): Long? {
    val start = parseIstIsoDateStartMillis(isoDate) ?: return null
    return istEndOfDayMillis(start)
}

fun shareTextMessage(context: Context, title: String, message: String, phone: String? = null) {
    val cleanPhone = phone?.filter { it.isDigit() }?.takeIf { it.length >= 10 }
    if (cleanPhone != null) {
        val withCountry = if (cleanPhone.length == 10) "91$cleanPhone" else cleanPhone
        val waUri = Uri.parse("https://wa.me/$withCountry?text=${Uri.encode(message)}")
        val waIntent = Intent(Intent.ACTION_VIEW, waUri)
        if (waIntent.resolveActivity(context.packageManager) != null) {
            context.startActivity(waIntent)
            return
        }
    }
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, message)
    }
    context.startActivity(Intent.createChooser(sendIntent, title))
}

fun sharePlainTextStatement(context: Context, title: String, message: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, message)
    }
    context.startActivity(Intent.createChooser(sendIntent, title))
}

fun roundTwo(value: Double): Double = (value * 100.0).roundToLong() / 100.0
