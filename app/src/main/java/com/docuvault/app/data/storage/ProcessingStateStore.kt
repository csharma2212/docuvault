package com.docuvault.app.data.storage

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Thread-safe SharedPreferences store for document processing states, summaries,
 * invalid paths, and reverted paths shared between UI ViewModel and background workers.
 */
object ProcessingStateStore {

    const val PREFS_NAME = "docuvault_state_prefs"
    const val KEY_PROCESSED_STATUS_MAP = "processed_status_map"
    const val KEY_FILE_SUMMARIES = "file_summaries"
    const val KEY_INVALID_PATHS = "invalid_paths"
    const val KEY_REVERTED_PATHS = "reverted_paths"
    const val KEY_NEXT_API_RESET_AT = "next_api_reset_at_ms"

    const val STATE_UNPROCESSED = "UNPROCESSED"
    const val STATE_LOCAL = "LOCAL"
    const val STATE_API = "API"

    private val lock = Any()

    data class Snapshot(
        val processedStatusMap: MutableMap<String, String> = mutableMapOf(),
        val fileSummariesMap: MutableMap<String, JSONObject> = mutableMapOf(),
        val invalidPaths: MutableSet<String> = mutableSetOf(),
        val revertedPaths: MutableSet<String> = mutableSetOf()
    )

    fun fileStorageKey(file: File): String =
        "${file.parentFile?.absolutePath.orEmpty()}|${file.length()}|${file.lastModified()}"

    /**
     * Resolves the processing state for [file], falling back to [fileSummariesMap]
     * by path if [file.lastModified] or [file.length] changed (e.g. after opening in a viewer).
     */
    fun resolveFileState(
        file: File,
        processedStatusMap: Map<String, String>,
        fileSummariesMap: Map<String, JSONObject>
    ): String? {
        val byKey = processedStatusMap[fileStorageKey(file)]
        if (byKey == STATE_LOCAL || byKey == STATE_API) return byKey

        val path = file.absolutePath
        val summary = fileSummariesMap[path]
            ?: fileSummariesMap.values.firstOrNull {
                it.optString("backPath", "") == path || it.optString("pdfPath", "") == path
            }
            ?: return null

        val source = summary.optString("source", "")
        return if (source.equals("API", ignoreCase = true) || source.equals("Gemini", ignoreCase = true)) {
            STATE_API
        } else {
            STATE_LOCAL
        }
    }

    internal fun parseProcessedState(rawValue: Any?, summarySource: String? = null): String {
        return when (rawValue) {
            is String -> when {
                rawValue.equals(STATE_API, ignoreCase = true) ||
                    rawValue.equals("Gemini", ignoreCase = true) -> STATE_API
                rawValue.equals(STATE_LOCAL, ignoreCase = true) -> STATE_LOCAL
                rawValue.equals("true", ignoreCase = true) -> {
                    if (summarySource.equals("API", ignoreCase = true) ||
                        summarySource.equals("Gemini", ignoreCase = true)
                    ) STATE_API else STATE_LOCAL
                }
                else -> STATE_UNPROCESSED
            }
            is Boolean -> if (rawValue) {
                if (summarySource.equals("API", ignoreCase = true) ||
                    summarySource.equals("Gemini", ignoreCase = true)
                ) STATE_API else STATE_LOCAL
            } else {
                STATE_UNPROCESSED
            }
            else -> STATE_UNPROCESSED
        }
    }

    fun load(context: Context): Snapshot = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val snapshot = Snapshot()

        val rawSummaries = prefs.getString(KEY_FILE_SUMMARIES, null)
        if (!rawSummaries.isNullOrBlank()) {
            runCatching {
                val json = JSONObject(rawSummaries)
                json.keys().forEach { key ->
                    json.optJSONObject(key)?.let { snapshot.fileSummariesMap[key] = it }
                }
            }
        }

        val summariesByDir = snapshot.fileSummariesMap.entries.associate { (path, obj) ->
            File(path).parentFile?.absolutePath.orEmpty() to obj.optString("source", "")
        }

