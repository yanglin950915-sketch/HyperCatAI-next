package com.hypercat.ai.rear

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Runway Dev implementation for the two deliberately separate media stages.
 * API credentials stay in Android Keystore-backed encrypted preferences.
 */
class RunwayApiKeyStore(context: Context) {
    private val preferences by lazy {
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context.applicationContext,
            "smart_partner_provider_secrets",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun get(): String = preferences.getString("runway_api_key", "").orEmpty()
    fun save(value: String) {
        require(value.length <= 512) { "API Key 长度异常" }
        preferences.edit().putString("runway_api_key", value.trim()).apply()
    }
    fun clear() { preferences.edit().remove("runway_api_key").apply() }
}

class RunwayCharacterProvider(
    private val apiKey: () -> String,
    private val workDir: File
) : CharacterImageProvider, CharacterMotionProvider {
    override val providerId: String = "runway-dev"
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .callTimeout(3, TimeUnit.MINUTES)
        .build()
    private val baseUrl = "https://api.dev.runwayml.com/v1"
    private val version = "2024-11-06"

    override suspend fun generate(request: ArtworkGenerationRequest): Result<GeneratedMedia> = runCatching {
        require(request.prompt.isNotBlank() && request.prompt.length <= 1000) { "形象描述需为 1–1000 个字符" }
        val body = JSONObject()
            .put("model", "gen4_image")
            .put("promptText", request.prompt)
            .put("ratio", request.aspectRatio.takeIf { it in IMAGE_RATIOS } ?: "1080:1440")
            .put("outputCount", 1)
        val reference = request.referenceImage ?: error("请先导入或选择一张参考图片")
        body.put("referenceImages", JSONArray().put(
            JSONObject().put("uri", imageDataUri(reference)).put("tag", "PartnerRef")
        ))
        body.put("promptText", "@PartnerRef " + request.prompt)
        val taskId = createTask("/text_to_image", body)
        val outputUrl = awaitOutput(taskId)
        val target = downloadOutput(outputUrl, "partner-image", 20L * 1024L * 1024L)
        GeneratedMedia(target, "image/png", providerId, "gen4_image", taskId)
    }

    override suspend fun animate(request: MotionGenerationRequest): Result<GeneratedMedia> = runCatching {
        require(request.prompt.isNotBlank() && request.prompt.length <= 1000) { "动作描述需为 1–1000 个字符" }
        require(request.durationSeconds in setOf(5, 10)) { "当前图生视频接口支持 5 或 10 秒" }
        val body = JSONObject()
            .put("model", "gen4_turbo")
            .put("promptText", request.prompt)
            .put("promptImage", imageDataUri(request.sourceImage))
            .put("duration", request.durationSeconds)
            .put("ratio", request.aspectRatio.takeIf { it in VIDEO_RATIOS } ?: "720:1280")
        val taskId = createTask("/image_to_video", body)
        val outputUrl = awaitOutput(taskId)
        val target = downloadOutput(outputUrl, "partner-motion", 80L * 1024L * 1024L)
        GeneratedMedia(target, "video/mp4", providerId, "gen4_turbo", taskId)
    }

    private suspend fun createTask(path: String, body: JSONObject): String = withContext(Dispatchers.IO) {
        val response = execute(
            Request.Builder().url(baseUrl + path).post(body.toString().toRequestBody(JSON))
                .header("Authorization", "Bearer " + requireApiKey())
                .header("X-Runway-Version", version).build()
        )
        val json = JSONObject(response)
        json.optString("id").takeIf { it.isNotBlank() } ?: error("服务端未返回任务 ID")
    }

    private suspend fun awaitOutput(taskId: String): String {
        repeat(120) {
            coroutineContext.ensureActive()
            val response = withContext(Dispatchers.IO) {
                execute(
                    Request.Builder().url("$baseUrl/tasks/$taskId")
                        .header("Authorization", "Bearer " + requireApiKey())
                        .header("X-Runway-Version", version).get().build()
                )
            }
            val json = JSONObject(response)
            when (json.optString("status").uppercase()) {
                "SUCCEEDED" -> {
                    val output = json.optJSONArray("output")
                    val url = output?.optString(0).orEmpty()
                    require(url.startsWith("https://")) { "生成任务完成，但没有有效的结果地址" }
                    return url
                }
                "FAILED", "CANCELED" -> error(json.optJSONObject("failure")?.optString("message")
                    ?.takeIf { it.isNotBlank() } ?: "生成任务失败（${json.optString("status")}）")
            }
            delay(5_000)
        }
        error("生成任务超时，请稍后在服务商控制台检查任务状态")
    }

    private suspend fun downloadOutput(url: String, prefix: String, limit: Long): File = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("下载生成结果失败：HTTP ${response.code}")
            val body = response.body ?: error("生成结果为空")
            val length = body.contentLength()
            if (length > limit) error("生成结果超过应用保存上限")
            workDir.mkdirs()
            val target = File(workDir, "$prefix-${System.currentTimeMillis()}.${if (prefix.contains("motion")) "mp4" else "png"}")
            var total = 0L
            try {
                body.byteStream().use { input ->
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= limit) { "生成结果超过应用保存上限" }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                require(total > 0L) { "生成结果为空" }
                target
            } catch (error: Throwable) {
                target.delete()
                throw error
            }
        }
    }

    private fun imageDataUri(file: File): String {
        require(file.isFile && file.length() in 1L..20L * 1024L * 1024L) { "参考图片不存在或超过 20 MiB" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "无法解析参考图片" }
        var sample = 1
        while (bounds.outWidth / sample > 1280 || bounds.outHeight / sample > 1280) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: error("参考图片读取失败")
        try {
            val bytes = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)
            var encoded = bytes.toByteArray()
            if (encoded.size > 3_700_000) {
                bytes.reset()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, bytes)
                encoded = bytes.toByteArray()
            }
            require(encoded.size <= 3_700_000) { "参考图压缩后仍超过服务商 5 MB 输入限制，请换用更小的图片" }
            val mime = if (encoded.isNotEmpty() && encoded[0] == 0x89.toByte()) "image/png" else "image/jpeg"
            return "data:$mime;base64," + Base64.encodeToString(encoded, Base64.NO_WRAP)
        } finally {
            bitmap.recycle()
        }
    }

    private fun requireApiKey(): String = apiKey().trim().also {
        require(it.isNotBlank()) { "请先在智能伙伴创作设置中填写 Runway API Key" }
    }

    private fun execute(request: Request): String {
        client.newCall(request).execute().use { response ->
            val payload = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching { JSONObject(payload).optString("error") }.getOrNull().orEmpty()
                error("Runway 请求失败：HTTP ${response.code}${detail.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}")
            }
            return payload
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val IMAGE_RATIOS = setOf("1024:1024", "1080:1080", "1168:880", "1360:768",
            "1440:1080", "1080:1440", "1808:768", "1920:1080", "1080:1920",
            "2112:912", "1280:720", "720:1280", "720:720", "960:720", "720:960", "1680:720")
        private val VIDEO_RATIOS = setOf("1280:720", "720:1280", "960:960", "1920:1080", "1080:1920", "1440:1440")
    }
}
