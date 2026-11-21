package com.smartdoc.poc

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object PersistentMetadataManager {
    private const val TAG = "PersistentMetadata"
    private const val PREFS_NAME = "smartdoc_storage_prefs"
    private const val KEY_CUSTOM_PATH = "custom_metadata_dir"
    private const val DEFAULT_FOLDER = "SmartDocManager"
    const val METADATA_FILENAME = "smartdoc_metadata.json"

    fun getDefaultMetadataDirectory(): File {
        val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val target = File(docsDir, DEFAULT_FOLDER)
        if (!target.exists()) {
            target.mkdirs()
        }
        return target
    }

    fun getMetadataFile(context: Context): File {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val customPath = prefs.getString(KEY_CUSTOM_PATH, null)
        val dir = if (!customPath.isNullOrBlank()) {
            val f = File(customPath)
            if (f.exists() || f.mkdirs()) f else getDefaultMetadataDirectory()
        } else {
            getDefaultMetadataDirectory()
        }
        return File(dir, METADATA_FILENAME)
    }

    fun getCustomDirectory(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_CUSTOM_PATH, null)
    }

    fun setCustomDirectory(context: Context, path: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_CUSTOM_PATH, path).apply()
        Log.i(TAG, "Custom metadata directory set to: $path")
    }

    fun getInternalMetadataFile(context: Context): File {
        val dir = context.filesDir
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "smartdoc_metadata_internal.json")
    }

    fun hasPersistentMetadata(context: Context): Boolean {
        val internalFile = getInternalMetadataFile(context)
        if (internalFile.exists() && internalFile.length() > 5L) return true
        val file = getMetadataFile(context)
        if (file.exists() && file.length() > 5L) return true
        val defaultFile = File(getDefaultMetadataDirectory(), METADATA_FILENAME)
        return defaultFile.exists() && defaultFile.length() > 5L
    }

    /**
     * Saves document metadata to:
     * 1. App's internal private storage in filesDir (cannot be deleted by external cleaners or file managers)
     * 2. App's private SharedPreferences
     * 3. External persistent JSON file in Documents/SmartDocManager/ (survives app re-installation)
     */
    suspend fun save(context: Context, items: List<Doc>) {
        withContext(Dispatchers.IO) {
            try {
                val array = JSONArray()
                for (d in items) {
                    val obj = JSONObject()
                    obj.put("uri", d.uri)
                    obj.put("name", d.name)
                    obj.put("type", d.type)
                    obj.put("modified", d.modified)
                    obj.put("size", d.size)
                    obj.put("category", d.category)
                    obj.put("proposed", d.proposed)
                    obj.put("custom", d.custom)
                    obj.put("status", d.status)
                    obj.put("digest", d.digest)
                    // Sanitize promptSent so it never stores multi-megabyte base64
                    val safePrompt = if (d.promptSent.contains("\"file_data\":")) {
                        d.promptSent.replace(Regex("\"file_data\"\\s*:\\s*\"[^\"]+\""), "\"file_data\": \"<base64 bytes omitted for storage>\"")
                    } else d.promptSent
                    obj.put("promptSent", safePrompt)
                    obj.put("responseReceived", d.responseReceived)
                    obj.put("extractedText", d.extractedText)
                    obj.put("dimensions", d.dimensions)
                    obj.put("metadata", d.metadata)
                    array.put(obj)
                }

                val jsonStr = array.toString(2)

                // 1. Internal App Memory (Cannot be deleted by any file manager or cleaner)
                try {
                    val internalFile = getInternalMetadataFile(context)
                    internalFile.writeText(jsonStr)
                    Log.i(TAG, "Saved ${items.size} documents to internal app memory: ${internalFile.absolutePath}")
                } catch (e: Exception) {
                    Log.e(TAG, "Error saving internal metadata: ${e.message}")
                }

                // 2. Private App SharedPreferences
                try {
                    context.getSharedPreferences("smartdoc_library", Context.MODE_PRIVATE)
                        .edit()
                        .putString("items", jsonStr)
                        .apply()
                } catch (e: Exception) {
                    Log.e(TAG, "Error saving to SharedPreferences: ${e.message}")
                }

                // 3. External Persistent Public File (Survives app uninstallation)
                try {
                    val file = getMetadataFile(context)
                    file.parentFile?.mkdirs()
                    file.writeText(jsonStr)
                    Log.i(TAG, "Successfully saved ${items.size} documents to external ${file.absolutePath}")
                } catch (e: Exception) {
                    Log.e(TAG, "Error saving external metadata: ${e.message}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error saving persistent metadata: ${e.message}", e)
            }
        }
    }

    /**
     * Loads saved metadata from all stores (internal app memory, SharedPreferences, external file),
     * merges them so zero documents are ever lost, and never purges files on startup.
     */
    fun loadAndVerify(context: Context): Pair<List<Doc>, Int> {
        val mergedDocsMap = mutableMapOf<String, Doc>()

        fun parseAndMerge(jsonString: String?, sourceName: String) {
            if (jsonString.isNullOrBlank()) return
            try {
                val array = JSONArray(jsonString)
                var count = 0
                for (i in 0 until array.length()) {
                    val o = array.getJSONObject(i)
                    val uri = o.optString("uri", "")
                    val name = o.optString("name", "")
                    if (uri.isBlank() && name.isBlank()) continue
                    val key = if (uri.isNotBlank()) uri else name
                    val st = o.optString("status", "False")
                    val safeStatus = if (st == "Processing") "False" else st
                    val doc = Doc(
                        uri = uri,
                        name = name,
                        type = o.optString("type", "Document"),
                        modified = o.optLong("modified"),
                        size = o.optLong("size"),
                        category = o.optString("category"),
                        proposed = o.optString("proposed"),
                        custom = o.optString("custom"),
                        status = safeStatus,
                        digest = o.optString("digest"),
                        promptSent = o.optString("promptSent"),
                        responseReceived = o.optString("responseReceived"),
                        extractedText = o.optString("extractedText"),
                        dimensions = o.optString("dimensions"),
                        metadata = o.optString("metadata", "")
                    )
                    val existing = mergedDocsMap[key]
                    if (existing == null) {
                        mergedDocsMap[key] = doc
                        count++
                    } else if (existing.status != "True" && doc.status == "True") {
                        // Prefer already classified doc
                        mergedDocsMap[key] = doc
                    }
                }
                Log.i(TAG, "Loaded $count docs from $sourceName (Total unified: ${mergedDocsMap.size})")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to parse metadata from $sourceName: ${e.message}")
            }
        }

        // Source 1: Internal App Memory (Cannot be deleted)
        try {
            val internalFile = getInternalMetadataFile(context)
            if (internalFile.exists() && internalFile.length() > 5L) {
                parseAndMerge(internalFile.readText(), "internal app memory")
            }
        } catch (_: Exception) {}

        // Source 2: External Public File
        try {
            val file = getMetadataFile(context)
            if (file.exists() && file.length() > 5L) {
                parseAndMerge(file.readText(), "external custom file (${file.absolutePath})")
            }
        } catch (_: Exception) {}

        // Source 3: Default Public File
        try {
            val defaultFile = File(getDefaultMetadataDirectory(), METADATA_FILENAME)
            if (defaultFile.exists() && defaultFile.length() > 5L) {
                parseAndMerge(defaultFile.readText(), "external default file (${defaultFile.absolutePath})")
            }
        } catch (_: Exception) {}

        // Source 4: SharedPreferences
        try {
            val prefJson = context.getSharedPreferences("smartdoc_library", Context.MODE_PRIVATE)
                .getString("items", null)
            parseAndMerge(prefJson, "SharedPreferences")
        } catch (_: Exception) {}

        val resultDocs = mergedDocsMap.values.toList()
        Log.i(TAG, "loadAndVerify: Total restored documents across all stores: ${resultDocs.size}")

        // Ensure internal memory has the complete union immediately
        if (resultDocs.isNotEmpty()) {
            try {
                val internalFile = getInternalMetadataFile(context)
                if (!internalFile.exists() || internalFile.length() <= 5L) {
                    val array = JSONArray()
                    for (d in resultDocs) {
                        val obj = JSONObject()
                        obj.put("uri", d.uri)
                        obj.put("name", d.name)
                        obj.put("type", d.type)
                        obj.put("modified", d.modified)
                        obj.put("size", d.size)
                        obj.put("category", d.category)
                        obj.put("proposed", d.proposed)
                        obj.put("custom", d.custom)
                        obj.put("status", d.status)
                        obj.put("digest", d.digest)
                        obj.put("promptSent", d.promptSent)
                        obj.put("responseReceived", d.responseReceived)
                        obj.put("extractedText", d.extractedText)
                        obj.put("dimensions", d.dimensions)
                        obj.put("metadata", d.metadata)
                        array.put(obj)
                    }
                    internalFile.writeText(array.toString(2))
                }
            } catch (_: Exception) {}
        }

        return Pair(resultDocs, 0)
    }

    private fun checkFileExistsOnDisk(context: Context, uriString: String): Boolean {
        return try {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") {
                val path = uri.path ?: return false
                File(path).exists()
            } else if (uri.scheme == "content") {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
            } else {
                val f = File(uriString)
                f.exists()
            }
        } catch (_: Exception) {
            false
        }
    }
}
