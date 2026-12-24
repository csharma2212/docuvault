package com.docuvault.app.domain.taxonomy

import com.docuvault.app.data.remote.GeminiNamingResult

/**
 * Post-LLM consistency validator that prevents an LLM-suggested filename from
 * contradicting strong document anchors (e.g., naming an Aadhaar card as Insurance).
 */
object NamingConsistencyGuard {

    private val genericCategoryPrefixes = setOf(
        "doc", "document", "medical", "finance", "identity", "billing",
        "property", "travel", "data", "other", "career"
    )

    fun verifyOrCorrect(
        extractedText: String,
        llmResult: GeminiNamingResult,
        localFallback: ClassificationResult
    ): GeminiNamingResult {
        // Always choose the exact same canonical name for recognized document types
        // irrespective of whether processed locally or via API.
        if (!localFallback.isLowConfidence) {
            return GeminiNamingResult(
                suggestedNameWithoutExt = localFallback.proposedNameWithoutExt,
                category = localFallback.category,
                subType = localFallback.subType.ifBlank { llmResult.subType },
                reason = llmResult.reason.ifBlank { localFallback.reason }
            )
        }

        val anchor = DocumentAnchorDetector.detectStrongAnchor(extractedText)
        if (anchor != null) {
            val normalizedName = llmResult.suggestedNameWithoutExt.lowercase()
            val hasForbiddenToken = anchor.forbiddenTokens.any { normalizedName.contains(it) }
            val categoryMismatch = llmResult.category != anchor.category
            val missingRequiredToken = anchor.requiredTokens.isNotEmpty() &&
                anchor.requiredTokens.none { normalizedName.contains(it) }

            if (hasForbiddenToken || categoryMismatch || missingRequiredToken) {
                val correctedName = localFallback.proposedNameWithoutExt
                return GeminiNamingResult(
                    suggestedNameWithoutExt = correctedName,
                    category = anchor.category,
                    subType = localFallback.subType.ifBlank { anchor.docType },
                    reason = "Consistency Guard (${anchor.docType}): Corrected '${llmResult.suggestedNameWithoutExt}' -> '$correctedName'."
                )
            }
        }

        val normalizedLlmName = normalizeName(llmResult.suggestedNameWithoutExt)
            .ifBlank { localFallback.proposedNameWithoutExt }
        return llmResult.copy(suggestedNameWithoutExt = normalizedLlmName)
    }

    private fun normalizeName(rawName: String): String {
        val tokens = rawName
            .substringBeforeLast('.')
            .replace(Regex("""[^A-Za-z0-9_\-]"""), "_")
            .split('_')
            .filter { it.isNotBlank() }

        val withoutGenericPrefix = if (tokens.size > 1 && tokens.first().lowercase() in genericCategoryPrefixes) {
            tokens.drop(1)
        } else {
            tokens
        }

        val seen = HashSet<String>()
        val deduped = mutableListOf<String>()
        for (token in withoutGenericPrefix) {
            if (seen.add(token.lowercase())) {
                deduped.add(token)
            }
        }
        return deduped.joinToString("_")
    }
}
