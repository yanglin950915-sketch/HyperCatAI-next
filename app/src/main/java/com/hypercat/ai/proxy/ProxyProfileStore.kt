package com.hypercat.ai.proxy

import android.content.Context
import android.net.Uri
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Stores the active Clash/Mihomo YAML in the app-private directory.
 * Subscription URLs are configuration metadata; credentials embedded in the URL
 * are never written to logs.
 */
object ProxyProfileStore {
    private const val PREFS = "hypercat_proxy_config"
    private const val KEY_SUBSCRIPTION = "subscription_url"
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

    fun hasProfile(context: Context): Boolean = profileFile(context).isFile &&
        profileFile(context).length() in 1..MAX_PROFILE_BYTES

    fun importDocument(context: Context, uri: Uri): File {
        val target = profileFile(context)
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "config.yaml.importing")
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "无法读取所选配置文件" }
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
        validateYamlShape(temp)
        if (target.exists()) target.delete()
        check(temp.renameTo(target)) { "保存配置文件失败" }
        return target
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
            .header("User-Agent", "HyperCatAI/0.9")
            .get().build()
        val target = profileFile(context)
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "config.yaml.importing")
        client.newCall(request).execute().use { response ->
            val body = response.body ?: error("订阅服务返回空内容")
            if (!response.isSuccessful) error("订阅更新失败：HTTP ${response.code}")
            val declared = body.contentLength()
            require(declared <= MAX_PROFILE_BYTES) { "订阅配置超过 10 MiB 限制" }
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
        validateYamlShape(temp)
        if (target.exists()) target.delete()
        check(temp.renameTo(target)) { "保存订阅配置失败" }
        saveSubscriptionUrl(context, url)
        return target
    }

    private fun validateYamlShape(file: File) {
        require(file.isFile && file.length() in 1..MAX_PROFILE_BYTES) { "配置文件为空或大小异常" }
        val head = file.inputStream().buffered().use { input ->
            val bytes = ByteArray(4096)
            val count = input.read(bytes)
            if (count <= 0) "" else bytes.copyOf(count).toString(Charsets.UTF_8)
        }.removePrefix("\uFEFF").trimStart()
        require(!head.startsWith("<!DOCTYPE", true) && !head.startsWith("<html", true)) {
            "下载到的不是 Clash YAML，可能是订阅登录页或错误页面"
        }
        require(head.contains("proxies:") || head.contains("proxy-groups:") || head.contains("mixed-port:") ||
            head.contains("port:") || head.contains("socks-port:")) {
            "文件看起来不是有效的 Clash/Mihomo 配置"
        }
    }
}
