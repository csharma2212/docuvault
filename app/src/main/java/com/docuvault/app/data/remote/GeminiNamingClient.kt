package com.docuvault.app.data.remote

import android.util.Log
import com.docuvault.app.domain.model.DocumentCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class GeminiNamingResult(
    val suggestedNameWithoutExt: String,
    val category: DocumentCategory,
    val subType: String,
    val reason: String
)

data class GeminiNamingCallResult(
    val naming: GeminiNamingResult?,
    val promptSent: String,
    val rawResponse: String,
    val isQuotaExhausted: Boolean = false
)

/**
 * Calls Google AI Studio (Gemini) using the user's own free-tier API key
 * to extract structured document metadata and choose an optimal filename.
 */
object GeminiNamingClient {

    private const val MODEL_URL =
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent"

    internal fun buildPrompt(
        extractedText: String,
        originalFileName: String,
        localCandidate: String
    ): String {
        val summarySent = extractedText.take(3000)
        return buildString {
            appendLine("You are a document naming assistant for an Android file organizer.")
            appendLine("MAIN INTENTION: The generated filename MUST accurately reflect the actual contents of the document (its true subject/person/object, issuing organization/agency/clinic, specific document type, and key date), rather than generic words or the old filename.")
            appendLine("Analyze the extracted text and return JSON with keys: suggested_name, category, sub_type, reason.")
            appendLine("Naming convention (NO file extension, underscore _ between PascalCase tokens):")
            appendLine("Template: <PersonFirstNameOrObject>_<ShortIssuerOrClinic>_<ShortDocType>_<DDMMMYY>")
            appendLine("Rules:")
            appendLine("1. Person/Object first: Use ONLY the person's FIRST name (e.g. Chandan, Charuvi) or object (e.g. UP70GC1986, DietPlan, BakedFishRecipes).")
            appendLine("2. Short Issuer/Hospital/Lab: Use short brand/agency/clinic names (e.g. Airtel, LPL, ILBS, Zerodha, EPFO, HDFCErgo, ICICI, LG, Avance, Municipal).")
            appendLine("3. Medical scans/prescriptions: Include both short Doctor and short Clinic/Hospital/Lab if present (e.g. Chandan_DrSaxena_NoidaMRI_CTScan_25Jul25).")
            appendLine("4. Date format MUST be DDMMMYY (e.g. 03Aug25, 23Oct26).")
            appendLine("5. NEVER include generic category prefixes (no Doc_, Medical_, Finance_, Identity_, Billing_, Property_, Travel_) and never duplicate tokens.")
            appendLine("6. category must be one of: Identity, Medical, Finance, Billing, Career, Property, Travel, Data, Other.")
            appendLine("Original filename: $originalFileName")
            appendLine("Local fallback candidate: $localCandidate")
            appendLine("Extracted document text (English/Hindi):")
            appendLine(summarySent)
        }
    }

    internal fun isQuotaExhaustedResponse(httpCode: Int, errorBody: String): Boolean {
        if (httpCode == 429) return true
        if (httpCode == 403 && (errorBody.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
                errorBody.contains("quota", ignoreCase = true))
        ) {
            return true
        }
        return false
    }

    suspend fun suggestFilename(
        apiKey: String,
        extractedText: String,
        originalFileName: String,
        localCandidate: String
    ): GeminiNamingResult? = suggestFilenameWithTrace(
        apiKey = apiKey,
        extractedText = extractedText,
        originalFileName = originalFileName,
        localCandidate = localCandidate
    ).naming

    suspend fun suggestFilenameWithTrace(
        apiKey: String,
        extractedText: String,
        originalFileName: String,
        localCandidate: String
    ): GeminiNamingCallResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext GeminiNamingCallResult(
                naming = null,
                promptSent = "",
                rawResponse = "No API key configured.",
                isQuotaExhausted = false
            )
        }
        val summarySent = extractedText.take(3000)
        Log.d(
            "GeminiNaming",
            "SUMMARY [$originalFileName] (${summarySent.length} chars): ${summarySent.take(300).replace('\n', ' ')}"
        )

        val prompt = buildPrompt(
            extractedText = extractedText,
            originalFileName = originalFileName,
            localCandidate = localCandidate
        )

        val body = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("temperature", 0.1)
            )
        }

        val backoffMs = listOf(4000L, 8000L)
        var lastError = "No response"
        var lastQuotaExhausted = false
        for (attempt in 0..backoffMs.size) {
            try {
                val url = URL("$MODEL_URL?key=${apiKey.trim()}")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 20_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }

                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }

                val code = conn.responseCode
                if (code in 200..299) {
                    val responseText = conn.inputStream.bufferedReader().use { it.readText() }
                    Log.d("GeminiNaming", "RESPONSE [$originalFileName]: ${responseText.take(500).replace('\n', ' ')}")
                    return@withContext GeminiNamingCallResult(
                        naming = parseGeminiResponse(responseText),
                        promptSent = prompt,
                        rawResponse = responseText,
                        isQuotaExhausted = false
                    )
                }

                val errBody = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
                lastError = "HTTP $code: $errBody"
                lastQuotaExhausted = isQuotaExhaustedResponse(code, errBody)
                Log.w("GeminiNaming", "ERROR [$originalFileName] HTTP $code (attempt ${attempt + 1}): ${errBody.take(300)}")

                if ((code == 429 || code == 503) && attempt < backoffMs.size) {
                    delay(backoffMs[attempt])
                    continue
                }
                return@withContext GeminiNamingCallResult(
                    naming = null,
                    promptSent = prompt,
                    rawResponse = lastError,
                    isQuotaExhausted = lastQuotaExhausted
                )
            } catch (e: Exception) {
                lastError = "Exception: ${e.message}"
                Log.e("GeminiNaming", "EXCEPTION [$originalFileName] (attempt ${attempt + 1}): ${e.message}")
                if (attempt < backoffMs.size) {
                    delay(backoffMs[attempt])
                    continue
                }
                return@withContext GeminiNamingCallResult(
                    naming = null,
                    promptSent = prompt,
                    rawResponse = lastError,
                    isQuotaExhausted = lastQuotaExhausted
                )
            }
        }
        return@withContext GeminiNamingCallResult(
            naming = null,
            promptSent = prompt,
            rawResponse = lastError,
            isQuotaExhausted = lastQuotaExhausted
        )
    }

    internal fun parseGeminiResponse(rawResponse: String): GeminiNamingResult? {
        return try {
            val root = JSONObject(rawResponse)
            val text = root.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")

            val parsed = JSONObject(text)
            val rawName = parsed.optString("suggested_name")
                .substringBeforeLast('.')
                .replace(Regex("""[^A-Za-z0-9_\-]"""), "_")
                .replace(Regex("""_+"""), "_")
                .trim('_')
            if (rawName.length < 5) return null

            val categoryStr = parsed.optString("category", "Other")
            val category = DocumentCategory.entries.firstOrNull {
                it.name.equals(categoryStr, ignoreCase = true) ||
                    it.displayName.equals(categoryStr, ignoreCase = true)
            } ?: DocumentCategory.OTHER

            GeminiNamingResult(
                suggestedNameWithoutExt = rawName,
                category = category,
                subType = parsed.optString("sub_type", category.displayName).ifBlank { category.displayName },
                reason = "Gemini AI Studio: ${parsed.optString("reason", "Classified from document content.")}"
            )
        } catch (_: Exception) {
            null
        }
    }
}
