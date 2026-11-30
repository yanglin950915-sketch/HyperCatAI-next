package com.hypercat.ai.proxy

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Narrow adapter around the pinned libmihomo-android bridge.
 * The Go core reads its profile from <homeDir>/config.yaml.
 */
internal object MihomoCore {
    private const val TAG = "HyperCatMihomo"

    fun load(context: Context) {
        if (!MihomoNativeBridge.isLoaded()) {
            val nativeDir = File(context.applicationInfo.nativeLibraryDir)
            val requiredLibraries = listOf("libclash.so", "libmihomo-jni.so")
            val missingLibraries = requiredLibraries.filterNot { File(nativeDir, it).isFile }
            check(missingLibraries.isEmpty()) {
                "Mihomo 原生库未正确安装：${missingLibraries.joinToString()}；目录=${nativeDir.absolutePath}。请确认 APK 已启用 JNI 库解压。"
            }
            MihomoNativeBridge.load(nativeDir.absolutePath)
        }
        check(MihomoNativeBridge.bridgeAbi() == 3) {
            "mihomo JNI bridge ABI 不匹配"
        }
    }

    suspend fun setup(context: Context, profile: File) {
        load(context)
        require(profile.isFile && profile.length() > 0L) { "尚未导入 Clash 配置" }
        val home = File(context.filesDir, "mihomo")
        home.mkdirs()
        val target = File(home, "config.yaml")
        if (profile.canonicalFile != target.canonicalFile) {
            profile.copyTo(target, overwrite = true)
        }
        val init = JSONObject()
            .put("home-dir", home.absolutePath)
            .put("version", Build.VERSION.SDK_INT)
            .toString()
        val setup = JSONObject().put("selected-map", JSONObject()).toString()
        val result = withTimeout(60_000L) {
            suspendCancellableCoroutine<String> { continuation ->
                MihomoNativeBridge.quickSetup(init, setup) { message ->
                    if (!continuation.isActive) return@quickSetup
                    val error = message.orEmpty()
                    if (error.isBlank()) continuation.resume("")
                    else continuation.resumeWithException(IllegalStateException(error))
                }
            }
        }
        if (result.isNotBlank()) error(result)
        val tunSettings = JSONObject()
            .put("tun", JSONObject()
                .put("enable", true)
                .put("device", "HyperCat-TUN")
                .put("stack", "system")
                .put("auto-route", false)
                .put("dns-hijack", org.json.JSONArray().put("any:53")))
        invoke("updateConfig", tunSettings.toString())
        Log.i(TAG, "mihomo initialized and profile applied")
    }

    suspend fun validate(context: Context, profile: File) {
        load(context)
        val result = invoke("validateConfig", profile.absolutePath)
        val data = result.opt("data")
        if (data != null && data != JSONObject.NULL && data.toString().isNotBlank()) {
            error(data.toString())
        }
    }

    suspend fun invoke(method: String, data: String = ""): JSONObject = withTimeout(30_000L) {
        suspendCancellableCoroutine { continuation ->
            val payload = JSONObject()
                .put("id", UUID.randomUUID().toString())
                .put("method", method)
                .put("data", data)
                .toString()
            try {
                MihomoNativeBridge.invokeAction(payload) { raw ->
                    if (!continuation.isActive) return@invokeAction
                    try {
                        val response = JSONObject(raw ?: error("mihomo 未返回结果"))
                        if (response.optInt("code", -1) != 0) {
                            continuation.resumeWithException(
                                IllegalStateException(response.opt("data")?.toString() ?: "mihomo 操作失败")
                            )
                        } else continuation.resume(response)
                    } catch (error: Exception) {
                        continuation.resumeWithException(error)
                    }
                }
            } catch (error: Exception) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }
    }
}
