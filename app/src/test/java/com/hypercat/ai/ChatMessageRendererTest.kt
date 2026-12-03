package com.hypercat.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMessageRendererTest {
    @Test
    fun parsesEveryIndependentCodeBlockIncludingThirdAndFourth() {
        val source = "intro\n\n```kotlin\nval a = 1\n```\ntext between\n\n```python\nprint(2)\n```\n\n```json\n{\"ok\":true}\n```\nend\n\n```bash\necho done\n```"
        val blocks = parseChatCodeBlocks(source)
        assertEquals(4, blocks.size)
        assertEquals(listOf("kotlin", "python", "json", "bash"), blocks.map { it.language })
        assertEquals(listOf("val a = 1", "print(2)", "{\"ok\":true}", "echo done"), blocks.map { it.code })
        assertTrue(blocks.zipWithNext().all { (a, b) -> a.endExclusive <= b.start })
    }

    @Test
    fun supportsTildeFencesAndCrLf() {
        val source = "intro\r\n~~~json\r\n{\"ok\":true}\r\n~~~\r\nend"
        val blocks = parseChatCodeBlocks(source)
        assertEquals(1, blocks.size)
        assertEquals("json", blocks.single().language)
        assertEquals("{\"ok\":true}", blocks.single().code)
    }

    @Test
    fun ignoresUnclosedFence() {
        val source = "text\n```kotlin\nval unfinished = true"
        assertTrue(parseChatCodeBlocks(source).isEmpty())
    }

    @Test
    fun handlesAdjacentBlocksAndCodeContainingShortFenceRun() {
        val source = "````text\ninline ``` marker\n````\n```txt\nsecond\n```"
        val blocks = parseChatCodeBlocks(source)
        assertEquals(2, blocks.size)
        assertEquals("inline ``` marker", blocks[0].code)
        assertEquals("second", blocks[1].code)
    }
}
