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
import com.docuvault.app.domain.taxonomy.DocumentContentValidator
import com.docuvault.app.domain.taxonomy.DocumentTaxonomyEngine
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
            StorageCrawler.crawl(maxFiles = 500)
        }
        val duplicatePaths = withContext(Dispatchers.IO) {
            Sha256Deduplicator.findDuplicates(discoveredFiles).map { it.duplicatePath }.toSet()
        }

        val candidates = discoveredFiles.filter { file ->
            val state = snapshot.processedStatusMap[ProcessingStateStore.fileStorageKey(file)]
            state != ProcessingStateStore.STATE_API &&
                file.absolutePath !in snapshot.invalidPaths &&
                file.absolutePath !in snapshot.revertedPaths &&
                file.absolutePath !in duplicatePaths
        }

        if (candidates.isEmpty()) {
            Log.i(TAG, "All valid documents are already API-processed.")
            return Result.success()
        }

        Log.i(TAG, "Starting background API upgrade for ${candidates.size} document(s).")
        var needsAnotherCycle = false

        for (file in candidates) {
            val text = DocumentTextExtractor.extractText(applicationContext, file)
            if (!DocumentContentValidator.isValidDocumentContent(text)) {
                snapshot.invalidPaths.add(file.absolutePath)
                ProcessingStateStore.save(applicationContext, snapshot)
                continue
            }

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
                localCandidate = localResult.proposedNameWithoutExt
            )

            if (callResult.isQuotaExhausted) {
                Log.w(TAG, "Gemini quota still exhausted; rescheduling API upgrade cycle.")
                ProcessingStateStore.save(applicationContext, snapshot)
                schedule(applicationContext)
                return Result.success()
            }

            val naming = callResult.naming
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
                    apiResponse = callResult.rawResponse
                )
                ProcessingStateStore.save(applicationContext, snapshot)
                delay(2000L)
            } else {
                needsAnotherCycle = true
            }
        }

        if (needsAnotherCycle) {
            schedule(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "ApiUpgradeWorker"
        const val UNIQUE_WORK_NAME = "DocuVaultApiUpgrade"
        const val RETRY_DELAY_HOURS = 6L

        fun schedule(context: Context, delayHours: Long = RETRY_DELAY_HOURS) {
            val request = OneTimeWorkRequestBuilder<ApiUpgradeWorker>()
                .setInitialDelay(delayHours, TimeUnit.HOURS)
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
            Log.i(TAG, "Scheduled $UNIQUE_WORK_NAME in $delayHours hour(s).")
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
