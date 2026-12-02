package com.jarvis.core.domain.language

import com.jarvis.core.domain.model.SupportedLanguage

object LanguageDetector {
    private val marathiMarkers = setOf(
        "आहे", "आहेत", "नाही", "नाहीत", "मला", "तुम्ही", "करा", "कर", "उघडा", "उघड",
        "सांगा", "सांग", "माझं", "माझे", "माझा", "माझी", "तुझं", "तुझा", "तुझी",
        "कसे", "कसा", "कशी", "काय", "आम्ही", "वेळापत्रक", "लक्षात", "ठेव", "ठेवा",
        "किती", "चालू", "बंद", "माझ्या", "तुमचे", "आपण", "बघ", "दाखव", "दाखवा",
        "आता", "पुढे", "मागे", "होय", "नको", "पाहिजे", "करायचं", "करायचे"
    )
    private val hindiMarkers = setOf(
        "है", "हैं", "नहीं", "मुझे", "क्या", "कैसा", "कैसी", "कैसे", "मेरा", "मेरी", "मेरे",
        "करो", "बताओ", "बता", "तुम", "हम", "खोलो", "याद", "रखो", "रखना", "कितना", "कितनी",
        "दिखाओ", "समझाओ", "अभी", "हां", "हाँ", "चाहिए", "आप", "यह", "वह"
    )
    private val romanMarathiWords = setOf(
        "mala", "tula", "ahe", "aahe", "ahes", "aahes", "nahi", "kay", "kasa", "kashi", "kase",
        "sang", "sanga", "ugadh", "ughad", "thev", "lakshat", "mazha", "majha", "majhi", "majhe",
        "tuzha", "tujha", "tumhi", "amhi", "karaycha", "karayche", "kiti", "dakhav", "nako", "pahije"
    )
    private val hinglishWords = setOf(
        "kya", "karo", "batao", "bata", "kholo", "khol", "yaad", "mera", "meri", "mere",
        "aaj", "kal", "chalu", "band", "dikhao", "samjhao", "mujhe", "hum", "bhai", "haan",
        "kaise", "kab", "kahan", "kitna", "padhai", "subah", "raat", "baje", "rakhna", "hai"
    )

    fun detect(text: String, manualPreference: SupportedLanguage = SupportedLanguage.AUTO): SupportedLanguage {
        if (manualPreference != SupportedLanguage.AUTO) return manualPreference
        if (text.isBlank()) return SupportedLanguage.ENGLISH

        val hasDevanagari = text.any { it in '\u0900'..'\u097F' }
        val hasLatin = text.any { it in 'a'..'z' || it in 'A'..'Z' }

        if (hasDevanagari) {
            // 'ळ' (\u0933) is distinctively used in Marathi and absent from standard Hindi
            val hasMarathiLa = text.contains('\u0933')
            val tokens = text.split(Regex("[\\s,।?!.]+")).filter { it.isNotBlank() }
            var marathiScore = if (hasMarathiLa) 2 else 0
            var hindiScore = 0
            for (tok in tokens) {
                if (tok in marathiMarkers) marathiScore += 2
                else if (tok.endsWith("मध्ये") || tok.endsWith("च्या") || tok.endsWith("चे") || tok.endsWith("ची") || tok.endsWith("ला")) {
                    marathiScore += 1
                }
                if (tok in hindiMarkers) hindiScore += 2
            }
            return if (marathiScore > hindiScore) SupportedLanguage.MARATHI else SupportedLanguage.HINDI
        }

        if (hasLatin) {
            val words = text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotBlank() }
            val marathiHits = words.count { it in romanMarathiWords }
            val hinglishHits = words.count { it in hinglishWords }
            if (marathiHits >= 2 && marathiHits > hinglishHits) {
                return SupportedLanguage.MARATHI
            }
            if (words.size <= 4 && marathiHits >= 1 && marathiHits > hinglishHits && words.any { it in setOf("mala", "aahe", "ahes", "aahes", "lakshat", "ugadh", "mazha", "majha", "tumhi") }) {
                return SupportedLanguage.MARATHI
            }
            if (hinglishHits >= 2 || (words.size <= 4 && hinglishHits >= 1)) {
                return SupportedLanguage.HINGLISH
            }
        }
        return SupportedLanguage.ENGLISH
    }
}
