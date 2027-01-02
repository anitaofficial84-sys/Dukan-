package com.example.core

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SinchanListeningMode {
    TAP_TO_TALK,
    IN_APP_HANDS_FREE,
    BACKGROUND_FGS
}

enum class SinchanMicState {
    IDLE,
    LISTENING,
    PROCESSING,
    UNAVAILABLE,
    ERROR
}

data class SinchanLocaleOption(
    val code: String,
    val label: String
)

/**
 * Offline-first SpeechRecognizer controller for Sinchan Voice Assistant.
 * - Sets EXTRA_PREFER_OFFLINE = true so on-device packs are preferred whenever installed
 * - Enforces a single active SpeechRecognizer across the dialog and foreground service
 * - Uses bounded exponential retry backoff & circuit breaker for hands-free listening
 * - Never records, saves, or uploads raw audio bytes
 * - Clearly surfaces device incompatibility and speech recognition errors
 */
class SinchanSpeechController(
    private val context: Context,
    private val onFinalTranscript: (String) -> Unit,
    private val onPartialTranscript: (String) -> Unit = {},
    private val onStatusOrError: (String, Boolean) -> Unit = { _, _ -> }
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var isHandsFreeActive = false
    private var currentLocale = "hi-IN"
    private var consecutiveEmptyRetries = 0
    private var pendingRetryRunnable: Runnable? = null

    private val _state = MutableStateFlow(SinchanMicState.IDLE)
    val state: StateFlow<SinchanMicState> = _state.asStateFlow()

    private val _statusText = MutableStateFlow("Tap mic to talk to Sinchan")
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    fun isAvailableOnDevice(): Boolean = SpeechRecognizer.isRecognitionAvailable(appContext)

    fun startListening(localeCode: String, handsFree: Boolean = false) {
        currentLocale = localeCode
        isHandsFreeActive = handsFree
        consecutiveEmptyRetries = 0
        startListeningInternal(localeCode, handsFree)
    }

    private fun startListeningInternal(localeCode: String, handsFree: Boolean) {
        if (!isAvailableOnDevice()) {
            isHandsFreeActive = false
            val msg = "On-device speech recognition is unavailable on this phone. You can type commands below."
            _state.value = SinchanMicState.UNAVAILABLE
            _statusText.value = msg
            onStatusOrError(msg, true)
            return
        }
        claimActiveController(this)
        stopInternal(resetHandsFree = false, releaseClaim = false)
        runCatching {
            val sr = SpeechRecognizer.createSpeechRecognizer(appContext)
            sr.setRecognitionListener(listener)
            recognizer = sr

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeCode)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeCode)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            _state.value = SinchanMicState.LISTENING
            val msg = if (handsFree) {
                "Hands-free listening (say 'Sinchan ...')"
            } else {
                "Listening ($localeCode)..."
            }
            _statusText.value = msg
            onStatusOrError(msg, false)
            sr.startListening(intent)
        }.onFailure { err ->
            isHandsFreeActive = false
            releaseController(this)
            val msg = err.message ?: "Could not start microphone."
            _state.value = SinchanMicState.ERROR
            _statusText.value = msg
            onStatusOrError(msg, true)
        }
    }

    private fun scheduleHandsFreeRetry(errorMessage: String) {
        cancelPendingRetry()
        if (!isHandsFreeActive) return
        if (consecutiveEmptyRetries >= MAX_CONSECUTIVE_EMPTY_RETRIES) {
            isHandsFreeActive = false
            releaseController(this)
            val msg = "Hands-free paused after $MAX_CONSECUTIVE_EMPTY_RETRIES quiet attempts. Tap mic to resume."
            _state.value = SinchanMicState.IDLE
            _statusText.value = msg
            onStatusOrError(msg, false)
            return
        }
        val delayMs = retryDelayMillis(consecutiveEmptyRetries)
        consecutiveEmptyRetries++
        _state.value = SinchanMicState.IDLE
        _statusText.value = "$errorMessage Retrying in ${delayMs / 1000.0}s ($consecutiveEmptyRetries/$MAX_CONSECUTIVE_EMPTY_RETRIES)..."
        val runnable = Runnable {
            if (isHandsFreeActive && activeController === this) {
                startListeningInternal(currentLocale, handsFree = true)
            }
        }
        pendingRetryRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelPendingRetry() {
        pendingRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRetryRunnable = null
    }

    fun stopListening() {
        stopInternal(resetHandsFree = true, releaseClaim = true)
        _state.value = SinchanMicState.IDLE
        _statusText.value = "Stopped listening."
    }

    fun destroy() {
        stopInternal(resetHandsFree = true, releaseClaim = true)
    }

    private fun stopInternal(resetHandsFree: Boolean, releaseClaim: Boolean) {
        cancelPendingRetry()
        if (resetHandsFree) {
            isHandsFreeActive = false
            consecutiveEmptyRetries = 0
        }
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        if (releaseClaim) releaseController(this)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _state.value = SinchanMicState.LISTENING
        }

        override fun onBeginningOfSpeech() {
            consecutiveEmptyRetries = 0
            _statusText.value = "Hearing speech..."
        }

        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _state.value = SinchanMicState.PROCESSING
            _statusText.value = "Understanding command..."
        }

        override fun onError(error: Int) {
            val message = when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "Audio capture error."
                SpeechRecognizer.ERROR_CLIENT -> "Stopped."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    "Offline speech pack may be missing for $currentLocale. Install offline voice data in phone settings or type below."
                SpeechRecognizer.ERROR_NO_MATCH -> "No speech matched."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Microphone recognizer is busy. Wait a moment and retry."
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard."
                else -> "Voice recognition error ($error)."
            }
            if (isHandsFreeActive &&
                (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
            ) {
                scheduleHandsFreeRetry(message)
                return
            }
            isHandsFreeActive = false
            releaseController(this@SinchanSpeechController)
            _state.value = if (error == SpeechRecognizer.ERROR_CLIENT) SinchanMicState.IDLE else SinchanMicState.ERROR
            _statusText.value = message
            if (error != SpeechRecognizer.ERROR_CLIENT) {
                onStatusOrError(message, true)
            }
        }

        override fun onResults(results: Bundle?) {
            consecutiveEmptyRetries = 0
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val best = matches.firstOrNull().orEmpty().trim()
            if (best.isNotBlank()) {
                onFinalTranscript(best)
            }
            if (isHandsFreeActive) {
                scheduleHandsFreeRetry(if (best.isNotBlank()) "Heard: \"$best\"." else "Ready.")
            } else {
                releaseController(this@SinchanSpeechController)
                _state.value = SinchanMicState.IDLE
                _statusText.value = if (best.isNotBlank()) "Heard: \"$best\"" else "Tap mic to try again."
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()
            if (partial.isNotBlank()) {
                onPartialTranscript(partial)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    companion object {
        const val MAX_CONSECUTIVE_EMPTY_RETRIES = 6
        private val lock = Any()
        @Volatile
        private var activeController: SinchanSpeechController? = null

        fun retryDelayMillis(attemptIndex: Int): Long = when (attemptIndex.coerceAtLeast(0)) {
            0 -> 400L
            1 -> 800L
            2 -> 1_600L
            else -> 3_000L
        }

        private fun claimActiveController(next: SinchanSpeechController) {
            val previous = synchronized(lock) {
                val prev = activeController
                activeController = next
                prev
            }
            if (previous != null && previous !== next) {
                previous.stopListening()
            }
        }

        private fun releaseController(target: SinchanSpeechController) {
            synchronized(lock) {
                if (activeController === target) {
                    activeController = null
                }
            }
        }

        val LOCALES = listOf(
            SinchanLocaleOption("hi-IN", "हिन्दी / Hinglish"),
            SinchanLocaleOption("en-IN", "English (India)"),
            SinchanLocaleOption("mr-IN", "मराठी"),
            SinchanLocaleOption("gu-IN", "ગુજરાતી"),
            SinchanLocaleOption("ta-IN", "தமிழ்")
        )
    }
}
