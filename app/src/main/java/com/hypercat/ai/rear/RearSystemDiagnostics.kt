package com.hypercat.ai.rear

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class RearPrivilegeBackend { ROOT, SHIZUKU }

object RearSystemDiagnostics {
    private val commands = mapOf(
        "miui_properties" to "getprop ro.miui.ui.version.name; getprop ro.build.version.incremental; getprop ro.product.model; getprop ro.product.device",
        "system_packages" to "pm list packages | grep -Ei 'thememanager|subscreencenter|smart|assistant|mishare'",
        "display_service" to "dumpsys display",
        "theme_manager_storage" to "find /storage/emulated/0/Android/data/com.android.thememanager/files/MIUI -maxdepth 5 -type f 2>/dev/null | head -200"
    )

    suspend fun run(
        context: Context,
        backend: RearPrivilegeBackend,
        diagnosticId: String
    ): String {
        require(diagnosticId in commands) { "不支持的诊断项目" }
        return when (backend) {
            RearPrivilegeBackend.ROOT -> withContext(Dispatchers.IO) {
                val process = ProcessBuilder("su", "-c", commands.getValue(diagnosticId))
                    .redirectErrorStream(true).start()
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
                val finished = process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)
                if (!finished) process.destroyForcibly()
                reader.join(2_000)
                check(finished) { "Root 诊断超时" }
                val result = synchronized(output) { output.toString() }
                check(process.exitValue() == 0 || result.isNotBlank()) { "Root 诊断命令执行失败" }
                result
            }
            RearPrivilegeBackend.SHIZUKU -> runShizuku(context)
                { service -> service.runDiagnostic(diagnosticId) }
        }
    }

    private suspend fun runShizuku(
        context: Context,
        action: (IRearShellService) -> String
    ): String = suspendCancellableCoroutine { continuation ->
        if (!Shizuku.pingBinder()) {
            continuation.resumeWithException(IllegalStateException("Shizuku 服务未连接"))
            return@suspendCancellableCoroutine
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            continuation.resumeWithException(SecurityException("HyperCat 尚未获得 Shizuku 授权"))
            return@suspendCancellableCoroutine
        }
        val args = Shizuku.UserServiceArgs(ComponentName(context, RearShellUserService::class.java))
            .daemon(false)
            .processNameSuffix("rear-diagnostics")
            .tag("hypercat-rear-diagnostics")
            .version(1)
        lateinit var connection: ServiceConnection
        connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val service = IRearShellService.Stub.asInterface(binder)
                if (service == null) {
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Shizuku UserService Binder 无效"))
                    return
                }
                kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                    val result = runCatching { action(service) }
                    result.fold(
                        onSuccess = { if (continuation.isActive) continuation.resume(it) },
                        onFailure = { if (continuation.isActive) continuation.resumeWithException(it) }
                    )
                    runCatching { Shizuku.unbindUserService(args, connection, true) }
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Shizuku UserService 已断开"))
            }
        }
        continuation.invokeOnCancellation {
            runCatching { Shizuku.unbindUserService(args, connection, true) }
        }
        runCatching { Shizuku.bindUserService(args, connection) }
            .onFailure { if (continuation.isActive) continuation.resumeWithException(it) }
    }

}
