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
    const val METADATA_FILENAME = "smartdoc_metadata_internal.json"
    private const val LEGACY_METADATA_FILENAME = "smartdoc_metadata.json"

    /**
     * Single canonical metadata file stored exclusively in non-deletable internal app private memory.
     */
    fun getMetadataFile(context: Context): File {
        val dir = context.filesDir
        if (!dir.exists()) dir.mkdirs()
        return File(dir, METADATA_FILENAME)
    }

    fun getDefaultMetadataDirectory(context: Context? = null): File {
        return context?.filesDir ?: File(Environment.getDataDirectory(), "data/com.smartdoc.poc/files")
    }

    fun getCustomDirectory(context: Context): String? = null

    fun setCustomDirectory(context: Context, path: String) {
        Log.i(TAG, "Metadata is strictly stored in internal app memory; custom directory ignored.")
    }

    fun getInternalMetadataFile(context: Context): File = getMetadataFile(context)

    fun hasPersistentMetadata(context: Context): Boolean {
        val file = getMetadataFile(context)
        return file.exists() && file.length() > 5L
    }

    private fun writeDocsToFile(file: File, docs: List<Doc>) {
        val array = JSONArray()
        for (d in docs) {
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
        file.writeText(array.toString(2))
    }

    /**
     * Records a rejected non-textual document directly into the persistent manifest.
     * Guarantees that the file is excluded in advance from participating in all future scans.
     */
    suspend fun recordRejectedNonTextual(context: Context, doc: Doc) = withContext(Dispatchers.IO) {
        try {
            val canonicalFile = getMetadataFile(context)
            val currentDocs = if (canonicalFile.exists() && canonicalFile.length() > 5L) {
                loadAndVerify(context).first.toMutableList()
            } else {
                mutableListOf()
            }
            val key = if (doc.uri.isNotBlank()) doc.uri else "${doc.name}_${doc.size}"
            val idx = currentDocs.indexOfFirst {
                val existingKey = if (it.uri.isNotBlank()) it.uri else "${it.name}_${it.size}"
                existingKey == key
            }
            val rejectedDoc = doc.copy(
                status = "REJECTED_NON_TEXTUAL",
                category = "Rejected Non-Textual",
                proposed = "N/A",
                responseReceived = doc.responseReceived.ifBlank {
                    "Rejected non-textual file: no readable alphanumeric text (< 5 chars). Recorded in manifest to exclude from future scans."
                }
            )
            if (idx >= 0) {
                currentDocs[idx] = rejectedDoc
            } else {
                currentDocs.add(rejectedDoc)
            }
            writeDocsToFile(canonicalFile, currentDocs)
            Log.i(TAG, "Manifest updated: Rejected non-textual file '${doc.name}' recorded. (Total in manifest: ${currentDocs.size})")
        } catch (e: Exception) {
            Log.e(TAG, "Error recording rejected non-textual file: ${e.message}", e)
        }
    }

    /**
     * Permanently deletes any legacy or redundant metadata storage locations:
     * 1. Redundant SharedPreferences cache ('smartdoc_library' -> 'items')
     * 2. Legacy 'smartdoc_metadata.json' in filesDir
     * 3. Redundant external public file in Documents/SmartDocManager/
     * 4. Any custom directory metadata files and preferences
     */
    fun deleteRedundantLocations(context: Context) {
        // 1. Clear redundant SharedPreferences
        try {
            val pref = context.getSharedPreferences("smartdoc_library", Context.MODE_PRIVATE)
            if (pref.contains("items")) {
                pref.edit().remove("items").apply()
                Log.i(TAG, "Deleted redundant SharedPreferences 'items' metadata cache")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error removing SharedPreferences metadata: ${e.message}")
        }

        // 2. Delete redundant legacy file in filesDir if named smartdoc_metadata.json
        try {
            val legacyInternal = File(context.filesDir, LEGACY_METADATA_FILENAME)
            if (legacyInternal.exists()) {
                legacyInternal.delete()
                Log.i(TAG, "Deleted redundant $LEGACY_METADATA_FILENAME")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error deleting legacy internal file: ${e.message}")
        }

        // 3. Delete redundant external public file in Documents/SmartDocManager/
        try {
            val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            val legacyFolder = File(docsDir, DEFAULT_FOLDER)
            val legacyExternalFile1 = File(legacyFolder, METADATA_FILENAME)
            if (legacyExternalFile1.exists()) {
                legacyExternalFile1.delete()
                Log.i(TAG, "Deleted redundant external public file: ${legacyExternalFile1.absolutePath}")
            }
            val legacyExternalFile2 = File(legacyFolder, LEGACY_METADATA_FILENAME)
            if (legacyExternalFile2.exists()) {
                legacyExternalFile2.delete()
                Log.i(TAG, "Deleted redundant external public file: ${legacyExternalFile2.absolutePath}")
            }
            if (legacyFolder.exists()) {
                val contents = legacyFolder.listFiles()
                if (contents.isNullOrEmpty()) {
                    legacyFolder.delete()
                    Log.i(TAG, "Deleted empty redundant directory: ${legacyFolder.absolutePath}")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error deleting redundant external metadata: ${e.message}")
        }

        // 4. Delete custom directory metadata if set previously
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val customPath = prefs.getString(KEY_CUSTOM_PATH, null)
            if (!customPath.isNullOrBlank()) {
                val customFile = File(customPath, METADATA_FILENAME)
                if (customFile.exists()) {
                    customFile.delete()
                    Log.i(TAG, "Deleted redundant custom file: ${customFile.absolutePath}")
                }
                prefs.edit().clear().apply()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error deleting redundant custom metadata: ${e.message}")
        }
    }

    /**
     * Saves document metadata strictly to the single canonical internal private file.
     * Preserves previously recorded rejected non-textual files in the manifest so they never get wiped.
     * Guarantees zero redundant writes and cleans up any legacy locations.
     */
    suspend fun save(context: Context, items: List<Doc>) {
        withContext(Dispatchers.IO) {
            try {
                val canonicalFile = getMetadataFile(context)
                val existingNonTextDocs = mutableListOf<Doc>()
                if (canonicalFile.exists() && canonicalFile.length() > 5L) {
                    try {
                        val existingArray = JSONArray(canonicalFile.readText())
                        for (i in 0 until existingArray.length()) {
                            val o = existingArray.getJSONObject(i)
                            val st = o.optString("status", "")
                            if (st == "REJECTED_NON_TEXTUAL" || st == "NO_TEXT") {
                                existingNonTextDocs.add(Doc(
                                    uri = o.optString("uri", ""),
                                    name = o.optString("name", ""),
                                    type = o.optString("type", "Document"),
                                    modified = o.optLong("modified"),
                                    size = o.optLong("size"),
                                    category = o.optString("category", "Rejected Non-Textual"),
                                    proposed = o.optString("proposed", "N/A"),
                                    custom = o.optString("custom", ""),
                                    status = "REJECTED_NON_TEXTUAL",
                                    digest = o.optString("digest", ""),
                                    promptSent = o.optString("promptSent", ""),
                                    responseReceived = o.optString("responseReceived", ""),
                                    extractedText = o.optString("extractedText", ""),
                                    dimensions = o.optString("dimensions", ""),
                                    metadata = o.optString("metadata", "")
                                ))
                            }
                        }
                    } catch (_: Exception) {}
                }

                // Combine items with preserved rejected non-textual records
                val itemsKeys = items.map { if (it.uri.isNotBlank()) it.uri else "${it.name}_${it.size}" }.toSet()
                val mergedList = items.toMutableList()
                for (nt in existingNonTextDocs) {
                    val key = if (nt.uri.isNotBlank()) nt.uri else "${nt.name}_${nt.size}"
                    if (key !in itemsKeys) {
                        mergedList.add(nt)
                    }
                }

                writeDocsToFile(canonicalFile, mergedList)
                Log.i(TAG, "Saved ${mergedList.size} documents (${items.size} active, ${mergedList.size - items.size} rejected non-textual) to internal manifest: ${canonicalFile.absolutePath}")

                // Clean up redundant locations
                deleteRedundantLocations(context)
            } catch (e: Exception) {
                Log.e(TAG, "Error saving persistent metadata: ${e.message}", e)
            }
        }
    }

    /**
     * Loads saved metadata strictly from the single canonical internal private file.
     * When the app is uninstalled, internal storage is removed by Android OS.
     * External storage is never read from so reinstallation always begins fresh.
     */
    fun loadAndVerify(context: Context): Pair<List<Doc>, Int> {
        val canonicalFile = getMetadataFile(context)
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
                        mergedDocsMap[key] = doc
                    }
                }
                Log.i(TAG, "Loaded $count docs from $sourceName (Total unified: ${mergedDocsMap.size})")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to parse metadata from $sourceName: ${e.message}")
            }
        }

        // 1. Primary & Sole Source: Canonical internal app file
        if (canonicalFile.exists() && canonicalFile.length() > 5L) {
            try {
                parseAndMerge(canonicalFile.readText(), "canonical internal storage")
            } catch (_: Exception) {}
        }

        val resultDocs = mergedDocsMap.values.toList()
        Log.i(TAG, "loadAndVerify: Total restored documents in single internal storage: ${resultDocs.size}")

        // Always clean up any external or legacy locations
        deleteRedundantLocations(context)

        return Pair(resultDocs, 0)
    }
}
