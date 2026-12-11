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
    override fun runDiagnostic(diagnosticId: String): String = executeDiagnostic(diagnosticId)

    /** Execute a fixed allow-listed batch within one Shizuku UserService session. */
    override fun runDiagnostics(diagnosticIdsCsv: String): String {
        val ids = diagnosticIdsCsv.split(',').filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty() || ids.size > 20) return "诊断项目列表无效"
        return buildString {
            ids.forEach { id ->
                append("\n\n===== ").append(id).append(" =====\n")
                append(executeDiagnostic(id).take(48_000))
            }
        }.take(420_000)
    }

    private fun executeDiagnostic(diagnosticId: String): String {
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
            val finished = process.waitFor(30, TimeUnit.SECONDS)
            if (!finished) process.destroyForcibly()
            reader.join(2_000)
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
            "theme_manager_storage" to "find /storage/emulated/0/Android/data/com.android.thememanager/files/MIUI -maxdepth 5 -type f 2>/dev/null | head -200",
            "target_package_details" to """
                for p in com.xiaomi.subscreencenter com.android.thememanager com.android.systemui com.miui.personalassistant; do
                  echo "===== PACKAGE: ${'$'}p ====="
                  pm path "${'$'}p" 2>&1
                  dumpsys package "${'$'}p" 2>/dev/null | grep -E 'Package \[|versionName=|versionCode=|codePath=|Activity Resolver Table|Receiver Resolver Table|Service Resolver Table|Provider Resolver Table|requested permissions:|install permissions:|declared permissions:|android\.permission|com\.xiaomi|com\.miui|exported=' | head -260
                done
            """.trimIndent(),
            "binder_services" to """
                echo '===== service list ====='
                service list 2>&1 | grep -Ei 'subscreen|rear|theme|assistant|widget|miui|xiaomi'
                echo '===== dumpsys services ====='
                dumpsys -l 2>&1 | grep -Ei 'subscreen|rear|theme|assistant|widget|miui|xiaomi'
            """.trimIndent(),
            "card_storage_paths" to """
                for d in /system/media/rearscreen/appcard/default /product/media/rearscreen/appcard/default /system/media/rearscreen /product/media/rearscreen /data/system/theme_magic/users/0/rearScreenAiApp_Theme /storage/emulated/0/Android/data/com.android.thememanager/files/MIUI; do
                  echo "===== PATH: ${'$'}d ====="
                  if [ -d "${'$'}d" ]; then
                    ls -la "${'$'}d" 2>&1
                    find "${'$'}d" -maxdepth 5 -type f 2>/dev/null | head -240
                  else
                    echo "NOT_FOUND_OR_NOT_ACCESSIBLE"
                  fi
                done
            """.trimIndent(),
            "theme_manager_components" to "dumpsys package com.android.thememanager 2>&1 | grep -E 'Activity|Service|Receiver|Provider|Permission|com.android.thememanager|com.miui|com.xiaomi|exported=' | head -500",
            "subscreen_components" to "dumpsys package com.xiaomi.subscreencenter 2>&1 | grep -E 'Activity|Service|Receiver|Provider|Permission|com.xiaomi.subscreencenter|com.miui|com.xiaomi|exported=' | head -500",
            "card_sample_inspection" to """
                echo '===== rearScreen.json sample ====='
                for f in /system/media/rearscreen/appcard/default/rearScreen.json /product/media/rearscreen/appcard/default/rearScreen.json; do
                  if [ -f "${'$'}f" ]; then echo "===== FILE: ${'$'}f ====="; ls -l "${'$'}f"; head -c 80000 "${'$'}f"; echo; fi
                done
                echo '===== smart partner MTZ samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_companion/tasks
                if [ -d "${'$'}base" ]; then
                  find "${'$'}base" -maxdepth 1 -type f -name '*.mtz' 2>/dev/null | head -5 | while IFS= read -r f; do
                    echo "===== MTZ: ${'$'}f ====="
                    ls -l "${'$'}f"
                    unzip -l "${'$'}f" 2>&1 | head -100
                    unzip -Z1 "${'$'}f" 2>/dev/null | while IFS= read -r member; do
                      case "${'$'}member" in
                        *description.xml|*editConfig|*manifest.xml)
                          echo "===== MEMBER: ${'$'}member ====="
                          unzip -p "${'$'}f" "${'$'}member" 2>/dev/null | head -c 12000
                          echo
                          ;;
                      esac
                    done
                  done
                else
                  echo "MTZ_TASK_DIRECTORY_NOT_ACCESSIBLE: ${'$'}base"
                fi
            """.trimIndent(),
            "card_catalog_files" to """
                echo '===== known rear-screen catalog files ====='
                for f in /system/media/rearscreen/appcard/default/rearScreen.json /product/media/rearscreen/appcard/default/rearScreen.json; do
                  if [ -f "${'$'}f" ]; then ls -l "${'$'}f"; else echo "NOT_FOUND_OR_NOT_ACCESSIBLE: ${'$'}f"; fi
                done
                echo '===== appInfo candidates ====='
                find /data/system/theme_magic /data/user/0/com.xiaomi.subscreencenter /data/user/0/com.android.thememanager -maxdepth 6 -type f \( -iname '*appInfo*.json' -o -iname '*rearScreen*.json' -o -iname '*widget*.json' \) -print 2>/dev/null | head -200
            """.trimIndent()
        )
    }
}
