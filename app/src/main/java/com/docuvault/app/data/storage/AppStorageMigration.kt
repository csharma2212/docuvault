package com.docuvault.app.data.storage

import android.content.Context
import java.io.File

/**
 * Performs a one-time cleanup of earlier app-internal data when updating to versionCode 2.
 * Subsequent launches skip cleanup so active state is preserved.
 */
object AppStorageMigration {

    private const val MIGRATION_PREFS = "docuvault_migration_prefs"
    private const val KEY_CLEANED_V2 = "cleaned_for_version_2"

    fun runOneTimeCleanupIfNeeded(context: Context): Boolean {
        val prefs = context.getSharedPreferences(MIGRATION_PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_CLEANED_V2, false)) {
            return false
        }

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

        prefs.edit().putBoolean(KEY_CLEANED_V2, true).commit()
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
