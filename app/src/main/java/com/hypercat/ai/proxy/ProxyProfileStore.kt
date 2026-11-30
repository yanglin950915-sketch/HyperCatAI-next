package com.hypercat.ai.proxy

import android.content.Context
import android.net.Uri
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Date
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Stores the active Clash/Mihomo YAML in the app-private directory.
 * Subscription URLs are configuration metadata; credentials embedded in the URL
 * are never written to logs.
 */
data class SubscriptionUsage(
    val uploadBytes: Long,
    val downloadBytes: Long,
    val totalBytes: Long,
    val expireEpochSeconds: Long
) {
    val usedBytes: Long get() = (uploadBytes + downloadBytes).coerceAtLeast(0L)
    val remainingBytes: Long get() = (totalBytes - usedBytes).coerceAtLeast(0L)
}

object ProxyProfileStore {
    private const val PREFS = "hypercat_proxy_config"
    private const val KEY_SUBSCRIPTION = "subscription_url"
    private const val KEY_SUBSCRIPTION_USERINFO = "subscription_userinfo"
    private const val MAX_PROFILE_BYTES = 10L * 1024L * 1024L

    fun profileFile(context: Context): File =
        File(File(context.filesDir, "mihomo"), "config.yaml")

    fun subscriptionUrl(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SUBSCRIPTION, "").orEmpty()

