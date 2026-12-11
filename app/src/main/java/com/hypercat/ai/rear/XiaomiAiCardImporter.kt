package com.hypercat.ai.rear

import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Converts the observed ai-mate / ai package layout to a safe local metadata preview. */
object XiaomiAiCardImporter {
    fun importToLocal(dir: File): SmartPartnerCard? = runCatching {
        // In real Xiaomi .mtz samples this resource is nested at
        // MIUI/.ai_companion/maml/<resource-id>/, not at the archive root.
        val resourceDir = dir.walkTopDown()
            .maxDepth(8)
            .filter { it.isDirectory }
            .take(512)
            .firstOrNull { candidate ->
                val description = File(candidate, "description.xml")
                description.isFile && description.length() in 1..256_000 &&
                    File(candidate, "rearscreen").exists()
            } ?: error("MTZ 中未找到 MIUI/.ai_companion/maml/<ID>/description.xml 与 rearscreen")
        val description = File(resourceDir, "description.xml")
        val parsed = XiaomiRearCardCatalog.parseDescriptionXml(description.readText())
        require(parsed.resourceType.equals("ai-mate", true) || parsed.resourceType.equals("ai", true)) {
            "发现小米资源目录，但 subResourceType 不是 ai-mate 或 ai"
        }
        val editFile = File(resourceDir, "editConfig")
        val fields = if (editFile.isFile && editFile.length() <= 128_000)
            runCatching { XiaomiRearCardCatalog.parseEditConfig(editFile.readText()) }.getOrDefault(emptyMap())
        else emptyMap()
        fun escape(value: String): String = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val id = "xiaomi-" + UUID.randomUUID().toString().take(12)
        val kind = parsed.kind
        val name = (parsed.attributes["name"] ?: parsed.attributes["title"]
            ?: if (kind == CardKind.SMART_PARTNER) "小米智能伙伴" else "小米 AI 应用卡").take(48)
        val summary = (parsed.functionDescription ?: "从 HyperOS 样本导入的只读卡片副本").take(500)
        val html = buildString {
            append("<!doctype html><html><head><meta charset='utf-8'></head><body>")
            append("<h2>").append(escape(name)).append("</h2><p>").append(escape(summary)).append("</p><dl>")
            append("<dt>资源类型</dt><dd>").append(escape(parsed.resourceType)).append("</dd>")
            append("<dt>可编辑</dt><dd>").append(parsed.editable).append("</dd>")
            parsed.companionType?.let { append("<dt>伙伴类型</dt><dd>").append(escape(it)).append("</dd>") }
            parsed.visualStyle?.let { append("<dt>视觉风格</dt><dd>").append(escape(it)).append("</dd>") }
            parsed.colorScheme?.let { append("<dt>配色</dt><dd>").append(escape(it)).append("</dd>") }
            fields.forEach { (key, value) ->
                append("<dt>").append(escape(key)).append("</dt><dd>").append(escape(value)).append("</dd>")
            }
            append("</dl><p>此预览只展示元数据，不运行原始卡片脚本，也不会更改系统登记。</p></body></html>")
        }
        File(dir, "index.html").writeText(html)
        val manifest = JSONObject()
            .put("format", "xiaomi-ai-card")
            .put("formatVersion", 1)
            .put("id", id)
            .put("name", name)
            .put("version", 1)
            .put("description", summary)
            .put("source", "xiaomi_ai")
            .put("kind", if (kind == CardKind.AI_APPLICATION) "ai_application" else "smart_partner")
            .put("entry", "index.html")
            .put("xiaomiResourceType", parsed.resourceType)
            .put("xiaomiCompanionType", parsed.companionType ?: "")
            .put("xiaomiEditable", parsed.editable)
            .put("xiaomiAttributes", JSONObject(parsed.attributes))
            .put("editFields", JSONObject(fields))
        File(dir, "card.json").writeText(manifest.toString(2))
        SmartPartnerCard(id, name, 1, summary, "index.html", CardSource.XIAOMI_AI, kind, dir)
    }.getOrNull()
}
