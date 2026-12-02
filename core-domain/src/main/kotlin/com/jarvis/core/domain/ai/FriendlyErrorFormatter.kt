package com.jarvis.core.domain.ai

/**
 * Translates raw HTTP / JSON / network exceptions from AI providers into concise,
 * respectful, human-readable messages that are safe to display and speak via TTS.
 */
object FriendlyErrorFormatter {
    fun formatProviderError(
        providerName: String,
        httpCode: Int?,
        rawBody: String? = null,
        exceptionMessage: String? = null
    ): String {
        val bodyLower = rawBody.orEmpty().lowercase()
        return when {
            httpCode == 401 || httpCode == 403 ->
                "$providerName authentication failed. Please verify your API key in API Provider Settings."
            httpCode == 404 || bodyLower.contains("decommissioned") || bodyLower.contains("model_not_found") || bodyLower.contains("does not exist") ->
                "The selected model on $providerName is unavailable or discontinued. Open AI APIs and tap 'Discover Models' to choose an active model."
            httpCode == 429 || bodyLower.contains("rate limit") || bodyLower.contains("quota") ->
                "$providerName is temporarily rate-limited. Wait a moment, switch providers, or use offline mode."
            httpCode != null && httpCode >= 500 ->
                "$providerName is experiencing temporary server issues (HTTP $httpCode). Please try again shortly."
            httpCode == 400 ->
                "$providerName rejected the request format. Check the selected model ID and endpoint URL in API Provider Settings."
            !exceptionMessage.isNullOrBlank() ->
                "Unable to reach $providerName right now. Check your internet connection or switch to Local Offline Mode."
            else ->
                "$providerName could not complete the request. Please verify your provider settings."
        }
    }

    /** Strips any accidental JSON blobs or URLs before speaking a message via TTS */
    fun sanitizeForSpeech(text: String): String {
        return text
            .replace(Regex("""\{[^{}]{12,}\}"""), "")
            .replace(Regex("""HTTP\s+\d{3}:\s*\{.*\}""", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("""[*#`_]"""), "")
            .replace(Regex("""https?://\S+"""), "the link")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
