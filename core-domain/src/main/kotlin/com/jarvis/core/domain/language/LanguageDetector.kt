package com.jarvis.core.domain.language

import com.jarvis.core.domain.model.SupportedLanguage

object LanguageDetector {
    private val marathiMarkers = setOf(
        "आहे", "आहेत", "नाही", "मला", "तुम्ही", "करा", "उघडा", "सांगा", "माझं", "माझे", "कसे", "काय", "आम्ही", "वेळापत्रक"
    )
    private val hindiMarkers = setOf(
        "है", "हैं", "नहीं", "मुझे", "क्या", "कैसा", "कैसी", "कैसे", "मेरा", "मेरी", "करो", "बताओ", "तुम", "हम"
    )
    private val hinglishWords = setOf(
        "kya", "karo", "kar", "batao", "bata", "kholo", "khol", "yaad", "mera", "meri", "mere",
        "aaj", "kal", "chalu", "band", "dikhao", "samjhao", "mujhe", "hum", "bhai", "haan", "nahi",
        "kaise", "kab", "kahan", "kitna", "padhai", "subah", "raat", "baje"
    )

    fun detect(text: String, manualPreference: SupportedLanguage = SupportedLanguage.AUTO): SupportedLanguage {
        if (manualPreference != SupportedLanguage.AUTO) return manualPreference
        if (text.isBlank()) return SupportedLanguage.ENGLISH

        val hasDevanagari = text.any { it in '\u0900'..'\u097F' }
        val hasLatin = text.any { it in 'a'..'z' || it in 'A'..'Z' }

        if (hasDevanagari) {
            val tokens = text.split(Regex("[\\s,।?!.]+")).filter { it.isNotBlank() }.toSet()
            val marathiHits = tokens.count { it in marathiMarkers }
            val hindiHits = tokens.count { it in hindiMarkers }
            return if (marathiHits > hindiHits) SupportedLanguage.MARATHI else SupportedLanguage.HINDI
        }

        if (hasLatin) {
            val words = text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotBlank() }
            val hinglishHits = words.count { it in hinglishWords }
            if (hinglishHits >= 2 || (words.size <= 4 && hinglishHits >= 1)) {
                return SupportedLanguage.HINGLISH
            }
        }
        return SupportedLanguage.ENGLISH
    }
}
