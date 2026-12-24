package com.docuvault.app.data.storage

import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import com.docuvault.app.R
import com.docuvault.app.domain.model.DocumentCategory
import com.docuvault.app.domain.model.DocumentEntity
import com.docuvault.app.domain.search.DocumentSearchEngine
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale

/**
 * Storage Access Framework (SAF) DocumentsProvider exposing DocuVault's organized
 * files and ranked multi-term name + summary search inside Android's system document picker.
 */
class DocuVaultDocumentsProvider : DocumentsProvider() {

    companion object {
        private const val ROOT_ID = "docuvault_root"
        internal const val ROOT_DOC_ID = "docuvault_dir_root"
        internal const val RECENT_DOC_ID = "docuvault_dir_recent"
        internal const val CATEGORY_DOC_PREFIX = "docuvault_dir_cat_"
        internal const val RECENT_LIMIT = 50

        /**
         * Feature toggle for virtual category & Recent folders in DocumentsUI.
         * Set to false (or set pref "virtual_folders_enabled" = false) to revert to flat listing.
         */
        internal const val VIRTUAL_CATEGORY_FOLDERS_ENABLED = true
        private const val PREF_VIRTUAL_FOLDERS_ENABLED = "virtual_folders_enabled"

        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            Root.COLUMN_ROOT_ID,
            Root.COLUMN_MIME_TYPES,
            Root.COLUMN_FLAGS,
            Root.COLUMN_ICON,
            Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY,
            Root.COLUMN_DOCUMENT_ID
        )

        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
            Document.COLUMN_SIZE,
            Document.COLUMN_SUMMARY
        )

        internal fun parseCategory(raw: String?): DocumentCategory {
            if (raw.isNullOrBlank()) return DocumentCategory.OTHER
            return DocumentCategory.entries.firstOrNull {
                it.name.equals(raw, ignoreCase = true) || it.displayName.equals(raw, ignoreCase = true)
            } ?: DocumentCategory.OTHER
        }

        internal fun categoryDocId(category: DocumentCategory): String =
            "$CATEGORY_DOC_PREFIX${category.name}"

        internal fun parseCategoryFromDocId(documentId: String): DocumentCategory? {
            if (!documentId.startsWith(CATEGORY_DOC_PREFIX)) return null
            val name = documentId.removePrefix(CATEGORY_DOC_PREFIX)
            return DocumentCategory.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
        }

        internal fun sortDocuments(
            docs: List<DocumentEntity>,
            sortOrder: String?
        ): List<DocumentEntity> {
            val normalized = sortOrder?.trim()?.lowercase(Locale.ROOT).orEmpty()
            return when {
                normalized.contains(Document.COLUMN_DISPLAY_NAME) && normalized.contains("desc") ->
                    docs.sortedByDescending { it.currentName.lowercase(Locale.ROOT) }
                normalized.contains(Document.COLUMN_DISPLAY_NAME) ->
                    docs.sortedBy { it.currentName.lowercase(Locale.ROOT) }
                normalized.contains(Document.COLUMN_SIZE) && normalized.contains("asc") ->
                    docs.sortedBy { it.sizeBytes }
                normalized.contains(Document.COLUMN_SIZE) ->
                    docs.sortedByDescending { it.sizeBytes }
                normalized.contains(Document.COLUMN_LAST_MODIFIED) && normalized.contains("asc") ->
                    docs.sortedBy { it.lastModifiedMs }
                else ->
                    docs.sortedByDescending { it.lastModifiedMs }
            }
        }
    }

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        result.newRow().apply {
            add(Root.COLUMN_ROOT_ID, ROOT_ID)
            add(Root.COLUMN_MIME_TYPES, "*/*")
            add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_SEARCH or Root.FLAG_LOCAL_ONLY)
            add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            add(Root.COLUMN_TITLE, "DocuVault")
            add(Root.COLUMN_SUMMARY, "Organized Docs (Name & Summary Search)")
            add(Root.COLUMN_DOCUMENT_ID, ROOT_DOC_ID)
        }
        return result
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        if (documentId == ROOT_DOC_ID) {
            includeDirectoryRow(
                cursor = result,
                docId = ROOT_DOC_ID,
                displayName = "DocuVault Organized",
                summary = "Browse by category or search by name/summary"
            )
            return result
        }

        if (documentId == RECENT_DOC_ID) {
            includeDirectoryRow(
                cursor = result,
                docId = RECENT_DOC_ID,
                displayName = "Recent",
                summary = "Newest documents first"
            )
            return result
        }

        val category = parseCategoryFromDocId(documentId)
        if (category != null) {
            includeDirectoryRow(
                cursor = result,
                docId = documentId,
                displayName = category.displayName,
                summary = "${category.displayName} documents"
            )
            return result
        }

        val file = File(documentId)
        if (!file.exists()) throw FileNotFoundException("Document not found: $documentId")
        val summary = loadPersistedDocuments().firstOrNull { it.currentPath == file.absolutePath }?.contentSummary
        includeFileRow(result, file, summary)
        return result
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val docs = loadPersistedDocuments()

        if (!isVirtualFoldersEnabled()) {
            appendFileRows(result, sortDocuments(docs, sortOrder))
            return result
        }

        when {
            parentDocumentId == ROOT_DOC_ID -> {
                if (docs.isNotEmpty()) {
                    val recentCount = minOf(docs.size, RECENT_LIMIT)
                    includeDirectoryRow(
                        cursor = result,
                        docId = RECENT_DOC_ID,
                        displayName = "Recent",
                        summary = "$recentCount recent file(s)"
                    )
                    val countsByCategory = docs.groupingBy { it.category }.eachCount()
                    for (cat in DocumentCategory.entries) {
                        val count = countsByCategory[cat] ?: 0
                        if (count > 0) {
                            includeDirectoryRow(
                                cursor = result,
                                docId = categoryDocId(cat),
                                displayName = cat.displayName,
                                summary = "$count file(s)"
                            )
                        }
                    }
                }
            }
            parentDocumentId == RECENT_DOC_ID -> {
                val recentDocs = docs.sortedByDescending { it.lastModifiedMs }.take(RECENT_LIMIT)
                val ordered = if (sortOrder.isNullOrBlank()) recentDocs else sortDocuments(recentDocs, sortOrder)
                appendFileRows(result, ordered)
            }
            else -> {
                val category = parseCategoryFromDocId(parentDocumentId)
                if (category != null) {
                    val filtered = docs.filter { it.category == category }
                    appendFileRows(result, sortDocuments(filtered, sortOrder))
                }
            }
        }
        return result
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        if (parentDocumentId == ROOT_DOC_ID) {
            if (documentId == RECENT_DOC_ID || parseCategoryFromDocId(documentId) != null) {
                return true
            }
            return File(documentId).isFile
        }
        if (parentDocumentId == RECENT_DOC_ID || parseCategoryFromDocId(parentDocumentId) != null) {
            return File(documentId).isFile
        }
        return false
    }

    override fun querySearchDocuments(
        rootId: String,
        query: String,
        projection: Array<out String>?
    ): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val docs = loadPersistedDocuments()
        val ranked = DocumentSearchEngine.search(docs, query)
        for (doc in ranked) {
            val file = File(doc.currentPath)
            if (file.exists() && file.isFile) {
                includeFileRow(result, file, doc.contentSummary)
            }
        }
        return result
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        val file = File(documentId)
        if (!file.exists()) throw FileNotFoundException("Document not found: $documentId")
        val accessMode = ParcelFileDescriptor.parseMode(mode)
        return ParcelFileDescriptor.open(file, accessMode)
    }

    private fun isVirtualFoldersEnabled(): Boolean {
        val ctx = context ?: return VIRTUAL_CATEGORY_FOLDERS_ENABLED
        val prefs = ctx.getSharedPreferences(ProcessingStateStore.PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(PREF_VIRTUAL_FOLDERS_ENABLED, VIRTUAL_CATEGORY_FOLDERS_ENABLED)
    }

    private fun includeDirectoryRow(
        cursor: MatrixCursor,
        docId: String,
        displayName: String,
        summary: String
    ) {
        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, docId)
            add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
            add(Document.COLUMN_DISPLAY_NAME, displayName)
            add(Document.COLUMN_LAST_MODIFIED, System.currentTimeMillis())
            add(Document.COLUMN_FLAGS, 0)
            add(Document.COLUMN_SIZE, 0L)
            add(Document.COLUMN_SUMMARY, summary)
        }
    }

    private fun appendFileRows(cursor: MatrixCursor, docs: List<DocumentEntity>) {
        for (doc in docs) {
            val file = File(doc.currentPath)
            if (file.exists() && file.isFile) {
                includeFileRow(cursor, file, doc.contentSummary)
            }
        }
    }

    private fun includeFileRow(cursor: MatrixCursor, file: File, summary: String?) {
        val mime = getMimeType(file)
        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, file.absolutePath)
            add(Document.COLUMN_MIME_TYPE, mime)
            add(Document.COLUMN_DISPLAY_NAME, file.name)
            add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
            add(Document.COLUMN_FLAGS, 0)
            add(Document.COLUMN_SIZE, file.length())
            add(Document.COLUMN_SUMMARY, summary?.take(120) ?: "")
        }
    }

    private fun getMimeType(file: File): String {
        val ext = file.extension.lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: when (ext) {
                "pdf" -> "application/pdf"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "txt", "csv" -> "text/plain"
                "json" -> "application/json"
                else -> "application/octet-stream"
            }
    }

    private fun loadPersistedDocuments(): List<DocumentEntity> {
        val ctx = context ?: return emptyList()
        val prefs = ctx.getSharedPreferences("docuvault_state_prefs", Context.MODE_PRIVATE)
        val rawSummaries = prefs.getString("file_summaries", null)
        val docs = mutableListOf<DocumentEntity>()

        if (!rawSummaries.isNullOrBlank()) {
            runCatching {
                val json = JSONObject(rawSummaries)
                val pairedBackPaths = mutableSetOf<String>()
                json.keys().forEach { path ->
                    val obj = json.optJSONObject(path)
                    val bp = obj?.optString("backPath", "").orEmpty()
                    if (bp.isNotBlank()) pairedBackPaths.add(bp)
                    val pp = obj?.optString("pdfPath", "").orEmpty()
                    if (pp.isNotBlank()) pairedBackPaths.add(pp)
                }
                json.keys().forEach { path ->
                    if (path in pairedBackPaths) return@forEach
                    val entry = json.optJSONObject(path) ?: return@forEach
                    val file = File(path)
                    if (file.exists() && file.isFile) {
                        val backPath = entry.optString("backPath", "").takeIf { it.isNotBlank() }
                        val backFile = backPath?.let { File(it) }?.takeIf { it.exists() && it.isFile }
                        docs.add(
                            DocumentEntity(
                                id = path.hashCode().toString(),
                                originalPath = path,
                                originalName = entry.optString("originalName", file.name),
                                currentPath = path,
                                currentName = file.name,
                                category = parseCategory(entry.optString("category", "")),
                                subType = entry.optString("source", "Local"),
                                aiReason = "",
                                contentSummary = entry.optString("summary", ""),
                                sizeBytes = file.length(),
                                lastModifiedMs = file.lastModified(),
                                isRenamed = true,
                                backPath = backFile?.absolutePath,
                                backName = backFile?.name,
                                originalBackPath = backFile?.absolutePath,
                                originalBackName = entry.optString("backOriginalName", "").takeIf { it.isNotBlank() }
                            )
                        )
                    }
                }
            }
        }

        if (docs.isEmpty()) {
            StorageCrawler.crawl(maxFiles = 200).forEach { file ->
                docs.add(
                    DocumentEntity(
                        id = file.absolutePath.hashCode().toString(),
                        originalPath = file.absolutePath,
                        originalName = file.name,
                        currentPath = file.absolutePath,
                        currentName = file.name,
                        category = DocumentCategory.OTHER,
                        subType = "Local",
                        aiReason = "",
                        contentSummary = "",
                        sizeBytes = file.length(),
                        lastModifiedMs = file.lastModified(),
                        isRenamed = true
                    )
                )
            }
        }
        return docs
    }
}
