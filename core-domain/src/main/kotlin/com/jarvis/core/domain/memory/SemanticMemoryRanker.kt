package com.jarvis.core.domain.memory

import com.jarvis.core.domain.model.MemoryItem
import com.jarvis.core.domain.model.MemorySearchQuery
import kotlin.math.sqrt

/**
 * Lightweight, 100% offline semantic + keyword + category + date ranking engine
 * using normalized token + character trigram cosine similarity (zero extra RAM).
 */
object SemanticMemoryRanker {

    fun search(items: List<MemoryItem>, query: MemorySearchQuery, nowMs: Long = System.currentTimeMillis()): List<MemoryItem> {
        val filtered = items.filter { item ->
            val notExpired = item.expiresAtMs == null || item.expiresAtMs > nowMs
            val catMatch = query.category == null || item.category == query.category
            val fromMatch = query.fromTimestampMs == null || item.createdAtMs >= query.fromTimestampMs
            val toMatch = query.toTimestampMs == null || item.createdAtMs <= query.toTimestampMs
            notExpired && catMatch && fromMatch && toMatch
        }

        if (query.text.isBlank()) {
            return filtered
                .sortedWith(compareByDescending<MemoryItem> { it.importance }.thenByDescending { it.updatedAtMs })
                .take(query.limit)
        }

        val qVec = featureVector(query.text)
        val qLower = query.text.lowercase()

        return filtered
            .map { item ->
                val combined = "${item.title} ${item.content} ${item.tags.joinToString(" ")} ${item.category.displayName}"
                val cosine = cosineSimilarity(qVec, featureVector(combined))
                val exactBoost = if (combined.lowercase().contains(qLower)) 0.35 else 0.0
                val importanceBoost = (item.importance / 5.0) * 0.1
                val score = cosine + exactBoost + importanceBoost
                item to score
            }
            .filter { (_, score) -> score >= 0.12 }
            .sortedByDescending { it.second }
            .take(query.limit)
            .map { it.first }
    }

    private fun featureVector(text: String): Map<String, Double> {
        val map = mutableMapOf<String, Double>()
        val clean = text.lowercase().replace(Regex("[^a-z0-9\\u0900-\\u097F\\s]"), " ")
        val tokens = clean.split(Regex("\\s+")).filter { it.length >= 2 }
        for (tok in tokens) {
            map[tok] = (map[tok] ?: 0.0) + 1.5
            if (tok.length >= 3) {
                for (i in 0..tok.length - 3) {
                    val tri = "#${tok.substring(i, i + 3)}"
                    map[tri] = (map[tri] ?: 0.0) + 0.5
                }
            }
        }
        return map
    }

    private fun cosineSimilarity(a: Map<String, Double>, b: Map<String, Double>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for ((k, v) in a) {
            normA += v * v
            b[k]?.let { dot += v * it }
        }
        for (v in b.values) normB += v * v
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom == 0.0) 0.0 else dot / denom
    }
}
