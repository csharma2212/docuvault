package com.docuvault.app.data.dedup

import com.docuvault.app.domain.model.DuplicateEntry
import java.io.File
import java.security.MessageDigest

/**
 * Zero-AI SHA-256 binary deduplication engine.
 * Pre-filters by exact file size before streaming SHA-256 digests.
 */
object Sha256Deduplicator {

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        file.inputStream().use { input ->
            var bytesRead = input.read(buffer)
            while (bytesRead != -1) {
                digest.update(buffer, 0, bytesRead)
                bytesRead = input.read(buffer)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Computes a normalized-text SHA-256 fingerprint for detecting content-identical
     * copies (e.g., PDF viewer cached/re-saved copies whose binary bytes differ).
     */
    fun contentFingerprint(extractedText: String): String? {
        val normalized = extractedText.lowercase().replace(Regex("""\s+"""), " ").trim()
        if (normalized.length < 60) return null
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(normalized.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun findDuplicates(files: List<File>): List<DuplicateEntry> {
        val duplicates = mutableListOf<DuplicateEntry>()
        val bySize = files.filter { it.isFile && it.length() > 0 }.groupBy { it.length() }

        for ((size, sameSizeFiles) in bySize) {
            if (sameSizeFiles.size < 2) continue
            val seenByHash = mutableMapOf<String, File>()
            for (file in sameSizeFiles.sortedBy { it.lastModified() }) {
                val hash = runCatching { computeSha256(file) }.getOrNull() ?: continue
                val primary = seenByHash[hash]
                if (primary == null) {
                    seenByHash[hash] = file
                } else {
                    duplicates.add(
                        DuplicateEntry(
                            id = "${hash}_${file.absolutePath.hashCode()}",
                            duplicatePath = file.absolutePath,
                            duplicateName = file.name,
                            primaryPath = primary.absolutePath,
                            primaryName = primary.name,
                            sizeBytes = size,
                            sha256 = hash
                        )
                    )
                }
            }
        }
        return duplicates
    }
}
