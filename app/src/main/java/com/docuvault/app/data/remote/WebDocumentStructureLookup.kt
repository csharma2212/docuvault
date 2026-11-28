package com.docuvault.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Free, keyless internet lookup (DuckDuckGo Instant Answer API) to identify
 * unfamiliar document types or technical terms when no Gemini API key is configured.
 * Strips digits/emails/PII before sending topic keywords.
 */
object WebDocumentStructureLookup {

    suspend fun lookupDocumentTopic(extractedText: String): String? = withContext(Dispatchers.IO) {
        val query = buildSafeTopicQuery(extractedText) ?: return@withContext null
        return@withContext try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = URL("https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 4000
                setRequestProperty("User-Agent", "DocuVault/1.1")
            }
            if (conn.responseCode !in 200..299) return@withContext null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            json.optString("Heading").takeIf { it.isNotBlank() && it.length <= 40 }
        } catch (_: Exception) {
            null
        }
    }

    internal fun buildSafeTopicQuery(extractedText: String): String? {
        val cleaned = extractedText
            .replace(Regex("""\b[\w.%+-]+@[\w.-]+\.[A-Za-z]{2,}\b"""), " ")
            .replace(Regex("""https?://\S+"""), " ")
            .replace(Regex("""\b\d[\d\-/]*\b"""), " ")

        val stopWords = setOf(
            "the", "and", "for", "with", "this", "that", "from", "your", "have", "are", "was",
            "please", "refer", "page", "date", "time", "name", "address", "mobile", "phone",
            "email", "total", "amount", "apply", "more", "details", "visit", "dear", "sir", "madam"
        )

        val keywords = cleaned.split(Regex("""[^A-Za-z]+"""))
            .map { it.trim() }
            .filter { it.length in 3..20 && it.lowercase() !in stopWords }
            .distinct()
            .take(4)

        return if (keywords.size >= 2) keywords.joinToString(" ") else null
    }
}
