package com.hypercat.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.ClipboardManager

internal data class ChatCodeBlock(val start: Int, val endExclusive: Int, val language: String, val code: String)

/** Parses every complete fenced block without imposing a block-count limit. */
internal fun parseChatCodeBlocks(source: String): List<ChatCodeBlock> {
    val blocks = mutableListOf<ChatCodeBlock>()
    val backtick = '`'
    var lineStart = 0
    while (lineStart < source.length) {
        val lineBreak = source.indexOf('\n', lineStart).let { if (it < 0) source.length else it }
        val rawLine = source.substring(lineStart, lineBreak).removeSuffix("\r")
        val indent = rawLine.takeWhile { it == ' ' || it == '\t' }
        val opening = rawLine.drop(indent.length)
        val marker = opening.firstOrNull()
        if (indent.length <= 3 && (marker == backtick || marker == '~')) {
            val fenceLength = opening.takeWhile { it == marker }.length
            val info = opening.drop(fenceLength)
            val validOpening = fenceLength >= 3 && (marker != backtick || backtick !in info)
            if (validOpening) {
                val contentStart = if (lineBreak < source.length) lineBreak + 1 else lineBreak
                var scanStart = contentStart
                var closingStart = -1
                var closingEnd = -1
                while (scanStart <= source.length) {
                    val nextBreak = source.indexOf('\n', scanStart).let { if (it < 0) source.length else it }
                    val candidate = source.substring(scanStart, nextBreak).removeSuffix("\r")
                    val candidateIndent = candidate.takeWhile { it == ' ' || it == '\t' }
                    val closing = candidate.drop(candidateIndent.length)
                    val closingLength = closing.takeWhile { it == marker }.length
                    if (candidateIndent.length <= 3 && closingLength >= fenceLength && closing.drop(closingLength).isBlank()) {
                        closingStart = scanStart
                        closingEnd = if (nextBreak < source.length) nextBreak + 1 else nextBreak
                        break
                    }
                    if (nextBreak == source.length) break
                    scanStart = nextBreak + 1
                }
                if (closingStart >= 0) {
                    val code = source.substring(contentStart, closingStart).removeSuffix("\n").removeSuffix("\r")
                    val language = info.trim().substringBefore(' ').ifBlank { "CODE" }
                    blocks += ChatCodeBlock(lineStart, closingEnd, language, code)
                    lineStart = closingEnd
                    continue
                }
            }
        }
        if (lineBreak == source.length) break
        lineStart = lineBreak + 1
    }
    return blocks
}

/**
 * Each text segment owns its own selection surface. Copy controls are deliberately
 * outside selection containers, so long-press selection cannot steal their taps.
 * Every code card is keyed by its source offset and receives its own copy closure.
 */
@Composable
internal fun ChatMessageRenderer(
    text: String,
    textColor: Color,
    clipboardManager: ClipboardManager,
    dark: Boolean
) {
    val blocks = remember(text) { parseChatCodeBlocks(text) }
    if (blocks.isEmpty()) {
        SelectionContainer {
            Text(text, color = textColor, fontSize = 14.sp, lineHeight = 20.sp)
        }
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        var cursor = 0
        blocks.forEach { block ->
            val prose = text.substring(cursor, block.start).trim()
            if (prose.isNotBlank()) {
                key("prose-${block.start}") {
                    SelectionContainer {
                        Text(prose, color = textColor, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                }
            }

            val code = block.code.trimEnd()
            key("code-${block.start}") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = if (dark) Color(0xFF090D12) else Color(0xFFF0F3F7),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (dark) Color(0xFF354052) else Color(0xFFDCE3ED))
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                block.language.uppercase(),
                                color = if (dark) Color(0xFFA7B0BE) else Color(0xFF737D8C),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { clipboardManager.setText(AnnotatedString(code)) }
                            ) {
                                Text(
                                    "复制代码",
                                    color = if (dark) Color(0xFF75A9FF) else Color(0xFF176BFF),
                                    fontSize = 11.sp
                                )
                            }
                        }
                        SelectionContainer {
                            Text(
                                code,
                                color = if (dark) Color(0xFFE2EAF2) else Color(0xFF1E293B),
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
            cursor = block.endExclusive
        }

        val tail = text.substring(cursor).trim()
        if (tail.isNotBlank()) {
            SelectionContainer {
                Text(tail, color = textColor, fontSize = 14.sp, lineHeight = 20.sp)
            }
        }
    }
}