        val rawMap = prefs.getString(KEY_PROCESSED_STATUS_MAP, null)
        if (!rawMap.isNullOrBlank()) {
            runCatching {
                val json = JSONObject(rawMap)
                json.keys().forEach { key ->
                    val dir = key.substringBefore('|')
                    val state = parseProcessedState(json.opt(key), summariesByDir[dir])
                    if (state != STATE_UNPROCESSED) {
                        snapshot.processedStatusMap[key] = state
                    }
                }
            }
        }

        snapshot.invalidPaths.addAll(prefs.getStringSet(KEY_INVALID_PATHS, emptySet()) ?: emptySet())
        snapshot.revertedPaths.addAll(prefs.getStringSet(KEY_REVERTED_PATHS, emptySet()) ?: emptySet())
        return snapshot
    }

    fun save(context: Context, snapshot: Snapshot) = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val statusJson = JSONObject()
        snapshot.processedStatusMap.forEach { (k, v) ->
            if (v != STATE_UNPROCESSED) {
                statusJson.put(k, v)
            }
        }
        val summariesJson = JSONObject()
        snapshot.fileSummariesMap.forEach { (k, v) -> summariesJson.put(k, v) }

        prefs.edit()
            .putString(KEY_PROCESSED_STATUS_MAP, statusJson.toString())
            .putString(KEY_FILE_SUMMARIES, summariesJson.toString())
            .putStringSet(KEY_INVALID_PATHS, snapshot.invalidPaths.toSet())
            .putStringSet(KEY_REVERTED_PATHS, snapshot.revertedPaths.toSet())
            .apply()
    }

    fun recordFileSummary(
        snapshot: Snapshot,
        originalName: String,
        oldPath: String?,
        finalFile: File,
        source: String,
        extractedText: String,
        apiPrompt: String? = null,
        apiResponse: String? = null,
        categoryName: String? = null,
        contentHash: String? = null,
        backFile: File? = null,
        backOriginalName: String? = null,
        oldBackPath: String? = null,
        pdfFile: File? = null
    ) {
        if (!oldPath.isNullOrBlank() && oldPath != finalFile.absolutePath) {
            snapshot.fileSummariesMap.remove(oldPath)
        }
        if (!oldBackPath.isNullOrBlank()) {
            snapshot.fileSummariesMap.remove(oldBackPath)
        }
        if (backFile != null) {
            snapshot.fileSummariesMap.remove(backFile.absolutePath)
        }
        if (pdfFile != null) {
            snapshot.fileSummariesMap.remove(pdfFile.absolutePath)
        }
        val entry = JSONObject().apply {
            put("originalName", originalName)
            put("renamedName", finalFile.name)
            put("source", source)
            put("summary", extractedText.replace(Regex("\\s+"), " ").trim().take(400))
            if (!categoryName.isNullOrBlank()) put("category", categoryName)
            if (!contentHash.isNullOrBlank()) put("contentHash", contentHash)
            if (!apiPrompt.isNullOrBlank()) put("apiPrompt", apiPrompt)
            if (!apiResponse.isNullOrBlank()) put("apiResponse", apiResponse)
            if (backFile != null) {
                put("backPath", backFile.absolutePath)
                put("backRenamedName", backFile.name)
                if (!backOriginalName.isNullOrBlank()) put("backOriginalName", backOriginalName)
            }
            if (pdfFile != null) {
                put("pdfPath", pdfFile.absolutePath)
            }
        }
        snapshot.fileSummariesMap[finalFile.absolutePath] = entry
    }

    fun countApiProcessed(snapshot: Snapshot): Int =
        snapshot.processedStatusMap.values.count { it == STATE_API }

    fun saveNextResetAtMs(context: Context, resetAtMs: Long) = synchronized(lock) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_NEXT_API_RESET_AT, resetAtMs)
            .apply()
    }

    fun getNextResetAtMs(context: Context): Long = synchronized(lock) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_NEXT_API_RESET_AT, 0L)
    }
}
