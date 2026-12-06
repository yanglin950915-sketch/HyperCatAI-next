package com.hypercat.ai.audio

import com.hypercat.ai.llm.ModelHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject

/**
 * Server-sent-events transport for OpenAI-compatible /chat/completions APIs.
 * Uses the shared OkHttp connection pool and cancels the socket with its coroutine.
 */
object OpenAiCompatibleStreamClient {
    suspend fun stream(
        endpoint: String,
        apiKey: String,
        payload: JSONObject,
        onDelta: suspend (String) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val coroutineContext = currentCoroutineContext()
        val base = endpoint.trim().trimEnd('/')
        require(base.isNotBlank()) { "模型 API 地址不能为空" }
        val apiUrl = when {
            base.endsWith("/chat/completions") -> base
            base.endsWith("/v1") -> "$base/chat/completions"
            else -> "$base/v1/chat/completions"
        }
        val requestPayload = JSONObject(payload.toString()).put("stream", true)
        val requestBuilder = Request.Builder()
            .url(apiUrl)
            .post(requestPayload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
        if (apiKey.isNotBlank()) requestBuilder.header("Authorization", "Bearer $apiKey")
        val call = ModelHttpClient.streamingClient.newCall(requestBuilder.build())
        val cancellationHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) call.cancel()
        }
        val complete = StringBuilder()
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val detail = response.body?.string().orEmpty()
                    val message = runCatching { JSONObject(detail).optJSONObject("error")?.optString("message") }.getOrNull()
                    throw IllegalStateException("流式模型请求失败（HTTP ${response.code}）" +
                        (message?.takeIf { it.isNotBlank() }?.let { "：$it" } ?: ""))
                }
                val body = response.body ?: throw IllegalStateException("流式模型返回了空响应")
                body.byteStream().bufferedReader(Charsets.UTF_8).use { reader ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val line = reader.readLine() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data.isEmpty()) continue
                        if (data == "[DONE]") break
                        val event = try {
                            JSONObject(data)
                        } catch (_: Exception) {
                            // Ignore non-JSON SSE comments and keepalives.
                            continue
                        }
                        val error = event.optJSONObject("error")
                        if (error != null) throw IllegalStateException(error.optString("message", "模型流式响应出错"))
                        val delta = event.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")
                        val content = when (val value = delta?.opt("content")) {
                            is String -> value
                            is org.json.JSONArray -> (0 until value.length()).mapNotNull { idx ->
                                value.optJSONObject(idx)?.optString("text")?.takeIf { it.isNotBlank() }
                            }.joinToString("")
                            else -> ""
                        }
                        if (content.isNotEmpty()) {
                            complete.append(content)
                            onDelta(content)
                        }
                    }
                }
            }
            complete.toString()
        } finally {
            cancellationHandle?.dispose()
        }
    }
}
