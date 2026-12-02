package com.jarvis.assistant.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.jarvis.assistant.ai.ModelCatalogManager
import com.jarvis.core.domain.model.SttEngineType
import com.jarvis.core.domain.model.SupportedLanguage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import kotlin.math.sqrt

data class VoiceUiState(
    val isListening: Boolean = false,
    val wakeWordActive: Boolean = false,
    val wakeWordHeard: Boolean = false,
    val partialTranscript: String = "",
    val finalTranscript: String = "",
    val waveformSamples: List<Float> = List(28) { 0.08f },
    val activeEngineLabel: String = "Offline (Vosk)",
    val isOfflineEngine: Boolean = true,
    val bluetoothMicActive: Boolean = false,
    val vadSpeechDetected: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Natural Voice-First Pipeline supporting:
 * 1. Offline Vosk streaming STT + customizable Wake Word detection ("Jarvis") + AudioRecord VAD & live waveform
 * 2. Optional Android system SpeechRecognizer (clearly tagged as potentially requiring internet)
 * 3. Bluetooth SCO microphone routing where available
 * 4. Push-to-talk, optional continuous listening, and instant barge-in interruption
 */
class VoicePipelineManager(
    private val context: Context,
    private val modelCatalog: ModelCatalogManager,
    private val ttsEngine: JarvisTtsEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow(VoiceUiState())
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private var voskModel: Model? = null
    private var loadedVoskPath: String? = null
    private var audioJob: Job? = null
    private var systemRecognizer: SpeechRecognizer? = null

    fun loadVoskModel(modelDir: File): Result<String> {
        return runCatching {
            require(modelDir.exists() && modelDir.isDirectory) { "Vosk model directory not found: ${modelDir.path}" }
            if (loadedVoskPath == modelDir.absolutePath && voskModel != null) {
                return Result.success("Vosk model already loaded")
            }
            voskModel?.close()
            voskModel = Model(modelDir.absolutePath)
            loadedVoskPath = modelDir.absolutePath
            "Loaded offline Vosk model (${modelDir.name})"
        }
    }

    fun hasMicrophonePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun startListening(
        engineType: SttEngineType,
        language: SupportedLanguage,
        wakeWord: String,
        requireWakeWord: Boolean,
        micSensitivity: Float,
        voskModelPath: String,
        onCommandRecognized: (String) -> Unit
    ) {
        if (!hasMicrophonePermission()) {
            _state.value = _state.value.copy(errorMessage = "Microphone permission is required for voice control.")
            return
        }

        // Barge-in: immediately interrupt TTS if JARVIS was speaking
        if (ttsEngine.isSpeaking.value) {
            ttsEngine.interrupt()
        }

        stopListening()
        enableBluetoothScoIfAvailable()

        if (engineType == SttEngineType.VOSK_OFFLINE) {
            val resolvedDir = modelCatalog.resolveVoskModelDirectory(voskModelPath)
            if (resolvedDir != null) {
                val loadRes = loadVoskModel(resolvedDir)
                if (loadRes.isSuccess) {
                    startVoskStream(wakeWord, requireWakeWord, micSensitivity, onCommandRecognized)
                    return
                }
            }
            // If offline Vosk model is not downloaded yet, inform user clearly and offer fallback only if system recognizer is available
            _state.value = _state.value.copy(
                activeEngineLabel = "Android SpeechRecognizer (Vosk model not installed)",
                isOfflineEngine = false,
                errorMessage = "Offline Vosk model not downloaded yet. Using Android SpeechRecognizer (may require internet). Download 'Vosk Small English' in AI Model Manager for 100% offline STT."
            )
            startAndroidSpeechRecognizer(language, wakeWord, requireWakeWord, onCommandRecognized)
        } else {
            _state.value = _state.value.copy(
                activeEngineLabel = "Android SpeechRecognizer (may require internet)",
                isOfflineEngine = false,
                errorMessage = null
            )
            startAndroidSpeechRecognizer(language, wakeWord, requireWakeWord, onCommandRecognized)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startVoskStream(
        wakeWord: String,
        requireWakeWord: Boolean,
        micSensitivity: Float,
        onCommandRecognized: (String) -> Unit
    ) {
        val model = voskModel ?: return
        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        _state.value = _state.value.copy(
            isListening = true,
            wakeWordActive = requireWakeWord,
            wakeWordHeard = !requireWakeWord,
            activeEngineLabel = "Vosk Offline STT (100% Local)",
            isOfflineEngine = true,
            partialTranscript = "",
            errorMessage = null
        )

        audioJob = scope.launch {
            var recorder: AudioRecord? = null
            var recognizer: Recognizer? = null
            try {
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    _state.value = _state.value.copy(isListening = false, errorMessage = "AudioRecord could not initialize microphone.")
                    return@launch
                }
                recognizer = Recognizer(model, sampleRate.toFloat())
                recorder.startRecording()

                val pcm = ShortArray(2048)
                val byteBuf = ByteArray(pcm.size * 2)
                var awake = !requireWakeWord
                val noiseThreshold = (1.1f - micSensitivity.coerceIn(0.1f, 1.0f)) * 1800f

                while (isActive) {
                    val read = recorder.read(pcm, 0, pcm.size)
                    if (read <= 0) continue

                    // Compute RMS amplitude for VAD & futuristic waveform UI
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = pcm[i].toInt()
                        sumSq += (s * s).toDouble()
                        byteBuf[i * 2] = (s and 0xFF).toByte()
                        byteBuf[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                    }
                    val rms = sqrt(sumSq / read).toFloat()
                    val normalized = (rms / 6500f).coerceIn(0.05f, 1.0f)
                    val isSpeech = rms >= noiseThreshold

                    val nextSamples = _state.value.waveformSamples.drop(1) + normalized
                    _state.value = _state.value.copy(waveformSamples = nextSamples, vadSpeechDetected = isSpeech)

                    if (recognizer.acceptWaveForm(byteBuf, read * 2)) {
                        val text = extractVoskText(recognizer.result, "text")
                        if (text.isNotBlank()) {
                            val processed = evaluateWakeWord(text, wakeWord, awake)
                            if (processed.first) {
                                awake = true
                                val command = processed.second
                                _state.value = _state.value.copy(wakeWordHeard = true, finalTranscript = command, partialTranscript = "")
                                if (command.isNotBlank()) {
                                    withContext(Dispatchers.Main) { onCommandRecognized(command) }
                                    if (requireWakeWord) awake = false
                                }
                            }
                        }
                    } else {
                        val partial = extractVoskText(recognizer.partialResult, "partial")
                        if (partial.isNotBlank()) {
                            if (!awake && partial.contains(wakeWord, ignoreCase = true)) {
                                awake = true
                                ttsEngine.interrupt()
                                _state.value = _state.value.copy(wakeWordHeard = true)
                            }
                            _state.value = _state.value.copy(partialTranscript = partial)
                        }
                    }
                }
            } catch (e: Throwable) {
                if (e !is CancellationException) {
                    _state.value = _state.value.copy(errorMessage = "Voice stream error: ${e.localizedMessage}")
                }
            } finally {
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
                runCatching { recognizer?.close() }
                _state.value = _state.value.copy(isListening = false, vadSpeechDetected = false)
            }
        }
    }

    private fun startAndroidSpeechRecognizer(
        language: SupportedLanguage,
        wakeWord: String,
        requireWakeWord: Boolean,
        onCommandRecognized: (String) -> Unit
    ) {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                _state.value = _state.value.copy(
                    isListening = false,
                    errorMessage = "Android SpeechRecognizer is unavailable on this device. Install an offline Vosk model in AI Model Manager."
                )
                return@post
            }
            systemRecognizer?.destroy()
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            systemRecognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _state.value = _state.value.copy(isListening = true, wakeWordActive = requireWakeWord, partialTranscript = "")
                }

                override fun onBeginningOfSpeech() {
                    _state.value = _state.value.copy(vadSpeechDetected = true)
                }

                override fun onRmsChanged(rmsdB: Float) {
                    val norm = ((rmsdB + 2f) / 14f).coerceIn(0.06f, 1.0f)
                    _state.value = _state.value.copy(waveformSamples = _state.value.waveformSamples.drop(1) + norm)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    _state.value = _state.value.copy(vadSpeechDetected = false)
                }

                override fun onError(error: Int) {
                    _state.value = _state.value.copy(isListening = false, vadSpeechDetected = false)
                }

                override fun onResults(results: Bundle?) {
                    val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                    _state.value = _state.value.copy(isListening = false, vadSpeechDetected = false, partialTranscript = "")
                    if (best.isNotBlank()) {
                        val (triggered, cmd) = evaluateWakeWord(best, wakeWord, !requireWakeWord)
                        if (triggered && cmd.isNotBlank()) {
                            _state.value = _state.value.copy(finalTranscript = cmd, wakeWordHeard = true)
                            onCommandRecognized(cmd)
                        }
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (partial.isNotBlank()) {
                        _state.value = _state.value.copy(partialTranscript = partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.bcp47)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            sr.startListening(intent)
        }
    }

    fun stopListening() {
        audioJob?.cancel()
        audioJob = null
        mainHandler.post {
            runCatching { systemRecognizer?.stopListening() }
            runCatching { systemRecognizer?.cancel() }
            runCatching { systemRecognizer?.destroy() }
            systemRecognizer = null
        }
        disableBluetoothSco()
        _state.value = _state.value.copy(
            isListening = false,
            vadSpeechDetected = false,
            waveformSamples = List(28) { 0.08f }
        )
    }

    fun release() {
        stopListening()
        runCatching { voskModel?.close() }
        voskModel = null
        scope.cancel()
    }

    private fun extractVoskText(rawJson: String?, field: String): String {
        if (rawJson.isNullOrBlank()) return ""
        return runCatching {
            json.parseToJsonElement(rawJson).jsonObject[field]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        }.getOrDefault("")
    }

    private fun evaluateWakeWord(text: String, wakeWord: String, alreadyAwake: Boolean): Pair<Boolean, String> {
        val ww = wakeWord.trim().ifBlank { "jarvis" }
        val idx = text.lowercase().indexOf(ww.lowercase())
        if (idx >= 0) {
            val remainder = text.substring(idx + ww.length).trimStart(',', ' ', ':', '.').trim()
            return true to remainder
        }
        return if (alreadyAwake) true to text.trim() else false to ""
    }

    @Suppress("DEPRECATION")
    private fun enableBluetoothScoIfAvailable() {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (am.isBluetoothScoAvailableOffCall) {
            runCatching {
                am.startBluetoothSco()
                am.isBluetoothScoOn = true
                _state.value = _state.value.copy(bluetoothMicActive = true)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun disableBluetoothSco() {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (_state.value.bluetoothMicActive) {
            runCatching {
                am.isBluetoothScoOn = false
                am.stopBluetoothSco()
            }
            _state.value = _state.value.copy(bluetoothMicActive = false)
        }
    }
}
