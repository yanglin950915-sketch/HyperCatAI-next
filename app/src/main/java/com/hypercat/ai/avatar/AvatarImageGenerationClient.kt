package com.hypercat.ai.avatar

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Uses the currently selected OpenAI-compatible model endpoint for optional image generation. */
object AvatarImageGenerationClient {
    private const val MAX_JSON_RESPONSE_BYTES = 29 * 1024 * 1024
    private const val MAX_ERROR_RESPONSE_BYTES = 64 * 1024

    fun generate(context: Context, prompt: String): ByteArray {
        require(prompt.isNotBlank()) { "请先描述想制作的角色" }
        val prefs = context.getSharedPreferences("hypercat_agent_config", Context.MODE_PRIVATE)
        val configuredEndpoint = prefs.getString("image_generation_endpoint", "").orEmpty().trim()
        val endpoint = configuredEndpoint.ifBlank { prefs.getString("endpoint", "").orEmpty().trim() }.trimEnd('/')
        val apiKey = prefs.getString("api_key", "").orEmpty().trim()
        val model = prefs.getString("image_generation_model", "").orEmpty().ifBlank {
            prefs.getString("model", "").orEmpty()
        }
        require(endpoint.startsWith("https://") || endpoint.startsWith("http://")) { "请先在模型设置中配置有效的在线服务地址" }
        require(model.isNotBlank()) { "请先选择模型，或在高级设置中填写支持图片生成的模型名称" }
        val base = endpoint.removeSuffix("/chat/completions").removeSuffix("/images/generations").trimEnd('/')
        val url = when {
            endpoint.endsWith("/images/generations") -> endpoint
            base.endsWith("/v1") || base.endsWith("/api/v3") -> "$base/images/generations"
            else -> "$base/v1/images/generations"
        }
        val payload = JSONObject()
            .put("model", model)
            .put("prompt", "Create a clean 2D anime Live2D character design, full body, front-facing, neutral pose, plain simple background, clear separated visual parts, no text. Character description: $prompt")
            .put("n", 1)
            .put("size", "1024x1024")
            .put("response_format", "b64_json")
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20_000
            connection.readTimeout = 120_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "application/json")
            if (apiKey.isNotBlank()) connection.setRequestProperty("Authorization", "Bearer $apiKey")
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val bodyLimit = if (code in 200..299) MAX_JSON_RESPONSE_BYTES else MAX_ERROR_RESPONSE_BYTES
            val body = stream?.use { readTextLimited(it, bodyLimit) }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull().orEmpty()
                throw IllegalStateException("图片生成服务暂不可用（HTTP $code）" +
                    detail.takeIf { it.isNotBlank() }?.let { "：" + it.take(400) }.orEmpty() +
                    "。当前模型服务必须支持 /images/generations 接口。")
            }
            val data = JSONObject(body).optJSONArray("data")?.optJSONObject(0)
                ?: throw IllegalStateException("图片生成服务返回内容不完整")
            val encoded = data.optString("b64_json")
            if (encoded.isNotBlank()) {
                require(encoded.length <= (AvatarImageDecoder.MAX_INPUT_BYTES * 4 / 3 + 16)) {
                    "生成图片超过 20 MB"
                }
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                require(bytes.size <= AvatarImageDecoder.MAX_INPUT_BYTES) { "生成图片超过 20 MB" }
                return bytes
            }
            val imageUrl = data.optString("url")
            require(imageUrl.startsWith("https://")) { "图片生成结果必须提供 HTTPS 图片地址" }
            val imageConnection = URL(imageUrl).openConnection() as HttpURLConnection
            try {
                imageConnection.connectTimeout = 15_000
                imageConnection.readTimeout = 60_000
                require(imageConnection.responseCode in 200..299) {
                    "生成图片下载失败（HTTP ${imageConnection.responseCode}）"
                }
                return imageConnection.inputStream.use { AvatarImageDecoder.readLimited(it) }
            } finally {
                imageConnection.disconnect()
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Bounds the HTTP body before converting it to a String, avoiding unbounded readText(). */
    private fun readTextLimited(input: InputStream, maxBytes: Int): String {
        val output = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= maxBytes) { "图片生成服务响应过大，已停止读取以保护手机内存" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray().toString(Charsets.UTF_8)
    }
}
