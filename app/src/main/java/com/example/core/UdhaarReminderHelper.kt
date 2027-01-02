package com.example.core

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.Customer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val TAG = "UdhaarReminder"
const val DEFAULT_REMINDER_TEMPLATE =
    "Namaste {customer}, reminder from {shop}: pending udhaar of {amount} is due.{upi} Please pay soon. Thank you!"
const val DAY_MILLIS = 86_400_000L
const val SEVEN_DAYS_MILLIS = 7L * DAY_MILLIS
const val REMINDER_START_HOUR = 10 // 10:00 AM inclusive
const val REMINDER_END_HOUR = 19   // 7:00 PM exclusive (10:00 - 18:59)
const val REMINDER_CHANNEL_ID = "udhaar_reminders"

fun isWithinReminderWindow(nowMillis: Long = System.currentTimeMillis()): Boolean {
    val cal = Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Kolkata")).apply { timeInMillis = nowMillis }
    val hour = cal.get(Calendar.HOUR_OF_DAY)
    return hour in REMINDER_START_HOUR until REMINDER_END_HOUR
}

fun formatDueDateShort(millis: Long): String {
    if (millis <= 0L) return ""
    return SimpleDateFormat("dd MMM", Locale("en", "IN")).apply {
        timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
    }.format(Date(millis))
}

fun dueMillisFromDays(days: Int, nowMillis: Long = System.currentTimeMillis()): Long =
    nowMillis + days.coerceIn(1, 365) * DAY_MILLIS

fun normalizeIndianPhoneForSms(rawPhone: String): String {
    val trimmed = rawPhone.trim()
    val digits = trimmed.filter { it.isDigit() }
    if (digits.length < 10) return ""
    return when {
        trimmed.startsWith("+") -> "+$digits"
        digits.length == 10 -> digits
        else -> "+$digits"
    }
}

fun hasNotificationPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

fun shouldSendAutoReminder(customer: Customer, nowMillis: Long = System.currentTimeMillis()): Boolean {
    if (!customer.autoReminderEnabled) return false
    if (customer.udhaarBalance <= 0.01) return false
    if (normalizeIndianPhoneForSms(customer.phone).isEmpty()) return false
    if (customer.dueDateMillis <= 0L || nowMillis < customer.dueDateMillis) return false
    val elapsed = nowMillis - customer.lastAutoReminderAtMillis
    return customer.lastAutoReminderAtMillis <= 0L || elapsed >= SEVEN_DAYS_MILLIS
}

fun renderReminderMessage(
    template: String,
    customerName: String,
    shopName: String,
    pendingAmount: Double,
    upiId: String,
    dueDateMillis: Long = 0L
): String {
    val baseTemplate = template.trim().ifBlank { DEFAULT_REMINDER_TEMPLATE }
    val safeShop = shopName.trim().ifBlank { "My Dukan" }
    val amountText = formatInr(pendingAmount)
    val upiClean = upiId.trim()
    val upiReplacement = if (upiClean.isNotEmpty()) " UPI: $upiClean." else ""
    val dueText = if (dueDateMillis > 0L) formatDueDateShort(dueDateMillis) else "today"

    var msg = baseTemplate
        .replace("{customer}", customerName.trim().ifBlank { "Customer" })
        .replace("{shop}", safeShop)
        .replace("{amount}", amountText)
        .replace("{upi}", upiReplacement)
        .replace("{due_date}", dueText)
        .replace("..", ".")
        .replace("  ", " ")
        .trim()

    // Ensure key details required for automatic reminders are present when a user writes a minimal template
    if (safeShop !in msg) msg = "$msg - $safeShop"
    if (amountText !in msg && "{amount}" !in baseTemplate) msg = "$msg ($amountText due)"
    if (upiClean.isNotEmpty() && upiClean !in msg) msg = "$msg UPI: $upiClean"
    return msg.take(480)
}

fun buildWhatsAppIntent(context: Context, phone: String?, message: String): Intent {
    val cleanPhone = phone?.filter { it.isDigit() }?.takeIf { it.length >= 10 }
    if (cleanPhone != null) {
        val withCountry = if (cleanPhone.length == 10) "91$cleanPhone" else cleanPhone
        val waUri = Uri.parse("https://wa.me/$withCountry?text=${Uri.encode(message)}")
        val waIntent = Intent(Intent.ACTION_VIEW, waUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (waIntent.resolveActivity(context.packageManager) != null) {
            return waIntent
        }
    }
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Udhaar Payment Reminder")
        putExtra(Intent.EXTRA_TEXT, message)
    }
    return Intent.createChooser(sendIntent, "Send on WhatsApp").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

fun buildSmsIntent(context: Context, rawPhone: String?, message: String): Intent {
    val phone = rawPhone?.let(::normalizeIndianPhoneForSms).orEmpty()
    if (phone.isNotEmpty()) {
        val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phone)}")).apply {
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (smsIntent.resolveActivity(context.packageManager) != null) {
            return smsIntent
        }
    }
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Udhaar Payment Reminder")
        putExtra(Intent.EXTRA_TEXT, message)
    }
    return Intent.createChooser(sendIntent, "Send SMS Reminder").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

fun ensureReminderNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(REMINDER_CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            REMINDER_CHANNEL_ID,
            "Udhaar Reminders",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Alerts for overdue udhaar reminders with one-tap SMS and WhatsApp sharing"
        }
        manager.createNotificationChannel(channel)
    }
}

fun showReminderNotification(
    context: Context,
    customer: Customer,
    message: String,
    title: String,
    body: String
) {
    ensureReminderNotificationChannel(context)
    if (!hasNotificationPermission(context)) return

    val notifId = customer.id.hashCode() and 0x7FFFFFFF
    val openAppIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val openAppPending = PendingIntent.getActivity(
        context,
        notifId,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val waIntent = buildWhatsAppIntent(context, customer.phone, message)
    val waPending = PendingIntent.getActivity(
        context,
        notifId + 1,
        waIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val smsIntent = buildSmsIntent(context, customer.phone, message)
    val smsPending = PendingIntent.getActivity(
        context,
        notifId + 2,
        smsIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val notification = NotificationCompat.Builder(context, REMINDER_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification_reminder)
        .setContentTitle(title)
        .setContentText(body)
        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .setAutoCancel(true)
        .setContentIntent(openAppPending)
        .addAction(
            android.R.drawable.stat_notify_chat,
            "Send on WhatsApp",
            waPending
        )
        .addAction(
            android.R.drawable.sym_action_email,
            "Send SMS",
            smsPending
        )
        .build()

    try {
        NotificationManagerCompat.from(context).notify(notifId, notification)
    } catch (e: SecurityException) {
        Log.w(TAG, "Notification permission missing when posting reminder alert", e)
    }
}
