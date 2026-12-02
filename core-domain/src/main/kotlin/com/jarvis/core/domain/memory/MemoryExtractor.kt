package com.jarvis.core.domain.memory

import com.jarvis.core.domain.model.MemoryCategory
import com.jarvis.core.domain.model.MemoryItem

/**
 * Clean natural-language memory extractor that removes voice/chat trigger wrappers
 * across English, Hindi, Marathi, and Hinglish and builds concise titles + categories.
 */
object MemoryExtractor {
    private val leadingTriggerRegex = Regex(
        """(?i)^(hey\s+)?(jarvis[,\s:;-]*)?(please\s+|kindly\s+)?(remember\s+(that|this|to)?|don'?t\s+forget\s+(that|this|to)?|note\s+(that|down)?|save\s+(this|in\s+memory)?|yaad\s+rakh(na|o)?(\s+ki)?|याद\s+रख(ना|ो)?(\s+कि)?|लक्षात\s+ठेव(ा)?(\s+की)?)\s*[:,-]?\s*"""
    )
    private val trailingTriggerRegex = Regex(
        """(?i)\s*(yaad\s+rakh(na|o)?|याद\s+रख(ना|ो)?|लक्षात\s+ठेव(ा)?|remember\s+this)\s*[.!]?$"""
    )

    fun extract(rawText: String): MemoryItem {
        val stripped = rawText
            .trim()
            .replace(leadingTriggerRegex, "")
            .replace(trailingTriggerRegex, "")
            .trim()
            .trim('"', '\'', '.', ' ')

        val cleanContent = stripped.ifBlank { rawText.trim() }
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

        val category = inferCategory(cleanContent)
        val title = buildConciseTitle(cleanContent, category)
        val tags = extractTags(cleanContent, category)

        return MemoryItem(
            title = title,
            content = cleanContent,
            category = category,
            tags = tags,
            importance = if (category in setOf(MemoryCategory.GOAL, MemoryCategory.PROJECT, MemoryCategory.PREFERENCE)) 4 else 3
        )
    }

    private fun inferCategory(text: String): MemoryCategory {
        val lower = text.lowercase()
        return when {
            listOf("prefer", "favorite", "favourite", "i like", "love ", "pasand", "आवडते", "पसंद").any { lower.contains(it) } -> MemoryCategory.PREFERENCE
            listOf("project", "working on", "building", "app ", "repo", "code").any { lower.contains(it) } -> MemoryCategory.PROJECT
            listOf("goal", "exam", "test", "deadline", "study", "target", "interview").any { lower.contains(it) } -> MemoryCategory.GOAL
            listOf("friend", "mom", "dad", "mother", "father", "brother", "sister", "colleague", "birthday", "name is").any { lower.contains(it) } -> MemoryCategory.PERSON
            listOf("today", "yesterday", "diary", "journal").any { lower.contains(it) } -> MemoryCategory.DIARY
            else -> MemoryCategory.FACT
        }
    }

    private fun buildConciseTitle(content: String, category: MemoryCategory): String {
        val lower = content.lowercase()
        when {
            lower.contains("my name is ") -> {
                val name = content.substringAfter("name is ", "").substringBefore(".").trim().take(28)
                if (name.isNotBlank()) return "User Name: $name"
            }
            lower.contains("exam") -> return "Exam Schedule"
            lower.contains("birthday") -> return "Birthday Note"
        }
        val words = content.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size <= 5 && content.length <= 36) return content
        val sb = StringBuilder()
        for (w in words) {
            if (sb.length + w.length + 1 > 34) break
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(w)
        }
        return sb.toString().ifBlank { category.displayName }
    }

    private fun extractTags(content: String, category: MemoryCategory): List<String> {
        val stopwords = setOf("the", "and", "that", "this", "with", "from", "have", "will", "your", "about", "into", "mera", "meri", "ahe")
        val keywords = content.lowercase()
            .split(Regex("[^a-z0-9\\u0900-\\u097F]+"))
            .filter { it.length >= 4 && it !in stopwords }
            .distinct()
            .take(4)
        return (listOf(category.name.lowercase()) + keywords).distinct()
    }
}
