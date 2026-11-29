package com.hypercat.ai.agent

import android.content.Context
import java.util.Locale
import java.util.UUID

enum class AgentMemoryType(val storageKey: String) {
    USER_PREFERENCE("user_preference"),
    PROJECT("project"),
    EPISODIC("episodic"),
    FACT("fact"),
    EXPERIENCE("experience")
}

data class AgentMemory(
    val id: String,
    val type: AgentMemoryType,
    val content: String,
    val source: String,
    val confidence: Float,
    val createdAt: Long,
    val updatedAt: Long,
    val pinned: Boolean
)

data class AgentMemoryDraft(
    val type: AgentMemoryType,
    val content: String,
    val source: String,
    val confidence: Float = 0.8f,
    val pinned: Boolean = false
)

/**
 * Local-first memory service. Storage stays on-device and has no background sync.
 * The chat layer may selectively attach retrieved excerpts to a configured model request;
 * callers must supply source and confidence rather than treating model inference as fact.
 */
class AgentMemoryEngine(context: Context) {
    private val store = AgentLocalDataStore(context)

    fun remember(draft: AgentMemoryDraft): AgentMemory {
        val content = draft.content.trim()
        require(content.isNotEmpty()) { "Memory content cannot be blank" }
        require(content.length <= 12_000) { "Memory content is too long" }
        val now = System.currentTimeMillis()
        val normalized = content.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        val duplicate = store.memories().firstOrNull {
            runCatching { AgentLocalVault.decrypt(it.encryptedPayload) }
                .getOrNull()?.lowercase(Locale.ROOT)?.replace(Regex("\\s+"), " ") == normalized &&
                it.category == draft.type.storageKey
        }
        val id = duplicate?.id ?: UUID.randomUUID().toString()
        val record = AgentLocalDataStore.StoredEntry(
            id = id,
            category = draft.type.storageKey,
            encryptedPayload = AgentLocalVault.encrypt(content),
            source = draft.source.take(500),
            confidence = draft.confidence.coerceIn(0f, 1f),
            createdAt = duplicate?.createdAt ?: now,
            updatedAt = now,
            pinned = draft.pinned || duplicate?.pinned == true
        )
        store.putMemory(record)
        return record.toPublicMemory(content)
    }

    fun recall(query: String, limit: Int = 8): List<AgentMemory> {
        val terms = tokenize(query)
        if (terms.isEmpty()) return emptyList()
        return store.memories().mapNotNull { stored ->
            val content = runCatching { AgentLocalVault.decrypt(stored.encryptedPayload) }.getOrNull()
                ?: return@mapNotNull null
            val haystack = content.lowercase(Locale.ROOT)
            val matched = terms.count { haystack.contains(it) }
            if (matched == 0) return@mapNotNull null
            val coverage = matched.toFloat() / terms.size
            val recencyDays = ((System.currentTimeMillis() - stored.updatedAt).coerceAtLeast(0L) / 86_400_000L).toFloat()
            val recency = 1f / (1f + recencyDays / 30f)
            val score = (coverage * 0.65f + stored.confidence * 0.2f + recency * 0.15f) +
                if (stored.pinned) 0.2f else 0f
            AgentMemoryMatch(stored.toPublicMemory(content), score)
        }.sortedByDescending { it.score }.take(limit.coerceIn(1, 30)).map { it.memory }
    }

    fun recent(limit: Int = 30): List<AgentMemory> = store.memories(limit).mapNotNull { stored ->
        runCatching { stored.toPublicMemory(AgentLocalVault.decrypt(stored.encryptedPayload)) }.getOrNull()
    }

    /** Replace one confirmed memory while preserving its identity and original creation time. */
    fun update(id: String, draft: AgentMemoryDraft): AgentMemory {
        val current = store.memories().firstOrNull { it.id == id }
            ?: error("找不到要修改的长期记忆")
        val content = draft.content.trim()
        require(content.isNotEmpty()) { "Memory content cannot be blank" }
        require(content.length <= 12_000) { "Memory content is too long" }
        val now = System.currentTimeMillis()
        val replacement = current.copy(
            category = draft.type.storageKey,
            encryptedPayload = AgentLocalVault.encrypt(content),
            source = draft.source.take(500),
            confidence = draft.confidence.coerceIn(0f, 1f),
            updatedAt = now,
            pinned = draft.pinned
        )
        store.putMemory(replacement)
        return AgentMemory(
            replacement.id,
            draft.type,
            content,
            replacement.source,
            replacement.confidence,
            replacement.createdAt,
            replacement.updatedAt,
            replacement.pinned
        )
    }

    fun forget(id: String): Boolean = store.deleteMemory(id)

    fun forgetContent(content: String): Int {
        val target = content.trim()
        if (target.isEmpty()) return 0
        val matches = store.memories().filter { stored ->
            runCatching { AgentLocalVault.decrypt(stored.encryptedPayload) == target }.getOrDefault(false)
        }
        return matches.count { store.deleteMemory(it.id) }
    }

    fun clearAll() = store.clearMemories()

    private fun tokenize(value: String): List<String> {
        val normalized = value.lowercase(Locale.ROOT)
        val terms = linkedSetOf<String>()
        Regex("[a-z0-9_]{2,}").findAll(normalized).forEach { terms += it.value }
        Regex("[\\u4e00-\\u9fff]{2,}").findAll(normalized).forEach { match ->
            val phrase = match.value
            if (phrase.length <= 8) terms += phrase
            for (index in 0 until phrase.length - 1) terms += phrase.substring(index, index + 2)
        }
        return terms.take(32)
    }

    private data class AgentMemoryMatch(val memory: AgentMemory, val score: Float)

    private fun AgentLocalDataStore.StoredEntry.toPublicMemory(content: String) = AgentMemory(
        id, AgentMemoryType.entries.firstOrNull { it.storageKey == category } ?: AgentMemoryType.FACT,
        content, source, confidence, createdAt, updatedAt, pinned
    )
}
