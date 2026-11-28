package com.docuvault.app.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.docuvault.app.data.dedup.Sha256Deduplicator
import com.docuvault.app.data.extractor.DocumentTextExtractor
import com.docuvault.app.data.remote.GeminiApiKeyStore
import com.docuvault.app.data.remote.GeminiNamingClient
import com.docuvault.app.data.remote.WebDocumentStructureLookup
import com.docuvault.app.data.storage.AppStorageMigration
import com.docuvault.app.data.storage.PhysicalRenamer
import com.docuvault.app.data.storage.StorageCrawler
import com.docuvault.app.domain.model.DashboardUiState
import com.docuvault.app.domain.model.DocumentEntity
import com.docuvault.app.domain.model.DuplicateEntry
import com.docuvault.app.domain.model.ProcessingProgress
import com.docuvault.app.domain.taxonomy.DocumentContentValidator
import com.docuvault.app.domain.taxonomy.DocumentTaxonomyEngine
import com.docuvault.app.domain.taxonomy.NamingQualityComparator
import com.docuvault.app.worker.DeltaCrawlerWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

class DocuVaultViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow<DashboardUiState>(
        DashboardUiState.Idle(
            totalFiles = 0,
            renamedFiles = 0,
            pendingAiFiles = 0,
            documents = emptyList()
        )
    )
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    private val _hasStoragePermission = MutableStateFlow(false)
    val hasStoragePermission: StateFlow<Boolean> = _hasStoragePermission.asStateFlow()

    private val _hasApiKey = MutableStateFlow(false)
    val hasApiKey: StateFlow<Boolean> = _hasApiKey.asStateFlow()

    private val _crawlerLogs = MutableStateFlow<List<String>>(emptyList())
    val crawlerLogs: StateFlow<List<String>> = _crawlerLogs.asStateFlow()

    private val _crawledFilesCount = MutableStateFlow(0)
    val crawledFilesCount: StateFlow<Int> = _crawledFilesCount.asStateFlow()

    private val _duplicates = MutableStateFlow<List<DuplicateEntry>>(emptyList())
    val duplicates: StateFlow<List<DuplicateEntry>> = _duplicates.asStateFlow()

    private val _selectedPickerIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedPickerIds: StateFlow<Set<String>> = _selectedPickerIds.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val statePrefs by lazy {
        getApplication<Application>().getSharedPreferences("docuvault_state_prefs", Context.MODE_PRIVATE)
    }

    private var lastCrawledSignature: Set<String> = emptySet()
    private val processedStatusMap = mutableMapOf<String, Boolean>()
    private val fileSummariesMap = mutableMapOf<String, JSONObject>()
    private val revertedPaths = mutableSetOf<String>()
    private val invalidPaths = mutableSetOf<String>()
    private var watcherJob: Job? = null

    init {
        val cleaned = AppStorageMigration.runOneTimeCleanupIfNeeded(application)
        if (cleaned) {
            appendLog("[Migration] One-time app storage cleanup completed for v1.1.0.")
        }
        loadPersistedSets()
        restorePersistedDocuments()
        _hasApiKey.value = GeminiApiKeyStore.hasApiKey(application)
        refreshPermissions(application)
    }

    private fun restorePersistedDocuments() {
        val restored = fileSummariesMap.entries.mapNotNull { (path, json) ->
            val f = File(path)
            if (!f.exists()) return@mapNotNull null
            DocumentEntity(
                id = path.hashCode().toString(),
                originalPath = path,
                originalName = json.optString("originalName", f.name),
                currentPath = path,
                currentName = json.optString("renamedName", f.name),
                category = com.docuvault.app.domain.model.DocumentCategory.OTHER,
                subType = json.optString("source", "Local"),
                aiReason = "Organized (${json.optString("source", "Local")})",
                contentSummary = json.optString("summary", ""),
                sizeBytes = f.length(),
                lastModifiedMs = f.lastModified(),
                isRenamed = true
            )
        }
        if (restored.isNotEmpty()) {
            _uiState.value = DashboardUiState.Idle(
                totalFiles = restored.size,
                renamedFiles = restored.size,
                pendingAiFiles = 0,
                documents = restored
            )
        }
    }

    fun saveApiKey(rawKey: String) {
        if (!GeminiApiKeyStore.isPlausibleKeyFormat(rawKey)) {
            showToast("Please enter a valid Google AI Studio API key.")
            return
        }
        GeminiApiKeyStore.saveApiKey(getApplication(), rawKey)
        _hasApiKey.value = true
        lastCrawledSignature = emptySet() // Re-evaluate pending low-confidence files
        appendLog("[AI Studio] API key saved. Processing pending files...")
        showToast("API key saved! Checking pending files...")
        if (_hasStoragePermission.value) {
            startDeltaWatcher()
        }
    }

    fun clearApiKey() {
        GeminiApiKeyStore.clearApiKey(getApplication())
        _hasApiKey.value = false
        showToast("API key removed. Enter a key to resume organizing.")
    }

    private fun fileStorageKey(file: File): String {
        val dirPathWithoutName = file.parentFile?.absolutePath ?: ""
        return "$dirPathWithoutName|${file.length()}|${file.lastModified()}"
    }

    private fun loadPersistedSets() {
        processedStatusMap.clear()
        fileSummariesMap.clear()
        invalidPaths.clear()
        val rawMap = statePrefs.getString("processed_status_map", null)
        if (!rawMap.isNullOrBlank()) {
            runCatching {
                val json = JSONObject(rawMap)
                json.keys().forEach { key ->
                    processedStatusMap[key] = json.optBoolean(key, false)
                }
            }
        }
        val rawSummaries = statePrefs.getString("file_summaries", null)
        if (!rawSummaries.isNullOrBlank()) {
            runCatching {
                val json = JSONObject(rawSummaries)
                json.keys().forEach { key ->
                    json.optJSONObject(key)?.let { fileSummariesMap[key] = it }
                }
            }
        }
        invalidPaths.addAll(statePrefs.getStringSet("invalid_paths", emptySet()) ?: emptySet())
    }

    private fun savePersistedSets() {
        val json = JSONObject()
        processedStatusMap.forEach { (k, v) -> json.put(k, v) }
        val summariesJson = JSONObject()
        fileSummariesMap.forEach { (k, v) -> summariesJson.put(k, v) }
        statePrefs.edit()
            .putString("processed_status_map", json.toString())
            .putString("file_summaries", summariesJson.toString())
            .putStringSet("invalid_paths", invalidPaths.toSet())
            .apply()
    }

    private fun recordFileSummary(
        originalName: String,
        finalFile: File,
        source: String,
        extractedText: String
    ) {
        val entry = JSONObject().apply {
            put("originalName", originalName)
            put("renamedName", finalFile.name)
            put("source", source)
            put("summary", extractedText.replace(Regex("\\s+"), " ").trim().take(400))
        }
        fileSummariesMap[finalFile.absolutePath] = entry
    }

    fun refreshPermissions(context: Context = getApplication()) {
        val granted = checkStoragePermission(context)
        val wasGranted = _hasStoragePermission.value
        _hasStoragePermission.value = granted

        if (granted && (!wasGranted || watcherJob == null)) {
            scheduleBackgroundDeltaWorker()
            startDeltaWatcher()
        }
    }

    private fun checkStoragePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            val read = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            val write = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            read && write
        }
    }

    private fun scheduleBackgroundDeltaWorker() {
        val periodicRequest = PeriodicWorkRequestBuilder<DeltaCrawlerWorker>(
            15,
            TimeUnit.MINUTES
        ).build()
        WorkManager.getInstance(getApplication()).enqueueUniquePeriodicWork(
            "DocuVaultDeltaCrawler",
            ExistingPeriodicWorkPolicy.KEEP,
            periodicRequest
        )
        appendLog("[WorkManager] Background delta crawler scheduled (15m interval).")
    }

    private fun startDeltaWatcher() {
        if (watcherJob?.isActive == true) return
        watcherJob = viewModelScope.launch {
            while (isActive) {
                if (_hasStoragePermission.value && _uiState.value !is DashboardUiState.ProcessingBatch) {
                    scanAndProcessDelta()
                }
                delay(5000L)
            }
        }
    }

    private suspend fun scanAndProcessDelta() {
        val ctx = getApplication<Application>()
        val discoveredFiles = withContext(Dispatchers.IO) {
            StorageCrawler.crawl(maxFiles = 500)
        }

        val currentSignature = discoveredFiles
            .map { "${it.absolutePath}|${it.length()}|${it.lastModified()}" }
            .toSet()

        if (currentSignature == lastCrawledSignature) {
            return
        }

        val addedCount = (currentSignature - lastCrawledSignature).size
        val removedCount = (lastCrawledSignature - currentSignature).size
        lastCrawledSignature = currentSignature
        _crawledFilesCount.value = discoveredFiles.size

        if (addedCount > 0 || removedCount > 0) {
            appendLog("[Crawler] Delta detected: +$addedCount added, -$removedCount removed (Total: ${discoveredFiles.size}).")
        }

        val existingPaths = discoveredFiles.map { it.absolutePath }.toSet()
        val currentDocs = when (val s = _uiState.value) {
            is DashboardUiState.Idle -> s.documents
            is DashboardUiState.ProcessingBatch -> s.documents
            is DashboardUiState.Error -> emptyList()
        }.filter { it.currentPath in existingPaths }.toMutableList()

        val pendingDocs = when (val s = _uiState.value) {
            is DashboardUiState.Idle -> s.pendingDocuments
            is DashboardUiState.ProcessingBatch -> s.pendingDocuments
            is DashboardUiState.Error -> emptyList()
        }.filter { it.currentPath in existingPaths }.toMutableList()

        // Remove stale picker selections for deleted files
        val validIds = currentDocs.map { it.id }.toSet()
        _selectedPickerIds.value = _selectedPickerIds.value.intersect(validIds)

        // Update SHA-256 duplicates automatically
        val detectedDups = withContext(Dispatchers.IO) {
            Sha256Deduplicator.findDuplicates(discoveredFiles)
        }
        _duplicates.value = detectedDups
        if (detectedDups.isNotEmpty()) {
            appendLog("[Dedup] ${detectedDups.size} exact SHA-256 duplicate(s) detected.")
        }

        val duplicatePaths = detectedDups.map { it.duplicatePath }.toSet()
        // Ensure all already-processed files remain visible in Renamed Files
        discoveredFiles.filter { processedStatusMap[fileStorageKey(it)] == true }.forEach { file ->
            if (currentDocs.none { it.currentPath == file.absolutePath }) {
                val json = fileSummariesMap[file.absolutePath]
                currentDocs.add(
                    DocumentEntity(
                        id = file.absolutePath.hashCode().toString(),
                        originalPath = file.absolutePath,
                        originalName = json?.optString("originalName", file.name) ?: file.name,
                        currentPath = file.absolutePath,
                        currentName = file.name,
                        category = com.docuvault.app.domain.model.DocumentCategory.OTHER,
                        subType = json?.optString("source", "Local") ?: "Local",
                        aiReason = "Organized (${json?.optString("source", "Local") ?: "Local"})",
                        contentSummary = json?.optString("summary", "") ?: "",
                        sizeBytes = file.length(),
                        lastModifiedMs = file.lastModified(),
                        isRenamed = true
                    )
                )
            }
        }

        val pendingFiles = discoveredFiles.filter { file ->
            val isProcessed = processedStatusMap[fileStorageKey(file)] == true
            !isProcessed &&
                file.absolutePath !in revertedPaths &&
                file.absolutePath !in invalidPaths &&
                file.absolutePath !in duplicatePaths
        }

        if (pendingFiles.isEmpty()) {
            _uiState.value = DashboardUiState.Idle(
                totalFiles = discoveredFiles.size,
                renamedFiles = currentDocs.count { it.isRenamed },
                pendingAiFiles = pendingDocs.size,
                documents = currentDocs,
                pendingDocuments = pendingDocs
            )
            return
        }

        // Run automatic classification & physical renaming
        val total = pendingFiles.size
        pendingFiles.forEachIndexed { index, file ->
            _uiState.value = DashboardUiState.ProcessingBatch(
                progress = ProcessingProgress(
                    totalInBatch = total,
                    completedInBatch = index,
                    currentFileName = file.name
                ),
                documents = currentDocs.toList(),
                pendingDocuments = pendingDocs.toList()
            )

            val text = DocumentTextExtractor.extractText(ctx, file)
            if (!DocumentContentValidator.isValidDocumentContent(text)) {
                invalidPaths.add(file.absolutePath)
                currentDocs.removeAll { it.currentPath == file.absolutePath }
                pendingDocs.removeAll { it.currentPath == file.absolutePath }
                savePersistedSets()
                appendLog("🚫 Invalid (no document text): ${file.name}")
                delay(200L)
                return@forEachIndexed
            }

            val cleanSummary = text.replace(Regex("\\s+"), " ").trim().take(400)
            val initialLocal = DocumentTaxonomyEngine.classify(
                extractedText = text,
                originalFileName = file.name,
                extension = file.extension,
                fallbackTimestampMs = file.lastModified()
            )
            val apiKey = GeminiApiKeyStore.getApiKey(ctx).orEmpty()
            val localResult = if (initialLocal.category == com.docuvault.app.domain.model.DocumentCategory.OTHER && apiKey.isBlank()) {
                val webHint = WebDocumentStructureLookup.lookupDocumentTopic(text)
                if (webHint != null) {
                    appendLog("🌐 Web structure hint [${file.name}]: $webHint")
                    DocumentTaxonomyEngine.classify(
                        extractedText = text,
                        originalFileName = file.name,
                        extension = file.extension,
                        fallbackTimestampMs = file.lastModified(),
                        webTopicHint = webHint
                    )
                } else {
                    initialLocal
                }
            } else {
                initialLocal
            }

            if (localResult.isLowConfidence) {
                if (apiKey.isBlank()) {
                    pendingDocs.removeAll { it.currentPath == file.absolutePath }
                    pendingDocs.add(
                        DocumentEntity(
                            id = file.absolutePath.hashCode().toString(),
                            originalPath = file.absolutePath,
                            originalName = file.name,
                            currentPath = file.absolutePath,
                            currentName = file.name,
                            category = localResult.category,
                            subType = "Pending AI",
                            aiReason = "Insufficient offline data. Add Gemini API key in Settings to rename.",
                            contentSummary = cleanSummary,
                            sizeBytes = file.length(),
                            lastModifiedMs = file.lastModified(),
                            isRenamed = false
                        )
                    )
                    appendLog("⏳ Pending AI [${file.name}]: Insufficient offline data (configure API key in Settings).")
                    return@forEachIndexed
                }

                val summaryPreview = text.take(160).replace('\n', ' ')
                appendLog("📤 Summary [${file.name}]: $summaryPreview")
                val geminiResult = GeminiNamingClient.suggestFilename(
                    apiKey = apiKey,
                    extractedText = text,
                    originalFileName = file.name,
                    localCandidate = localResult.proposedNameWithoutExt
                )

                if (geminiResult == null) {
                    val webHint = WebDocumentStructureLookup.lookupDocumentTopic(text)
                    val fallbackResult = DocumentTaxonomyEngine.classify(
                        extractedText = text,
                        originalFileName = file.name,
                        extension = file.extension,
                        fallbackTimestampMs = file.lastModified(),
                        webTopicHint = webHint
                    )
                    if (!fallbackResult.isLowConfidence) {
                        val chosenName = fallbackResult.proposedNameWithoutExt
                        android.util.Log.d("DocuVaultRename", "${file.name} -> $chosenName (source=WebFallback)")
                        val renamed = withContext(Dispatchers.IO) {
                            PhysicalRenamer.renameFilePhysically(ctx, file, chosenName)
                        }
                        val finalFile = renamed ?: file
                        processedStatusMap[fileStorageKey(finalFile)] = true
                        recordFileSummary(file.name, finalFile, "WebFallback", text)
                        savePersistedSets()
                        pendingDocs.removeAll { it.currentPath == file.absolutePath || it.currentPath == finalFile.absolutePath }
                        currentDocs.removeAll { it.currentPath == file.absolutePath || it.currentPath == finalFile.absolutePath }
                        currentDocs.add(
                            0,
                            DocumentEntity(
                                id = UUID.randomUUID().toString(),
                                originalPath = file.absolutePath,
                                originalName = file.name,
                                currentPath = finalFile.absolutePath,
                                currentName = finalFile.name,
                                category = fallbackResult.category,
                                subType = fallbackResult.subType,
                                aiReason = fallbackResult.reason,
                                contentSummary = cleanSummary,
                                sizeBytes = finalFile.length(),
                                lastModifiedMs = finalFile.lastModified(),
                                isRenamed = renamed != null
                            )
                        )
                        appendLog("🌐 Organized (Web/Content): ${finalFile.name}")
                        return@forEachIndexed
                    }

                    pendingDocs.removeAll { it.currentPath == file.absolutePath }
                    pendingDocs.add(
                        DocumentEntity(
                            id = file.absolutePath.hashCode().toString(),
                            originalPath = file.absolutePath,
                            originalName = file.name,
                            currentPath = file.absolutePath,
                            currentName = file.name,
                            category = localResult.category,
                            subType = "Pending AI",
                            aiReason = "AI unavailable or rate-limited; kept pending for retry.",
                            contentSummary = cleanSummary,
                            sizeBytes = file.length(),
                            lastModifiedMs = file.lastModified(),
                            isRenamed = false
                        )
                    )
                    appendLog("⏳ Pending AI [${file.name}]: AI unavailable/rate-limited; keeping file pending.")
                    return@forEachIndexed
                }

                appendLog("🤖 AI [${file.name}]: ${geminiResult.suggestedNameWithoutExt} (${geminiResult.category.displayName})")
                val chosenName = geminiResult.suggestedNameWithoutExt
                android.util.Log.d("DocuVaultRename", "${file.name} -> $chosenName (source=Gemini)")

                val renamed = withContext(Dispatchers.IO) {
                    PhysicalRenamer.renameFilePhysically(ctx, file, chosenName)
                }
                val finalFile = renamed ?: file
                processedStatusMap[fileStorageKey(finalFile)] = true
                recordFileSummary(file.name, finalFile, "Gemini", text)
                savePersistedSets()

                pendingDocs.removeAll { it.currentPath == file.absolutePath || it.currentPath == finalFile.absolutePath }
                currentDocs.removeAll { it.currentPath == file.absolutePath || it.currentPath == finalFile.absolutePath }
                currentDocs.add(
                    0,
                    DocumentEntity(
                        id = UUID.randomUUID().toString(),
                        originalPath = file.absolutePath,
                        originalName = file.name,
                        currentPath = finalFile.absolutePath,
                        currentName = finalFile.name,
                        category = geminiResult.category,
                        subType = geminiResult.subType,
                        aiReason = geminiResult.reason,
                        contentSummary = cleanSummary,
                        sizeBytes = finalFile.length(),
                        lastModifiedMs = finalFile.lastModified(),
                        isRenamed = renamed != null
                    )
                )
                appendLog("🔄 Organized (AI): ${finalFile.name}")
                delay(2500L)
            } else {
                val chosenName = localResult.proposedNameWithoutExt
                android.util.Log.d("DocuVaultRename", "${file.name} -> $chosenName (source=Local)")
                appendLog("⚡ Offline [${file.name}]: $chosenName")

                val renamed = withContext(Dispatchers.IO) {
                    PhysicalRenamer.renameFilePhysically(ctx, file, chosenName)
                }
                val finalFile = renamed ?: file
                processedStatusMap[fileStorageKey(finalFile)] = true
                recordFileSummary(file.name, finalFile, "Local", text)
                savePersistedSets()

                pendingDocs.removeAll { it.currentPath == file.absolutePath || it.currentPath == finalFile.absolutePath }
                currentDocs.removeAll { it.currentPath == file.absolutePath || it.currentPath == finalFile.absolutePath }
                currentDocs.add(
                    0,
                    DocumentEntity(
                        id = UUID.randomUUID().toString(),
                        originalPath = file.absolutePath,
                        originalName = file.name,
                        currentPath = finalFile.absolutePath,
                        currentName = finalFile.name,
                        category = localResult.category,
                        subType = localResult.subType,
                        aiReason = localResult.reason,
                        contentSummary = cleanSummary,
                        sizeBytes = finalFile.length(),
                        lastModifiedMs = finalFile.lastModified(),
                        isRenamed = renamed != null
                    )
                )
                delay(300L)
            }
        }

        // Refresh signature after physical renames so next poll doesn't re-trigger
        val postRenameFiles = withContext(Dispatchers.IO) {
            StorageCrawler.crawl(maxFiles = 500)
        }
        lastCrawledSignature = postRenameFiles
            .map { "${it.absolutePath}|${it.length()}|${it.lastModified()}" }
            .toSet()
        _crawledFilesCount.value = postRenameFiles.size

        _uiState.value = DashboardUiState.Idle(
            totalFiles = postRenameFiles.size,
            renamedFiles = currentDocs.count { it.isRenamed },
            pendingAiFiles = pendingDocs.size,
            documents = currentDocs,
            pendingDocuments = pendingDocs
        )
        showToast("✓ Organized ${currentDocs.count { it.isRenamed }} file(s). Pending: ${pendingDocs.size}.")
    }

    fun undoRename(documentId: String) {
        val current = _uiState.value as? DashboardUiState.Idle ?: return
        val target = current.documents.firstOrNull { it.id == documentId } ?: return

        viewModelScope.launch {
            val file = File(target.currentPath)
            val revertedFile = if (file.exists()) {
                withContext(Dispatchers.IO) {
                    PhysicalRenamer.revertRename(getApplication(), file, target.originalName)
                }
            } else null

            val revertedFileObj = revertedFile ?: File(target.originalPath)
            revertedPaths.add(revertedFileObj.absolutePath)
            processedStatusMap[fileStorageKey(file)] = false
            processedStatusMap[fileStorageKey(revertedFileObj)] = false
            savePersistedSets()

            val remaining = current.documents.filterNot { it.id == documentId }
            _selectedPickerIds.value = _selectedPickerIds.value - documentId
            _uiState.value = current.copy(
                renamedFiles = remaining.count { it.isRenamed },
                pendingAiFiles = current.pendingAiFiles + 1,
                documents = remaining
            )
            appendLog("↩️ Reverted: ${target.originalName}")
            showToast("Reverted on-disk to: ${target.originalName}")
        }
    }

    fun deleteDuplicate(duplicateId: String) {
        val target = _duplicates.value.firstOrNull { it.id == duplicateId } ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val file = File(target.duplicatePath)
                if (file.exists()) file.delete()
            }
            _duplicates.value = _duplicates.value.filterNot { it.id == duplicateId }
            appendLog("🗑️ Deleted duplicate: ${target.duplicateName}")
            showToast("Duplicate file deleted from storage.")
        }
    }

    fun togglePickerSelection(documentId: String) {
        val current = _selectedPickerIds.value
        _selectedPickerIds.value = if (documentId in current) {
            current - documentId
        } else {
            current + documentId
        }
    }

    fun clearAppStoredDataAndRescan() {
        if (_uiState.value is DashboardUiState.ProcessingBatch) {
            showToast("Wait for current batch to finish before resetting.")
            return
        }
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            withContext(Dispatchers.IO) {
                statePrefs.edit().clear().commit()
                ctx.cacheDir?.listFiles()?.forEach { it.deleteRecursively() }
                ctx.filesDir?.listFiles()?.forEach { it.deleteRecursively() }
            }
            processedStatusMap.clear()
            fileSummariesMap.clear()
            revertedPaths.clear()
            invalidPaths.clear()
            lastCrawledSignature = emptySet()
            _crawledFilesCount.value = 0
            _duplicates.value = emptyList()
            _selectedPickerIds.value = emptySet()
            _uiState.value = DashboardUiState.Idle(
                totalFiles = 0,
                renamedFiles = 0,
                pendingAiFiles = 0,
                documents = emptyList()
            )
            appendLog("[Reset] Deleted app stored data. Re-running crawler & organizer...")
            showToast("App data cleared. Re-running crawler...")
            if (_hasStoragePermission.value) {
                scanAndProcessDelta()
            }
        }
    }

    fun enqueueBackgroundDeltaWorker() {
        val request = OneTimeWorkRequestBuilder<DeltaCrawlerWorker>().build()
        WorkManager.getInstance(getApplication()).enqueue(request)
        appendLog("[WorkManager] ▶ Manual delta scan triggered.")
        showToast("Background delta scan triggered.")
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun showToast(message: String) {
        _toastMessage.value = message
    }

    private fun appendLog(line: String) {
        _crawlerLogs.value = (_crawlerLogs.value + line).takeLast(120)
    }
}
