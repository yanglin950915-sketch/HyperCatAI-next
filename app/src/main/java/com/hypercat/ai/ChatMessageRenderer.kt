package com.hypercat.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// One line-based fence parser is shared by normal rendering, selection rendering,
// and copy extraction. It handles multiple blocks, CRLF, tilde fences, and longer fences.
internal data class ChatCodeBlock(val start: Int, val endExclusive: Int, val language: String, val code: String)

internal fun parseChatCodeBlocks(source: String): List<ChatCodeBlock> {
    val blocks = mutableListOf<ChatCodeBlock>()
    var lineStart = 0
    val backtick = 96.toChar()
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
                    blocks += ChatCodeBlock(lineStart, closingEnd, info.trim().substringBefore(' ').ifBlank { "CODE" }, code)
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
 * One rendering and selection surface for every chat message.
 * Compose owns selection, so there is no AndroidView/TextView mode switch,
 * no manual Selection.setSelection call, and no competing native ActionMode.
 */
@Composable
internal fun ChatMessageRenderer(
    text: String,
    textColor: Color,
    clipboardManager: androidx.compose.ui.platform.ClipboardManager,
    dark: Boolean
) {
    val blocks = remember(text) { parseChatCodeBlocks(text) }
    SelectionContainer {
        if (blocks.isEmpty()) {
            Text(text, color = textColor, fontSize = 14.sp, lineHeight = 20.sp)
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                var cursor = 0
                blocks.forEach { block ->
                    val prose = text.substring(cursor, block.start).trim()
                    if (prose.isNotBlank()) {
                        Text(prose, color = textColor, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                    val code = block.code.trimEnd()
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = if (dark) Color(0xFF090D12) else Color(0xFFF0F3F7),
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (dark) Color(0xFF354052) else Color(0xFFDCE3ED)
                        )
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
                                    onClick = {
                                        clipboardManager.setText(AnnotatedString(code))
                                    }
                                ) {
                                    Text("复制代码", color = if (dark) Color(0xFF75A9FF) else Color(0xFF176BFF), fontSize = 11.sp)
                                }
                            }
                            Text(
                                code,
                                color = if (dark) Color(0xFFE2EAF2) else Color(0xFF1E293B),
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                    cursor = block.endExclusive
                }
                val tail = text.substring(cursor).trim()
                if (tail.isNotBlank()) {
                    Text(tail, color = textColor, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
        }
    }
}
