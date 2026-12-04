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
import com.docuvault.app.data.remote.LocalLlmNamingClient
import com.docuvault.app.data.storage.AppStorageMigration
import com.docuvault.app.data.storage.PhysicalRenamer
import com.docuvault.app.data.storage.ProcessingStateStore
import com.docuvault.app.data.storage.StorageCrawler
import com.docuvault.app.domain.model.DashboardUiState
import com.docuvault.app.domain.model.DocumentEntity
import com.docuvault.app.domain.model.DuplicateEntry
import com.docuvault.app.domain.model.ProcessingProgress
import com.docuvault.app.domain.taxonomy.DocumentAnchorDetector
import com.docuvault.app.domain.taxonomy.DocumentContentValidator
import com.docuvault.app.domain.taxonomy.DocumentTaxonomyEngine
import com.docuvault.app.domain.taxonomy.NamingConsistencyGuard
import com.docuvault.app.domain.taxonomy.NamingQualityComparator
import com.docuvault.app.worker.ApiUpgradeNotification
import com.docuvault.app.worker.ApiUpgradeWorker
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

    private val _processingChoiceRequired = MutableStateFlow(false)
    val processingChoiceRequired: StateFlow<Boolean> = _processingChoiceRequired.asStateFlow()

    private val _selectedPickerIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedPickerIds: StateFlow<Set<String>> = _selectedPickerIds.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val statePrefs by lazy {
        getApplication<Application>().getSharedPreferences("docuvault_state_prefs", Context.MODE_PRIVATE)
    }

    private var lastCrawledSignature: Set<String> = emptySet()
    private val processedStatusMap = mutableMapOf<String, String>()
    private val fileSummariesMap = mutableMapOf<String, JSONObject>()
    private val revertedPaths = mutableSetOf<String>()
    private val invalidPaths = mutableSetOf<String>()
    private val extractedTextCache = mutableMapOf<String, String>()
    private var lastPromptedPendingSignature: Set<String> = emptySet()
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

    private fun parsePersistedCategory(raw: String?): com.docuvault.app.domain.model.DocumentCategory {
        if (raw.isNullOrBlank()) return com.docuvault.app.domain.model.DocumentCategory.OTHER
        return com.docuvault.app.domain.model.DocumentCategory.entries.firstOrNull {
            it.name.equals(raw, ignoreCase = true) || it.displayName.equals(raw, ignoreCase = true)
        } ?: com.docuvault.app.domain.model.DocumentCategory.OTHER
    }

    private fun restorePersistedDocuments() {
        val restored = fileSummariesMap.entries.mapNotNull { (path, json) ->
            val f = File(path)
            if (!f.exists()) return@mapNotNull null
            val source = json.optString("source", "Local").ifBlank { "Local" }
            DocumentEntity(
                id = path.hashCode().toString(),
                originalPath = path,
                originalName = json.optString("originalName", f.name),
                currentPath = path,
                currentName = json.optString("renamedName", f.name),
                category = parsePersistedCategory(json.optString("category", "")),
                subType = source,
                aiReason = "Organized ($source)",
                contentSummary = json.optString("summary", ""),
                sizeBytes = f.length(),
                lastModifiedMs = f.lastModified(),
                isRenamed = true,
                processingSource = source,
                apiPrompt = json.optString("apiPrompt", "").takeIf { it.isNotBlank() },
                apiResponse = json.optString("apiResponse", "").takeIf { it.isNotBlank() }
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

    fun saveApiKey(rawKey: String): Boolean {
        if (!GeminiApiKeyStore.isPlausibleKeyFormat(rawKey)) {
            showToast("Please enter a valid Google AI Studio API key.")
            return false
        }
        GeminiApiKeyStore.saveApiKey(getApplication(), rawKey)
        _hasApiKey.value = true
        appendLog("[AI Studio] API key saved.")
        showToast("API key saved.")
        return true
    }

    fun clearApiKey() {
        GeminiApiKeyStore.clearApiKey(getApplication())
        _hasApiKey.value = false
        showToast("API key removed. Enter a key to resume organizing.")
    }

    private fun fileStorageKey(file: File): String = ProcessingStateStore.fileStorageKey(file)

    private fun loadPersistedSets() {
        val snapshot = ProcessingStateStore.load(getApplication())
        processedStatusMap.clear()
        processedStatusMap.putAll(snapshot.processedStatusMap)
        fileSummariesMap.clear()
        fileSummariesMap.putAll(snapshot.fileSummariesMap)
        invalidPaths.clear()
        invalidPaths.addAll(snapshot.invalidPaths)
        revertedPaths.clear()
        revertedPaths.addAll(snapshot.revertedPaths)
    }

    private fun savePersistedSets() {
        ProcessingStateStore.save(
            getApplication(),
            ProcessingStateStore.Snapshot(
                processedStatusMap = processedStatusMap.toMutableMap(),
                fileSummariesMap = fileSummariesMap.toMutableMap(),
                invalidPaths = invalidPaths.toMutableSet(),
                revertedPaths = revertedPaths.toMutableSet()
            )
        )
    }

    private fun recordFileSummary(
        originalName: String,
        finalFile: File,
        source: String,
        extractedText: String,
        apiPrompt: String? = null,
        apiResponse: String? = null,
        oldPath: String? = null,
        categoryName: String? = null
    ) {
        if (!oldPath.isNullOrBlank() && oldPath != finalFile.absolutePath) {
            fileSummariesMap.remove(oldPath)
        }
        val entry = JSONObject().apply {
            put("originalName", originalName)
            put("renamedName", finalFile.name)
            put("source", source)
            put("summary", extractedText.replace(Regex("\\s+"), " ").trim().take(400))
            if (!categoryName.isNullOrBlank()) put("category", categoryName)
            Sha256Deduplicator.contentFingerprint(extractedText)?.let { put("contentHash", it) }
            if (!apiPrompt.isNullOrBlank()) put("apiPrompt", apiPrompt)
            if (!apiResponse.isNullOrBlank()) put("apiResponse", apiResponse)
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

        val nextResetAtMs = ProcessingStateStore.getNextResetAtMs(context)
        if (nextResetAtMs > System.currentTimeMillis() && GeminiApiKeyStore.hasApiKey(context)) {
            val apiCount = processedStatusMap.values.count { it == ProcessingStateStore.STATE_API }
            val pendingForApiCount = processedStatusMap.values.count { it == ProcessingStateStore.STATE_LOCAL }
            ApiUpgradeNotification.showWaiting(
                context = context,
                apiProcessedCount = apiCount,
                pendingForApiCount = pendingForApiCount,
                nextResetAtMs = nextResetAtMs
            )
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

    private suspend fun scanAndProcessDelta(useApiProcessing: Boolean? = null) {
        val ctx = getApplication<Application>()
        loadPersistedSets()
        val discoveredFiles = withContext(Dispatchers.IO) {
            StorageCrawler.crawl(maxFiles = 2000)
        }

        val currentSignature = discoveredFiles
            .map { "${it.absolutePath}|${it.length()}|${it.lastModified()}" }
            .toSet()

        if (currentSignature == lastCrawledSignature && useApiProcessing == null) {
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
        val binaryDuplicatePaths = detectedDups.map { it.duplicatePath }.toSet()

        val contentHashToPrimaryPath = mutableMapOf<String, String>()
        fileSummariesMap.forEach { (path, json) ->
            val ch = json.optString("contentHash", "")
            if (ch.isNotBlank() && File(path).exists()) {
                contentHashToPrimaryPath.putIfAbsent(ch, path)
            }
        }

        val contentDuplicates = mutableListOf<DuplicateEntry>()
        val contentDuplicatePaths = mutableSetOf<String>()
        if (contentHashToPrimaryPath.isNotEmpty()) {
            val candidatesForContentCheck = discoveredFiles.filter { file ->
                val state = processedStatusMap[fileStorageKey(file)]
                state != ProcessingStateStore.STATE_LOCAL &&
                    state != ProcessingStateStore.STATE_API &&
                    file.absolutePath !in revertedPaths &&
                    file.absolutePath !in invalidPaths &&
                    file.absolutePath !in binaryDuplicatePaths
            }
            for (file in candidatesForContentCheck) {
                val text = extractedTextCache.getOrPut(fileStorageKey(file)) {
                    DocumentTextExtractor.extractText(ctx, file)
                }
                if (!DocumentContentValidator.isValidDocumentContent(text)) {
                    invalidPaths.add(file.absolutePath)
                    continue
                }
                val contentHash = Sha256Deduplicator.contentFingerprint(text)
                val existingPrimaryPath = if (contentHash != null) contentHashToPrimaryPath[contentHash] else null
                if (existingPrimaryPath != null && existingPrimaryPath != file.absolutePath && File(existingPrimaryPath).exists()) {
                    contentDuplicates.add(
                        DuplicateEntry(
                            id = "content_${contentHash}_${file.absolutePath.hashCode()}",
                            duplicatePath = file.absolutePath,
                            duplicateName = file.name,
                            primaryPath = existingPrimaryPath,
                            primaryName = File(existingPrimaryPath).name,
                            sizeBytes = file.length(),
                            sha256 = "Content Match (${contentHash?.take(12)}…)"
                        )
                    )
                    contentDuplicatePaths.add(file.absolutePath)
                    appendLog("🔁 Content duplicate [${file.name}] matches ${File(existingPrimaryPath).name}; moved to Duplicates.")
                }
            }
            if (invalidPaths.isNotEmpty()) {
                savePersistedSets()
            }
        }

        _duplicates.value = detectedDups + contentDuplicates
        if (detectedDups.isNotEmpty() || contentDuplicates.isNotEmpty()) {
            appendLog("[Dedup] ${detectedDups.size} SHA-256 + ${contentDuplicates.size} content duplicate(s) detected.")
        }

        val duplicatePaths = binaryDuplicatePaths + contentDuplicatePaths
        // Ensure all already-processed files (LOCAL or API) remain visible in Renamed Files
        discoveredFiles.filter {
            val state = processedStatusMap[fileStorageKey(it)]
            state == ProcessingStateStore.STATE_LOCAL || state == ProcessingStateStore.STATE_API
        }.forEach { file ->
            if (currentDocs.none { it.currentPath == file.absolutePath }) {
                val json = fileSummariesMap[file.absolutePath]
                val state = processedStatusMap[fileStorageKey(file)]
                val defaultSource = if (state == ProcessingStateStore.STATE_API) "API" else "Local"
                val source = json?.optString("source", defaultSource)?.ifBlank { defaultSource } ?: defaultSource
                val apiPrompt = json?.optString("apiPrompt", "")?.takeIf { it.isNotBlank() }
                val apiResponse = json?.optString("apiResponse", "")?.takeIf { it.isNotBlank() }
                currentDocs.add(
                    DocumentEntity(
                        id = file.absolutePath.hashCode().toString(),
                        originalPath = file.absolutePath,
                        originalName = json?.optString("originalName", file.name) ?: file.name,
                        currentPath = file.absolutePath,
                        currentName = file.name,
                        category = parsePersistedCategory(json?.optString("category", "")),
                        subType = source,
                        aiReason = "Organized ($source)",
                        contentSummary = json?.optString("summary", "") ?: "",
                        sizeBytes = file.length(),
                        lastModifiedMs = file.lastModified(),
                        isRenamed = true,
                        processingSource = source,
                        apiPrompt = apiPrompt,
                        apiResponse = apiResponse
                    )
                )
            }
        }

        val pendingFiles = discoveredFiles.filter { file ->
            val state = processedStatusMap[fileStorageKey(file)]
            val needsProcessing = if (useApiProcessing == true) {
                state != ProcessingStateStore.STATE_API
            } else {
                state != ProcessingStateStore.STATE_LOCAL && state != ProcessingStateStore.STATE_API
            }
            needsProcessing &&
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

        val queuedDocs = pendingFiles.map { file ->
            pendingDocs.firstOrNull { it.currentPath == file.absolutePath } ?: DocumentEntity(
                id = file.absolutePath.hashCode().toString(),
                originalPath = file.absolutePath,
                originalName = file.name,
                currentPath = file.absolutePath,
                currentName = file.name,
                category = com.docuvault.app.domain.model.DocumentCategory.OTHER,
                subType = "Ready to process",
                aiReason = "Choose local or API-assisted processing to organize this document.",
                sizeBytes = file.length(),
                lastModifiedMs = file.lastModified(),
                isRenamed = false
            )
        }
        pendingDocs.clear()
        pendingDocs.addAll(queuedDocs)

        if (useApiProcessing == null) {
            _uiState.value = DashboardUiState.Idle(
                totalFiles = discoveredFiles.size,
                renamedFiles = currentDocs.count { it.isRenamed },
                pendingAiFiles = queuedDocs.size,
                documents = currentDocs,
                pendingDocuments = queuedDocs
            )
            val pendingSignature = pendingFiles.map { it.absolutePath }.toSet()
            if (pendingSignature != lastPromptedPendingSignature) {
                lastPromptedPendingSignature = pendingSignature
                _processingChoiceRequired.value = true
            }
            return
        }

        val total = pendingFiles.size
        var geminiQuotaExpired = false
        var geminiServiceUnavailable = false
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

            val text = extractedTextCache.getOrPut(fileStorageKey(file)) {
                DocumentTextExtractor.extractText(ctx, file)
            }
            if (!DocumentContentValidator.isValidDocumentContent(text)) {
                invalidPaths.add(file.absolutePath)
                currentDocs.removeAll { it.currentPath == file.absolutePath }
                pendingDocs.removeAll { it.currentPath == file.absolutePath }
                savePersistedSets()
                appendLog("🚫 Invalid (no document text): ${file.name}")
                delay(200L)
                return@forEachIndexed
            }

            val contentHash = Sha256Deduplicator.contentFingerprint(text)
            val existingPrimaryPath = if (contentHash != null) contentHashToPrimaryPath[contentHash] else null
            if (existingPrimaryPath != null && existingPrimaryPath != file.absolutePath && File(existingPrimaryPath).exists()) {
                val dupEntry = DuplicateEntry(
                    id = "content_${contentHash}_${file.absolutePath.hashCode()}",
                    duplicatePath = file.absolutePath,
                    duplicateName = file.name,
                    primaryPath = existingPrimaryPath,
                    primaryName = File(existingPrimaryPath).name,
                    sizeBytes = file.length(),
                    sha256 = "Content Match (${contentHash?.take(12)}…)"
                )
                if (_duplicates.value.none { it.duplicatePath == file.absolutePath }) {
                    _duplicates.value = _duplicates.value + dupEntry
                }
                pendingDocs.removeAll { it.currentPath == file.absolutePath }
                currentDocs.removeAll { it.currentPath == file.absolutePath }
                appendLog("🔁 Content duplicate [${file.name}] matches ${File(existingPrimaryPath).name}; added to Duplicates.")
                delay(100L)
                return@forEachIndexed
            }

            val cleanSummary = text.replace(Regex("\\s+"), " ").trim().take(400)
            val anchor = DocumentAnchorDetector.detectStrongAnchor(text)
            val localResult = DocumentTaxonomyEngine.classify(
                extractedText = text,
                originalFileName = file.name,
                extension = file.extension,
                fallbackTimestampMs = file.lastModified()
            )
            val apiKey = if (useApiProcessing) {
                GeminiApiKeyStore.getApiKey(ctx).orEmpty()
            } else {
                ""
            }

            if (apiKey.isNotBlank() && !geminiQuotaExpired && !geminiServiceUnavailable) {
                val summaryPreview = text.take(160).replace('\n', ' ')
                appendLog("📤 Summary [${file.name}]: $summaryPreview")
                val callResult = GeminiNamingClient.suggestFilenameWithTrace(
                    apiKey = apiKey,
                    extractedText = text,
                    originalFileName = file.name,
                    localCandidate = localResult.proposedNameWithoutExt,
                    lockedCategory = anchor?.category?.displayName,
                    lockedDocType = anchor?.docType
                )

                if (callResult.isQuotaExhausted || callResult.isServiceUnavailable) {
                    if (callResult.isQuotaExhausted) {
                        geminiQuotaExpired = true
                        appendLog("⚠️ Gemini quota expired; switching to local processing and renaming for remaining files.")
                    } else {
                        geminiServiceUnavailable = true
                        appendLog("⚠️ All Gemini fallback models returned 503/unavailable; processing locally and scheduling 30m retry.")
                    }
                    val currentState = processedStatusMap[fileStorageKey(file)]
                    if (currentState == ProcessingStateStore.STATE_LOCAL) {
                        return@forEachIndexed
                    }
                    val chosenName = localResult.proposedNameWithoutExt
                    android.util.Log.d("DocuVaultRename", "${file.name} -> $chosenName (source=Local, quotaExpired=true)")
                    appendLog("⚡ Local fallback [${file.name}]: $chosenName")

                    val renamed = withContext(Dispatchers.IO) {
                        PhysicalRenamer.renameFilePhysically(ctx, file, chosenName)
                    }
                    val finalFile = renamed ?: file
                    processedStatusMap[fileStorageKey(finalFile)] = ProcessingStateStore.STATE_LOCAL
                if (contentHash != null) {
                    contentHashToPrimaryPath.putIfAbsent(contentHash, finalFile.absolutePath)
                }
                    recordFileSummary(
                        originalName = file.name,
                        finalFile = finalFile,
                        source = "Local",
                        extractedText = text,
                        apiPrompt = callResult.promptSent,
                        apiResponse = callResult.rawResponse,
                        oldPath = file.absolutePath
                    )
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
                            aiReason = "Gemini quota expired; renamed locally: ${localResult.reason}",
                            contentSummary = cleanSummary,
                            sizeBytes = finalFile.length(),
                            lastModifiedMs = finalFile.lastModified(),
                            isRenamed = renamed != null,
                            processingSource = "Local",
                            apiPrompt = callResult.promptSent,
                            apiResponse = callResult.rawResponse
                        )
                    )
                    delay(300L)
                    return@forEachIndexed
                }

                val geminiResult = callResult.naming
                if (geminiResult == null) {
                    if (!localResult.isLowConfidence) {
                        val chosenName = localResult.proposedNameWithoutExt
                        android.util.Log.d("DocuVaultRename", "${file.name} -> $chosenName (source=Local, apiFailed)")
                        appendLog("⚠️ AI failed [${file.name}]; renamed locally: $chosenName")

                        val renamed = withContext(Dispatchers.IO) {
                            PhysicalRenamer.renameFilePhysically(ctx, file, chosenName)
                        }
                        val finalFile = renamed ?: file
                        processedStatusMap[fileStorageKey(finalFile)] = ProcessingStateStore.STATE_LOCAL
                if (contentHash != null) {
                    contentHashToPrimaryPath.putIfAbsent(contentHash, finalFile.absolutePath)
                }
                        recordFileSummary(
                            originalName = file.name,
                            finalFile = finalFile,
                            source = "Local",
                            extractedText = text,
                            apiPrompt = callResult.promptSent,
                            apiResponse = callResult.rawResponse,
                            oldPath = file.absolutePath
                        )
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
                                isRenamed = renamed != null,
                                processingSource = "Local",
                                apiPrompt = callResult.promptSent,
                                apiResponse = callResult.rawResponse
                            )
                        )
                        delay(300L)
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
                            isRenamed = false,
                            processingSource = "Pending",
                            apiPrompt = callResult.promptSent,
                            apiResponse = callResult.rawResponse
                        )
                    )
                    appendLog("⏳ Pending AI [${file.name}]: AI unavailable/rate-limited; keeping file pending.")
                    return@forEachIndexed
                }

                val validatedGemini = NamingConsistencyGuard.verifyOrCorrect(
                    extractedText = text,
                    llmResult = geminiResult,
                    localFallback = localResult
                )
                appendLog("🤖 AI [${file.name}]: ${validatedGemini.suggestedNameWithoutExt} (${validatedGemini.category.displayName})")
                val chosenName = validatedGemini.suggestedNameWithoutExt
                android.util.Log.d("DocuVaultRename", "${file.name} -> $chosenName (source=API)")

                val oldKey = fileStorageKey(file)
                val trueOriginalName = fileSummariesMap[file.absolutePath]
                    ?.optString("originalName")
                    ?.takeIf { it.isNotBlank() }
                    ?: file.name

                val renamed = withContext(Dispatchers.IO) {
                    PhysicalRenamer.renameFilePhysically(ctx, file, chosenName)
                }
                val finalFile = renamed ?: file
                if (renamed != null) {
                    processedStatusMap.remove(oldKey)
                }
                processedStatusMap[fileStorageKey(finalFile)] = ProcessingStateStore.STATE_API
                if (contentHash != null) {
                    contentHashToPrimaryPath.putIfAbsent(contentHash, finalFile.absolutePath)
                }
                recordFileSummary(
                    originalName = trueOriginalName,
                    finalFile = finalFile,
                    source = "API",
                    extractedText = text,
                    apiPrompt = callResult.promptSent,
                    apiResponse = callResult.rawResponse,
                    oldPath = file.absolutePath,
                    categoryName = validatedGemini.category.name
                )
                savePersistedSets()

                pendingDocs.removeAll { it.currentPath == file.absolutePath || it.currentPath == finalFile.absolutePath }
                currentDocs.removeAll { it.currentPath == file.absolutePath || it.currentPath == finalFile.absolutePath }
                currentDocs.add(
                    0,
                    DocumentEntity(
                        id = UUID.randomUUID().toString(),
                        originalPath = file.absolutePath,
                        originalName = trueOriginalName,
                        currentPath = finalFile.absolutePath,
                        currentName = finalFile.name,
                        category = validatedGemini.category,
                        subType = validatedGemini.subType,
                        aiReason = validatedGemini.reason,
                        contentSummary = cleanSummary,
                        sizeBytes = finalFile.length(),
                        lastModifiedMs = finalFile.lastModified(),
                        isRenamed = renamed != null,
                        processingSource = "API",
                        apiPrompt = callResult.promptSent,
                        apiResponse = callResult.rawResponse
                    )
                )
                appendLog("🔄 Organized (API): ${finalFile.name}")
                delay(2500L)
            } else if (!localResult.isLowConfidence || geminiQuotaExpired || geminiServiceUnavailable) {
                if (processedStatusMap[fileStorageKey(file)] == ProcessingStateStore.STATE_LOCAL) {
                    return@forEachIndexed
                }
                val localLlmRaw = if (localResult.isLowConfidence || anchor == null) {
                    LocalLlmNamingClient.suggestFilename(
                        context = ctx,
                        extractedText = text,
                        originalFileName = file.name,
                        localCandidate = localResult.proposedNameWithoutExt,
                        lockedCategory = anchor?.category?.displayName,
                        lockedDocType = anchor?.docType
                    )
                } else null
                val localLlmValidated = localLlmRaw?.let {
                    NamingConsistencyGuard.verifyOrCorrect(text, it, localResult)
                }
                val chosenName = localLlmValidated?.suggestedNameWithoutExt ?: localResult.proposedNameWithoutExt
                val chosenCategory = localLlmValidated?.category ?: localResult.category
                val chosenSubType = localLlmValidated?.subType ?: localResult.subType
                val chosenReason = localLlmValidated?.reason ?: if (geminiQuotaExpired) {
                    "Gemini quota expired; renamed locally: ${localResult.reason}"
                } else if (geminiServiceUnavailable) {
                    "Gemini unavailable (503); renamed locally: ${localResult.reason}"
                } else {
                    localResult.reason
                }
                android.util.Log.d("DocuVaultRename", "${file.name} -> $chosenName (source=Local)")
                appendLog("⚡ Offline [${file.name}]: $chosenName")

                val renamed = withContext(Dispatchers.IO) {
                    PhysicalRenamer.renameFilePhysically(ctx, file, chosenName)
                }
                val finalFile = renamed ?: file
                processedStatusMap[fileStorageKey(finalFile)] = ProcessingStateStore.STATE_LOCAL
                if (contentHash != null) {
                    contentHashToPrimaryPath.putIfAbsent(contentHash, finalFile.absolutePath)
                }
                recordFileSummary(file.name, finalFile, "Local", text, oldPath = file.absolutePath, categoryName = chosenCategory.name)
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
                        category = chosenCategory,
                        subType = chosenSubType,
                        aiReason = chosenReason,
                        contentSummary = cleanSummary,
                        sizeBytes = finalFile.length(),
                        lastModifiedMs = finalFile.lastModified(),
                        isRenamed = renamed != null,
                        processingSource = "Local"
                    )
                )
                delay(300L)
            } else {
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
                        isRenamed = false,
                        processingSource = "Pending"
                    )
                )
                appendLog("⏳ Pending AI [${file.name}]: Insufficient offline data (configure API key in Settings).")
            }
        }

        // Compare against the pre-processing scan so files added during the batch are collected next.
        val postRenameFiles = withContext(Dispatchers.IO) {
            StorageCrawler.crawl(maxFiles = 2000)
        }
        lastCrawledSignature = currentSignature
        _crawledFilesCount.value = postRenameFiles.size

        _uiState.value = DashboardUiState.Idle(
            totalFiles = postRenameFiles.size,
            renamedFiles = currentDocs.count { it.isRenamed },
            pendingAiFiles = pendingDocs.size,
            documents = currentDocs,
            pendingDocuments = pendingDocs
        )
        lastPromptedPendingSignature = pendingDocs.map { it.currentPath }.toSet()

        val remainingForApi = postRenameFiles.filter { file ->
            val state = processedStatusMap[fileStorageKey(file)]
            state != ProcessingStateStore.STATE_API &&
                file.absolutePath !in revertedPaths &&
                file.absolutePath !in invalidPaths &&
                file.absolutePath !in duplicatePaths
        }
        if (useApiProcessing && GeminiApiKeyStore.hasApiKey(ctx) && remainingForApi.isNotEmpty()) {
            val apiProcessedCount = processedStatusMap.values.count { it == ProcessingStateStore.STATE_API }
            val delayMinutes = if (geminiServiceUnavailable && !geminiQuotaExpired) {
                ApiUpgradeWorker.SERVICE_UNAVAILABLE_DELAY_MINUTES
            } else {
                java.util.concurrent.TimeUnit.HOURS.toMinutes(ApiUpgradeWorker.RETRY_DELAY_HOURS)
            }
            ApiUpgradeWorker.schedule(
                context = ctx,
                apiProcessedCount = apiProcessedCount,
                pendingForApiCount = remainingForApi.size,
                delayMinutes = delayMinutes
            )
            appendLog("⏱️ Scheduled background API upgrade timer (${delayMinutes}m) until all files are API-renamed.")
        } else if (useApiProcessing && remainingForApi.isEmpty()) {
            ApiUpgradeWorker.cancel(ctx)
        }

        showToast("✓ Organized ${currentDocs.count { it.isRenamed }} file(s). Pending: ${pendingDocs.size}.")
    }

    fun dismissProcessingChoice() {
        _processingChoiceRequired.value = false
    }

    fun requestProcessingChoice() {
        val pendingCount = when (val state = _uiState.value) {
            is DashboardUiState.Idle -> state.pendingDocuments.size
            is DashboardUiState.ProcessingBatch -> state.pendingDocuments.size
            is DashboardUiState.Error -> 0
        }
        if (pendingCount > 0) _processingChoiceRequired.value = true
    }

    fun startProcessing(useApiProcessing: Boolean) {
        if (_uiState.value is DashboardUiState.ProcessingBatch) return
        if (!_hasStoragePermission.value) {
            showToast("Grant storage access before processing documents.")
            return
        }
        if (useApiProcessing && !GeminiApiKeyStore.hasApiKey(getApplication())) {
            showToast("Add an API key in Settings before API processing.")
            return
        }

        _processingChoiceRequired.value = false
        val (documents, pendingDocuments) = when (val state = _uiState.value) {
            is DashboardUiState.Idle -> state.documents to state.pendingDocuments
            is DashboardUiState.ProcessingBatch -> state.documents to state.pendingDocuments
            is DashboardUiState.Error -> emptyList<DocumentEntity>() to emptyList()
        }
        _uiState.value = DashboardUiState.ProcessingBatch(
            progress = ProcessingProgress(
                totalInBatch = pendingDocuments.size,
                currentFileName = "Preparing documents"
            ),
            documents = documents,
            pendingDocuments = pendingDocuments
        )
        appendLog(if (useApiProcessing) "[Processing] API-assisted processing started." else "[Processing] Local-only processing started.")
        viewModelScope.launch {
            scanAndProcessDelta(useApiProcessing)
        }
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
            processedStatusMap.remove(fileStorageKey(file))
            processedStatusMap.remove(fileStorageKey(revertedFileObj))
            fileSummariesMap.remove(file.absolutePath)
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
            val deleted = withContext(Dispatchers.IO) {
                val file = File(target.duplicatePath)
                !file.exists() || file.delete()
            }
            if (!deleted) {
                appendLog("[Dedup] Failed to delete duplicate: ${target.duplicatePath}")
                showToast("Could not delete duplicate. Check storage access and try again.")
                return@launch
            }
            _duplicates.value = _duplicates.value.filterNot { it.id == duplicateId }
            appendLog("🗑️ Deleted duplicate: ${target.duplicateName}")
            showToast("Duplicate file deleted from storage.")
            lastCrawledSignature = emptySet()
            if (_hasStoragePermission.value) scanAndProcessDelta()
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
            ApiUpgradeWorker.cancel(ctx)
            withContext(Dispatchers.IO) {
                statePrefs.edit().clear().commit()
                ctx.cacheDir?.listFiles()?.forEach { it.deleteRecursively() }
                ctx.filesDir?.listFiles()?.forEach { it.deleteRecursively() }
            }
            processedStatusMap.clear()
            fileSummariesMap.clear()
            revertedPaths.clear()
            invalidPaths.clear()
            extractedTextCache.clear()
            lastCrawledSignature = emptySet()
            lastPromptedPendingSignature = emptySet()
            _processingChoiceRequired.value = false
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
