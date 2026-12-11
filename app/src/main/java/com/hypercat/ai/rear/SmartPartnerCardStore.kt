package com.hypercat.ai.rear

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

/**
 * Domain model for HyperCat Smart Partner cards.
 *
 * This format is HyperCat's neutral interchange format, not a claim that Xiaomi's
 * private card package format is identical. Xiaomi import/registration is handled
 * by a device-version-specific adapter after its contract is verified.
 */
data class SmartPartnerCard(
    val id: String,
    val name: String,
    val version: Int,
    val description: String,
    val entry: String,
    val source: CardSource,
    val kind: CardKind,
    val packageDir: File
)

enum class CardSource { IMPORTED, GENERATED, XIAOMI_MAML, XIAOMI_AI }
enum class CardKind { AI_APPLICATION, SMART_PARTNER, XIAOMI_MAML }

data class CardCapability(
    val rootAvailable: Boolean,
    val shizukuInstalled: Boolean,
    val shizukuBinderAvailable: Boolean,
    val shizukuPermissionGranted: Boolean,
    val rearDisplayDetected: Boolean,
    val deviceSupported: Boolean,
    val notes: List<String>
)

data class CardDraft(
    val name: String,
    val description: String,
    val entryHtml: String,
    val kind: CardKind = CardKind.SMART_PARTNER,
    val capabilities: Set<String> = emptySet()
)

/** Conservative checks for device family and privilege tooling; no commands are run here. */
object RearCardCapabilityProbe {
    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    fun inspect(context: Context): CardCapability {
        val notes = mutableListOf<String>()
        val manufacturer = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)
        val model = Build.MODEL.lowercase()
        val deviceCode = (Build.DEVICE + " " + Build.PRODUCT).lowercase()
        val supported = manufacturer && (model.contains("17 pro") || model.contains("17pro") || deviceCode.contains("25098pn5ac"))
        if (!supported) notes += "当前设备未确认为小米 17 Pro / 17 Pro Max，背屏部署需进一步验证。"

        val shizukuInstalled = runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        }.getOrDefault(false)
        val shizukuBinder = if (shizukuInstalled) runCatching {
            val clazz = Class.forName("rikka.shizuku.Shizuku")
            clazz.getMethod("pingBinder").invoke(null) as? Boolean ?: false
        }.getOrDefault(false) else false
        val shizukuGranted = if (shizukuBinder) runCatching {
            val clazz = Class.forName("rikka.shizuku.Shizuku")
            clazz.getMethod("checkSelfPermission").invoke(null) as? Int == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false) else false
        if (!shizukuInstalled) notes += "未安装 Shizuku。"
        else if (!shizukuBinder) notes += "Shizuku 已安装，但服务尚未连接。"
        else if (!shizukuGranted) notes += "Shizuku 服务已连接，但 HyperCat 尚未获得授权。"

        // Do not invoke su during passive inspection: that could unexpectedly show a
        // superuser authorization prompt. Root is tested only after the user taps Detect.
        val rootAvailable = false
        notes += "Root 尚未主动检测；点击“检测 Root 授权”后才会请求 su。"

        // Xiaomi exposes the 17 Pro rear panel as a non-default logical display.
        // Match its 904x572-class mode while avoiding the main display.
        val rearDetected = runCatching {
            val manager = context.getSystemService(DisplayManager::class.java)
            manager.displays.any { display ->
                if (display.displayId == Display.DEFAULT_DISPLAY) false else {
                    val mode = display.mode
                    val short = minOf(mode.physicalWidth, mode.physicalHeight)
                    val long = maxOf(mode.physicalWidth, mode.physicalHeight)
                    short in 500..700 && long in 800..1100
                }
            }
        }.getOrDefault(false)
        if (!rearDetected) notes += "尚未检测到 904×572 级别的独立背屏显示器。"
        notes += "背屏 AI 卡片和智能伙伴的系统注册接口仍需在本机 HyperOS 版本上验证。"
        return CardCapability(rootAvailable, shizukuInstalled, shizukuBinder, shizukuGranted, rearDetected, supported, notes)
    }
}

/**
 * Imports HyperCat interchange bundles into app-private storage.
 * Zip traversal, symlinks (not materialized by ZipInputStream), file count and size
 * are constrained. Import never silently registers a card with Xiaomi system UI.
 */
