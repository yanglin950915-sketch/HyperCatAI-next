package com.hypercat.ai.rear

import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

/**
 * Read-only models for the observed HyperOS rear-card metadata.
 * This parser does not write Xiaomi's private registration files or invoke
 * undocumented provider methods.
 */
data class XiaomiRearCardRecord(
    val id: String,
    val title: String,
    val resourceName: String,
    val resourceType: String,
    val path: String,
    val configPath: String,
    val metaPath: String,
    val snapshotPath: String,
    val supportAon: Boolean?,
    val raw: JSONObject
)

data class XiaomiCardDescription(
    val resourceType: String,
    val companionType: String?,
    val editable: Boolean,
    val isGame: Boolean?,
    val functionDescription: String?,
    val visualStyle: String?,
    val colorScheme: String?,
    val starScene: String?,
    val attributes: Map<String, String>
) {
    val kind: CardKind
        get() = when (resourceType.lowercase()) {
            "ai-mate" -> CardKind.SMART_PARTNER
            "ai" -> CardKind.AI_APPLICATION
            else -> CardKind.XIAOMI_MAML
        }
}

object XiaomiRearCardCatalog {
    private val idKeys = setOf("resId", "id", "widgetId", "appId")
    private val titleKeys = setOf("title", "resName", "name")
    private val pathKeys = setOf("path", "mtzPath", "resourcePath")

    /** Walks nested objects/arrays because observed system versions wrap records differently. */
    fun parseRegistrationJson(text: String): List<XiaomiRearCardRecord> {
        require(text.length <= 2_000_000) { "登记 JSON 过大" }
        val root = JSONObject(text)
        val found = LinkedHashMap<String, XiaomiRearCardRecord>()
        fun visit(value: Any?) {
            when (value) {
                is JSONObject -> {
                    val keys = value.keys().asSequence().toSet()
                    if (keys.any { it in idKeys } &&
                        (keys.any { it in pathKeys } || keys.any { it == "configPath" || it == "metaPath" })) {
                        val id = first(value, idKeys)
                        val path = first(value, pathKeys)
                        if (id.isNotBlank() && path.isNotBlank()) {
                            val record = XiaomiRearCardRecord(
                                id = id.take(160),
                                title = first(value, titleKeys).ifBlank { id }.take(160),
                                resourceName = value.optString("resName", ""),
                                resourceType = value.optString("resType", value.optString("type", "")),
                                path = path.take(1024),
                                configPath = value.optString("configPath", "").take(1024),
                                metaPath = value.optString("metaPath", "").take(1024),
                                snapshotPath = value.optString("snapshotPath", "").take(1024),
                                supportAon = if (value.has("supportAon")) value.optBoolean("supportAon") else null,
                                raw = JSONObject(value.toString())
                            )
                            found[id] = record
                        }
                    }
                    val iterator = value.keys()
                    while (iterator.hasNext()) visit(value.opt(iterator.next()))
                }
                is JSONArray -> for (i in 0 until value.length()) visit(value.opt(i))
            }
        }
        visit(root)
        return found.values.toList()
    }

    private fun first(json: JSONObject, keys: Set<String>): String {
        for (key in keys) {
            val value = json.optString(key, "").trim()
            if (value.isNotEmpty() && value != "null") return value
        }
        return ""
    }

    /** Parses description.xml attributes without enabling external entities or resolving DTDs. */
    fun parseDescriptionXml(xml: String): XiaomiCardDescription {
        require(xml.length <= 256_000) { "description.xml 超过大小限制" }
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        runCatching { parser.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { parser.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        parser.setInput(StringReader(xml))
        var resourceType = ""
        var companionType: String? = null
        var editable = false
        var isGame: Boolean? = null
        var functionDescription: String? = null
        var visualStyle: String? = null
        var colorScheme: String? = null
        var starScene: String? = null
        val attrs = LinkedHashMap<String, String>()
        var events = 0
        while (parser.next().also { events++ } != XmlPullParser.END_DOCUMENT) {
            require(events <= 20_000) { "XML 节点数量超出限制" }
            if (parser.eventType != XmlPullParser.START_TAG) continue
            for (i in 0 until parser.attributeCount) {
                val key = parser.getAttributeName(i)
                val value = parser.getAttributeValue(i).orEmpty()
                if (value.length <= 4096) attrs.putIfAbsent(key, value)
            }
            fun attr(name: String) = (0 until parser.attributeCount)
                .firstOrNull { parser.getAttributeName(it).equals(name, true) }
                ?.let { parser.getAttributeValue(it) }
            if (resourceType.isBlank()) resourceType = attr("subResourceType").orEmpty()
            if (companionType == null) companionType = attr("aiCompanionType")
            if (attr("editable") != null) editable = attr("editable").equals("true", true) || attr("editable") == "1"
            if (attr("isGame") != null) isGame = attr("isGame").equals("true", true) || attr("isGame") == "1"
            if (functionDescription == null) functionDescription = attr("funcDesc")
            if (visualStyle == null) visualStyle = attr("visualStyle")
            if (colorScheme == null) colorScheme = attr("colorScheme")
            if (starScene == null) starScene = attr("starScene")
        }
        return XiaomiCardDescription(resourceType, companionType, editable, isGame,
            functionDescription, visualStyle, colorScheme, starScene, attrs)
    }

    fun parseEditConfig(text: String): Map<String, String> {
        require(text.length <= 128_000) { "editConfig 超过大小限制" }
        val root = JSONObject(text)
        val config = root.optJSONObject("textConfig") ?: root
        val result = LinkedHashMap<String, String>()
        val iterator = config.keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            val value = config.opt(key)
            if (value is String && value.length <= 2048) result[key] = value
        }
        return result
    }
}
