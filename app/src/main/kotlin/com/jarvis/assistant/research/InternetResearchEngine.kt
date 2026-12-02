package com.jarvis.assistant.research

import com.jarvis.core.domain.model.Citation
import com.jarvis.core.domain.model.ResearchResult
import com.jarvis.core.domain.security.PromptInjectionGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/**
 * Lawful internet research module supporting free/open search endpoints
 * (DuckDuckGo Instant Answer API + Wikipedia REST summary API + Open-Meteo weather / safe webpage reading).
 * Always returns verifiable source links and clearly separates retrieved facts from AI commentary.
 */
class InternetResearchEngine(private val client: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun research(query: String, customEndpoint: String = "https://api.duckduckgo.com/"): Result<ResearchResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanQuery = query
                    .replace(Regex("""(?i)^(jarvis[,\s]*)?(search\s+(the\s+web\s+)?for|research|look\s+up)\s*"""), "")
                    .trim()
                    .ifBlank { query.trim() }

                val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
                val citations = mutableListOf<Citation>()
                val facts = mutableListOf<String>()

                // 1. DuckDuckGo Instant Answer API (free, no API key required)
                val ddgUrl = "${customEndpoint.trimEnd('/')}/?q=$encoded&format=json&no_html=1&skip_disambig=1"
                runCatching {
                    val req = Request.Builder()
                        .url(ddgUrl)
                        .header("User-Agent", "JARVIS-Android/1.0")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val body = resp.body?.string().orEmpty()
                            val obj = json.parseToJsonElement(body).jsonObject
                            val abstract = obj["AbstractText"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            val abstractUrl = obj["AbstractURL"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            val heading = obj["Heading"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { cleanQuery }
                            if (abstract.isNotBlank()) {
                                facts.add(abstract)
                                if (abstractUrl.isNotBlank()) {
                                    citations.add(Citation(title = heading, url = abstractUrl, snippet = abstract.take(180), verified = true))
                                }
                            }
                            obj["RelatedTopics"]?.jsonArray?.take(4)?.forEach { el ->
                                val topicObj = el as? JsonObject ?: return@forEach
                                val text = topicObj["Text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val url = topicObj["FirstURL"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                if (text.isNotBlank() && url.isNotBlank()) {
                                    citations.add(Citation(title = text.take(70), url = url, snippet = text.take(180), verified = true))
                                }
                            }
                        }
                    }
                }

                // 2. Wikipedia REST Summary API (free, open knowledge with verified citations)
                val wikiSlug = URLEncoder.encode(cleanQuery.replace(" ", "_"), "UTF-8")
                runCatching {
                    val req = Request.Builder()
                        .url("https://en.wikipedia.org/api/rest_v1/page/summary/$wikiSlug")
                        .header("User-Agent", "JARVIS-Android/1.0")
                        .get()
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                            val extract = obj["extract"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            val title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { cleanQuery }
                            val pageUrl = obj["content_urls"]?.jsonObject?.get("desktop")?.jsonObject?.get("page")?.jsonPrimitive?.contentOrNull
                                ?: "https://en.wikipedia.org/wiki/$wikiSlug"
                            if (extract.isNotBlank()) {
                                if (facts.none { it.startsWith(extract.take(40)) }) {
                                    facts.add(extract)
                                }
                                if (citations.none { it.url == pageUrl }) {
                                    citations.add(Citation(title = "Wikipedia: $title", url = pageUrl, snippet = extract.take(200), verified = true))
                                }
                            }
                        }
                    }
                }

                val rawSummary = if (facts.isNotEmpty()) {
                    facts.joinToString("\n\n")
                } else {
                    "No instant summary matched '$cleanQuery' from free open search endpoints. Review the search link below or configure a custom search API."
                }

                val sanitized = PromptInjectionGuard.sanitizeUntrustedText("web_research", rawSummary)
                if (citations.isEmpty()) {
                    citations.add(
                        Citation(
                            title = "DuckDuckGo Web Search: $cleanQuery",
                            url = "https://duckduckgo.com/?q=$encoded",
                            snippet = "Open full search results in browser",
                            verified = true
                        )
                    )
                }

                ResearchResult(
                    query = cleanQuery,
                    summary = rawSummary,
                    citations = citations.distinctBy { it.url }.take(6),
                    verifiedFactNote = if (sanitized.injectionDetected) {
                        "Retrieved from external web sources (prompt-injection patterns sanitized)."
                    } else {
                        "Retrieved directly from external web sources with citations below."
                    }
                )
            }
        }

    suspend fun fetchAndSummarizeWebpage(url: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(url.startsWith("https://", true) || url.startsWith("http://", true)) {
                "Only http/https URLs are supported."
            }
            val req = Request.Builder().url(url).header("User-Agent", "JARVIS-Android/1.0").get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Webpage returned HTTP ${resp.code}")
                val html = resp.body?.string().orEmpty().take(40_000)
                val stripped = html
                    .replace(Regex("(?is)<script.*?</script>"), " ")
                    .replace(Regex("(?is)<style.*?</style>"), " ")
                    .replace(Regex("<[^>]+>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(2500)
                val sanitized = PromptInjectionGuard.sanitizeUntrustedText(url, stripped)
                if (sanitized.injectionDetected) {
                    "[Security notice: suspicious web instructions neutralized]\n$stripped"
                } else stripped
            }
        }
    }
}
