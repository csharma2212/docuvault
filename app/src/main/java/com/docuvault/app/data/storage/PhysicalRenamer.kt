package com.docuvault.app.data.storage

import android.content.Context
import android.media.MediaScannerConnection
import android.util.Log
import java.io.File

/**
 * Performs physical on-disk file renaming with collision resolution (_1, _2)
 * and broadcasts MediaStore rescan intents so third-party pickers see updates immediately.
 */
object PhysicalRenamer {

    fun renameFilePhysically(
        context: Context,
        oldFile: File,
        newNameWithoutExt: String
    ): File? {
        if (!oldFile.exists()) return null
        val extension = oldFile.extension
        val suffix = if (extension.isNotBlank()) ".$extension" else ""
        var targetFile = File(oldFile.parentFile, "$newNameWithoutExt$suffix")

        // Collision handling: append _1, _2 if filename exists
        var counter = 1
        while (targetFile.exists() && targetFile.absolutePath != oldFile.absolutePath) {
            targetFile = File(oldFile.parentFile, "${newNameWithoutExt}_$counter$suffix")
            counter++
        }

        if (targetFile.absolutePath == oldFile.absolutePath) {
            return oldFile
        }

        val success = oldFile.renameTo(targetFile)
        if (success) {
            rescanMediaStore(context, oldFile.absolutePath, targetFile.absolutePath)
            return targetFile
        }
        return null
    }

    fun revertRename(
        context: Context,
        currentFile: File,
        originalName: String
    ): File? {
        if (!currentFile.exists()) return null
        val targetFile = File(currentFile.parentFile, originalName)
        if (targetFile.exists() && targetFile.absolutePath != currentFile.absolutePath) {
            return null
        }
        val success = currentFile.renameTo(targetFile)
        if (success) {
            rescanMediaStore(context, currentFile.absolutePath, targetFile.absolutePath)
            return targetFile
        }
        return null
    }

    private fun rescanMediaStore(context: Context, oldPath: String, newPath: String) {
        MediaScannerConnection.scanFile(
            context.applicationContext,
            arrayOf(oldPath, newPath),
            null
        ) { path, uri ->
            Log.d("StorageSync", "Scanned $path -> $uri")
        }
    }
}