class SmartPartnerCardStore(private val context: Context) {
    private val root = File(context.filesDir, "smart_partner_cards").apply { mkdirs() }
    private val maxEntries = 512
    private val maxExpandedBytes = 32L * 1024L * 1024L

    fun list(): List<SmartPartnerCard> = root.listFiles()?.filter { it.isDirectory }
        ?.mapNotNull { dir -> readCard(dir, CardSource.IMPORTED) }
        ?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun importBundle(input: java.io.InputStream): SmartPartnerCard {
        val staging = File(root, ".import-${UUID.randomUUID()}").apply { mkdirs() }
        var expanded = 0L
        var count = 0
        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    count++
                    require(count <= maxEntries) { "卡片文件数量超出限制" }
                    val rawName = entry.name.replace('\\', '/')
                    val name = rawName.trimEnd('/')
                    require(name.isNotBlank()) { "卡片包含空路径" }
                    require(name.isNotBlank() && !name.startsWith("/") &&
                        name.split('/').none { it == ".." || it.isBlank() }) { "卡片包含不安全路径" }
                    val target = File(staging, name)
                    require(target.canonicalPath.startsWith(staging.canonicalPath + File.separator)) {
                        "卡片路径越界"
                    }
                    if (entry.isDirectory) target.mkdirs() else {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { output ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val read = zip.read(buffer)
                                if (read < 0) break
                                expanded += read
                                require(expanded <= maxExpandedBytes) { "卡片解压后超过 8 MiB" }
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            val card = when (RearCardPackageAdapters.detect(staging)) {
                RearCardPackageFormat.HYPERCAT_INTERCHANGE ->
                    readCard(staging, CardSource.IMPORTED) ?: error("HyperCat 卡片包校验失败")
                RearCardPackageFormat.XIAOMI_MAML_LEGACY ->
                    readCard(staging, CardSource.IMPORTED) ?: readMamlCard(staging)
                        ?: error("旧版 Xiaomi MAML 卡片包校验失败")
                RearCardPackageFormat.XIAOMI_AI_PARTNER,
                RearCardPackageFormat.XIAOMI_AI_APPLICATION ->
                    XiaomiAiCardImporter.importToLocal(staging) ?: error("小米 AI 卡片样本解析失败")
                RearCardPackageFormat.UNKNOWN ->
                    error("无法识别卡片包格式；小米新 AI 应用卡和 Miclaw Agent ZIP 暂不按未知格式导入")
            }
            val destination = File(root, card.id)
            require(!destination.exists()) { "卡片 ID 已存在，请修改卡片 ID 后重新导入" }
            check(staging.renameTo(destination)) { "无法保存卡片" }
            return readCard(destination, CardSource.IMPORTED) ?: error("卡片保存后校验失败")
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
    }

    /** Recognizes legacy Xiaomi .rearscreen/MAML archives without claiming system registration. */
    private fun readMamlCard(dir: File): SmartPartnerCard? = runCatching {
        val manifest = File(dir, "manifest.xml")
        val variables = File(dir, "var_config.xml")
        require(manifest.isFile && variables.isFile && manifest.length() <= 256_000)
        val xml = manifest.readText()
        val entry = when {
            File(dir, "web/index.html").isFile -> "web/index.html"
            File(dir, "index.html").isFile -> "index.html"
            else -> error("MAML 卡片缺少 HTML 入口")
        }
        val rawId = Regex("""(?i)(?:id|package)\s*=\s*["']([^"']+)["']""")
            .find(xml)?.groupValues?.get(1).orEmpty()
        val id = rawId.replace(Regex("[^A-Za-z0-9._-]"), "-")
            .take(48).takeIf { it.isNotBlank() } ?: "maml-" + UUID.randomUUID().toString().take(12)
        val name = Regex("""(?i)(?:name|title)\s*=\s*["']([^"']+)["']""")
            .find(xml)?.groupValues?.get(1)?.take(48)?.takeIf { it.isNotBlank() } ?: "Xiaomi MAML 卡片"
        val description = "从 .rearscreen / MAML 包导入；尚未注册到系统背屏。"
        val sidecar = JSONObject()
            .put("format", "xiaomi-maml")
            .put("formatVersion", 1)
            .put("id", id)
            .put("name", name)
            .put("version", 1)
            .put("description", description)
            .put("entry", entry)
            .put("source", "xiaomi_maml")
            .put("kind", "xiaomi_maml")
        File(dir, "card.json").writeText(sidecar.toString(2))
        SmartPartnerCard(id, name, 1, description, entry, CardSource.XIAOMI_MAML, CardKind.XIAOMI_MAML, dir)
    }.getOrNull()

    /** Runs only after an explicit user tap; may trigger the installed su manager's consent UI. */
    fun requestRootAuthorization(): Boolean = runCatching {
        val process = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
        val output = StringBuilder()
        val reader = Thread {
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line -> synchronized(output) { if (output.length < 4096) output.append(line).append('\n') } }
            }
        }.apply { isDaemon = true; start() }
        val finished = process.waitFor(30, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            reader.join(1_000)
            return@runCatching false
        }
        reader.join(1_000)
        process.exitValue() == 0 && synchronized(output) { output.contains("uid=0") }
    }.getOrDefault(false)

