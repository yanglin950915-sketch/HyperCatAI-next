package com.hypercat.ai.agent

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

data class ParsedAgentDocument(
    val title: String,
    val text: String,
    val mimeType: String,
    val pageOrSectionCount: Int
)

/** On-device text extraction for PDF and OOXML Office files. No document bytes are uploaded. */
class AgentDocumentParser(private val context: Context) {
    fun parse(uri: Uri, displayName: String, mimeType: String? = null): ParsedAgentDocument {
        val type = mimeType ?: context.contentResolver.getType(uri).orEmpty()
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= MAX_DOCUMENT_BYTES) { "文件超过 30 MB，本地解析已停止" }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: error("无法读取所选文件")
        val lower = displayName.lowercase()
        val parsed = when {
            lower.endsWith(".pdf") || type == "application/pdf" -> parsePdf(bytes)
            lower.endsWith(".docx") || lower.endsWith(".pptx") || lower.endsWith(".xlsx") ||
                type.contains("officedocument") -> parseOffice(bytes, lower)
            lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".csv") ||
                lower.endsWith(".json") || type.startsWith("text/") || type == "application/json" ->
                ParsedAgentDocument(displayName, bytes.toString(Charsets.UTF_8), type, 1)
            else -> error("暂不支持该文件格式，请使用 PDF、DOCX、PPTX、XLSX、TXT、Markdown、CSV 或 JSON")
        }
        require(parsed.text.isNotBlank()) { "没有从文件中提取到可索引的文本" }
        require(parsed.text.length <= MAX_EXTRACTED_CHARS) { "提取文本超过本地索引上限" }
        return parsed.copy(title = displayName.take(300))
    }

    private fun parsePdf(bytes: ByteArray): ParsedAgentDocument {
        PDFBoxResourceLoader.init(context)
        PDDocument.load(ByteArrayInputStream(bytes)).use { document ->
            val text = PDFTextStripper().apply {
                sortByPosition = true
                startPage = 1
                endPage = document.numberOfPages
            }.getText(document)
            return ParsedAgentDocument("", text, "application/pdf", document.numberOfPages)
        }
    }

    private fun parseOffice(bytes: ByteArray, filename: String): ParsedAgentDocument {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory && isRelevantOfficeEntry(entry.name)) {
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_OFFICE_ENTRY_BYTES) { "Office 文档内部条目过大" }
                        output.write(buffer, 0, count)
                    }
                    entries[entry.name] = output.toByteArray()
                }
                zip.closeEntry()
            }
        }
        val text = when {
            filename.endsWith(".docx") -> extractXmlText(entries.filterKeys { it.startsWith("word/") && it.endsWith(".xml") })
            filename.endsWith(".pptx") -> extractXmlText(entries.filterKeys { it.matches(Regex("ppt/slides/slide[0-9]+\\.xml")) }.toSortedMap())
            filename.endsWith(".xlsx") -> extractSpreadsheet(entries)
            else -> error("无法识别 Office 文档类型")
        }
        return ParsedAgentDocument("", text, "application/vnd.openxmlformats-officedocument", entries.size)
    }

    private fun extractSpreadsheet(entries: Map<String, ByteArray>): String {
        val shared = entries["xl/sharedStrings.xml"]?.let { extractXmlText(mapOf("sharedStrings" to it)) }.orEmpty()
        val sheets = entries.filterKeys { it.matches(Regex("xl/worksheets/sheet[0-9]+\\.xml")) }.toSortedMap()
        return buildString {
            if (shared.isNotBlank()) append("共享文本：\n").append(shared).append('\n')
            sheets.forEach { (name, data) ->
                append(name).append('\n')
                append(extractXmlText(mapOf(name to data))).append('\n')
            }
        }
    }

    private fun extractXmlText(files: Map<String, ByteArray>): String = buildString {
        files.toSortedMap().forEach { (name, bytes) ->
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name in TEXT_TAGS) {
                    val value = parser.nextText().trim()
                    if (value.isNotBlank()) append(value).append(' ')
                }
                event = parser.next()
            }
            append('\n')
        }
    }

    private fun isRelevantOfficeEntry(name: String): Boolean =
        name == "xl/sharedStrings.xml" ||
            name.matches(Regex("xl/worksheets/sheet[0-9]+\\.xml")) ||
            name.matches(Regex("word/.*\\.xml")) ||
            name.matches(Regex("ppt/slides/slide[0-9]+\\.xml"))

    companion object {
        private const val MAX_DOCUMENT_BYTES = 30 * 1024 * 1024
        private const val MAX_OFFICE_ENTRY_BYTES = 8 * 1024 * 1024
        private const val MAX_EXTRACTED_CHARS = 500_000
        private val TEXT_TAGS = setOf("t", "v")
    }
}
