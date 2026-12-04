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
    val isQuotaExhausted: Boolean = false,
    val isServiceUnavailable: Boolean = false,
    val modelUsed: String? = null
)

/**
 * Calls Google AI Studio (Gemini) using the user's own free-tier API key
 * to extract structured document metadata and choose an optimal filename.
 */
object GeminiNamingClient {

    internal const val PRIMARY_MODEL = "gemini-3.8-flash"

    internal val FALLBACK_MODELS = listOf(
        PRIMARY_MODEL,
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.0-flash"
    )

    private const val LIST_MODELS_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    private const val MODEL_CACHE_TTL_MS = 3_600_000L

    @Volatile
    private var cachedModelsKeyHash: Int = 0

    @Volatile
    private var cachedModelsAtMs: Long = 0L

    @Volatile
    private var cachedDiscoveredModels: List<String> = emptyList()

    internal fun modelEndpoint(model: String): String =
        "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"

    internal fun shouldFallbackToNextModel(httpCode: Int, errorBody: String): Boolean {
        return httpCode == 429 ||
            httpCode == 503 ||
            httpCode == 404 ||
            isQuotaExhaustedResponse(httpCode, errorBody)
    }

    internal fun parseAvailableModels(rawJson: String): List<String> {
        val excludedTokens = listOf("embedding", "tts", "image", "audio", "live", "robotics", "computer-use", "veo", "imagen", "aqa")
        return try {
            val modelsArray = JSONObject(rawJson).optJSONArray("models") ?: return emptyList()
            val candidates = mutableListOf<String>()
            for (i in 0 until modelsArray.length()) {
                val obj = modelsArray.optJSONObject(i) ?: continue
                val id = obj.optString("name").removePrefix("models/").trim()
                if (!id.startsWith("gemini-", ignoreCase = true)) continue
                if (excludedTokens.any { id.contains(it, ignoreCase = true) }) continue

                val methods = obj.optJSONArray("supportedGenerationMethods") ?: continue
                var supportsGenerate = false
                for (m in 0 until methods.length()) {
                    if (methods.optString(m) == "generateContent") {
                        supportsGenerate = true
                        break
                    }
                }
                if (supportsGenerate) {
                    candidates.add(id)
                }
            }
            val flashModels = candidates.filter { it.contains("flash", ignoreCase = true) }.sortedDescending()
            val otherModels = candidates.filterNot { it.contains("flash", ignoreCase = true) }.sortedDescending()
            (flashModels + otherModels).distinct()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun discoverFallbackModels(apiKey: String): List<String> {
        val keyHash = apiKey.trim().hashCode()
        val now = System.currentTimeMillis()
        if (cachedModelsKeyHash == keyHash &&
            cachedDiscoveredModels.isNotEmpty() &&
            now - cachedModelsAtMs < MODEL_CACHE_TTL_MS
        ) {
            return cachedDiscoveredModels
        }

        val discovered = runCatching {
            val url = URL("$LIST_MODELS_URL?key=${apiKey.trim()}")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 10_000
            }
            if (conn.responseCode in 200..299) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                parseAvailableModels(text)
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())

        val resolved = (discovered.ifEmpty { FALLBACK_MODELS })
            .filterNot { it.equals(PRIMARY_MODEL, ignoreCase = true) }
            .distinct()

        if (discovered.isNotEmpty()) {
            cachedModelsKeyHash = keyHash
            cachedModelsAtMs = now
            cachedDiscoveredModels = resolved
            Log.i("GeminiNaming", "Discovered live Gemini fallback models: $resolved")
        }
        return resolved
    }

    internal fun buildPrompt(
        extractedText: String,
        originalFileName: String,
        localCandidate: String,
        lockedCategory: String? = null,
        lockedDocType: String? = null
    ): String {
        val summarySent = extractedText.take(3000)
        return buildString {
            appendLine("You are a document naming assistant for an Android file organizer.")
            appendLine("MAIN INTENTION: The generated filename MUST accurately reflect the actual contents of the document (its true subject/person/object, issuing organization/agency/clinic, specific document type, and key date), rather than generic words or the old filename.")
            if (!lockedDocType.isNullOrBlank() && !lockedCategory.isNullOrBlank()) {
                appendLine("CONFIRMED DOCUMENT TYPE: $lockedDocType (Category: $lockedCategory). Do NOT reclassify this as another category or document type; extract the person/object, issuer/clinic, and date matching $lockedDocType.")
            }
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
        localCandidate: String,
        lockedCategory: String? = null,
        lockedDocType: String? = null
    ): GeminiNamingResult? = suggestFilenameWithTrace(
        apiKey = apiKey,
        extractedText = extractedText,
        originalFileName = originalFileName,
        localCandidate = localCandidate,
        lockedCategory = lockedCategory,
        lockedDocType = lockedDocType
    ).naming

    suspend fun suggestFilenameWithTrace(
        apiKey: String,
        extractedText: String,
        originalFileName: String,
        localCandidate: String,
        lockedCategory: String? = null,
        lockedDocType: String? = null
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
            localCandidate = localCandidate,
            lockedCategory = lockedCategory,
            lockedDocType = lockedDocType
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

        val errors = mutableListOf<String>()
        var anyQuotaExhausted = false
        var anyServiceUnavailable = false

        val modelsQueue = ArrayDeque<String>().apply { add(PRIMARY_MODEL) }
        var fallbacksLoaded = false

        while (modelsQueue.isNotEmpty()) {
            val model = modelsQueue.removeFirst()
            try {
                val url = URL("${modelEndpoint(model)}?key=${apiKey.trim()}")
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
                    Log.d("GeminiNaming", "RESPONSE [$originalFileName] ($model): ${responseText.take(500).replace('\n', ' ')}")
                    return@withContext GeminiNamingCallResult(
                        naming = parseGeminiResponse(responseText),
                        promptSent = prompt,
                        rawResponse = "Model: $model\n$responseText",
                        isQuotaExhausted = false,
                        isServiceUnavailable = false,
                        modelUsed = model
                    )
                }

                val errBody = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
                val errLine = "[$model] HTTP $code: $errBody"
                errors.add(errLine)
                Log.w("GeminiNaming", "ERROR [$originalFileName] $errLine")

                val quotaHit = isQuotaExhaustedResponse(code, errBody)
                if (quotaHit) anyQuotaExhausted = true
                if (code == 503 || code == 404) anyServiceUnavailable = true

                if (shouldFallbackToNextModel(code, errBody)) {
                    if (!fallbacksLoaded) {
                        fallbacksLoaded = true
                        discoverFallbackModels(apiKey).forEach { modelsQueue.addLast(it) }
                    }
                    continue
                }
                return@withContext GeminiNamingCallResult(
                    naming = null,
                    promptSent = prompt,
                    rawResponse = errors.joinToString("\n"),
                    isQuotaExhausted = false,
                    isServiceUnavailable = false
                )
            } catch (e: Exception) {
                val errLine = "[$model] Exception: ${e.message}"
                errors.add(errLine)
                Log.e("GeminiNaming", "EXCEPTION [$originalFileName] $errLine")
                anyServiceUnavailable = true
                if (!fallbacksLoaded) {
                    fallbacksLoaded = true
                    discoverFallbackModels(apiKey).forEach { modelsQueue.addLast(it) }
                }
            }
        }

        // Brief backoff only if every model hit 429/503 without succeeding
        if (anyQuotaExhausted || anyServiceUnavailable) {
            delay(2000L)
        }
        return@withContext GeminiNamingCallResult(
            naming = null,
            promptSent = prompt,
            rawResponse = errors.joinToString("\n").ifBlank { "No response" },
            isQuotaExhausted = anyQuotaExhausted,
            isServiceUnavailable = !anyQuotaExhausted && anyServiceUnavailable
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
            parseJsonPayload(text)
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseJsonPayload(jsonText: String): GeminiNamingResult? {
        return try {
            val trimmed = jsonText.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val parsed = JSONObject(trimmed)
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
