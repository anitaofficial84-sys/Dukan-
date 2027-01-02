package com.example.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Optional, explicitly opted-in Android foreground service for Sinchan background wake-phrase
 * listening (foregroundServiceType="microphone").
 *
 * Strict Policy Guarantees:
 * - Never auto-starts on boot or app restart (START_NOT_STICKY, no BOOT_COMPLETED receiver)
 * - Shows a persistent visible notification with an immediate Stop & Disable button
 * - Zero raw audio stored or continuously uploaded
 * - Uses on-device-preferred SpeechRecognizer loop strictly while user keeps this service running
 */
class SinchanWakeForegroundService : Service() {
    private var controller: SinchanSpeechController? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            _statusMessage.value = "Microphone permission is required for background listening."
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val locale = intent?.getStringExtra(EXTRA_LOCALE) ?: "hi-IN"
        val notification = buildNotification(locale)
        runCatching {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        }.onFailure {
            _statusMessage.value = "Could not start microphone foreground service: ${it.message}"
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        _isRunning.value = true
        _statusMessage.value = "Sinchan background wake listening active ($locale)."

        controller?.destroy()
        controller = SinchanSpeechController(
            context = this,
            onFinalTranscript = { text ->
                if (SinchanCommandParser.containsWakePhrase(text)) {
                    _wakeTranscripts.tryEmit(text)
                }
            },
            onStatusOrError = { msg, isErr ->
                _statusMessage.value = msg
                if (isErr) {
                    stopSelfCleanly(clearStatus = false)
                }
            }
        ).also { sr ->
            sr.startListening(localeCode = locale, handsFree = true)
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        controller?.destroy()
        controller = null
        _isRunning.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun stopSelfCleanly(clearStatus: Boolean = true) {
        controller?.destroy()
        controller = null
        _isRunning.value = false
        if (clearStatus) {
            _statusMessage.value = "Background listening stopped."
        }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.sinchan_notification_channel),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Active only when you explicitly enable Sinchan background wake-word listening."
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(locale: String): Notification {
        val stopIntent = Intent(this, SinchanWakeForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.sinchan_notification_title))
            .setContentText("${getString(R.string.sinchan_notification_text)} ($locale)")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Stop & Disable", stopPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "sinchan_wake_listening"
        private const val NOTIFICATION_ID = 4108
        const val ACTION_START = "com.example.sinchan.ACTION_START"
        const val ACTION_STOP = "com.example.sinchan.ACTION_STOP"
        const val EXTRA_LOCALE = "extra_locale"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _statusMessage = MutableStateFlow("")
        val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

        private val _wakeTranscripts = MutableSharedFlow<String>(extraBufferCapacity = 8)
        val wakeTranscripts: SharedFlow<String> = _wakeTranscripts.asSharedFlow()

        fun start(context: Context, locale: String) {
            val intent = Intent(context, SinchanWakeForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_LOCALE, locale)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { err ->
                _isRunning.value = false
                _statusMessage.value = "Could not start background listening: ${err.localizedMessage ?: "system restriction"}"
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, SinchanWakeForegroundService::class.java)
            runCatching { context.stopService(intent) }
            _isRunning.value = false
        }
    }
}
