package com.docuvault.app.domain.search

import com.docuvault.app.domain.model.DocumentCategory
import com.docuvault.app.domain.model.DocumentEntity
import java.util.Locale

enum class DocumentFileTypeFilter(val label: String) {
    ALL("All Types"),
    PDF("PDF"),
    IMAGE("Image"),
    OTHER("Docs / Other")
}

enum class DocumentSortOption(val label: String) {
    RELEVANCE("Default"),
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    DATE_NEWEST("Date (Newest)"),
    DATE_OLDEST("Date (Oldest)")
}

/**
 * Order-independent multi-term search, category/file-type filtering, and sorting across
 * document filenames and extracted content summaries.
 */
object DocumentSearchEngine {

    private val imageExtensions = setOf("jpg", "jpeg", "png")

    fun matchesFileType(doc: DocumentEntity, filter: DocumentFileTypeFilter): Boolean {
        val ext = doc.currentName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (filter) {
            DocumentFileTypeFilter.ALL -> true
            DocumentFileTypeFilter.PDF -> ext == "pdf"
            DocumentFileTypeFilter.IMAGE -> ext in imageExtensions
            DocumentFileTypeFilter.OTHER -> ext != "pdf" && ext !in imageExtensions
        }
    }

    fun filterAndSearch(
        documents: List<DocumentEntity>,
        query: String,
        categoryFilter: DocumentCategory? = null,
        fileTypeFilter: DocumentFileTypeFilter = DocumentFileTypeFilter.ALL,
        sortOption: DocumentSortOption = DocumentSortOption.RELEVANCE
    ): List<DocumentEntity> {
        val preFiltered = documents.filter { doc ->
            (categoryFilter == null || doc.category == categoryFilter) &&
                matchesFileType(doc, fileTypeFilter)
        }
        val searched = search(preFiltered, query)
        return when (sortOption) {
            DocumentSortOption.RELEVANCE -> searched
            DocumentSortOption.NAME_ASC -> searched.sortedBy { it.currentName.lowercase(Locale.ROOT) }
            DocumentSortOption.NAME_DESC -> searched.sortedByDescending { it.currentName.lowercase(Locale.ROOT) }
            DocumentSortOption.DATE_NEWEST -> searched.sortedByDescending { it.lastModifiedMs }
            DocumentSortOption.DATE_OLDEST -> searched.sortedBy { it.lastModifiedMs }
        }
    }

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
