package com.docuvault.app.worker

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.docuvault.app.data.dedup.Sha256Deduplicator
import com.docuvault.app.data.extractor.DocumentTextExtractor
import com.docuvault.app.data.remote.GeminiApiKeyStore
import com.docuvault.app.data.remote.GeminiNamingClient
import com.docuvault.app.data.storage.PhysicalRenamer
import com.docuvault.app.data.storage.ProcessingStateStore
import com.docuvault.app.data.storage.StorageCrawler
import com.docuvault.app.domain.taxonomy.DocumentAnchorDetector
import com.docuvault.app.domain.taxonomy.DocumentContentValidator
import com.docuvault.app.domain.taxonomy.DocumentTaxonomyEngine
import com.docuvault.app.domain.taxonomy.NamingConsistencyGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Background WorkManager task that retries upgrading locally-processed or unprocessed
 * documents to Gemini API naming after daily quota resets, repeating until all valid
 * documents reach STATE_API.
 */
class ApiUpgradeWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val apiKey = GeminiApiKeyStore.getApiKey(applicationContext).orEmpty()
        if (apiKey.isBlank()) {
            Log.i(TAG, "Skipping API upgrade run: no API key configured.")
            return Result.success()
        }

        val snapshot = ProcessingStateStore.load(applicationContext)
        val discoveredFiles = withContext(Dispatchers.IO) {
            StorageCrawler.crawl(maxFiles = 2000)
        }
        val duplicatePaths = withContext(Dispatchers.IO) {
            Sha256Deduplicator.findDuplicates(discoveredFiles).map { it.duplicatePath }.toSet()
        }

        val pairedBackPaths = snapshot.fileSummariesMap.values
            .mapNotNull { it.optString("backPath", "").takeIf { p -> p.isNotBlank() } }
            .toSet()
        val contentHashToPrimaryPath = mutableMapOf<String, String>()
        snapshot.fileSummariesMap.forEach { (path, json) ->
            val ch = json.optString("contentHash", "")
            if (ch.isNotBlank() && java.io.File(path).exists()) {
                contentHashToPrimaryPath.putIfAbsent(ch, path)
            }
        }

        val candidates = discoveredFiles.filter { file ->
            val state = ProcessingStateStore.resolveFileState(
                file,
                snapshot.processedStatusMap,
                snapshot.fileSummariesMap
            )
            state != ProcessingStateStore.STATE_API &&
                file.absolutePath !in pairedBackPaths &&
                file.absolutePath !in snapshot.invalidPaths &&
                file.absolutePath !in snapshot.revertedPaths &&
                file.absolutePath !in duplicatePaths
        }

        if (candidates.isEmpty()) {
            Log.i(TAG, "All valid documents are already API-processed.")
            cancel(applicationContext)
            return Result.success()
        }

        Log.i(TAG, "Starting background API upgrade for ${candidates.size} document(s).")
        ApiUpgradeNotification.showRunning(
            context = applicationContext,
            apiProcessedCount = ProcessingStateStore.countApiProcessed(snapshot),
            remainingCount = candidates.size
        )
        var needsAnotherCycle = false
        var remainingCount = candidates.size

        for ((index, file) in candidates.withIndex()) {
            remainingCount = candidates.size - index
            val text = DocumentTextExtractor.extractText(applicationContext, file)
            if (!DocumentContentValidator.isValidDocumentContent(text)) {
                snapshot.invalidPaths.add(file.absolutePath)
                ProcessingStateStore.save(applicationContext, snapshot)
                continue
            }

            val contentHash = Sha256Deduplicator.contentFingerprint(text)
            val existingPrimary = if (contentHash != null) contentHashToPrimaryPath[contentHash] else null
            if (existingPrimary != null && existingPrimary != file.absolutePath && java.io.File(existingPrimary).exists()) {
                Log.i(TAG, "Skipping content duplicate [${file.name}] matching $existingPrimary")
                continue
            }

            val anchor = DocumentAnchorDetector.detectStrongAnchor(text)
            val localResult = DocumentTaxonomyEngine.classify(
                extractedText = text,
                originalFileName = file.name,
                extension = file.extension,
                fallbackTimestampMs = file.lastModified()
            )

            val callResult = GeminiNamingClient.suggestFilenameWithTrace(
                apiKey = apiKey,
                extractedText = text,
                originalFileName = file.name,
                localCandidate = localResult.proposedNameWithoutExt,
                lockedCategory = anchor?.category?.displayName,
                lockedDocType = anchor?.docType
            )

            if (callResult.isQuotaExhausted) {
                Log.w(TAG, "Gemini quota exhausted across fallback models; rescheduling API upgrade cycle.")
                ProcessingStateStore.save(applicationContext, snapshot)
                schedule(
                    context = applicationContext,
                    apiProcessedCount = ProcessingStateStore.countApiProcessed(snapshot),
                    pendingForApiCount = remainingCount
                )
                return Result.success()
            }

            if (callResult.isServiceUnavailable) {
                Log.w(TAG, "All Gemini fallback models returned 503/unavailable; rescheduling retry in ${SERVICE_UNAVAILABLE_DELAY_MINUTES}m.")
                ProcessingStateStore.save(applicationContext, snapshot)
                schedule(
                    context = applicationContext,
                    apiProcessedCount = ProcessingStateStore.countApiProcessed(snapshot),
                    pendingForApiCount = remainingCount,
                    delayMinutes = SERVICE_UNAVAILABLE_DELAY_MINUTES
                )
                return Result.success()
            }

            val naming = callResult.naming?.let {
                NamingConsistencyGuard.verifyOrCorrect(text, it, localResult)
            }
            if (naming != null) {
                val oldKey = ProcessingStateStore.fileStorageKey(file)
                val trueOriginalName = snapshot.fileSummariesMap[file.absolutePath]
                    ?.optString("originalName")
                    ?.takeIf { it.isNotBlank() }
                    ?: file.name

                val renamed = withContext(Dispatchers.IO) {
                    PhysicalRenamer.renameFilePhysically(
                        applicationContext,
                        file,
                        naming.suggestedNameWithoutExt
                    )
                }
                val finalFile = renamed ?: file
                if (renamed != null) {
                    snapshot.processedStatusMap.remove(oldKey)
                }
                snapshot.processedStatusMap[ProcessingStateStore.fileStorageKey(finalFile)] =
                    ProcessingStateStore.STATE_API
                ProcessingStateStore.recordFileSummary(
                    snapshot = snapshot,
                    originalName = trueOriginalName,
                    oldPath = file.absolutePath,
                    finalFile = finalFile,
                    source = "API",
                    extractedText = text,
                    apiPrompt = callResult.promptSent,
                    apiResponse = callResult.rawResponse,
                    categoryName = naming.category.name
                )
                ProcessingStateStore.save(applicationContext, snapshot)
                ApiUpgradeNotification.showRunning(
                    context = applicationContext,
                    apiProcessedCount = ProcessingStateStore.countApiProcessed(snapshot),
                    remainingCount = (candidates.size - index - 1).coerceAtLeast(0)
                )
                delay(2000L)
            } else {
                needsAnotherCycle = true
            }
        }

        if (needsAnotherCycle) {
            schedule(
                context = applicationContext,
                apiProcessedCount = ProcessingStateStore.countApiProcessed(snapshot),
                pendingForApiCount = remainingCount
            )
        } else {
            cancel(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "ApiUpgradeWorker"
        const val UNIQUE_WORK_NAME = "DocuVaultApiUpgrade"
        const val RETRY_DELAY_HOURS = 6L
        const val SERVICE_UNAVAILABLE_DELAY_MINUTES = 30L

        fun schedule(
            context: Context,
            apiProcessedCount: Int,
            pendingForApiCount: Int,
            delayMinutes: Long = TimeUnit.HOURS.toMinutes(RETRY_DELAY_HOURS)
        ) {
            val nextResetAtMs = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(delayMinutes)
            ProcessingStateStore.saveNextResetAtMs(context, nextResetAtMs)

            val request = OneTimeWorkRequestBuilder<ApiUpgradeWorker>()
                .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
            ApiUpgradeNotification.showWaiting(
                context = context,
                apiProcessedCount = apiProcessedCount,
                pendingForApiCount = pendingForApiCount,
                nextResetAtMs = nextResetAtMs
            )
            Log.i(TAG, "Scheduled $UNIQUE_WORK_NAME in $delayMinutes min(s) (API=$apiProcessedCount, pending=$pendingForApiCount).")
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
            ProcessingStateStore.saveNextResetAtMs(context, 0L)
            ApiUpgradeNotification.cancel(context)
        }
    }
}
