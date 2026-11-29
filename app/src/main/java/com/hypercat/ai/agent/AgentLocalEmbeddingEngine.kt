package com.hypercat.ai.agent

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder
import org.json.JSONArray
import java.io.File
import java.util.Optional

/**
 * Fully on-device MediaPipe TextEmbedder. A compatible multilingual .task/.tflite model
 * is imported by the user; the model is validated with a real inference before activation.
 */
class AgentLocalEmbeddingEngine(context: Context) {
    private val app = context.applicationContext
    private val modelFile = File(app.filesDir, "agent_multilingual_embedding.task")
    @Volatile private var embedder: TextEmbedder? = null

    fun isReady(): Boolean = modelFile.isFile && modelFile.length() > MIN_MODEL_BYTES
    fun modelRevision(): Long = modelFile.lastModified() xor modelFile.length()

    @Synchronized
    fun installModel(uri: Uri): String {
        val temporary = File(app.cacheDir, "embedding-model-${System.currentTimeMillis()}.tmp")
        try {
            app.contentResolver.openInputStream(uri)?.use { input ->
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_MODEL_BYTES) { "Embedding 模型超过 300 MB，已停止导入" }
                        output.write(buffer, 0, count)
                    }
                }
            } ?: error("无法读取所选模型文件")
            require(temporary.length() in (MIN_MODEL_BYTES + 1)..MAX_MODEL_BYTES) {
                "模型文件大小异常；请选择带有 MediaPipe TextEmbedder 元数据的 .task 或 .tflite 模型"
            }
            val candidate = TextEmbedder.createFromFile(app, temporary)
            try {
                val vector = candidate.embed("HyperCat AI 本地语义检索模型验证").embeddingResult().embeddings().firstOrNull()?.floatEmbedding()
                require(vector != null && vector.size >= 64 && vector.all { it.isFinite() }) {
                    "模型未输出有效向量，请确认它是兼容的文本 Embedding 模型"
                }
            } finally { candidate.close() }

            embedder?.close()
            embedder = null
            if (modelFile.exists()) modelFile.delete()
            check(temporary.renameTo(modelFile)) { "模型验证通过，但无法保存到应用私有目录" }
            return "本地 Embedding 模型已启用（${modelFile.length() / (1024 * 1024)} MB，${modelFile.name}）"
        } finally {
            runCatching { temporary.delete() }
        }
    }

    @Synchronized
    fun vector(text: String, isQuery: Boolean = true, title: String? = null): FloatArray? {
        if (!isReady() || text.isBlank()) return null
        return runCatching {
            val active = embedder ?: TextEmbedder.createFromFile(app, modelFile).also { embedder = it }
            val format = TextEmbedder.TextFormatContext.create(
                if (isQuery) TextEmbedder.EmbeddingType.RETRIEVAL_QUERY else TextEmbedder.EmbeddingType.RETRIEVAL_DOCUMENT,
                if (!isQuery && !title.isNullOrBlank()) Optional.of(title) else Optional.empty(),
                if (isQuery) TextEmbedder.TextRole.QUERY else TextEmbedder.TextRole.DOCUMENT
            )
            active.embed(text.take(8_000), format).embeddingResult().embeddings().firstOrNull()
                ?.floatEmbedding()?.takeIf { it.isNotEmpty() && it.all { value -> value.isFinite() } }
        }.getOrNull()
    }

    fun status(): String = if (isReady()) {
        "本地 Embedding 已启用 · ${modelFile.length() / (1024 * 1024)} MB"
    } else {
        "尚未安装多语言 Embedding 模型；当前使用关键词与 n-gram 备用检索"
    }

    fun removeModel(): Boolean {
        synchronized(this) {
            embedder?.close()
            embedder = null
            return !modelFile.exists() || modelFile.delete()
        }
    }

    companion object {
        private const val MIN_MODEL_BYTES = 1_000_000L
        private const val MAX_MODEL_BYTES = 300L * 1024L * 1024L
    }
}
