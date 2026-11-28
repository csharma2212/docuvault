package com.docuvault.app.domain.taxonomy

/**
 * Compares a locally generated filename against an optional online-judged filename
 * and selects the one with higher specificity and cleaner structure.
 */
object NamingQualityComparator {

    private val genericPlaceholders = setOf("item", "holder", "patient", "clinic", "vendor", "account", "document", "insurer", "airlines", "reg")

    fun pickBetterName(localName: String, onlineName: String?): String {
        if (onlineName.isNullOrBlank()) return localName
        val sanitizedOnline = onlineName
            .substringBeforeLast('.')
            .replace(Regex("""[^A-Za-z0-9_\-]"""), "_")
            .trim('_')
        if (sanitizedOnline.length < 6) return localName

        return if (score(sanitizedOnline) > score(localName)) sanitizedOnline else localName
    }

    fun score(nameWithoutExt: String): Int {
        val tokens = nameWithoutExt.split('_').filter { it.isNotBlank() }
        var points = tokens.size * 10
        if (Regex("""20\d{2}""").containsMatchIn(nameWithoutExt)) points += 15
        if (Regex("""\d{2,}""").containsMatchIn(nameWithoutExt)) points += 5
        val genericCount = tokens.count { it.lowercase() in genericPlaceholders }
        points -= genericCount * 15
        if (nameWithoutExt.length > 90) points -= 10
        return points
    }
}
