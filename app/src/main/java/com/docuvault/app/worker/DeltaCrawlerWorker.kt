package com.docuvault.app.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.docuvault.app.data.storage.StorageCrawler

/**
 * Background WorkManager task for periodic delta storage crawling.
 */
class DeltaCrawlerWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val found = StorageCrawler.crawl(maxFiles = 250) { line ->
                Log.d("DeltaCrawlerWorker", line)
            }
            Log.i("DeltaCrawlerWorker", "Delta crawl complete: ${found.size} candidate files.")
            Result.success()
        } catch (e: Exception) {
            Log.e("DeltaCrawlerWorker", "Delta crawl failed", e)
            Result.retry()
        }
    }
}
