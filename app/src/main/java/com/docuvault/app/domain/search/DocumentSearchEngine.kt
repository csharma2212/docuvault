package com.docuvault.app.domain.search

import com.docuvault.app.domain.model.DocumentEntity
import java.util.Locale

/**
 * Order-independent multi-term search across document filenames and extracted content summaries,
 * ranked from maximum matched terms to minimum matched terms.
 */
object DocumentSearchEngine {

    fun search(documents: List<DocumentEntity>, query: String): List<DocumentEntity> {
        val terms = query.trim()
            .lowercase(Locale.ROOT)
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
            .distinct()

        if (terms.isEmpty()) return documents

        return documents
            .mapNotNull { doc ->
                val nameLower = doc.currentName.lowercase(Locale.ROOT)
                val origLower = doc.originalName.lowercase(Locale.ROOT)
                val summaryLower = doc.contentSummary.lowercase(Locale.ROOT)

                var totalMatchedTerms = 0
                var nameMatchedTerms = 0

                for (term in terms) {
                    val inName = nameLower.contains(term) || origLower.contains(term)
                    val inSummary = summaryLower.contains(term)
                    if (inName || inSummary) {
                        totalMatchedTerms++
                        if (inName) nameMatchedTerms++
                    }
                }

                if (totalMatchedTerms > 0) {
                    Triple(doc, totalMatchedTerms, nameMatchedTerms)
                } else {
                    null
                }
            }
            .sortedWith(
                compareByDescending<Triple<DocumentEntity, Int, Int>> { it.second }
                    .thenByDescending { it.third }
                    .thenByDescending { it.first.lastModifiedMs }
            )
            .map { it.first }
    }
}
