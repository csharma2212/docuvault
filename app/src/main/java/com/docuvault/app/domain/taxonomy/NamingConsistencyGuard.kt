package com.docuvault.app.domain.taxonomy

import com.docuvault.app.data.remote.GeminiNamingResult

/**
 * Post-LLM consistency validator that prevents an LLM-suggested filename from
 * contradicting strong document anchors (e.g., naming an Aadhaar card as Insurance).
 */
object NamingConsistencyGuard {

    fun verifyOrCorrect(
        extractedText: String,
        llmResult: GeminiNamingResult,
        localFallback: ClassificationResult
    ): GeminiNamingResult {
        val anchor = DocumentAnchorDetector.detectStrongAnchor(extractedText) ?: return llmResult
        val normalizedName = llmResult.suggestedNameWithoutExt.lowercase()

        val hasForbiddenToken = anchor.forbiddenTokens.any { normalizedName.contains(it) }
        val categoryMismatch = llmResult.category != anchor.category
        val missingRequiredToken = anchor.requiredTokens.isNotEmpty() &&
            anchor.requiredTokens.none { normalizedName.contains(it) }

        if (!hasForbiddenToken && !categoryMismatch && !missingRequiredToken) {
            return llmResult
        }

        val correctedName = localFallback.proposedNameWithoutExt
        return GeminiNamingResult(
            suggestedNameWithoutExt = correctedName,
            category = anchor.category,
            subType = localFallback.subType.ifBlank { anchor.docType },
            reason = "Consistency Guard (${anchor.docType}): Corrected '${llmResult.suggestedNameWithoutExt}' -> '$correctedName'."
        )
    }
}
