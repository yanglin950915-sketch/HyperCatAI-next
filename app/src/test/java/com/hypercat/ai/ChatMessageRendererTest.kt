package com.hypercat.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMessageRendererTest {
    @Test
    fun parsesEveryIndependentCodeBlock() {
        val source = "before\n\n```kotlin\nval a = 1\n```\ntext\n\n```python\nprint(2)\n```\nafter"
        val blocks = parseChatCodeBlocks(source)
        assertEquals(2, blocks.size)
        assertEquals("kotlin", blocks[0].language)
        assertEquals("val a = 1", blocks[0].code)
        assertEquals("python", blocks[1].language)
        assertEquals("print(2)", blocks[1].code)
        assertTrue(blocks[0].endExclusive <= blocks[1].start)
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
}
