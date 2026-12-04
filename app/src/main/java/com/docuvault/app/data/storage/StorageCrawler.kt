package com.docuvault.app.data.storage

import android.os.Environment
import java.io.File
import java.util.Locale

/**
 * Crawls all accessible user directories on device storage using an extension whitelist
 * while skipping all Android system/app folders (/Android and its subdirectories), hidden folders,
 * and caches.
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
        ".git", ".thumbnails", ".trash", "cache", "code_cache", "lost+found", "temp", "tmp"
    )

    fun isExcludedDirectory(dir: File): Boolean {
        val name = dir.name
        if (name.startsWith(".") || name in EXCLUDED_DIR_NAMES) return true
        val normalizedPath = dir.absolutePath.replace('\\', '/')
        if (name.equals("Android", ignoreCase = true) ||
            normalizedPath.contains("/Android/", ignoreCase = true) ||
            normalizedPath.endsWith("/Android", ignoreCase = true)
        ) {
            return true
        }
        if (normalizedPath.endsWith("/DocuVault/models", ignoreCase = true)) {
            return true
        }
        return false
    }

    fun isAllowedFile(file: File): Boolean {
        if (!file.isFile || file.isHidden) return false
        val ext = file.extension.lowercase(Locale.ROOT)
        return ext in ALLOWED_EXTENSIONS
    }

    /**
     * Returns primary external storage root so all non-Android user directories are crawled.
     */
    fun defaultScanRoots(): List<File> {
        val root = Environment.getExternalStorageDirectory()
        if (root == null || !root.exists() || !root.isDirectory) return emptyList()
        return listOf(root)
    }

    fun crawl(
        roots: List<File> = defaultScanRoots(),
        maxFiles: Int = 2000,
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
