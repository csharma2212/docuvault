package com.docuvault.app.data.storage

import android.content.Context
import com.docuvault.app.data.remote.GeminiApiKeyStore
import com.docuvault.app.worker.ApiUpgradeWorker
import java.io.File

/**
 * Performs a one-time reset of previously processed files and app-internal data
 * when updating to versionCode 3 (v1.2.0 offline-only release).
 * Subsequent launches skip cleanup so active state is preserved.
 */
object AppStorageMigration {

    private const val MIGRATION_PREFS = "docuvault_migration_prefs"
    private const val KEY_CLEANED_V4 = "cleaned_for_version_4"

    fun runOneTimeCleanupIfNeeded(context: Context): Boolean {
        val prefs = context.getSharedPreferences(MIGRATION_PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_CLEANED_V4, false)) {
            return false
        }

        // Revert any previously renamed files (and paired back sides) before clearing state.
        runCatching {
            val snapshot = ProcessingStateStore.load(context)
            snapshot.fileSummariesMap.forEach { (path, json) ->
                val file = File(path)
                val originalName = json.optString("originalName", "")
                if (file.exists() && originalName.isNotBlank() && file.name != originalName) {
                    PhysicalRenamer.revertRename(context, file, originalName)
                }
                val backPath = json.optString("backPath", "")
                val backOriginalName = json.optString("backOriginalName", "")
                if (backPath.isNotBlank() && backOriginalName.isNotBlank()) {
                    val backFile = File(backPath)
                    if (backFile.exists() && backFile.name != backOriginalName) {
                        PhysicalRenamer.revertRename(context, backFile, backOriginalName)
                    }
                }
            }
        }

        runCatching { ApiUpgradeWorker.cancel(context) }
        runCatching { GeminiApiKeyStore.clearApiKey(context) }

        deleteChildren(context.cacheDir)
        deleteChildren(context.codeCacheDir)
        deleteChildren(context.filesDir)

        // Clear any legacy SharedPreferences files other than the migration flag itself
        val sharedPrefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
        if (sharedPrefsDir.exists() && sharedPrefsDir.isDirectory) {
            sharedPrefsDir.listFiles()?.forEach { file ->
                if (file.name != "$MIGRATION_PREFS.xml") {
                    file.delete()
                }
            }
        }

        prefs.edit().putBoolean(KEY_CLEANED_V4, true).commit()
        return true
    }

    private fun deleteChildren(dir: File?) {
        if (dir == null || !dir.exists()) return
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                deleteChildren(child)
            }
            child.delete()
        }
    }
}
