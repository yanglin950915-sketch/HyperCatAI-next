package com.hypercat.ai.rear

import android.os.Process
import androidx.annotation.Keep
import java.util.concurrent.TimeUnit

/**
 * Shizuku UserService. It deliberately exposes a small read-only diagnostic allow-list,
 * never a general-purpose shell command entry point.
 */
@Keep
class RearShellUserService : IRearShellService.Stub() {
    override fun runDiagnostic(diagnosticId: String): String {
        val command = DIAGNOSTICS[diagnosticId] ?: return "不支持的诊断项目"
        return runCatching {
            val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
            val output = StringBuilder()
            val reader = Thread {
                process.inputStream.bufferedReader().use { stream ->
                    val buffer = CharArray(4096)
                    var kept = 0
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        val appendCount = minOf(count, 48_000 - kept)
                        if (appendCount > 0) {
                            synchronized(output) { output.append(buffer, 0, appendCount) }
                            kept += appendCount
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
            val finished = process.waitFor(12, TimeUnit.SECONDS)
            if (!finished) process.destroyForcibly()
            reader.join(1_500)
            if (!finished) return@runCatching "诊断命令超时"
            synchronized(output) { output.toString() }
        }.getOrElse { "诊断失败：${it.message ?: it.javaClass.simpleName}" }
    }

    override fun destroy() {
        runCatching { Process.killProcess(Process.myPid()) }
    }

    companion object {
        private val DIAGNOSTICS = mapOf(
            "miui_properties" to "getprop ro.miui.ui.version.name; getprop ro.build.version.incremental; getprop ro.product.model; getprop ro.product.device",
            "system_packages" to "pm list packages | grep -Ei 'thememanager|subscreencenter|smart|assistant|mishare'",
            "display_service" to "dumpsys display",
            "theme_manager_storage" to "find /storage/emulated/0/Android/data/com.android.thememanager/files/MIUI -maxdepth 5 -type f 2>/dev/null | head -200"
        )
    }
}
