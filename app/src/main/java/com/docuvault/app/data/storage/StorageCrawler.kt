package com.docuvault.app.data.storage

import android.os.Environment
import java.io.File
import java.util.Locale

/**
 * Crawls accessible storage volumes using a strict extension whitelist while
 * skipping Android sandboxes (/Android/data, /Android/obb) and hidden folders.
 */
object StorageCrawler {

    val ALLOWED_EXTENSIONS: Set<String> = setOf(
        "jpg", "jpeg", "png",          // Images & Scanned Docs
        "pdf",                          // Digital & Scanned PDFs
        "docx", "doc",                  // Word Documents
        "txt",                          // Plain Text
        "pptx", "ppt",                  // Presentations
        "xlsx", "xls",                  // Spreadsheets
        "csv", "json"                   // Tabular & Structured Data
    )

    private val EXCLUDED_DIR_NAMES = setOf(
        ".git", ".thumbnails", ".trash", "cache", "code_cache"
    )

    fun isExcludedDirectory(dir: File): Boolean {
        val name = dir.name
        if (name.startsWith(".") || name in EXCLUDED_DIR_NAMES) return true
        val normalizedPath = dir.absolutePath.replace('\\', '/')
        return normalizedPath.contains("/Android/data") ||
            normalizedPath.contains("/Android/obb")
    }

    fun isAllowedFile(file: File): Boolean {
        if (!file.isFile || file.isHidden) return false
        val ext = file.extension.lowercase(Locale.ROOT)
        return ext in ALLOWED_EXTENSIONS
    }

    /**
     * Returns default primary external storage directories to crawl safely.
     */
    fun defaultScanRoots(): List<File> {
        val root = Environment.getExternalStorageDirectory()
        if (root == null || !root.exists()) return emptyList()
        return listOfNotNull(
            File(root, "Download"),
            File(root, "Documents"),
            File(root, "DCIM"),
            File(root, "Pictures"),
            File(root, "WhatsApp/Media")
        ).filter { it.exists() && it.isDirectory }
            .ifEmpty { listOf(root) }
    }

    fun crawl(
        roots: List<File> = defaultScanRoots(),
        maxFiles: Int = 500,
        onLog: (String) -> Unit = {}
    ): List<File> {
        val results = mutableListOf<File>()
        val queue = ArrayDeque<File>()
        roots.filter { it.exists() && it.isDirectory && !isExcludedDirectory(it) }
            .forEach { queue.add(it) }

        while (queue.isNotEmpty() && results.size < maxFiles) {
            val currentDir = queue.removeFirst()
            val children = currentDir.listFiles() ?: continue
            for (child in children) {
                if (results.size >= maxFiles) break
                if (child.isDirectory) {
                    if (!isExcludedDirectory(child)) {
                        queue.add(child)
                    }
                } else if (isAllowedFile(child)) {
                    results.add(child)
                    onLog("➕ Target detected: ${child.parentFile?.name}/${child.name}")
                }
            }
        }
        return results
    }
}
