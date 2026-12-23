package com.example.data.research

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.example.core.common.LanguageHelper
import com.example.data.ai.NyvoraAiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class ResearchResult(
    val success: Boolean,
    val summary: String,
    val sources: List<String> = emptyList(),
    val providerUsed: String
)

class WebResearchEngine(
    private val context: Context,
    private val aiClient: NyvoraAiClient
) {
    companion object {
        private const val TAG = "WebResearchEngine"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun searchAndSummarize(
        query: String,
        customProviderUrl: String,
        openUrl: String? = null
    ): ResearchResult = withContext(Dispatchers.IO) {
        if (!openUrl.isNullOrBlank()) {
            val opened = openWebPage(openUrl)
            return@withContext ResearchResult(
                success = opened,
                summary = if (opened) "Opened $openUrl in your browser." else "Unable to open URL: $openUrl",
                sources = listOf(openUrl),
                providerUsed = "System Browser Intent"
            )
        }

        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            return@withContext ResearchResult(false, "Please provide a search topic.", emptyList(), "None")
        }

        // If user configured a custom JSON search provider endpoint (e.g. SearXNG / custom search API)
        if (customProviderUrl.isNotBlank()) {
            val customAttempt = queryCustomProvider(customProviderUrl, cleanQuery)
            if (customAttempt != null) return@withContext customAttempt
        }

        // Default live HTTPS reference lookup via Wikipedia REST + DuckDuckGo Instant Answer API
        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
        val sources = mutableListOf<String>()
        val snippets = StringBuilder()

        // 1. DuckDuckGo Instant Answer JSON API
        runCatching {
            val req = Request.Builder()
                .url("https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1")
                .header("User-Agent", "NYVORA-Android-Agent/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val json = JSONObject(body)
                    val abstractText = json.optString("AbstractText")
                    val abstractUrl = json.optString("AbstractURL")
                    if (abstractText.isNotBlank()) {
                        snippets.appendLine("DuckDuckGo Abstract: $abstractText")
                        if (abstractUrl.isNotBlank()) sources.add(abstractUrl)
                    }
                    val related = json.optJSONArray("RelatedTopics")
                    if (related != null) {
                        for (i in 0 until minOf(4, related.length())) {
                            val item = related.optJSONObject(i) ?: continue
                            val txt = item.optString("Text")
                            val firstUrl = item.optString("FirstURL")
                            if (txt.isNotBlank()) snippets.appendLine("- $txt")
                            if (firstUrl.isNotBlank()) sources.add(firstUrl)
                        }
                    }
                }
            }
        }.onFailure { Log.w(TAG, "DDG lookup failed", it) }

        // 2. Wikipedia OpenSearch / Search API
        runCatching {
            val req = Request.Builder()
                .url("https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&format=json&srlimit=3")
                .header("User-Agent", "NYVORA-Android-Agent/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val arr = json.optJSONObject("query")?.optJSONArray("search")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            val title = item.optString("title")
                            val snippet = item.optString("snippet").replace(Regex("<[^>]*>"), "")
                            val ts = item.optString("timestamp")
                            if (title.isNotBlank()) {
                                val url = "https://en.wikipedia.org/wiki/${title.replace(' ', '_')}"
                                snippets.appendLine("Wikipedia ($title, updated $ts): $snippet")
                                sources.add(url)
                            }
                        }
                    }
                }
            }
        }.onFailure { Log.w(TAG, "Wikipedia lookup failed", it) }

        if (snippets.isBlank()) {
            return@withContext ResearchResult(
                success = false,
                summary = "No live search snippets returned for \"$cleanQuery\". You can configure a custom search API URL in Advanced Settings, or I can open Google Search directly in Chrome.",
                sources = listOf("https://www.google.com/search?q=$encoded"),
                providerUsed = "Wikipedia & DuckDuckGo Instant API (no match)"
            )
        }

        val detected = LanguageHelper.detectLanguage(cleanQuery)
        val summary = runCatching {
            aiClient.summarizeResearch(cleanQuery, snippets.toString(), detected)
        }.getOrElse {
            "Live snippets retrieved:\n$snippets"
        }

        ResearchResult(
            success = true,
            summary = summary,
            sources = sources.distinct().take(5),
            providerUsed = "DuckDuckGo Instant + Wikipedia API"
        )
    }

    private fun queryCustomProvider(baseUrl: String, query: String): ResearchResult? {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val finalUrl = if (baseUrl.contains("{query}")) {
                baseUrl.replace("{query}", encoded)
            } else {
                val sep = if (baseUrl.contains("?")) "&" else "?"
                "$baseUrl${sep}q=$encoded&format=json"
            }
            val req = Request.Builder().url(finalUrl).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string().orEmpty().take(3500)
                ResearchResult(
                    success = true,
                    summary = raw,
                    sources = listOf(finalUrl),
                    providerUsed = "Custom Search Provider"
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Custom provider query failed", e)
            null
        }
    }

    fun openWebPage(url: String): Boolean {
        return try {
            val normalized = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open webpage $url", e)
            false
        }
    }
}
