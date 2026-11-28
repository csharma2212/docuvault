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
        private const val ROOT_DOC_ID = "docuvault_dir_root"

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
            result.newRow().apply {
                add(Document.COLUMN_DOCUMENT_ID, ROOT_DOC_ID)
                add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
                add(Document.COLUMN_DISPLAY_NAME, "DocuVault Organized")
                add(Document.COLUMN_LAST_MODIFIED, System.currentTimeMillis())
                add(Document.COLUMN_FLAGS, 0)
                add(Document.COLUMN_SIZE, 0L)
                add(Document.COLUMN_SUMMARY, "Search by name or document summary")
            }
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
        for (doc in docs) {
            val file = File(doc.currentPath)
            if (file.exists() && file.isFile) {
                includeFileRow(result, file, doc.contentSummary)
            }
        }
        return result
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
                json.keys().forEach { path ->
                    val entry = json.optJSONObject(path) ?: return@forEach
                    val file = File(path)
                    if (file.exists() && file.isFile) {
                        docs.add(
                            DocumentEntity(
                                id = path.hashCode().toString(),
                                originalPath = path,
                                originalName = entry.optString("originalName", file.name),
                                currentPath = path,
                                currentName = file.name,
                                category = DocumentCategory.OTHER,
                                subType = entry.optString("source", "Local"),
                                aiReason = "",
                                contentSummary = entry.optString("summary", ""),
                                sizeBytes = file.length(),
                                lastModifiedMs = file.lastModified(),
                                isRenamed = true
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
