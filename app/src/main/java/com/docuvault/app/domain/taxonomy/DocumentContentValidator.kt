package com.docuvault.app.domain.taxonomy

/**
 * Validates whether an image or document contains meaningful document text
 * (titles, names, dates, identifiers, or structured content) before organizing.
 */
object DocumentContentValidator {

    private val wordRegex = Regex("""[\p{L}\p{N}]{2,}""")
    private val dateOrNumberRegex = Regex("""\b(\d{4}[-/]\d{1,2}[-/]\d{1,2}|\d{1,2}[-/]\d{1,2}[-/]\d{2,4}|\d{4,})\b""")
    private val titleOrNameRegex = Regex("""\b[A-Z][a-z]{2,}\b|[\u0900-\u097F]{2,}""")

    fun isValidDocumentContent(extractedText: String): Boolean {
        val trimmed = extractedText.trim()
        if (trimmed.length < 15) return false

        val words = wordRegex.findAll(trimmed).count()
        if (words < 3) return false

        val hasDateOrIdNumber = dateOrNumberRegex.containsMatchIn(trimmed)
        val hasTitleOrName = titleOrNameRegex.containsMatchIn(trimmed)
        val hasMultipleLines = trimmed.lines().count { it.isNotBlank() } >= 2

        return hasDateOrIdNumber || (hasTitleOrName && hasMultipleLines) || words >= 6
    }
}
