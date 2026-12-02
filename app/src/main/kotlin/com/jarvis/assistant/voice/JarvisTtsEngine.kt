package com.jarvis.assistant.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.jarvis.core.domain.model.SupportedLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

/**
 * Offline-capable Android TextToSpeech engine supporting English, Hindi, Marathi,
 * and Hinglish, with configurable speed/pitch and instant barge-in interruption.
 */
class JarvisTtsEngine(context: Context) {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var initialized = false

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private var onSpeechFinishedCallback: (() -> Unit)? = null

    init {
        runCatching {
            tts = TextToSpeech(appContext) { status ->
                initialized = (status == TextToSpeech.SUCCESS)
                _isReady.value = initialized
                if (initialized) {
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                        }

                        override fun onDone(utteranceId: String?) {
                            _isSpeaking.value = false
                            onSpeechFinishedCallback?.invoke()
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _isSpeaking.value = false
                        }

                        override fun onStop(utteranceId: String?, interrupted: Boolean) {
                            _isSpeaking.value = false
                        }
                    })
                }
            }
        }
    }

    fun speak(
        text: String,
        language: SupportedLanguage = SupportedLanguage.ENGLISH,
        speechRate: Float = 1.0f,
        pitch: Float = 1.0f,
        onFinished: (() -> Unit)? = null
    ) {
        val engine = tts ?: return
        if (!initialized || text.isBlank()) return

        onSpeechFinishedCallback = onFinished
        val locale = when (language) {
            SupportedLanguage.HINDI -> Locale("hi", "IN")
            SupportedLanguage.MARATHI -> Locale("mr", "IN")
            SupportedLanguage.HINGLISH -> Locale("en", "IN")
            else -> Locale.US
        }
        val langResult = engine.setLanguage(locale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.US)
        }
        engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
        engine.setPitch(pitch.coerceIn(0.5f, 2.0f))

        val sanitized = com.jarvis.core.domain.ai.FriendlyErrorFormatter.sanitizeForSpeech(text)
        val clean = if (sanitized.length <= 2400) {
            sanitized
        } else {
            val cut = sanitized.take(2400)
            cut.substringBeforeLast('.', cut)
        }
        if (clean.isBlank()) return

        val utteranceId = UUID.randomUUID().toString()
        val params = Bundle()
        _isSpeaking.value = true
        engine.speak(clean, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
    }

    /** Instant barge-in interruption while JARVIS is speaking */
    fun interrupt() {
        runCatching { tts?.stop() }
        _isSpeaking.value = false
    }

    fun shutdown() {
        interrupt()
        runCatching { tts?.shutdown() }
        tts = null
        initialized = false
        _isReady.value = false
    }
}
