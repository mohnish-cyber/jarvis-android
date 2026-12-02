package com.jarvis.assistant.ai

import android.content.Context
import android.net.Uri
import com.jarvis.core.domain.model.LocalModelSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

data class ModelDownloadProgress(
    val modelId: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val statusText: String,
    val isDownloading: Boolean = true,
    val error: String? = null
) {
    val fraction: Float get() = if (totalBytes > 0) (bytesDownloaded.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

/**
 * Manages downloadable open-source local LLMs (Gemma, Qwen, SmolLM, Llama) and
 * offline Vosk speech recognition models with pre-download RAM/storage checks.
 */
class ModelCatalogManager(
    private val context: Context,
    private val client: OkHttpClient
) {
    private val modelsDir: File by lazy {
        File(context.filesDir, "jarvis_models").apply { mkdirs() }
    }
    private val voskDir: File by lazy {
        File(context.filesDir, "vosk_models").apply { mkdirs() }
    }

    private val _downloads = MutableStateFlow<Map<String, ModelDownloadProgress>>(emptyMap())
    val downloads: StateFlow<Map<String, ModelDownloadProgress>> = _downloads.asStateFlow()

    val catalog: List<LocalModelSpec> = listOf(
        // Offline Speech Recognition (Vosk — tiny, runs even on 3 GB RAM devices!)
        LocalModelSpec(
            id = "vosk-en-small",
            name = "Vosk Small English STT (0.15)",
            family = "Vosk Offline STT",
            format = "vosk-zip",
            downloadUrl = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip",
            sizeMb = 40,
            estimatedRamMb = 120,
            requires64Bit = false,
            languageTags = listOf("en"),
            license = "Apache-2.0",
            description = "Ultra-lightweight offline English speech & wake-word recognition suitable for 3-4 GB RAM devices.",
            isSpeechModel = true
        ),
        LocalModelSpec(
            id = "vosk-hi-small",
            name = "Vosk Small Hindi/Marathi STT (0.22)",
            family = "Vosk Offline STT",
            format = "vosk-zip",
            downloadUrl = "https://alphacephei.com/vosk/models/vosk-model-small-hi-0.22.zip",
            sizeMb = 42,
            estimatedRamMb = 130,
            requires64Bit = false,
            languageTags = listOf("hi", "mr"),
            license = "Apache-2.0",
            description = "Compact offline Hindi / Devanagari speech recognition model.",
            isSpeechModel = true
        ),
        // Small Quantized Local LLMs
        LocalModelSpec(
            id = "gemma3-1b-int4",
            name = "Gemma 3 1B Instruct (INT4 MediaPipe)",
            family = "Gemma",
            format = "mediapipe-task",
            downloadUrl = "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/gemma3-1b-it-int4.task",
            sizeMb = 555,
            estimatedRamMb = 1600,
            requires64Bit = true,
            languageTags = listOf("en", "hi", "mr"),
            license = "Gemma Terms of Use",
            description = "Fast 1B quantized on-device model for MediaPipe Tasks GenAI. Best fit for 4-6 GB RAM devices."
        ),
        LocalModelSpec(
            id = "qwen2.5-1.5b-task",
            name = "Qwen 2.5 1.5B Instruct (INT8 MediaPipe)",
            family = "Qwen",
            format = "mediapipe-task",
            downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
            sizeMb = 1600,
            estimatedRamMb = 2800,
            requires64Bit = true,
            languageTags = listOf("en", "hi", "mr"),
            license = "Apache-2.0",
            description = "Strong multilingual reasoning & instruction following for 6+ GB RAM devices."
        ),
        LocalModelSpec(
            id = "smollm2-1.7b-gguf",
            name = "SmolLM2 1.7B Instruct (Q4_K_M GGUF)",
            family = "SmolLM",
            format = "gguf",
            downloadUrl = "https://huggingface.co/bartowski/SmolLM2-1.7B-Instruct-GGUF/resolve/main/SmolLM2-1.7B-Instruct-Q4_K_M.gguf",
            sizeMb = 1050,
            estimatedRamMb = 2200,
            requires64Bit = true,
            languageTags = listOf("en"),
            license = "Apache-2.0",
            description = "Compact Apache-2.0 GGUF model for local llama.cpp / remote Ollama bridge."
        ),
        LocalModelSpec(
            id = "llama3.2-1b-task",
            name = "Llama 3.2 1B Instruct (MediaPipe .task)",
            family = "Llama",
            format = "mediapipe-task",
            downloadUrl = "https://huggingface.co/litert-community/Llama-3.2-1B-Instruct/resolve/main/Llama-3.2-1B-Instruct_multi-prefill-seq_q8_ekv1280.task",
            sizeMb = 1280,
            estimatedRamMb = 2400,
            requires64Bit = true,
            languageTags = listOf("en", "hi"),
            license = "Llama 3.2 Community License",
            description = "Lightweight Llama 3.2 1B quantized for mobile CPUs/GPUs."
        )
    )

    fun getInstalledModelFile(spec: LocalModelSpec): File? {
        return if (spec.isSpeechModel) {
            val dir = File(voskDir, spec.id)
            if (dir.exists() && dir.isDirectory && (dir.listFiles()?.isNotEmpty() == true)) dir else null
        } else {
            val ext = if (spec.format == "gguf") ".gguf" else ".task"
            val file = File(modelsDir, "${spec.id}$ext")
            if (file.exists() && file.length() > 1024) file else null
        }
    }

    fun listImportedLocalFiles(): List<File> =
        modelsDir.listFiles()?.filter { it.isFile && it.length() > 1024 }?.sortedBy { it.name } ?: emptyList()

    suspend fun downloadModel(spec: LocalModelSpec): Result<File> = withContext(Dispatchers.IO) {
        updateProgress(spec.id, ModelDownloadProgress(spec.id, 0, spec.sizeMb * 1024 * 1024, "Connecting..."))
        runCatching {
            val req = Request.Builder().url(spec.downloadUrl).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Download failed (HTTP ${resp.code}). Some models may require manual import via SAF or accepting license terms on Hugging Face.")
                }
                val body = resp.body ?: error("Empty download response")
                val total = body.contentLength().takeIf { it > 0 } ?: (spec.sizeMb * 1024L * 1024L)
                val targetFile = if (spec.isSpeechModel) {
                    File(voskDir, "${spec.id}.zip")
                } else {
                    val ext = if (spec.format == "gguf") ".gguf" else ".task"
                    File(modelsDir, "${spec.id}$ext")
                }
                val tmp = File(targetFile.parentFile, "${targetFile.name}.part")
                var downloaded = 0L
                body.byteStream().use { input ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var read: Int
                        var lastEmit = 0L
                        while (input.read(buf).also { read = it } != -1) {
                            out.write(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit > 250) {
                                lastEmit = now
                                updateProgress(spec.id, ModelDownloadProgress(spec.id, downloaded, total, "Downloading ${downloaded / (1024 * 1024)} / ${total / (1024 * 1024)} MB"))
                            }
                        }
                    }
                }
                tmp.renameTo(targetFile)

                val finalOutput = if (spec.isSpeechModel) {
                    updateProgress(spec.id, ModelDownloadProgress(spec.id, total, total, "Extracting Vosk model..."))
                    val extractDir = File(voskDir, spec.id).apply { deleteRecursively(); mkdirs() }
                    extractZipSafe(targetFile, extractDir)
                    targetFile.delete()
                    resolveVoskRoot(extractDir)
                } else {
                    targetFile
                }

                updateProgress(spec.id, ModelDownloadProgress(spec.id, total, total, "Installed", isDownloading = false))
                finalOutput
            }
        }.onFailure { err ->
            updateProgress(spec.id, ModelDownloadProgress(spec.id, 0, 1, "Failed", isDownloading = false, error = err.localizedMessage))
        }
    }

    suspend fun importModelFromUri(uri: Uri, displayName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "imported_model.task" }
            val dest = File(modelsDir, safeName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { out -> input.copyTo(out, bufferSize = 64 * 1024) }
            } ?: error("Cannot read selected file URI")
            dest
        }
    }

    fun deleteModel(spec: LocalModelSpec): Boolean {
        return if (spec.isSpeechModel) {
            File(voskDir, spec.id).deleteRecursively()
        } else {
            val ext = if (spec.format == "gguf") ".gguf" else ".task"
            File(modelsDir, "${spec.id}$ext").delete()
        }
    }

    fun resolveVoskModelDirectory(modelIdOrPath: String): File? {
        val direct = File(modelIdOrPath)
        if (direct.exists() && direct.isDirectory) return resolveVoskRoot(direct)
        val byId = File(voskDir, modelIdOrPath)
        if (byId.exists() && byId.isDirectory) return resolveVoskRoot(byId)
        val anyInstalled = voskDir.listFiles()?.firstOrNull { it.isDirectory }
        return anyInstalled?.let { resolveVoskRoot(it) }
    }

    private fun resolveVoskRoot(dir: File): File {
        val children = dir.listFiles()?.filter { it.isDirectory }.orEmpty()
        return if (children.size == 1 && File(children.first(), "conf").exists()) children.first() else dir
    }

    private fun extractZipSafe(zipFile: File, destDir: File) {
        val destCanonical = destDir.canonicalPath
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                require(outFile.canonicalPath.startsWith(destCanonical)) { "Blocked zip path traversal entry" }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { out -> zis.copyTo(out) }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    private fun updateProgress(id: String, progress: ModelDownloadProgress) {
        _downloads.value = _downloads.value.toMutableMap().apply { put(id, progress) }
    }
}
