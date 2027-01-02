package com.example.core

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

/**
 * Optional on-device Text-to-Speech controller for Sinchan Business Intelligence.
 * Uses Android's local TextToSpeech engine only — zero cloud API calls and zero audio recording.
 * Gracefully degrades when a device or emulator has no TTS engine installed.
 */
class SinchanTtsController(context: Context) {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var initialized = false

    private val _isAvailable = MutableStateFlow(false)
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        runCatching {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    initialized = true
                    _isAvailable.value = true
                    _statusMessage.value = null
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                        }

                        override fun onDone(utteranceId: String?) {
                            _isSpeaking.value = false
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _isSpeaking.value = false
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            _isSpeaking.value = false
                        }
                    })
                } else {
                    initialized = false
                    _isAvailable.value = false
                    _statusMessage.value = "On-device voice readout unavailable on this device."
                }
            }
        }.onFailure {
            initialized = false
            _isAvailable.value = false
            _statusMessage.value = "On-device voice readout unavailable on this device."
        }
    }

    fun speak(text: String, localeTag: String = "en-IN"): Boolean {
        val clean = text.trim()
        val engine = tts
        if (!initialized || engine == null || clean.isBlank()) {
            _statusMessage.value = if (!_isAvailable.value) {
                "On-device voice readout unavailable. Reading text summary instead."
            } else null
            return false
        }
        return runCatching {
            val locale = Locale.forLanguageTag(localeTag)
            val langResult = engine.setLanguage(locale)
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.ENGLISH)
            }
            val utteranceId = "sinchan_bi_${UUID.randomUUID().toString().take(8)}"
            val res = engine.speak(clean.take(500), TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (res == TextToSpeech.SUCCESS) {
                _isSpeaking.value = true
                _statusMessage.value = null
                true
            } else {
                _isSpeaking.value = false
                false
            }
        }.getOrElse {
            _isSpeaking.value = false
            _statusMessage.value = "Could not start voice readout."
            false
        }
    }

    fun stop() {
        runCatching { tts?.stop() }
        _isSpeaking.value = false
    }

    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        initialized = false
        _isAvailable.value = false
    }
}
