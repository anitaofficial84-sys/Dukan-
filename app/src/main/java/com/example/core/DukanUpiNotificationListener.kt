package com.example.core

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.example.data.DetectedPaymentStatus
import com.example.data.DetectedUpiPayment
import com.example.data.UpiPaymentStore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Native Android NotificationListenerService restricted exclusively to verified Google Pay
 * packages (consumer and business). Extracts only minimal incoming-payment details into local
 * offline storage and never uploads, shares, or retains raw notification text.
 */
class DukanUpiNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isServiceConnected.value = true
        runCatching {
            val store = UpiPaymentStore.forActiveUser(applicationContext)
            val current = store.load()
            store.save(current.copy(lastServiceConnectedMillis = System.currentTimeMillis()))
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isServiceConnected.value = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        // Strictly ignore all apps except verified Google Pay packages.
        if (pkg !in VERIFIED_GOOGLE_PAY_PACKAGES) return

        val store = UpiPaymentStore.forActiveUser(applicationContext)
        val snapshot = store.load()
        if (!snapshot.settings.detectionEnabled) return

        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return
        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()

        val parsed = UpiPaymentEngine.parseGooglePayNotification(
            packageName = pkg,
            title = title,
            text = text,
            bigText = bigText,
            subText = subText,
            postTimeMillis = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis(),
            notificationId = sbn.id,
            notificationKey = sbn.key.orEmpty(),
            notificationTag = sbn.tag.orEmpty(),
            isGroupSummary = isGroupSummary
        ) ?: return

        val event = DetectedUpiPayment(
            fingerprint = parsed.fingerprint,
            amount = parsed.amount,
            senderName = parsed.senderName,
            sourcePackage = parsed.sourcePackage,
            sourceLabel = parsed.sourceLabel,
            notificationId = parsed.notificationId,
            notificationKey = parsed.notificationKey,
            notificationTag = parsed.notificationTag,
            postTimeMillis = parsed.postTimeMillis,
            detectedAtMillis = System.currentTimeMillis(),
            status = DetectedPaymentStatus.PENDING_REVIEW
        )

        // Synchronously persist with SHA-256 fingerprint idempotency guard.
        if (store.tryRecordDetectedPayment(event)) {
            _detectedEvents.tryEmit(event)
        }
    }

    companion object {
        private val _isServiceConnected = MutableStateFlow(false)
        val isServiceConnected: StateFlow<Boolean> = _isServiceConnected.asStateFlow()

        private val _detectedEvents = MutableSharedFlow<DetectedUpiPayment>(extraBufferCapacity = 16)
        val detectedEvents: SharedFlow<DetectedUpiPayment> = _detectedEvents.asSharedFlow()

        fun isNotificationAccessEnabled(context: Context): Boolean {
            return runCatching {
                val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
                if (enabledPackages.contains(context.packageName)) return@runCatching true
                val flat = Settings.Secure.getString(
                    context.contentResolver,
                    "enabled_notification_listeners"
                ).orEmpty()
                flat.split(':').any { entry ->
                    val cn = ComponentName.unflattenFromString(entry)
                    cn != null && cn.packageName == context.packageName
                }
            }.getOrDefault(false)
        }

        fun getInstalledGooglePayPackages(context: Context): List<String> {
            val pm = context.packageManager
            return VERIFIED_GOOGLE_PAY_PACKAGES.filter { pkg ->
                runCatching {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                    true
                }.getOrDefault(false)
            }
        }

        fun openNotificationAccessSettings(context: Context) {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                context.startActivity(intent)
            }.onFailure {
                runCatching {
                    val fallback = Intent(Settings.ACTION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(fallback)
                }
            }
        }

        fun requestRebindIfEnabled(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isNotificationAccessEnabled(context)) {
                runCatching {
                    requestRebind(ComponentName(context, DukanUpiNotificationListener::class.java))
                }
            }
        }
    }
}
