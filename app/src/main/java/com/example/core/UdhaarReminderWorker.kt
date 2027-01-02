package com.example.core

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.data.Customer
import com.example.data.ShopSettings
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

private const val TAG = "UdhaarWorker"
private const val UNIQUE_PERIODIC_WORK = "dukan_udhaar_reminder_periodic"
private const val UNIQUE_ONETIME_WORK = "dukan_udhaar_reminder_now"
private const val PREFS_NAME = "dukan_reminder_prefs"

fun scheduleUdhaarReminders(context: Context) {
    val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    val request = PeriodicWorkRequestBuilder<UdhaarReminderWorker>(1, TimeUnit.HOURS)
        .setConstraints(constraints)
        .build()

    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        UNIQUE_PERIODIC_WORK,
        ExistingPeriodicWorkPolicy.KEEP,
        request
    )
}

fun triggerUdhaarReminderCheckNow(context: Context) {
    val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    val request = OneTimeWorkRequestBuilder<UdhaarReminderWorker>()
        .setConstraints(constraints)
        .build()

    WorkManager.getInstance(context).enqueueUniqueWork(
        UNIQUE_ONETIME_WORK,
        ExistingWorkPolicy.REPLACE,
        request
    )
}

fun cancelUdhaarReminders(context: Context) {
    val wm = WorkManager.getInstance(context)
    wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
    wm.cancelUniqueWork(UNIQUE_ONETIME_WORK)
}

class UdhaarReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val nowMs = System.currentTimeMillis()
        if (!isWithinReminderWindow(nowMs)) {
            Log.d(TAG, "Outside 10 AM - 7 PM reminder window; skipping.")
            return Result.success()
        }

        val uid = Firebase.auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            Log.d(TAG, "No signed-in user; skipping udhaar reminders.")
            return Result.success()
        }

        return try {
            val dbId = applicationContext.getString(R.string.firestore_database_id)
            val db = FirebaseFirestore.getInstance(dbId)
            val userRoot = db.collection("users").document(uid)

            val settingsSnap = try {
                userRoot.collection("settings").document("shop_profile").get(Source.SERVER).await()
            } catch (_: Exception) {
                userRoot.collection("settings").document("shop_profile").get().await()
            }
            val shop = if (settingsSnap.exists()) {
                settingsSnap.toObject(ShopSettings::class.java) ?: ShopSettings()
            } else {
                ShopSettings()
            }

            val customersSnap = try {
                userRoot.collection("customers").get(Source.SERVER).await()
            } catch (_: Exception) {
                userRoot.collection("customers").get().await()
            }
            val customers = customersSnap.toObjects(Customer::class.java)

            val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val todayKey = formatDateIso()
            val notifAllowed = hasNotificationPermission(applicationContext)

            for (cust in customers) {
                if (!shouldSendAutoReminder(cust, nowMs)) continue

                val template = cust.reminderMessageTemplate
                    .ifBlank { shop.reminderTemplate }
                    .ifBlank { DEFAULT_REMINDER_TEMPLATE }
                val message = renderReminderMessage(
                    template = template,
                    customerName = cust.name,
                    shopName = shop.shopName,
                    pendingAmount = cust.udhaarBalance,
                    upiId = shop.upiId,
                    dueDateMillis = cust.dueDateMillis
                )

                if (!notifAllowed) {
                    val lastLoggedDay = prefs.getString("no_notif_${cust.id}", "")
                    if (lastLoggedDay != todayKey) {
                        prefs.edit().putString("no_notif_${cust.id}", todayKey).apply()
                        logReminder(
                            db = db,
                            uid = uid,
                            customer = cust,
                            channel = "SMS",
                            status = "NO_PERMISSION",
                            message = message
                        )
                    }
                    continue
                }

                showReminderNotification(
                    context = applicationContext,
                    customer = cust,
                    message = message,
                    title = "Udhaar due: ${cust.name} (${formatInr(cust.udhaarBalance)})",
                    body = "Tap below to send reminder via SMS or WhatsApp."
                )
                userRoot.collection("customers").document(cust.id).update(
                    mapOf(
                        "lastAutoReminderAtMillis" to nowMs,
                        "lastReminderNote" to "Reminder alert ready • ${formatInr(cust.udhaarBalance)}".take(160),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                logReminder(
                    db = db,
                    uid = uid,
                    customer = cust,
                    channel = "SMS",
                    status = "SENT",
                    message = message
                )
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "UdhaarReminderWorker failed; retrying later", e)
            Result.retry()
        }
    }

    private suspend fun logReminder(
        db: FirebaseFirestore,
        uid: String,
        customer: Customer,
        channel: String,
        status: String,
        message: String
    ) {
        try {
            db.collection("users").document(uid).collection("reminder_logs").document().set(
                mapOf(
                    "customerId" to customer.id,
                    "customerName" to customer.name.take(100),
                    "phone" to customer.phone.take(25),
                    "amount" to roundTwo(customer.udhaarBalance.coerceAtLeast(0.0)),
                    "channel" to channel,
                    "status" to status,
                    "message" to message.take(500),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: Exception) {
            Log.w(TAG, "Could not log reminder history", e)
        }
    }
}
