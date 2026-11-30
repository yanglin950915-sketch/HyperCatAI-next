package com.hypercat.ai.agent

import android.content.Context
import java.util.Locale
import java.util.UUID
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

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
    private val embeddingEngine = AgentLocalEmbeddingEngine(context)
    private val embeddingPrefs = context.applicationContext.getSharedPreferences("hypercat_knowledge_vectors", Context.MODE_PRIVATE)

    fun embeddingStatus(): String = embeddingEngine.status()
    fun installEmbeddingModel(uri: android.net.Uri): String = embeddingEngine.installModel(uri)
    fun removeEmbeddingModel(): Boolean = embeddingEngine.removeModel()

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
        val queryVector = embeddingEngine.vector(query, isQuery = true)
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
            if (total == 0 && queryVector == null) return@mapNotNull null
            val lexical = ((titleMatches * 2f + bodyMatches) / (terms.size * 3f)).coerceIn(0f, 1f)
            val ngram = ngramCosine(query.lowercase(Locale.ROOT), (title + " " + body).lowercase(Locale.ROOT))
            val chunkList = chunkText(body)
            val vectorScores = if (queryVector != null) {
                val cached = loadVectors(item.id, item.updatedAt, embeddingEngine.modelRevision())
                val pairs = cached ?: chunkList.mapNotNull { chunk ->
                    embeddingEngine.vector(chunk, isQuery = false, title = title)?.let { vector -> chunk to vector }
                }.also { generated ->
                    if (generated.isNotEmpty()) saveVectors(item.id, item.updatedAt, embeddingEngine.modelRevision(), generated)
                }
                pairs.mapNotNull { (chunk, vector) ->
                    cosine(queryVector, vector)?.let { it to chunk }
                }
            } else emptyList()
            val bestVector = vectorScores.maxByOrNull { it.first }
            val embeddingScore = bestVector?.first?.coerceIn(0f, 1f)
            val relevance = if (embeddingScore != null) {
                lexical * 0.15f + ngram * 0.10f + embeddingScore * 0.75f
            } else {
                lexical * 0.7f + ngram * 0.3f
            }.coerceIn(0f, 1f)
            if (relevance < 0.025f) return@mapNotNull null
            val firstMatch = if (bestVector != null) body.indexOf(bestVector.second).takeIf { it >= 0 }
                ?: terms.map { bodyText.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: 0
                else terms.map { bodyText.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: 0
            val start = (firstMatch - 100).coerceAtLeast(0)
            val end = (firstMatch + 420).coerceAtMost(body.length)
            AgentKnowledgeHit(
                item.id, title, body.substring(start, end).trim(), item.source,
                AgentKnowledgeSourceType.entries.firstOrNull { it.key == item.sourceType }
                    ?: AgentKnowledgeSourceType.IMPORTED_TEXT,
                relevance.coerceIn(0f, 1f)
            )
        }.sortedByDescending { it.relevance }.take(limit.coerceIn(1, 20))
    }

    /** Lists all indexed documents, including documents that do not match a search query. */
    fun documents(limit: Int = 500): List<AgentKnowledgeDocument> =
        store.knowledge(limit).mapNotNull { item ->
            val title = runCatching { AgentLocalVault.decrypt(item.encryptedTitle) }.getOrNull()
                ?: return@mapNotNull null
            val content = runCatching { AgentLocalVault.decrypt(item.encryptedBody) }.getOrNull()
                ?: return@mapNotNull null
            AgentKnowledgeDocument(item.id, title, content.take(600), item.source,
                AgentKnowledgeSourceType.entries.firstOrNull { it.key == item.sourceType } ?: AgentKnowledgeSourceType.IMPORTED_TEXT,
                item.updatedAt)
        }

    fun remove(documentId: String): Boolean {
        val removed = store.deleteKnowledge(documentId)
        if (removed) embeddingPrefs.edit().also { editor ->
            embeddingPrefs.all.keys.filter { it.startsWith("vectors_${documentId}_") }.forEach(editor::remove)
        }.apply()
        return removed
    }

    fun clearAll(): Int {
        val count = store.knowledge(500).size
        store.clearKnowledge()
        embeddingPrefs.edit().also { editor ->
            embeddingPrefs.all.keys.filter { it.startsWith("vectors_") }.forEach(editor::remove)
        }.apply()
        return count
    }

    private fun chunkText(body: String): List<String> {
        val size = 900
        val overlap = 140
        val chunks = mutableListOf<String>()
        var start = 0
        while (start < body.length && chunks.size < 80) {
            val end = (start + size).coerceAtMost(body.length)
            chunks += body.substring(start, end)
            if (end == body.length) break
            start = end - overlap
        }
        return chunks
    }

    private fun loadVectors(id: String, updatedAt: Long, modelRevision: Long): List<Pair<String, FloatArray>>? = runCatching {
        val key = "vectors_${id}_${updatedAt}_${modelRevision}"
        val encoded = embeddingPrefs.getString(key, null) ?: return null
        val json = AgentLocalVault.decrypt(Base64.decode(encoded, Base64.NO_WRAP))
        val array = JSONArray(json)
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val vector = item.getJSONArray("vector")
            item.getString("chunk") to FloatArray(vector.length()) { vector.getDouble(it).toFloat() }
        }
    }.getOrNull()

    private fun saveVectors(id: String, updatedAt: Long, modelRevision: Long, vectors: List<Pair<String, FloatArray>>) {
        runCatching {
            val json = JSONArray()
            vectors.forEach { (chunk, vector) ->
                json.put(JSONObject().put("chunk", chunk).put("vector", JSONArray().also { values ->
                    vector.forEach { values.put(it.toDouble()) }
                }))
            }
            val encrypted = AgentLocalVault.encrypt(json.toString())
            embeddingPrefs.edit().putString(
                "vectors_${id}_${updatedAt}_${modelRevision}",
                Base64.encodeToString(encrypted, Base64.NO_WRAP)
            ).apply()
        }
    }

    private fun cosine(left: FloatArray, right: FloatArray): Float? {
        if (left.size != right.size || left.isEmpty()) return null
        var dot = 0.0
        var normLeft = 0.0
        var normRight = 0.0
        for (index in left.indices) {
            val a = left[index].toDouble()
            val b = right[index].toDouble()
            dot += a * b
            normLeft += a * a
            normRight += b * b
        }
        if (normLeft <= 0.0 || normRight <= 0.0) return null
        return (dot / (kotlin.math.sqrt(normLeft) * kotlin.math.sqrt(normRight))).toFloat()
    }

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
