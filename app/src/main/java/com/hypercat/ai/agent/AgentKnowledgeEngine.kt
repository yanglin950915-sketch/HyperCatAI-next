package com.hypercat.ai.agent

import android.content.Context
import java.util.Locale
import java.util.UUID

enum class AgentKnowledgeSourceType(val key: String) {
    USER_DOCUMENT("user_document"),
    NOTE("note"),
    IMPORTED_TEXT("imported_text")
}

data class AgentKnowledgeDocument(
    val id: String,
    val title: String,
    val content: String,
    val source: String,
    val sourceType: AgentKnowledgeSourceType,
    val updatedAt: Long
)

data class AgentKnowledgeHit(
    val documentId: String,
    val title: String,
    val excerpt: String,
    val source: String,
    val sourceType: AgentKnowledgeSourceType,
    val relevance: Float
)

/** Local-only knowledge library. Retrieval always returns source metadata for citation. */
class AgentKnowledgeEngine(context: Context) {
    private val store = AgentLocalDataStore(context)

    fun indexText(
        title: String,
        content: String,
        source: String,
        sourceType: AgentKnowledgeSourceType = AgentKnowledgeSourceType.IMPORTED_TEXT
    ): String {
        val safeTitle = title.trim().ifBlank { "未命名资料" }.take(300)
        val safeContent = content.trim()
        require(safeContent.isNotEmpty()) { "Knowledge content cannot be blank" }
        require(safeContent.length <= 500_000) { "Knowledge document exceeds the local indexing limit" }
        val id = UUID.randomUUID().toString()
        store.putKnowledge(
            AgentLocalDataStore.StoredKnowledge(
                id = id,
                encryptedTitle = AgentLocalVault.encrypt(safeTitle),
                encryptedBody = AgentLocalVault.encrypt(safeContent),
                source = source.take(1000),
                sourceType = sourceType.key,
                updatedAt = System.currentTimeMillis()
            )
        )
        return id
    }

    fun search(query: String, limit: Int = 5): List<AgentKnowledgeHit> {
        val terms = tokenize(query)
        if (terms.isEmpty()) return emptyList()
        return store.knowledge().mapNotNull { item ->
            val title = runCatching { AgentLocalVault.decrypt(item.encryptedTitle) }.getOrNull()
                ?: return@mapNotNull null
            val body = runCatching { AgentLocalVault.decrypt(item.encryptedBody) }.getOrNull()
                ?: return@mapNotNull null
            val titleText = title.lowercase(Locale.ROOT)
            val bodyText = body.lowercase(Locale.ROOT)
            val titleMatches = terms.count { titleText.contains(it) }
            val bodyMatches = terms.count { bodyText.contains(it) }
            val total = titleMatches + bodyMatches
            if (total == 0) return@mapNotNull null
            val lexical = ((titleMatches * 2f + bodyMatches) / (terms.size * 3f)).coerceIn(0f, 1f)
            // Character n-gram cosine adds a local semantic-like signal for inflections and
            // Chinese phrase variants without sending document text to an embedding service.
            val semantic = ngramCosine(query.lowercase(Locale.ROOT), (title + " " + body).lowercase(Locale.ROOT))
            val relevance = (lexical * 0.7f + semantic * 0.3f).coerceIn(0f, 1f)
            if (relevance < 0.025f) return@mapNotNull null
            val firstMatch = terms.map { bodyText.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: 0
            val start = (firstMatch - 100).coerceAtLeast(0)
            val end = (firstMatch + 260).coerceAtMost(body.length)
            AgentKnowledgeHit(
                item.id, title, body.substring(start, end).trim(), item.source,
                AgentKnowledgeSourceType.entries.firstOrNull { it.key == item.sourceType }
                    ?: AgentKnowledgeSourceType.IMPORTED_TEXT,
                relevance.coerceIn(0f, 1f)
            )
        }.sortedByDescending { it.relevance }.take(limit.coerceIn(1, 20))
    }

    fun remove(documentId: String): Boolean = store.deleteKnowledge(documentId)

    private fun ngramCosine(left: String, right: String): Float {
        fun vector(value: String): Map<String, Float> {
            val normalized = value.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
            val grams = linkedMapOf<String, Float>()
            val compact = normalized.filterNot(Char::isWhitespace)
            for (size in 1..2) {
                for (index in 0..(compact.length - size).coerceAtLeast(-1)) {
                    if (index + size <= compact.length) {
                        val gram = compact.substring(index, index + size)
                        grams[gram] = (grams[gram] ?: 0f) + 1f
                    }
                }
            }
            return grams
        }
        val a = vector(left)
        val b = vector(right)
        if (a.isEmpty() || b.isEmpty()) return 0f
        val dot = a.entries.sumOf { (key, value) -> (value * (b[key] ?: 0f)).toDouble() }
        val normA = kotlin.math.sqrt(a.values.sumOf { (it * it).toDouble() })
        val normB = kotlin.math.sqrt(b.values.sumOf { (it * it).toDouble() })
        return if (normA == 0.0 || normB == 0.0) 0f else (dot / (normA * normB)).toFloat()
    }

    private fun tokenize(value: String): List<String> {
        val normalized = value.lowercase(Locale.ROOT)
        val terms = linkedSetOf<String>()
        Regex("[a-z0-9_]{2,}").findAll(normalized).forEach { terms += it.value }
        Regex("[\\u4e00-\\u9fff]{2,}").findAll(normalized).forEach { match ->
            val phrase = match.value
            if (phrase.length <= 8) terms += phrase
            for (index in 0 until phrase.length - 1) terms += phrase.substring(index, index + 2)
        }
        return terms.take(40)
    }
}