    /** Deletes only HyperCat's private local copy; never removes a system-installed card. */
    fun deleteLocalCard(id: String): Boolean {
        require(id.matches(Regex("[A-Za-z0-9._-]{1,64}"))) { "无效卡片 ID" }
        val target = File(root, id)
        require(target.canonicalFile.parentFile == root.canonicalFile) { "卡片路径越界" }
        return !target.exists() || target.deleteRecursively()
    }

    /** Saves a generated draft in the same editable interchange format. */
    fun saveGenerated(draft: CardDraft): SmartPartnerCard = writeGenerated(draft, null)

    /** Replaces a generated local draft and increments its package version. */
    fun updateGenerated(id: String, draft: CardDraft): SmartPartnerCard {
        require(id.matches(Regex("[A-Za-z0-9._-]{1,64}"))) { "无效卡片 ID" }
        val existingDir = File(root, id)
        val existing = readCard(existingDir, CardSource.IMPORTED) ?: error("找不到可编辑的本地卡片")
        require(existing.source == CardSource.GENERATED) { "仅支持修改 HyperCat 生成的卡片" }
        return writeGenerated(draft, existing)
    }

    private fun writeGenerated(draft: CardDraft, existing: SmartPartnerCard?): SmartPartnerCard {
        require(draft.name.isNotBlank() && draft.name.length <= 48)
        require(draft.description.length <= 500)
        require(draft.entryHtml.length <= 256_000)
        val safeHtml = sanitizeCardHtml(draft.entryHtml)
        val id = existing?.id ?: ("hc-" + UUID.randomUUID().toString().take(12))
        val version = (existing?.version ?: 0) + 1
        val staging = File(root, ".draft-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val manifest = JSONObject()
                .put("format", "hypercat-smart-partner")
                .put("formatVersion", 1)
                .put("id", id)
                .put("name", draft.name)
                .put("version", version)
                .put("description", draft.description)
                .put("source", "generated")
                .put("kind", draft.kind.name.lowercase())
                .put("entry", "index.html")
                .put("capabilities", draft.capabilities.filter { it in ALLOWED_CAPABILITIES })
            File(staging, "card.json").writeText(manifest.toString(2))
            File(staging, "index.html").writeText(safeHtml)
            require(readCard(staging, CardSource.GENERATED) != null) { "生成卡片校验失败" }
            val destination = File(root, id)
            val backup = File(root, ".backup-${UUID.randomUUID()}")
            if (destination.exists()) {
                check(destination.renameTo(backup)) { "无法暂存旧版本" }
            }
            if (!staging.renameTo(destination)) {
                if (backup.exists()) backup.renameTo(destination)
                error("无法保存卡片")
            }
            backup.deleteRecursively()
            return readCard(destination, CardSource.GENERATED) ?: error("卡片保存后校验失败")
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
    }

    /** Exports a validated local card package as ZIP; this does not register it with Xiaomi. */
    fun exportBundle(id: String, output: java.io.OutputStream) {
        require(id.matches(Regex("[A-Za-z0-9._-]{1,64}"))) { "无效卡片 ID" }
        val dir = File(root, id)
        require(readCard(dir, CardSource.IMPORTED) != null || readMamlCard(dir) != null) { "卡片校验失败" }
        ZipOutputStream(output.buffered()).use { zip ->
            val files = dir.walkTopDown().filter { it.isFile }.toList()
            require(files.size <= maxEntries) { "卡片文件数量超出限制" }
            var total = 0L
            files.forEach { file ->
                val relative = file.relativeTo(dir).invariantSeparatorsPath
                require(relative.isNotBlank() && !relative.startsWith("/") &&
                    relative.split('/').none { it == ".." || it.isBlank() }) { "卡片路径不安全" }
                total += file.length()
                require(total <= maxExpandedBytes) { "卡片包超过 8 MiB" }
                zip.putNextEntry(ZipEntry(relative))
                file.inputStream().buffered().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            zip.finish()
        }
    }

    /** Conservative static-card sanitizer. Generated cards do not get arbitrary script/network access. */
    private fun sanitizeCardHtml(input: String): String {
        require(input.length <= 256_000) { "卡片 HTML 过大" }
        var html = input
        // Generated cards are offline documents. Remove executable containers, active
        // navigation, event attributes and CSS resource loads before they are persisted.
        html = Regex("""(?is)<(script|iframe|object|embed|form|base)[^>]*>.*?</\1\s*>""").replace(html, "")
        html = Regex("""(?is)<(script|iframe|object|embed|form|base|link)[^>]*/?>""").replace(html, "")
        html = Regex("""(?is)<meta\b[^>]*http-equiv\s*=\s*["']?refresh[^>]*>""").replace(html, "")
        html = Regex("""(?i)\s+on[a-z]+\s*=\s*("[^"]*"|'[^']*'|[^\s>]+)""").replace(html, "")
        html = Regex("""(?i)\s+(srcdoc|srcset|formaction|action|xlink:href)\s*=\s*("[^"]*"|'[^']*'|[^\s>]+)""").replace(html, "")
        html = Regex("""(?i)(href|src)\s*=\s*(["'])\s*(javascript:|https?://|//|file:|content:)[^"']*\2""").replace(html, "")
        html = Regex("""(?is)@import\s+[^;]+;?""").replace(html, "")
        html = Regex("""(?i)url\(\s*(['"]?)(?!data:)[^)]*\)""").replace(html, "none")
        val csp = """<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'; font-src data:; script-src 'none'; connect-src 'none'; frame-src 'none'; object-src 'none'; form-action 'none'; base-uri 'none'">"""
        val headMatch = Regex("""(?i)<head\b[^>]*>""").find(html)
        return if (headMatch != null) {
            html.replaceRange(headMatch.range, headMatch.value + csp)
        } else {
            "<!doctype html><html><head>$csp</head><body>$html</body></html>"
        }
    }

    private fun readCard(dir: File, source: CardSource): SmartPartnerCard? = runCatching {
        val manifestFile = File(dir, "card.json")
        require(manifestFile.isFile && manifestFile.length() <= 32_768)
        val json = JSONObject(manifestFile.readText())
        val format = json.optString("format")
        require(format == "hypercat-smart-partner" || format == "xiaomi-maml" || format == "xiaomi-ai-card")
        require(json.optInt("formatVersion") == 1)
        val id = json.getString("id")
        require(id.matches(Regex("[A-Za-z0-9._-]{1,64}")))
        val entry = json.getString("entry")
        require(entry.startsWith("assets/") || entry == "index.html" || (format == "xiaomi-maml" && entry == "web/index.html"))
        val entryFile = File(dir, entry)
        require(entryFile.canonicalPath.startsWith(dir.canonicalPath + File.separator))
        require(entryFile.isFile && entryFile.length() <= 256_000)
        val cardSource = when (json.optString("source")) {
            "generated" -> CardSource.GENERATED
            "xiaomi_maml" -> CardSource.XIAOMI_MAML
            "xiaomi_ai" -> CardSource.XIAOMI_AI
            else -> source
        }
        val cardKind = when (json.optString("kind")) {
            "ai_application" -> CardKind.AI_APPLICATION
            "smart_partner" -> CardKind.SMART_PARTNER
            "xiaomi_maml" -> CardKind.XIAOMI_MAML
            else -> if (format == "xiaomi-maml") CardKind.XIAOMI_MAML else CardKind.SMART_PARTNER
        }
        SmartPartnerCard(id, json.getString("name"), json.optInt("version", 1),
            json.optString("description"), entry, cardSource, cardKind, dir)
    }.getOrNull()

    companion object {
        val ALLOWED_CAPABILITIES = setOf("agent.chat", "agent.memory.read", "agent.knowledge.search", "voice.input")
    }
}