    fun saveSubscriptionUrl(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SUBSCRIPTION, value.trim()).apply()
    }

    fun subscriptionUsage(context: Context): SubscriptionUsage? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SUBSCRIPTION_USERINFO, null) ?: return null
        val values = Regex("([a-zA-Z]+)\\s*=\\s*(\\d+)")
            .findAll(raw)
            .associate { it.groupValues[1].lowercase() to (it.groupValues[2].toLongOrNull() ?: 0L) }
        val total = values["total"] ?: 0L
        val upload = values["upload"] ?: 0L
        val download = values["download"] ?: 0L
        val expire = values["expire"] ?: 0L
        if (total <= 0L && expire <= 0L && upload <= 0L && download <= 0L) return null
        return SubscriptionUsage(upload, download, total, expire)
    }

    private fun saveSubscriptionUserInfo(context: Context, value: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SUBSCRIPTION_USERINFO, value?.takeIf { it.isNotBlank() })
            .apply()
    }

    fun hasProfile(context: Context): Boolean = profileFile(context).isFile &&
        profileFile(context).length() in 1..MAX_PROFILE_BYTES

    fun importDocument(context: Context, uri: Uri): File {
        val target = profileFile(context)
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "config.yaml.importing")
        try {
            context.contentResolver.openInputStream(uri).use { inputStream ->
                val input = requireNotNull(inputStream) { "无法读取所选配置文件" }
                temp.outputStream().buffered().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_PROFILE_BYTES) { "配置文件超过 10 MiB 限制" }
                        output.write(buffer, 0, count)
                    }
                }
            }
            normalizeAndValidateYaml(temp)
            android.system.Os.rename(temp.absolutePath, target.absolutePath)
            saveSubscriptionUserInfo(context, null)
            return target
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    fun updateSubscription(context: Context, rawUrl: String): File {
        val url = rawUrl.trim()
        require(url.startsWith("https://", ignoreCase = true)) {
            "订阅地址必须使用 HTTPS，避免明文传输订阅凭据"
        }
        require(url.length <= 4096) { "订阅地址过长" }
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
        val request = Request.Builder().url(url)
            .header("User-Agent", "clash.meta")
            .get().build()
        val target = profileFile(context)
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "config.yaml.importing")
        var subscriptionUserInfo: String? = null
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body ?: error("订阅服务返回空内容")
                if (!response.isSuccessful) error("订阅更新失败：HTTP ${response.code}")
                subscriptionUserInfo = response.header("subscription-userinfo")
                require(response.request.url.isHttps) { "订阅重定向降级为 HTTP，已拒绝保存" }
                val declared = body.contentLength()
                require(declared == -1L || declared <= MAX_PROFILE_BYTES) {
                    "订阅配置超过 10 MiB 限制"
                }
                body.byteStream().use { input ->
                    temp.outputStream().buffered().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= MAX_PROFILE_BYTES) { "订阅配置超过 10 MiB 限制" }
                            output.write(buffer, 0, count)
                        }
                    }
                }
            }
            normalizeAndValidateYaml(temp)
            android.system.Os.rename(temp.absolutePath, target.absolutePath)
            saveSubscriptionUrl(context, url)
            saveSubscriptionUserInfo(context, subscriptionUserInfo)
            return target
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    /**
     * Some providers return a Base64-wrapped Clash YAML rather than plain YAML.
     * Decode that form before storing it. Plain proxy-URI subscriptions are
     * deliberately reported separately because they need conversion to Clash YAML.
     */
    private fun normalizeAndValidateYaml(file: File) {
        require(file.isFile && file.length() in 1..MAX_PROFILE_BYTES) {
            "配置文件为空或大小异常"
        }
        val original = file.readText(Charsets.UTF_8).removePrefix("\uFEFF").trim()
        if (looksLikeClashYaml(original)) return

        require(!original.startsWith("<!DOCTYPE", true) && !original.startsWith("<html", true)) {
            "下载到的不是 Clash YAML，可能是订阅登录页或错误页面"
        }

        val compact = original.filterNot { it.isWhitespace() }
        val decoded = decodeBase64(compact)
        if (decoded != null) {
            val decodedText = decoded.toString(Charsets.UTF_8)
                .removePrefix("\uFEFF").trim()
            if (looksLikeClashYaml(decodedText)) {
                require(decoded.size.toLong() <= MAX_PROFILE_BYTES) {
                    "解码后的订阅配置超过 10 MiB 限制"
                }
                file.writeText(decodedText + "\n", Charsets.UTF_8)
                return
            }
            if (looksLikeProxyUriList(decodedText)) {
                error(
                    "订阅返回的是 Base64 节点链接，不是 Clash YAML。请在机场订阅设置中选择「Clash」「Clash.Meta」或「Mihomo」格式后复制订阅地址。"
                )
            }
        }

        if (looksLikeProxyUriList(original)) {
            error(
                "订阅返回的是 VMess/VLESS/SS 等节点链接，不是 Clash YAML。请在机场订阅设置中切换为「Clash」「Clash.Meta」或「Mihomo」格式。"
            )
        }
        error(
            "订阅内容不是可识别的 Clash/Mihomo YAML，也不是 Base64 编码的 Clash YAML。请确认复制的是 Clash/Mihomo 订阅地址，而不是通用订阅或网页地址。"
        )
    }

    private fun looksLikeClashYaml(content: String): Boolean {
        if (content.isBlank()) return false
        val rootKey = Regex(
            pattern = "(?im)^(proxies|proxy-groups|proxy-providers|mixed-port|port|socks-port|redir-port|tproxy-port|rules)\\s*:"
        )
        return rootKey.containsMatchIn(content)
    }

    private fun looksLikeProxyUriList(content: String): Boolean {
        val lines = content.lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .take(5).toList()
        if (lines.isEmpty()) return false
        val schemes = listOf("vmess://", "vless://", "ss://", "trojan://", "ssr://", "hysteria://", "hysteria2://", "tuic://", "socks://")
        return lines.any { line -> schemes.any { line.startsWith(it, ignoreCase = true) } }
    }

    private fun decodeBase64(value: String): ByteArray? {
        if (value.isBlank() || value.length < 16) return null
        return runCatching { Base64.getDecoder().decode(value) }.getOrNull()
            ?: runCatching { Base64.getUrlDecoder().decode(value) }.getOrNull()
            ?: runCatching { Base64.getMimeDecoder().decode(value) }.getOrNull()
    }
}
