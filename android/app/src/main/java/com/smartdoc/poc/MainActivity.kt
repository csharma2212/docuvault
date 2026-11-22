package com.smartdoc.poc

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.ClipboardManager
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.media.MediaScannerConnection
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.viewinterop.AndroidView
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.net.URLDecoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val SCAN_NOTIFICATION_CHANNEL_ID = "smartdoc_scan_channel"

class MainActivity : ComponentActivity() {
    companion object {
        var isAppInForeground: Boolean = false
    }

    override fun onStart() {
        super.onStart()
        isAppInForeground = true
    }

    override fun onResume() {
        super.onResume()
        isAppInForeground = true
    }

    override fun onPause() {
        super.onPause()
        isAppInForeground = false
    }

    override fun onStop() {
        super.onStop()
        isAppInForeground = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createNotificationChannel(this)
        setContent { LibraryScreen() }
    }
}

data class Doc(
    val uri: String,
    val name: String,
    val type: String,
    val modified: Long,
    val size: Long,
    val category: String = "",
    val proposed: String = "",
    val custom: String = "",
    val status: String = "False",
    val digest: String = "",
    val promptSent: String = "",
    val responseReceived: String = "",
    val extractedText: String = "",
    val dimensions: String = "",
    val metadata: String = ""
)

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt().coerceIn(0, units.size - 1)
    return String.format(java.util.Locale.US, "%.1f %s", bytes / Math.pow(1024.0, digitGroups.toDouble()), units[digitGroups])
}

private fun formatDateTime(ms: Long): String {
    if (ms <= 0) return "Unknown"
    val sdf = java.text.SimpleDateFormat("dd MMM yyyy, hh:mm a", java.util.Locale.US)
    return sdf.format(java.util.Date(ms))
}

private fun getImageResolution(context: Context, uri: Uri): String {
    return try {
        openStream(context, uri).use { stream ->
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeStream(stream, null, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) "${opts.outWidth} × ${opts.outHeight} px" else ""
        }
    } catch (_: Exception) { "" }
}

private fun createNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val name = "SmartDocManager Notifications"
        val descriptionText = "Notifications when document scanning and processing completes"
        val importance = NotificationManager.IMPORTANCE_HIGH
        val channel = NotificationChannel(SCAN_NOTIFICATION_CHANNEL_ID, name, importance).apply {
            description = descriptionText
        }
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.createNotificationChannel(channel)
    }
}

private fun notifyScanCompleted(context: Context, total: Int) {
    createNotificationChannel(context)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return
        }
    }
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val pendingIntent = PendingIntent.getActivity(
        context,
        0,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val builder = NotificationCompat.Builder(context, SCAN_NOTIFICATION_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_notify_sync)
        .setContentTitle("SmartDocManager")
        .setContentText("Scan & processing completed: All $total files processed and categorized.")
        .setStyle(NotificationCompat.BigTextStyle().bigText("Scan & processing complete: All $total documents discovered across your device storage have been analyzed and virtually renamed."))
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setContentIntent(pendingIntent)
        .setAutoCancel(true)

    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    notificationManager.notify(1001, builder.build())
}

private fun openStream(context: Context, uri: Uri): InputStream {
    return if (uri.scheme == "file" && uri.path != null) {
        val f = File(uri.path!!)
        if (f.exists()) {
            FileInputStream(f)
        } else {
            context.contentResolver.openInputStream(uri) ?: error("Cannot open stream for $uri")
        }
    } else {
        try {
            context.contentResolver.openInputStream(uri) ?: error("Cannot open stream for $uri")
        } catch (e: Exception) {
            if (uri.path != null) {
                val f = File(uri.path!!)
                if (f.exists()) FileInputStream(f) else throw e
            } else throw e
        }
    }
}

private fun openFd(context: Context, uri: Uri): ParcelFileDescriptor {
    return if (uri.scheme == "file" && uri.path != null) {
        ParcelFileDescriptor.open(File(uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
    } else {
        context.contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open descriptor for $uri")
    }
}

private fun documentPages(context: Context, uri: Uri): List<ByteArray> {
    val type = context.contentResolver.getType(uri) ?: ""
    val isPdf = type == "application/pdf" || uri.toString().lowercase().endsWith(".pdf")
    val images = mutableListOf<Bitmap>()
    if (isPdf) {
        openFd(context, uri).use { fd ->
            PdfRenderer(fd).use { pdf ->
                val pagesToRender = minOf(pdf.pageCount, 2)
                for (i in 0 until pagesToRender) {
                    pdf.openPage(i).use { page ->
                        val scale = minOf(1.2f, 1000f / maxOf(page.width, page.height))
                        val b = Bitmap.createBitmap(
                            maxOf(1, (page.width * scale).toInt()),
                            maxOf(1, (page.height * scale).toInt()),
                            Bitmap.Config.ARGB_8888
                        )
                        b.eraseColor(android.graphics.Color.WHITE)
                        page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        images.add(b)
                    }
                }
            }
        }
    } else {
        openStream(context, uri).use { stream ->
            val opts = BitmapFactory.Options().apply {
                inSampleSize = 2
            }
            val bmp = BitmapFactory.decodeStream(stream, null, opts) ?: error("Invalid image file")
            images.add(bmp)
        }
    }
    return images.map { bmp ->
        val factor = minOf(1f, 1000f / maxOf(bmp.width, bmp.height))
        val scaled = if (factor < 1) Bitmap.createScaledBitmap(bmp, maxOf(1, (bmp.width * factor).toInt()), maxOf(1, (bmp.height * factor).toInt()), true) else bmp
        val bytes = ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 78, it) }.toByteArray()
        if (scaled !== bmp) scaled.recycle()
        bmp.recycle()
        bytes
    }
}

private suspend fun saveAsync(context: Context, items: List<Doc>) {
    PersistentMetadataManager.save(context, items)
}

val SUPPORTED_DOC_EXTS = setOf("pdf", "jpg", "jpeg", "png", "webp", "docx", "xlsx", "doc", "xls", "pptx", "ppt", "txt")

fun getDocTypeFromExt(ext: String): String {
    return when (ext.lowercase()) {
        "pdf" -> "PDF"
        "png", "jpg", "jpeg", "webp" -> "Image"
        "docx", "doc" -> "Word"
        "xlsx", "xls" -> "Excel"
        "pptx", "ppt" -> "PowerPoint"
        "txt" -> "Text"
        else -> "Document"
    }
}

fun parseTokenExpiryMillis(idToken: String): Long {
    if (idToken.isBlank()) return 0L
    try {
        val parts = idToken.split(".")
        if (parts.size >= 2) {
            val payloadBytes = android.util.Base64.decode(
                parts[1],
                android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
            )
            val json = JSONObject(String(payloadBytes, Charsets.UTF_8))
            val exp = json.optLong("exp", 0L)
            if (exp > 0L) {
                return exp * 1000L
            }
        }
    } catch (e: Exception) {
        Log.w("SmartDoc", "Could not parse JWT exp claim: ${e.message}")
    }
    return System.currentTimeMillis() + (3600L * 1000L)
}

private fun restore(context: Context): List<Doc> {
    return PersistentMetadataManager.loadAndVerify(context).first
}

private fun scanDeviceStorage(context: Context): List<Doc> {
    val results = mutableListOf<Doc>()
    val seenPaths = HashSet<String>()
    val supportedExts = SUPPORTED_DOC_EXTS

    val roots = mutableListOf<File>()
    val primary = Environment.getExternalStorageDirectory()
    if (primary != null && primary.exists() && primary.canRead()) {
        roots.add(primary)
    }

    val extDirs = context.getExternalFilesDirs(null)
    for (d in extDirs) {
        if (d != null) {
            val path = d.absolutePath
            val idx = path.indexOf("/Android")
            if (idx > 0) {
                val sdRoot = File(path.substring(0, idx))
                if (sdRoot.exists() && sdRoot.canRead() && sdRoot != primary && sdRoot !in roots) {
                    roots.add(sdRoot)
                }
            }
        }
    }

    fun shouldSkip(fileOrDir: File): Boolean {
        val name = fileOrDir.name
        if (name.startsWith(".")) return true
        if (name.equals(".trash", ignoreCase = true)) return true
        if (name.equals(".thumbnails", ignoreCase = true)) return true
        if (name.equals(".nomedia", ignoreCase = true)) return true
        if (fileOrDir.isDirectory) {
            if (name.equals("Duplicates", ignoreCase = true) || name.equals("SmartDocsTransferd", ignoreCase = true)) {
                return true
            }
            val path = fileOrDir.absolutePath.replace('\\', '/')
            if (path.endsWith("/Android/data") || path.contains("/Android/data/") ||
                path.endsWith("/Android/obb") || path.contains("/Android/obb/")) {
                return true
            }
        }
        return false
    }

    fun traverse(dir: File, depth: Int) {
        if (depth > 30) return
        val files = try { dir.listFiles() } catch (_: Exception) { null } ?: return
        for (f in files) {
            try {
                if (f.isDirectory) {
                    if (!shouldSkip(f)) {
                        traverse(f, depth + 1)
                    }
                } else if (f.isFile) {
                    val n = f.name
                    if (n.startsWith(".")) continue
                    val ext = n.substringAfterLast('.', "").lowercase()
                    if (ext in supportedExts) {
                        val abs = f.absolutePath
                        if (seenPaths.add(abs)) {
                            results.add(
                                Doc(
                                    uri = Uri.fromFile(f).toString(),
                                    name = n,
                                    type = getDocTypeFromExt(ext),
                                    modified = f.lastModified(),
                                    size = f.length()
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }

    for (r in roots) {
        traverse(r, 0)
    }

    val mediaImages = discoverMediaImages(context)
    for (img in mediaImages) {
        if (seenPaths.add(img.name + "_" + img.size)) {
            results.add(img)
        }
    }

    val mediaDocs = discoverMediaDocuments(context)
    for (doc in mediaDocs) {
        val pathKey = try {
            val u = Uri.parse(doc.uri)
            if (u.scheme == "file") u.path ?: doc.name else doc.name + "_" + doc.size
        } catch (_: Exception) { doc.name + "_" + doc.size }
        if (seenPaths.add(pathKey)) {
            results.add(doc)
        }
    }

    return results
}

private fun discoverMediaDocuments(context: Context): List<Doc> {
    val found = mutableListOf<Doc>()
    val projection = arrayOf(
        MediaStore.Files.FileColumns._ID,
        MediaStore.Files.FileColumns.DISPLAY_NAME,
        MediaStore.Files.FileColumns.SIZE,
        MediaStore.Files.FileColumns.DATE_MODIFIED,
        MediaStore.Files.FileColumns.DATA
    )
    val docExts = setOf("pdf", "docx", "xlsx", "pptx", "doc", "xls", "ppt", "txt")
    try {
        val uri = MediaStore.Files.getContentUri("external")
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            val idIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
            val nameIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
            val dateIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
            val dataIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
            while (cursor.moveToNext()) {
                val name = if (nameIndex >= 0) cursor.getString(nameIndex) else null
                val path = if (dataIndex >= 0) cursor.getString(dataIndex) else null
                val effectiveName = name ?: path?.substringAfterLast('/') ?: continue
                if (effectiveName.startsWith(".")) continue
                val ext = effectiveName.substringAfterLast('.', "").lowercase()
                if (ext !in docExts) continue
                
                if (path != null) {
                    val pNorm = path.replace('\\', '/')
                    if (pNorm.contains("/Duplicates/", ignoreCase = true) || pNorm.contains("/SmartDocsTransferd/", ignoreCase = true)) {
                        continue
                    }
                }
                
                val size = if (sizeIndex >= 0) cursor.getLong(sizeIndex) else 0L
                val dateMod = if (dateIndex >= 0) cursor.getLong(dateIndex) * 1000L else System.currentTimeMillis()
                
                val itemUri = if (path != null && File(path).exists()) {
                    Uri.fromFile(File(path)).toString()
                } else if (idIndex >= 0) {
                    android.content.ContentUris.withAppendedId(uri, cursor.getLong(idIndex)).toString()
                } else continue

                found.add(
                    Doc(
                        uri = itemUri,
                        name = effectiveName,
                        type = getDocTypeFromExt(ext),
                        modified = dateMod,
                        size = size
                    )
                )
            }
        }
    } catch (_: Exception) {}
    return found
}

private fun discoverMediaImages(context: Context): List<Doc> {
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
    if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return emptyList()
    val found = mutableListOf<Doc>()
    val projection = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DISPLAY_NAME,
        MediaStore.Images.Media.SIZE,
        MediaStore.Images.Media.DATE_MODIFIED
    )
    try {
        context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, null, null, null)?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val dateIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIndex) ?: continue
                if (name.substringAfterLast('.', "").lowercase() !in setOf("jpg", "jpeg", "png", "webp")) continue
                val uri = android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idIndex))
                found.add(Doc(uri.toString(), name, "Image", cursor.getLong(dateIndex) * 1000, cursor.getLong(sizeIndex)))
            }
        }
    } catch (_: SecurityException) {}
    return found
}

private fun getFolderNameFromUri(context: Context, uri: Uri): String {
    return try {
        if (uri.scheme == "file" && uri.path != null) {
            val f = File(uri.path!!)
            if (f.name.isNotBlank()) return f.name
        }
        val docFile = DocumentFile.fromTreeUri(context, uri)
        val name = docFile?.name
        if (!name.isNullOrBlank()) return name
        val docIdRaw = try { DocumentsContract.getTreeDocumentId(uri) } catch (_: Exception) { uri.lastPathSegment ?: "" }
        val docId = URLDecoder.decode(docIdRaw, "UTF-8")
        if (docId.contains(":")) {
            val part = docId.substringAfterLast("/")
            if (part.isNotBlank()) part else docId.substringAfter(":")
        } else {
            uri.lastPathSegment ?: "Selected Folder"
        }
    } catch (_: Exception) {
        "Selected Folder"
    }
}

private fun getFileFromTreeUri(uri: Uri): File? {
    try {
        if (uri.scheme == "file" && uri.path != null) {
            val f = File(uri.path!!)
            try { if (!f.exists()) f.mkdirs() } catch (_: Exception) {}
            return f
        }
        val docIdRaw = try {
            DocumentsContract.getTreeDocumentId(uri)
        } catch (_: Exception) {
            try {
                DocumentsContract.getDocumentId(uri)
            } catch (_: Exception) {
                uri.path ?: ""
            }
        }
        val docId = URLDecoder.decode(docIdRaw, "UTF-8")
        if (docId.startsWith("primary:", ignoreCase = true) || docId.equals("primary", ignoreCase = true)) {
            val rel = if (docId.contains(":")) docId.substringAfter(":").trimStart('/', '\\') else ""
            val f = if (rel.isEmpty()) Environment.getExternalStorageDirectory() else File(Environment.getExternalStorageDirectory(), rel)
            try { if (!f.exists()) f.mkdirs() } catch (_: Exception) {}
            return f
        } else if (docId.startsWith("raw:", ignoreCase = true)) {
            val raw = docId.substringAfter("raw:")
            val f = File(raw)
            try { if (!f.exists()) f.mkdirs() } catch (_: Exception) {}
            return f
        } else if (docId.contains(":")) {
            val parts = docId.split(":", limit = 2)
            val storageId = parts[0]
            val rel = parts[1].trimStart('/', '\\')
            val storageDir = File("/storage/$storageId")
            if (storageDir.exists()) {
                val f = if (rel.isEmpty()) storageDir else File(storageDir, rel)
                try { if (!f.exists()) f.mkdirs() } catch (_: Exception) {}
                return f
            }
        } else if (docId.startsWith("/")) {
            val f = File(docId)
            try { if (!f.exists()) f.mkdirs() } catch (_: Exception) {}
            return f
        }
    } catch (_: Exception) {}
    return null
}

private fun scanFolderRecursively(dir: File): List<Doc> {
    val results = mutableListOf<Doc>()
    val seenPaths = HashSet<String>()
    val supportedExts = SUPPORTED_DOC_EXTS

    fun shouldSkip(fileOrDir: File): Boolean {
        val name = fileOrDir.name
        if (name.startsWith(".")) return true
        if (name.equals(".trash", ignoreCase = true)) return true
        if (name.equals(".thumbnails", ignoreCase = true)) return true
        if (name.equals(".nomedia", ignoreCase = true)) return true
        if (fileOrDir.isDirectory) {
            if (name.equals("Duplicates", ignoreCase = true) || name.equals("SmartDocsTransferd", ignoreCase = true)) {
                return true
            }
            val path = fileOrDir.absolutePath.replace('\\', '/')
            if (path.endsWith("/Android/data") || path.contains("/Android/data/") ||
                path.endsWith("/Android/obb") || path.contains("/Android/obb/")) {
                return true
            }
        }
        return false
    }

    fun traverse(d: File, depth: Int) {
        if (depth > 30) return
        val files = try { d.listFiles() } catch (_: Exception) { null } ?: return
        for (f in files) {
            try {
                if (f.isDirectory) {
                    if (!shouldSkip(f)) {
                        traverse(f, depth + 1)
                    }
                } else if (f.isFile) {
                    val n = f.name
                    if (n.startsWith(".")) continue
                    val ext = n.substringAfterLast('.', "").lowercase()
                    if (ext in supportedExts) {
                        val abs = f.absolutePath
                        if (seenPaths.add(abs)) {
                            results.add(
                                Doc(
                                    uri = Uri.fromFile(f).toString(),
                                    name = n,
                                    type = getDocTypeFromExt(ext),
                                    modified = f.lastModified(),
                                    size = f.length()
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }

    traverse(dir, 0)
    return results
}

private fun scanDocumentFileRecursively(
    docFile: DocumentFile,
    results: MutableList<Doc>,
    seenUris: HashSet<String>,
    depth: Int = 0
) {
    if (depth > 30) return
    val supportedExts = SUPPORTED_DOC_EXTS
    val files = try { docFile.listFiles() } catch (_: Exception) { emptyArray() }
    for (f in files) {
        try {
            val name = f.name ?: continue
            if (name.startsWith(".")) continue
            if (f.isDirectory) {
                val isSkip = name.equals("data", ignoreCase = true) ||
                    name.equals("obb", ignoreCase = true) ||
                    name.equals("Duplicates", ignoreCase = true) ||
                    name.equals("SmartDocsTransferd", ignoreCase = true) ||
                    name.equals(".trash", ignoreCase = true) ||
                    name.equals(".thumbnails", ignoreCase = true) ||
                    name.equals(".nomedia", ignoreCase = true)
                if (!isSkip) {
                    scanDocumentFileRecursively(f, results, seenUris, depth + 1)
                }
            } else if (f.isFile) {
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext in supportedExts) {
                    val uriStr = f.uri.toString()
                    if (seenUris.add(uriStr)) {
                        results.add(
                            Doc(
                                uri = uriStr,
                                name = name,
                                type = getDocTypeFromExt(ext),
                                modified = f.lastModified(),
                                size = f.length()
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {}
    }
}

private fun scanFolderUri(context: Context, treeUri: Uri): List<Doc> {
    val file = getFileFromTreeUri(treeUri)
    if (file != null && file.exists() && file.isDirectory) {
        return scanFolderRecursively(file)
    }
    val results = mutableListOf<Doc>()
    val seen = HashSet<String>()
    val root = DocumentFile.fromTreeUri(context, treeUri)
    if (root != null && root.isDirectory) {
        scanDocumentFileRecursively(root, results, seen, 0)
    }
    return results
}

private fun extractDateTimestamp(virtualName: String, fallback: Long): Long {
    // 1. Check bracketed [dd,MMM,yy] format: e.g. [15,Nov,26] or [05,May,24]
    val bracketed = Regex("""\[(0[1-9]|[12]\d|3[01]),([A-Za-z]{3}),(\d{2})\]""").find(virtualName)
    if (bracketed != null) {
        try {
            val d = bracketed.groupValues[1]
            val m = bracketed.groupValues[2]
            val y = bracketed.groupValues[3]
            val sdf = SimpleDateFormat("dd,MMM,yy", Locale.US)
            sdf.isLenient = true
            val parsedDate = sdf.parse("$d,$m,$y")
            if (parsedDate != null) {
                return parsedDate.time
            }
        } catch (_: Exception) {}
    }

    // 2. Check unbracketed ddMMMyy pattern: e.g. 15Nov26 or 16Nov26
    val ddmmmyyRegex = Regex("""\b(0[1-9]|[12]\d|3[01])([A-Za-z]{3})(\d{2})\b""")
    val ddmmmyyMatch = ddmmmyyRegex.find(virtualName)
    if (ddmmmyyMatch != null) {
        try {
            val sdf = SimpleDateFormat("ddMMMyy", Locale.US)
            sdf.isLenient = true
            val parsedDate = sdf.parse(ddmmmyyMatch.value)
            if (parsedDate != null) {
                return parsedDate.time
            }
        } catch (_: Exception) {}
    }

    // 3. Check ISO pattern: YYYY-MM-DD or YYYY_MM_DD or YYYY.MM.DD
    val isoRegex = Regex("""\b(19\d\d|20\d\d)[-_/.](0[1-9]|1[0-2])[-_/.](0[1-9]|[12]\d|3[01])\b""")
    val isoMatch = isoRegex.find(virtualName)
    if (isoMatch != null) {
        val y = isoMatch.groupValues[1].toInt()
        val m = isoMatch.groupValues[2].toInt() - 1
        val d = isoMatch.groupValues[3].toInt()
        val cal = java.util.Calendar.getInstance()
        cal.set(y, m, d, 12, 0, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    // 4. Check Indian pattern: DD-MM-YYYY or DD_MM_YYYY or DD.MM.YYYY
    val ddmmyyyy = Regex("""\b(0[1-9]|[12]\d|3[01])[-_/.](0[1-9]|1[0-2])[-_/.](19\d\d|20\d\d)\b""").find(virtualName)
    if (ddmmyyyy != null) {
        val d = ddmmyyyy.groupValues[1].toInt()
        val m = ddmmyyyy.groupValues[2].toInt() - 1
        val y = ddmmyyyy.groupValues[3].toInt()
        val cal = java.util.Calendar.getInstance()
        cal.set(y, m, d, 12, 0, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    return if (fallback > 0L) fallback else System.currentTimeMillis()
}

/**
 * Renames physical document in-place at its existing location on disk.
 * Original parent folder is preserved; no transfer/move folder is used.
 */
private fun renameDocumentInPlace(context: Context, doc: Doc, newName: String): Doc {
    val cleanName = safeName(newName, doc.name)
    if (cleanName.isBlank() || cleanName == doc.name) return doc

    try {
        val uri = Uri.parse(doc.uri)
        if (uri.scheme == "file" && uri.path != null) {
            val oldFile = File(uri.path!!)
            if (oldFile.exists() && oldFile.parentFile != null) {
                val newFile = File(oldFile.parentFile, cleanName)
                if (oldFile.renameTo(newFile)) {
                    val dateTimestamp = extractDateTimestamp(cleanName, doc.modified)
                    try { newFile.setLastModified(dateTimestamp) } catch (_: Exception) {}
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(oldFile.absolutePath, newFile.absolutePath),
                        null,
                        null
                    )
                    Log.i("SmartDoc", "Renamed in-place: ${oldFile.name} -> ${newFile.name}")
                    return doc.copy(
                        uri = Uri.fromFile(newFile).toString(),
                        name = cleanName,
                        proposed = cleanName,
                        custom = "",
                        modified = newFile.lastModified(),
                        size = newFile.length()
                    )
                }
            }
        } else if (uri.scheme == "content") {
            try {
                val renamedUri = DocumentsContract.renameDocument(context.contentResolver, uri, cleanName)
                if (renamedUri != null) {
                    Log.i("SmartDoc", "Renamed SAF in-place: ${doc.name} -> $cleanName")
                    return doc.copy(
                        uri = renamedUri.toString(),
                        name = cleanName,
                        proposed = cleanName,
                        custom = ""
                    )
                }
            } catch (e: Exception) {
                Log.w("SmartDoc", "DocumentsContract.renameDocument failed: ${e.message}")
            }
        }
    } catch (e: Exception) {
        Log.e("SmartDoc", "In-place rename failed for ${doc.name}: ${e.message}")
    }
    return doc.copy(custom = cleanName)
}







private suspend fun performDeleteDocuments(context: Context, docsToDelete: List<Doc>): Int = withContext(Dispatchers.IO) {
    var deletedCount = 0
    for (doc in docsToDelete) {
        try {
            val uri = Uri.parse(doc.uri)
            if (uri.scheme == "file" && uri.path != null) {
                val f = File(uri.path!!)
                if (f.exists()) {
                    if (f.delete()) deletedCount++
                } else {
                    deletedCount++
                }
            } else if (uri.scheme == "content") {
                val df = DocumentFile.fromSingleUri(context, uri)
                if (df != null && df.exists()) {
                    if (df.delete()) deletedCount++
                } else {
                    val count = context.contentResolver.delete(uri, null, null)
                    if (count > 0) deletedCount++ else deletedCount++
                }
            } else {
                val f = File(doc.uri)
                if (f.exists()) {
                    if (f.delete()) deletedCount++
                } else {
                    deletedCount++
                }
            }
        } catch (e: Exception) {
            Log.e("SmartDoc", "Failed to delete file ${doc.name}: ${e.message}", e)
        }
    }
    deletedCount
}

private fun merge(old: List<Doc>, found: List<Doc>, retain: Boolean): List<Doc> {
    val previousByUri = old.associateBy { it.uri }
    val previousByDigest = old.filter { it.digest.isNotBlank() }.associateBy { it.digest }

    val mergedFound = found.map { f ->
        val p = previousByUri[f.uri] ?: (if (f.digest.isNotBlank()) previousByDigest[f.digest] else null)
        if (p != null && (p.digest == f.digest || (p.size == f.size && p.modified == f.modified))) {
            // Unchanged file from earlier scan: retain existing classification/status so it does not reprocess
            p.copy(uri = f.uri, name = f.name, modified = f.modified, size = f.size)
        } else {
            f
        }
    }

    val foundUris = mergedFound.map { it.uri }.toSet()
    val foundDigests = mergedFound.map { it.digest }.filter { it.isNotBlank() }.toSet()

    // Retain earlier scanned files that still exist and aren't in this scan
    val remainingOld = old.filter { o ->
        o.uri !in foundUris && (o.digest.isBlank() || o.digest !in foundDigests)
    }

    return remainingOld + mergedFound
}

private fun sha256(context: Context, uri: Uri): String {
    val hash = MessageDigest.getInstance("SHA-256")
    openStream(context, uri).use { stream ->
        val buf = ByteArray(65536)
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            hash.update(buf, 0, n)
        }
    }
    return hash.digest().joinToString("") { "%02x".format(it) }
}

private fun safeName(raw: String, original: String): String {
    val ext = original.substringAfterLast('.', "").lowercase()
    val stem = raw.substringBeforeLast('.', raw).replace(Regex("[\\/:*?\"<>|\\p{Cntrl}]"), "").trim(' ', '.').take(85).ifBlank { "Document" }
    return if (ext.isBlank()) stem else "$stem.$ext"
}

private fun openDocument(context: Context, d: Doc) {
    try {
        val uri = Uri.parse(d.uri)
        val viewUri = if (uri.scheme == "file" && uri.path != null) {
            FileProvider.getUriForFile(context, "${context.packageName}.provider", File(uri.path!!))
        } else {
            uri
        }
        val mime = getMimeTypeForDoc(d.name, d.type)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(viewUri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "Cannot open: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

/**
 * Automatically detects duplicates, permanently deletes duplicate files from disk,
 * purges any legacy Duplicates folders, and returns the deduplicated unique documents list.
 */
private suspend fun autoDeduplicateAndPurge(context: Context, docs: List<Doc>): Pair<List<Doc>, Int> = withContext(Dispatchers.IO) {
    val seenBinaryHashes = mutableSetOf<String>()
    val seenTextSignatures = mutableSetOf<String>()
    val seenProposedNames = mutableSetOf<String>()
    val uniqueDocs = mutableListOf<Doc>()
    val duplicatesToDelete = mutableListOf<Doc>()

    // Purge legacy Duplicates folders from storage if any exist
    try {
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            ?: File(Environment.getExternalStorageDirectory(), "Download")
        val legacyDupDir = File(dl, "Duplicates")
        if (legacyDupDir.exists()) {
            legacyDupDir.listFiles()?.forEach { it.delete() }
            legacyDupDir.delete()
            Log.i("SmartDoc", "Purged legacy Duplicates folder: ${legacyDupDir.absolutePath}")
        }
    } catch (_: Exception) {}

    for (d in docs) {
        val hash = d.digest.ifBlank {
            try { sha256(context, Uri.parse(d.uri)) } catch (_: Exception) { "" }
        }
        val withHash = if (d.digest.isBlank() && hash.isNotBlank()) d.copy(digest = hash) else d

        var isDuplicate = false

        // Tier 1: Binary SHA-256 Check (ignoring empty files)
        if (hash.isNotBlank() && hash != "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855") {
            if (!seenBinaryHashes.add(hash)) {
                isDuplicate = true
            }
        }

        // Tier 2a: Content / Text Check (catches files with identical text but different binary headers)
        if (!isDuplicate && d.extractedText.isNotBlank()) {
            val normalizedText = d.extractedText.lowercase().replace(Regex("""[^a-z0-9]"""), "")
            if (normalizedText.length >= 40) {
                val textSig = normalizedText.take(600)
                if (!seenTextSignatures.add(textSig)) {
                    isDuplicate = true
                }
            }
        }

        // Tier 2b: Proposed name + category check (if classified)
        if (!isDuplicate && d.proposed.isNotBlank() && d.proposed != "N/A" && d.proposed != d.name && (d.status == "True" || d.status == "OK")) {
            val propSig = "${d.category.lowercase()}::${d.proposed.lowercase()}"
            if (!seenProposedNames.add(propSig)) {
                isDuplicate = true
            }
        }

        if (isDuplicate || d.status == "Duplicate") {
            duplicatesToDelete.add(withHash)
        } else {
            uniqueDocs.add(withHash)
        }
    }

    if (duplicatesToDelete.isNotEmpty()) {
        performDeleteDocuments(context, duplicatesToDelete)
        Log.i("SmartDoc", "Auto-removed ${duplicatesToDelete.size} physical duplicates from disk.")
    }

    Pair(uniqueDocs, duplicatesToDelete.size)
}

private fun getCategoryColor(category: String): Color {
    return when (category.lowercase()) {
        "identity" -> Color(0xFF1976D2)
        "education" -> Color(0xFF7B1FA2)
        "medical" -> Color(0xFFD32F2F)
        "finance" -> Color(0xFF2E7D32)
        "work" -> Color(0xFF00796B)
        "property" -> Color(0xFFE65100)
        "business" -> Color(0xFF388E3C)
        "legal" -> Color(0xFF5D4037)
        "transport" -> Color(0xFF0288D1)
        "travel" -> Color(0xFFF57C00)
        "insurance" -> Color(0xFF4527A0)
        "utilities" -> Color(0xFF0097A7)
        "agriculture" -> Color(0xFF689F38)
        else -> Color(0xFF546E7A)
    }
}

fun hasStoragePermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }
}

fun requestStoragePermission(context: Context, onLegacyRequest: () -> Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            context.startActivity(fallback)
        }
    } else {
        onLegacyRequest()
    }
}



@Composable
fun LibraryScreen() {
    val context = LocalContext.current
    val authPrefs = remember { context.getSharedPreferences("smartdoc_auth", Context.MODE_PRIVATE) }
    val libPrefs = remember { context.getSharedPreferences("smartdoc_library", Context.MODE_PRIVATE) }

    // Persistent Login & Session Management
    val wasLoggedIn = authPrefs.getBoolean("is_logged_in", false)
    val savedMode = authPrefs.getString("auth_mode", "") ?: ""
    val savedToken = authPrefs.getString("token", "") ?: ""
    val savedExpiresAt = authPrefs.getLong("expires_at", 0L)
    val isSessionValid = wasLoggedIn && (savedExpiresAt == 0L || System.currentTimeMillis() < (savedExpiresAt - 60_000L))

    var signedIn by remember { mutableStateOf(isSessionValid) }
    var isOfflineMode by remember { mutableStateOf(isSessionValid && savedMode == "offline") }
    var token by remember { mutableStateOf(if (isSessionValid) savedToken else "") }

    var items by remember { mutableStateOf(restore(context)) }
    var backend by remember { mutableStateOf(libPrefs.getString("backend", AppConstants.getBackendUrl(context)) ?: AppConstants.getBackendUrl(context)) }

    val aiProviderPrefs = context.getSharedPreferences("smartdoc_ai_engine", Context.MODE_PRIVATE)
    var selectedAiProvider by remember { mutableStateOf(aiProviderPrefs.getString("primary_provider", "gemini") ?: "gemini") }
    var remainingDailyQuota by remember(selectedAiProvider) { mutableStateOf(RateLimiter.getRemainingDailyQuota(context, selectedAiProvider)) }
    var quotaDisplayStr by remember(selectedAiProvider) { mutableStateOf(RateLimiter.formatQuotaDisplay(context, selectedAiProvider)) }

    var showGeminiQuotaDialog by remember { mutableStateOf(false) }
    var geminiResetHour by remember { mutableStateOf("") }
    var geminiResetDate by remember { mutableStateOf("") }

    var showGroqQuotaDialog by remember { mutableStateOf(false) }
    var groqResetHour by remember { mutableStateOf("") }
    var groqResetDate by remember { mutableStateOf("") }

    var showQuotaRestoredDialog by remember { mutableStateOf(false) }
    var quotaRestoredMessage by remember { mutableStateOf("") }

    var showReauthDialog by remember { mutableStateOf(false) }

    var showAiProviderFailureDialog by remember { mutableStateOf(false) }
    var aiFailureFileName by remember { mutableStateOf("") }
    var aiFailureProvider by remember { mutableStateOf("") }
    var aiFailureConclusion by remember { mutableStateOf("") }
    var aiFailureDetails by remember { mutableStateOf("") }
    var aiFailureFullReport by remember { mutableStateOf("") }

    var isScanning by remember { mutableStateOf(false) }
    var isQueuePaused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (isActive) {
            val geminiRestored = RateLimiter.checkAndClearQuotaRestored(context, "gemini")
            val groqRestored = RateLimiter.checkAndClearQuotaRestored(context, "groq")
            if (geminiRestored && groqRestored) {
                selectedAiProvider = "gemini"
                aiProviderPrefs.edit().putString("primary_provider", "gemini").apply()
                remainingDailyQuota = RateLimiter.getRemainingDailyQuota(context, "gemini")
                quotaDisplayStr = RateLimiter.formatQuotaDisplay(context, "gemini")
                quotaRestoredMessage = "Both Google Gemini and Groq quotas have been restored! You can resume processing."
                showQuotaRestoredDialog = true
                isQueuePaused = false
            } else if (geminiRestored) {
                selectedAiProvider = "gemini"
                aiProviderPrefs.edit().putString("primary_provider", "gemini").apply()
                remainingDailyQuota = RateLimiter.getRemainingDailyQuota(context, "gemini")
                quotaDisplayStr = RateLimiter.formatQuotaDisplay(context, "gemini")
                quotaRestoredMessage = "Google Gemini quota has been restored! Daily limit is reset to 1500 requests."
                showQuotaRestoredDialog = true
                isQueuePaused = false
            } else if (groqRestored) {
                remainingDailyQuota = RateLimiter.getRemainingDailyQuota(context, selectedAiProvider)
                quotaDisplayStr = RateLimiter.formatQuotaDisplay(context, selectedAiProvider)
                quotaRestoredMessage = "Groq quota has been restored! Limit has been reset."
                showQuotaRestoredDialog = true
            }
            delay(3000L)
        }
    }

    var hasPermission by remember { mutableStateOf(hasStoragePermission(context)) }

    var activeProcessingFile by remember { mutableStateOf("") }
    var activeProcessingPath by remember { mutableStateOf("") }
    var skipRequestedUri by remember { mutableStateOf("") }

    var hasNotifiedCompletion by remember { mutableStateOf(false) }
    var completionBannerMessage by remember { mutableStateOf("") }
    var dailyLimitNotice by remember { mutableStateOf("") }
    val allProcessed = items.isNotEmpty() && !isScanning && (isQueuePaused || items.none { it.status == "False" || it.status == "Processing" })
    val isActivelyProcessing = isScanning || (items.isNotEmpty() && !isQueuePaused && items.any { it.status == "False" || it.status == "Processing" })

    var searchQuery by remember { mutableStateOf("") }
    var selectedFileType by remember { mutableStateOf("ALL") }
    var fileTypeMenuExpanded by remember { mutableStateOf(false) }

    val fileTypeItems = remember {
        listOf(
            "ALL" to "All Supported Types",
            "PDF" to "PDF (.pdf)",
            "Word" to "Word (.docx, .doc)",
            "Excel" to "Excel (.xlsx, .xls)",
            "PowerPoint" to "PowerPoint (.pptx, .ppt)",
            "Text" to "Text (.txt)",
            "Image" to "Image (.jpg, .png, .webp)"
        )
    }

    // Hidden Keepalive WebView for Cloudflare connection
    var hiddenWebView: WebView? by remember { mutableStateOf(null) }

    // Active Keepalive: Immediate ping and 30s heartbeat while scanning/processing; 10 min heartbeat when idle
    LaunchedEffect(signedIn, token, isActivelyProcessing, hiddenWebView) {
        if (signedIn && hiddenWebView != null) {
            val userEmail = authPrefs.getString("email", "") ?: ""
            val backendUrl = backend.trimEnd('/')
            if (token.isNotBlank()) {
                try {
                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)
                    cookieManager.setAcceptThirdPartyCookies(hiddenWebView!!, true)
                    cookieManager.setCookie(backendUrl, "auth_token=$token; Path=/; Secure; SameSite=None")
                    if (userEmail.isNotBlank()) {
                        cookieManager.setCookie(backendUrl, "user_email=$userEmail; Path=/; Secure; SameSite=None")
                    }
                    cookieManager.flush()
                } catch (_: Exception) {}
            }
            val headers = if (token.isNotBlank()) mapOf("Authorization" to "Bearer $token") else emptyMap()
            // Immediate warm-up ping when scanning/processing starts
            if (isActivelyProcessing) {
                withContext(Dispatchers.Main) {
                    try {
                        hiddenWebView?.loadUrl("$backendUrl/health", headers)
                        Log.d("SmartDocManager", "Hidden keepalive WebView pre-warmed Cloudflare connection for scan (User: $userEmail)")
                    } catch (e: Exception) {
                        Log.e("SmartDocManager", "Pre-warm keepalive failed: ${e.message}")
                    }
                }
            }
            while (isActive) {
                val intervalMs = if (isActivelyProcessing) 30_000L else 10 * 60 * 1000L
                delay(intervalMs)
                try {
                    withContext(Dispatchers.Main) {
                        hiddenWebView?.loadUrl("$backendUrl/health", headers)
                    }
                    Log.d("SmartDocManager", "Hidden keepalive WebView refreshed Cloudflare connection (scanning=$isActivelyProcessing, User: $userEmail)")
                } catch (e: Exception) {
                    Log.e("SmartDocManager", "Keepalive refresh failed: ${e.message}")
                }
            }
        }
    }

    val activity = context as? Activity
    val pickerIntent = activity?.intent
    val isPickerMode = remember(pickerIntent) {
        val a = pickerIntent?.action
        a == Intent.ACTION_GET_CONTENT || a == Intent.ACTION_OPEN_DOCUMENT || a == Intent.ACTION_PICK
    }
    var selectedUris by remember { mutableStateOf(setOf<String>()) }

    LaunchedEffect(pickerIntent) {
        val t = pickerIntent?.type?.lowercase() ?: ""
        val rawExtra = pickerIntent?.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
        val extraTypes: List<String> = rawExtra?.map { it.lowercase() } ?: emptyList()
        if (t.startsWith("image/") || (extraTypes.isNotEmpty() && extraTypes.all { it.startsWith("image/") })) {
            searchQuery = ".jpg"
        } else if (t == "application/pdf" || (extraTypes.isNotEmpty() && extraTypes.all { it == "application/pdf" })) {
            searchQuery = ".pdf"
        }
    }

    BackHandler(enabled = isPickerMode) {
        activity?.setResult(Activity.RESULT_CANCELED)
        activity?.finish()
    }

    var showExpansionFeature by remember { mutableStateOf(false) }
    var headerTapCount by remember { mutableStateOf(0) }
    var lastHeaderTapTime by remember { mutableStateOf(0L) }

    var expandedDocUri by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val path = uri.path ?: uri.toString()
            PersistentMetadataManager.setCustomDirectory(context, path)
            scope.launch {
                PersistentMetadataManager.save(context, items)
            }
            Toast.makeText(context, "Metadata folder set to: $path", Toast.LENGTH_LONG).show()
        }
    }

    fun refresh(newItems: List<Doc>) {
        items = newItems
        scope.launch {
            saveAsync(context, newItems)
        }
    }

    val performGoogleSignIn: () -> Unit = {
        scope.launch {
            val webClientId = AppConstants.getGoogleWebClientId(context)
            if (webClientId.startsWith("REPLACE_")) {
                notice = "Configure google_web_client_id in shared-spec/app-config.json before building"
                return@launch
            }
            try {
                val manager = CredentialManager.create(context)
                val option = GetGoogleIdOption.Builder()
                    .setServerClientId(webClientId)
                    .setFilterByAuthorizedAccounts(false)
                    .build()
                val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
                val result = manager.getCredential(context, request)
                val credential = result.credential
                if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val googleId = GoogleIdTokenCredential.createFrom(credential.data)
                    token = googleId.idToken
                    signedIn = true
                    isOfflineMode = false
                    showReauthDialog = false
                    isQueuePaused = false
                    notice = "Signed in as ${googleId.id}"

                    val expiresAt = parseTokenExpiryMillis(googleId.idToken)
                    authPrefs.edit()
                        .putBoolean("is_logged_in", true)
                        .putString("auth_mode", "google")
                        .putString("token", googleId.idToken)
                        .putString("email", googleId.id)
                        .putLong("expires_at", expiresAt)
                        .apply()

                    val needsRequeue = items.any { it.status == "Error" && (it.responseReceived.contains("Unauthorized") || it.responseReceived.contains("AUTH_REQUIRED") || it.responseReceived.contains("missing or expired")) }
                    if (needsRequeue) {
                        val resetDocs = items.map { item ->
                            if (item.status == "Error" && (item.responseReceived.contains("Unauthorized") || item.responseReceived.contains("AUTH_REQUIRED") || item.responseReceived.contains("missing or expired"))) {
                                item.copy(status = "False", category = "Pending Analysis")
                            } else {
                                item
                            }
                        }
                        refresh(resetDocs)
                    }

                    Log.i("SmartDoc", "Google Sign-In successful: ${googleId.id}")
                    Toast.makeText(context, "Signed in as ${googleId.id}", Toast.LENGTH_SHORT).show()
                } else {
                    notice = "Google Sign-In did not return an identity token. Please ensure your Google account is configured."
                }
            } catch (e: GetCredentialCancellationException) {
                Log.i("SmartDoc", "Sign-in cancelled by user")
            } catch (e: Throwable) {
                Log.e("SmartDoc", "Google Sign-In error: ${e.message}", e)
                notice = "Google Sign-In error: ${e.message ?: "Authentication failed"}. Please retry with an authorized Google account."
                Toast.makeText(context, "Authentication failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    var scanJob by remember { mutableStateOf<Job?>(null) }

    fun startFullDeviceScan(retainExisting: Boolean = true) {
        scanJob?.cancel()
        scanJob = scope.launch {
            isScanning = true
            hasNotifiedCompletion = false
            selectedUris = emptySet()
            activeProcessingFile = ""
            activeProcessingPath = "Scanning device storage for documents..."
            Log.i("SmartDoc", "Starting full device storage scan...")

            val (persistentDocs, _) = withContext(Dispatchers.IO) {
                PersistentMetadataManager.loadAndVerify(context)
            }

            // Pre-filter sets from persistent metadata:
            // 1. Non-textual documents (< 5 chars) saved with status = "REJECTED_NON_TEXTUAL" or "NO_TEXT"
            val nonTextUris = persistentDocs.filter { it.status == "REJECTED_NON_TEXTUAL" || it.status == "NO_TEXT" }.map { it.uri }.toSet()
            val nonTextNamesAndSizes = persistentDocs.filter { it.status == "REJECTED_NON_TEXTUAL" || it.status == "NO_TEXT" }.map { "${it.name}_${it.size}" }.toSet()

            // 2. Previously successfully scanned documents
            val alreadyScannedByUri = persistentDocs.filter { it.status == "True" || it.status == "OK" }.associateBy { it.uri }
            val alreadyScannedByNameSize = persistentDocs.filter { it.status == "True" || it.status == "OK" }.associateBy { "${it.name}_${it.size}" }

            // Scan complete device storage
            val discovered = withContext(Dispatchers.IO) {
                scanDeviceStorage(context)
            }
            Log.i("SmartDoc", "Discovered ${discovered.size} total candidates on device storage.")

            // Filter out non-textual files in advance
            val eligibleCandidates = discovered.filter { d ->
                d.uri !in nonTextUris && "${d.name}_${d.size}" !in nonTextNamesAndSizes
            }

            // Auto-detect duplicates and permanently delete physical files from disk & metadata
            val (deduplicated, purgedCount) = withContext(Dispatchers.IO) {
                autoDeduplicateAndPurge(context, eligibleCandidates)
            }
            Log.i("SmartDoc", "Deduplicated candidates: ${deduplicated.size} unique, $purgedCount duplicates purged.")

            // Retain earlier scanned files without re-running cloud AI on unchanged files
            val mergedCandidates = deduplicated.map { candidate ->
                val prev = alreadyScannedByUri[candidate.uri] ?: alreadyScannedByNameSize["${candidate.name}_${candidate.size}"]
                if (prev != null && (prev.size == candidate.size && prev.modified == candidate.modified)) {
                    prev.copy(uri = candidate.uri, name = candidate.name, modified = candidate.modified, size = candidate.size)
                } else {
                    candidate.copy(status = "False")
                }
            }

            // Retain earlier scanned documents from persistent storage even if not returned in current query
            val finalDocs = merge(persistentDocs.filter { it.status != "REJECTED_NON_TEXTUAL" && it.status != "NO_TEXT" && it.status != "Duplicate" }, mergedCandidates, true)

            // Auto-deduplicate final merged set as well
            val (cleanDocs, _) = withContext(Dispatchers.IO) {
                autoDeduplicateAndPurge(context, finalDocs)
            }

            refresh(cleanDocs)
            isScanning = false
            Log.i("SmartDoc", "Full device scan complete. Total eligible files: ${cleanDocs.size}")
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = hasStoragePermission(context)
                if (granted != hasPermission) {
                    hasPermission = granted
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.READ_EXTERNAL_STORAGE] == true ||
                permissions[Manifest.permission.READ_MEDIA_IMAGES] == true
        hasPermission = granted || hasStoragePermission(context)
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val perms = mutableListOf<String>()
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (perms.isNotEmpty()) {
                permissionLauncher.launch(perms.toTypedArray())
            }
        }
    }

    var hasAutoSyncedDeviceOnLaunch by remember { mutableStateOf(false) }

    // Automatic Device Inventory Sync on Launch:
    // Discovers ALL documents across device storage and merges them into app memory,
    // permanently retaining earlier classified files without re-running cloud AI on unchanged files.
    LaunchedEffect(signedIn, hasPermission) {
        if (signedIn && hasPermission && !isScanning && !hasAutoSyncedDeviceOnLaunch) {
            hasAutoSyncedDeviceOnLaunch = true
            startFullDeviceScan(retainExisting = true)
        }
    }

    // Background Processing Worker
    LaunchedEffect(signedIn, isQueuePaused, selectedAiProvider, token) {
        if (!signedIn || isQueuePaused) return@LaunchedEffect
        Log.i("SmartDoc", "Processing worker active. Paused: $isQueuePaused")
        while (isActive) {
            if (isScanning) {
                delay(500)
                continue
            }
            if (isQueuePaused) {
                Log.i("SmartDoc", "Queue is paused. Halting processing worker.")
                break
            }

            val tokenExp = parseTokenExpiryMillis(token)
            val isTokenExpired = token.isBlank() || (tokenExp > 0L && System.currentTimeMillis() >= (tokenExp - 60_000L))
            if (isTokenExpired) {
                Log.w("SmartDoc", "Token is expired or missing. Pausing worker.")
                withContext(Dispatchers.Main) {
                    showReauthDialog = true
                    isQueuePaused = true
                }
                delay(1000)
                break
            }

            val pending = items.firstOrNull {
                it.status != "True" && it.status != "Error" && it.status != "Skipped" && it.status != "Duplicate" && it.uri != skipRequestedUri
            }

            if (pending == null) {
                activeProcessingFile = ""
                activeProcessingPath = ""

                if (!hasNotifiedCompletion && items.isNotEmpty()) {
                    hasNotifiedCompletion = true
                    Log.i("SmartDoc", "All files processed. Auto-triggering duplicate removal & moving to Download/Duplicates/...")
                    val (deduplicated, purgedCount) = autoDeduplicateAndPurge(context, items)
                    refresh(deduplicated)

                    val processedCount = deduplicated.count { it.status == "True" || it.status == "OK" }
                    val msg = if (purgedCount > 0) {
                        "All $processedCount documents processed! $purgedCount duplicates removed."
                    } else {
                        "All $processedCount documents processed!"
                    }
                    if (MainActivity.isAppInForeground) {
                        completionBannerMessage = msg
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    } else {
                        notifyScanCompleted(context, processedCount)
                    }
                }
                delay(1200)
                continue
            }

            activeProcessingFile = pending.name
            val parsedPath = try { Uri.parse(pending.uri).path ?: pending.name } catch (_: Exception) { pending.name }
            activeProcessingPath = parsedPath

            val stepData = withContext(Dispatchers.IO) {
                try {
                    val pUri = Uri.parse(pending.uri)
                    // STEP 1: Compute binary hash first
                    val docHash = try { sha256(context, pUri) } catch (_: Exception) { "" }

                    // Check for binary duplicate BEFORE doing OCR or contacting backend
                    val isBinaryDup = docHash.isNotBlank() &&
                        docHash != "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855" &&
                        items.any { it.uri != pending.uri && it.digest.isNotBlank() && it.digest == docHash }

                    if (isBinaryDup) {
                        Log.i("SmartDoc", "Pre-backend check: ${pending.name} is a binary duplicate. Automatically deleting from disk...")
                        performDeleteDocuments(context, listOf(pending))
                        val dupRes = Classifier.Result(
                            name = pending.name,
                            category = Classifier.FALLBACK,
                            specifics = "Binary duplicate detected. Automatically removed from disk.",
                            status = "DUPLICATE_DELETED",
                            suggestedName = "N/A"
                        )
                        return@withContext ClassifierResultData(dupRes, "", "", docHash, isDuplicate = true, relocatedDoc = null)
                    }

                    // STEP 2: Extract text (OCR / Office Parser) locally on-device
                    val pendingExt = pending.name.substringAfterLast('.', "").lowercase()
                    val isOfficeDoc = OfficeTextExtractor.isOfficeDocument(pending.name)
                    val pages = if (!isOfficeDoc) documentPages(context, pUri) else emptyList()
                    val extractedText = if (isOfficeDoc) {
                        try {
                            openStream(context, pUri).use { stream ->
                                OfficeTextExtractor.extractText(pending.name, stream)
                            }
                        } catch (_: Exception) { "" }
                    } else {
                        HostedClassifier.extractText(pages)
                    }
                    val dimensions = when {
                        isOfficeDoc -> "${getDocTypeFromExt(pendingExt)} Document"
                        pending.type == "Image" -> getImageResolution(context, pUri)
                        else -> "PDF (${pages.size} pages)"
                    }

                    // STEP 3: Drop files which do not contain valid textual content (< 5 alphanumeric chars)
                    val cleanText = extractedText.replace(Regex("""[^a-zA-Z0-9]"""), "")
                    if (cleanText.length < 5) {
                        Log.i("SmartDoc", "Pre-backend check: ${pending.name} contains no valid textual content (${cleanText.length} chars). Recording in manifest as REJECTED_NON_TEXTUAL to filter out in advance...")
                        val rejectedDoc = pending.copy(
                            status = "REJECTED_NON_TEXTUAL",
                            category = "Rejected Non-Textual",
                            proposed = "N/A",
                            extractedText = extractedText,
                            dimensions = dimensions,
                            digest = docHash.ifBlank { pending.digest },
                            responseReceived = "Rejected non-textual file: no readable alphanumeric text found (< 5 chars). Recorded in manifest to exclude from future scans."
                        )
                        PersistentMetadataManager.recordRejectedNonTextual(context, rejectedDoc)

                        val noTextRes = Classifier.Result(
                            name = pending.name,
                            category = Classifier.FALLBACK,
                            specifics = "No readable text found (< 5 chars). Rejected and recorded in manifest.",
                            status = "REJECTED_NON_TEXTUAL",
                            suggestedName = "N/A"
                        )
                        return@withContext ClassifierResultData(noTextRes, extractedText, dimensions, docHash, isDuplicate = false, relocatedDoc = null)
                    }

                    // STEP 4: Content-wise / text duplicate check
                    val textSig = cleanText.lowercase().take(600)
                    val isContentDup = cleanText.length >= 40 && items.any { other ->
                        other.uri != pending.uri && other.extractedText.isNotBlank() &&
                        other.extractedText.replace(Regex("""[^a-zA-Z0-9]"""), "").lowercase().take(600) == textSig
                    }

                    if (isContentDup) {
                        Log.i("SmartDoc", "Pre-backend check: ${pending.name} is a content duplicate. Automatically deleting from disk...")
                        performDeleteDocuments(context, listOf(pending))
                        val dupRes = Classifier.Result(
                            name = pending.name,
                            category = Classifier.FALLBACK,
                            specifics = "Content duplicate detected. Automatically removed from disk.",
                            status = "DUPLICATE_DELETED",
                            suggestedName = "N/A"
                        )
                        return@withContext ClassifierResultData(dupRes, extractedText, dimensions, docHash, isDuplicate = true, relocatedDoc = null)
                    }

                    // STEP 5: Only unique files with valid textual content proceed to Cloud AI Backend!
                    val classifierRes = if (token.isNotBlank()) {
                        val fileBytes = try {
                            openStream(context, pUri).use { it.readBytes() }
                        } catch (_: Exception) { ByteArray(0) }
                        val isMultimodalDoc = pending.name.endsWith(".pdf", ignoreCase = true) ||
                            pending.name.endsWith(".png", ignoreCase = true) ||
                            pending.name.endsWith(".jpg", ignoreCase = true) ||
                            pending.name.endsWith(".jpeg", ignoreCase = true) ||
                            pending.name.endsWith(".webp", ignoreCase = true)
                        val mimeType = when {
                            pending.name.endsWith(".pdf", ignoreCase = true) -> "application/pdf"
                            pending.name.endsWith(".png", ignoreCase = true) -> "image/png"
                            pending.name.endsWith(".jpg", ignoreCase = true) || pending.name.endsWith(".jpeg", ignoreCase = true) -> "image/jpeg"
                            pending.name.endsWith(".webp", ignoreCase = true) -> "image/webp"
                            pending.name.endsWith(".docx", ignoreCase = true) -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                            pending.name.endsWith(".xlsx", ignoreCase = true) -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                            pending.name.endsWith(".pptx", ignoreCase = true) -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                            pending.name.endsWith(".doc", ignoreCase = true) -> "application/msword"
                            pending.name.endsWith(".xls", ignoreCase = true) -> "application/vnd.ms-excel"
                            pending.name.endsWith(".ppt", ignoreCase = true) -> "application/vnd.ms-powerpoint"
                            pending.name.endsWith(".txt", ignoreCase = true) -> "text/plain"
                            else -> "application/octet-stream"
                        }
                        val fileDataB64 = if (isMultimodalDoc && fileBytes.isNotEmpty()) {
                            android.util.Base64.encodeToString(fileBytes, android.util.Base64.NO_WRAP)
                        } else {
                            ""
                        }

                        // Requirement: For each file processing should start with Gemini.
                        // Check Gemini 3 times with retry intervals; if it fails 3 times, check Groq 3 times with retry intervals.
                        val providersToTry = listOf("gemini", "groq")

                        var cloudRes: Classifier.Result? = null
                        var succeeded = false
                        var authRequired = false
                        val providerLogs = mutableMapOf<String, MutableList<String>>()
                        val providerErrors = mutableMapOf<String, String>()

                        for (prov in providersToTry) {
                            val provTitle = if (prov == "gemini") "Google Gemini 3.5 Flash Lite" else "Groq (openai/gpt-oss-20b)"
                            val logs = providerLogs.getOrPut(prov) { mutableListOf() }
                            val (canRequest, _) = RateLimiter.checkDailyLimit(context, prov)
                            if (!canRequest) {
                                val qDesc = "Daily quota exhausted (${RateLimiter.formatQuotaDisplay(context, prov)})"
                                logs.add("Quota check: $qDesc")
                                providerErrors[prov] = qDesc
                                Log.w("SmartDoc", "[$provTitle] Quota exhausted. Checking alternative provider...")
                                continue
                            }

                            var attempts = 0
                            val maxAttempts = 3
                            while (attempts < maxAttempts) {
                                attempts++
                                RateLimiter.waitForSlot()
                                RateLimiter.recordRequest(context, prov)
                                withContext(Dispatchers.Main) {
                                    remainingDailyQuota = RateLimiter.getRemainingDailyQuota(context, prov)
                                    quotaDisplayStr = RateLimiter.formatQuotaDisplay(context, prov)
                                }

                                val reqStartTime = System.currentTimeMillis()
                                val res = HostedClassifier.classifyDocument(
                                    pending.name,
                                    fileData = fileDataB64,
                                    mimeType = mimeType,
                                    text = extractedText,
                                    endpoint = backend,
                                    token = token,
                                    preferredProvider = prov
                                )
                                val elapsedMs = System.currentTimeMillis() - reqStartTime
                                RateLimiter.applyPostRequestDelay(prov, elapsedMs)
                                cloudRes = res

                                if (res.status == "OK" || res.status == "UNCATEGORIZABLE") {
                                    succeeded = true
                                    logs.add("Attempt $attempts: Success (Category: ${res.category})")
                                    break
                                }

                                val isQuota = res.status == "QUOTA_EXHAUSTED" || res.rawResponse.contains("429") || res.rawResponse.contains("quota")
                                val isAuthError = res.status == "UNAUTHORIZED" || res.rawResponse.contains("Unauthorized") || res.specifics.contains("401") || res.rawResponse.contains("TOKEN_EXPIRED") || res.rawResponse.contains("AUDIENCE_MISMATCH")

                                if (isAuthError) {
                                    authRequired = true
                                    logs.add("Attempt $attempts: Authentication failed (Google session expired)")
                                    providerErrors[prov] = "Authentication session expired (HTTP 401)"
                                    break
                                }

                                if (isQuota) {
                                    RateLimiter.markQuotaExhausted(context, prov)
                                    logs.add("Attempt $attempts: Quota exhausted (HTTP 429)")
                                    providerErrors[prov] = "Quota exhausted (HTTP 429)"
                                    break
                                }

                                val snippet = res.specifics.ifBlank { res.rawResponse.take(120) }
                                logs.add("Attempt $attempts: $snippet")
                                providerErrors[prov] = snippet

                                if (attempts < maxAttempts) {
                                    val retryDelay = attempts * 2000L // 2s, 4s time gaps
                                    Log.w("SmartDoc", "[$provTitle] Attempt $attempts of $maxAttempts failed for ${pending.name}: $snippet. Retrying in ${retryDelay}ms...")
                                    delay(retryDelay)
                                }
                            }

                            if (succeeded || authRequired) {
                                break
                            }

                            // Small delay between checking different AI services
                            delay(1500L)
                        }

                        if (succeeded) {
                            cloudRes!!
                        } else if (authRequired) {
                            withContext(Dispatchers.Main) {
                                showReauthDialog = true
                                isQueuePaused = true
                            }
                            cloudRes?.copy(
                                specifics = "Google session expired or unauthorized. Please re-authenticate.",
                                status = "AUTH_REQUIRED"
                            ) ?: Classifier.Result(
                                pending.name,
                                specifics = "Google session expired or unauthorized. Please re-authenticate.",
                                status = "AUTH_REQUIRED"
                            )
                        } else {
                            // Both Gemini (3 attempts) AND Groq (3 attempts) failed continuously
                            val geminiLogs = providerLogs["gemini"]?.joinToString("\n") ?: (providerErrors["gemini"] ?: "Not attempted or quota exhausted")
                            val groqLogs = providerLogs["groq"]?.joinToString("\n") ?: (providerErrors["groq"] ?: "Not attempted or quota exhausted")

                            val conclusion = "Both AI services (Gemini and Groq) were attempted 3 times each continuously with retry intervals, but failed continuously. Processing has stopped."

                            val fullReport = buildString {
                                appendLine("SmartDocManager Dual AI Failure Report")
                                appendLine("========================================")
                                appendLine("File: ${pending.name}")
                                appendLine("Conclusion: $conclusion")
                                appendLine()
                                appendLine("[Google Gemini 3.5 Flash Lite - 3 Attempts]:")
                                appendLine(geminiLogs)
                                appendLine()
                                appendLine("[Groq (openai/gpt-oss-20b) - 3 Attempts]:")
                                appendLine(groqLogs)
                                val lastRaw = cloudRes?.rawResponse ?: ""
                                if (lastRaw.isNotBlank()) {
                                    appendLine()
                                    appendLine("Last Server Diagnostic:")
                                    appendLine(lastRaw)
                                }
                            }

                            withContext(Dispatchers.Main) {
                                aiFailureFileName = pending.name
                                aiFailureProvider = "Google Gemini & Groq (3 attempts each)"
                                aiFailureConclusion = conclusion
                                aiFailureDetails = "Gemini:\n$geminiLogs\n\nGroq:\n$groqLogs"
                                aiFailureFullReport = fullReport
                                showAiProviderFailureDialog = true
                                isQueuePaused = true // STOP PROCEEDING!
                                activeProcessingFile = ""
                                activeProcessingPath = ""
                            }

                            cloudRes?.copy(
                                specifics = "$conclusion\n[Both Gemini & Groq attempted 3 times each - Stopped proceeding]",
                                status = "API_ERROR",
                                rawResponse = fullReport
                            ) ?: Classifier.Result(
                                pending.name,
                                specifics = "$conclusion\n[Both Gemini & Groq attempted 3 times each - Stopped proceeding]",
                                status = "API_ERROR",
                                promptSent = "",
                                rawResponse = fullReport
                            )
                        }
                    } else {
                        val authPayload = JSONObject()
                            .put("filename", pending.name)
                            .put("provider", selectedAiProvider)
                            .put("auth_token", "MISSING")
                            .toString(2)
                        val authResp = JSONObject()
                            .put("error", "Unauthorized")
                            .put("message", "Google Sign-In identity token is missing or session expired. Please sign in again.")
                            .toString(2)
                        Classifier.Result(
                            pending.name,
                            specifics = "Signed out / Authentication token missing",
                            status = "AUTH_REQUIRED",
                            promptSent = authPayload,
                            rawResponse = authResp
                        )
                    }
                    ClassifierResultData(classifierRes, extractedText, dimensions, docHash, isDuplicate = false, relocatedDoc = null)
                } catch (e: Exception) {
                    Log.e("SmartDoc", "Exception processing ${pending.name}: ${e.message}", e)
                    val exPayload = JSONObject()
                        .put("filename", pending.name)
                        .put("provider", selectedAiProvider)
                        .put("step", "Page extraction or local OCR")
                        .toString(2)
                    val exResp = JSONObject()
                        .put("error", "Processing exception")
                        .put("exception_message", e.message ?: "Unknown exception")
                        .put("exception_class", e.javaClass.simpleName)
                        .toString(2)
                    val errRes = Classifier.Result(
                        name = pending.name,
                        specifics = e.message ?: "Processing exception",
                        status = "PROCESSING_ERROR",
                        promptSent = exPayload,
                        rawResponse = exResp
                    )
                    ClassifierResultData(errRes, "", "", "", isDuplicate = false, relocatedDoc = null)
                }
            }

            val updated = if (stepData.result.status == "NO_TEXT" || stepData.result.status == "REJECTED_NON_TEXTUAL" || stepData.isDuplicate) {
                // Non-textual documents (< 5 chars) and duplicates are dropped from active display
                items.filter { it.uri != pending.uri }
            } else {
                items.map { item ->
                    if (item.uri == pending.uri) {
                        if (stepData.result.status == "OK" || stepData.result.status == "UNCATEGORIZABLE") {
                            val proposal = if (stepData.result.status == "UNCATEGORIZABLE") {
                                safeName(stepData.result.suggestedName.ifBlank { Classifier.generateCompliantProposedName("Other Document", "Document", null, item.name, stepData.extractedText) }, item.name)
                            } else {
                                safeName(stepData.result.suggestedName.ifBlank { Classifier.generateCompliantProposedName(stepData.result.category, null, null, item.name, stepData.extractedText) }, item.name)
                            }
                            item.copy(
                                status = "True",
                                category = stepData.result.category,
                                proposed = proposal,
                                promptSent = stepData.result.promptSent,
                                responseReceived = stepData.result.rawResponse.ifBlank { stepData.result.specifics },
                                extractedText = stepData.extractedText,
                                dimensions = stepData.dimensions,
                                digest = stepData.hash.ifBlank { item.digest },
                                metadata = stepData.result.metadata
                            )
                        } else {
                            val isQuota = stepData.result.status == "QUOTA_EXHAUSTED"
                            val isAuth = stepData.result.status == "AUTH_REQUIRED" || stepData.result.status == "UNAUTHORIZED"
                            val fallbackProposal = safeName(Classifier.generateCompliantProposedName("Other Document", "Document", null, item.name, stepData.extractedText), item.name)
                            item.copy(
                                status = if (isQuota || isAuth) "False" else "Error",
                                category = if (isQuota || isAuth) "Pending Analysis" else "Unclassified",
                                proposed = if (isQuota || isAuth) fallbackProposal else item.name,
                                promptSent = stepData.result.promptSent,
                                responseReceived = stepData.result.rawResponse.ifBlank { stepData.result.specifics },
                                extractedText = stepData.extractedText,
                                dimensions = stepData.dimensions,
                                digest = stepData.hash.ifBlank { item.digest },
                                metadata = stepData.result.metadata
                            )
                        }
                    } else {
                        item
                    }
                }
            }
            refresh(updated)
            if (isQueuePaused) {
                Log.i("SmartDoc", "Queue is paused. Halting processing worker immediately.")
                break
            }
            remainingDailyQuota = RateLimiter.getRemainingDailyQuota(context, selectedAiProvider)
            delay(150)
        }
    }

    MaterialTheme {
        // SCREEN 1: LOGIN GATE
        if (!signedIn && !isPickerMode) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("📄 SmartDocManager", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Intelligent Document Classification & Virtual Management\n(Indian Standards)",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(32.dp))

                Button(
                    onClick = { performGoogleSignIn() },
                    modifier = Modifier.fillMaxWidth(0.85f)
                ) {
                    Text("Sign in with Google")
                }

                if (notice.isNotBlank()) {
                    Spacer(Modifier.height(16.dp))
                    Text(notice, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                }

                Spacer(Modifier.height(24.dp))
                Text(
                    "Original documents on disk are protected and never modified.",
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
            }
            return@MaterialTheme
        }

        // SCREEN 2: STORAGE PERMISSION GATE
        if (!hasPermission) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("📁 Storage Access Permission Required", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "SmartDocManager automatically scans your device memory to discover and categorize documents (excluding internal Android and system directories).\n\nPlease grant storage access to begin automatic scanning.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(
                            onClick = {
                                requestStoragePermission(context) {
                                    val perms = if (Build.VERSION.SDK_INT >= 33) {
                                        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                    }
                                    permissionLauncher.launch(perms)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Grant All Files Storage Permission")
                        }
                    }
                }
            }
            return@MaterialTheme
        }

        // SCREEN 3: MAIN APP SCREEN

        if (showGeminiQuotaDialog) {
            AlertDialog(
                onDismissRequest = { /* user must select Yes or No */ },
                title = { Text("Gemini Quota Notice", fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "Gemini quota is completely utilized! It will be reset at $geminiResetHour hours on $geminiResetDate date. Do you want me to proceed with Groq?",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        showGeminiQuotaDialog = false
                        selectedAiProvider = "groq"
                        aiProviderPrefs.edit().putString("primary_provider", "groq").apply()
                        if (RateLimiter.isQuotaExhausted(context, "groq")) {
                            val (h, d) = RateLimiter.getGroqResetInfo()
                            groqResetHour = h
                            groqResetDate = d
                            showGroqQuotaDialog = true
                            isQueuePaused = true
                            remainingDailyQuota = 0
                            quotaDisplayStr = RateLimiter.formatQuotaDisplay(context, "groq")
                        } else {
                            RateLimiter.clearMinuteWindow()
                            remainingDailyQuota = RateLimiter.getRemainingDailyQuota(context, "groq")
                            quotaDisplayStr = RateLimiter.formatQuotaDisplay(context, "groq")
                            isQueuePaused = false
                        }
                    }) {
                        Text("Yes")
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = {
                        showGeminiQuotaDialog = false
                        isQueuePaused = true
                    }) {
                        Text("No")
                    }
                }
            )
        }

        if (showGroqQuotaDialog) {
            AlertDialog(
                onDismissRequest = {
                    showGroqQuotaDialog = false
                    selectedAiProvider = "gemini"
                    aiProviderPrefs.edit().putString("primary_provider", "gemini").apply()
                    remainingDailyQuota = RateLimiter.getRemainingDailyQuota(context, "gemini")
                    quotaDisplayStr = RateLimiter.formatQuotaDisplay(context, "gemini")
                    isQueuePaused = true
                },
                title = { Text("Groq Quota Notice", fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "Groq quota is completely utilized! It will be reset at $groqResetHour hours on $groqResetDate date.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        showGroqQuotaDialog = false
                        selectedAiProvider = "gemini"
                        aiProviderPrefs.edit().putString("primary_provider", "gemini").apply()
                        remainingDailyQuota = RateLimiter.getRemainingDailyQuota(context, "gemini")
                        quotaDisplayStr = RateLimiter.formatQuotaDisplay(context, "gemini")
                        isQueuePaused = true
                    }) {
                        Text("OK")
                    }
                }
            )
        }

        if (showQuotaRestoredDialog) {
            AlertDialog(
                onDismissRequest = { showQuotaRestoredDialog = false },
                title = { Text("Quota Restored", fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        quotaRestoredMessage,
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    Button(onClick = { showQuotaRestoredDialog = false }) {
                        Text("OK")
                    }
                }
            )
        }

        if (showReauthDialog) {
            AlertDialog(
                onDismissRequest = {
                    showReauthDialog = false
                    isQueuePaused = true
                },
                title = { Text("Sign-In Expired", fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "Your Google Sign-In session has expired or requires renewal. Please sign in again to continue document classification.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    Button(onClick = { performGoogleSignIn() }) {
                        Text("Sign in with Google")
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = {
                        showReauthDialog = false
                        isQueuePaused = true
                    }) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showAiProviderFailureDialog) {
            AlertDialog(
                onDismissRequest = {
                    showAiProviderFailureDialog = false
                    isQueuePaused = true
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("⚠️", fontSize = 20.sp)
                        Text("AI Service Failure", fontWeight = FontWeight.Bold)
                    }
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "File: $aiFailureFileName",
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Provider: $aiFailureProvider",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Both AI services (Gemini & Groq) were attempted 3 times each with retry intervals, but failed continuously. Queue processing has stopped.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "Valid Conclusion:",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                SelectionContainer {
                                    Text(
                                        text = aiFailureConclusion,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }

                        if (aiFailureDetails.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = aiFailureDetails,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp
                                        ),
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = ClipData.newPlainText("AI Error Report", aiFailureFullReport)
                            clipboard.setPrimaryClip(clip)
                            Toast.makeText(context, "Error and conclusion copied to clipboard", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("📋 Copy Error & Reason")
                    }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = {
                                showAiProviderFailureDialog = false
                                val reset = items.map {
                                    if (it.name == aiFailureFileName) it.copy(status = "False", category = "Pending Analysis") else it
                                }
                                refresh(reset)
                                isQueuePaused = false
                            }
                        ) {
                            Text("🔄 Retry File")
                        }
                        OutlinedButton(
                            onClick = {
                                showAiProviderFailureDialog = false
                                isQueuePaused = true
                            }
                        ) {
                            Text("Close")
                        }
                    }
                }
            )
        }

        val shown = remember(items, searchQuery, selectedFileType) {
            val seen = mutableSetOf<String>()
            items.filter { d ->
                if (d.status == "NO_TEXT" || d.status == "REJECTED_NON_TEXTUAL" || d.status == "Duplicate") return@filter false
                if (!seen.add(d.uri)) return@filter false

                // File type filter
                if (selectedFileType != "ALL") {
                    val matchesType = when (selectedFileType.uppercase()) {
                        "PDF" -> d.type.equals("PDF", ignoreCase = true) || d.name.endsWith(".pdf", ignoreCase = true)
                        "WORD" -> d.type.equals("Word", ignoreCase = true) || d.name.endsWith(".docx", ignoreCase = true) || d.name.endsWith(".doc", ignoreCase = true)
                        "EXCEL" -> d.type.equals("Excel", ignoreCase = true) || d.name.endsWith(".xlsx", ignoreCase = true) || d.name.endsWith(".xls", ignoreCase = true)
                        "POWERPOINT" -> d.type.equals("PowerPoint", ignoreCase = true) || d.name.endsWith(".pptx", ignoreCase = true) || d.name.endsWith(".ppt", ignoreCase = true)
                        "TEXT" -> d.type.equals("Text", ignoreCase = true) || d.name.endsWith(".txt", ignoreCase = true)
                        "IMAGE" -> d.type.equals("Image", ignoreCase = true) || d.name.lowercase().let { it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".png") || it.endsWith(".webp") }
                        else -> d.type.equals(selectedFileType, ignoreCase = true)
                    }
                    if (!matchesType) return@filter false
                }

                if (searchQuery.isBlank()) {
                    true
                } else {
                    // Search successfully processed files by name and metadata stored
                    DateSearchHelper.matchesSearch(d, searchQuery, "ANY")
                }
            }
        }

        val eligibleDocs = items.filter { it.status != "NO_TEXT" && it.status != "REJECTED_NON_TEXTUAL" && it.status != "Duplicate" }
        val totalEligibleCount = eligibleDocs.size
        val scannedCount = eligibleDocs.count { it.status == "True" || it.status == "OK" }

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Hidden Keepalive WebView for Cloudflare connection (hidden from end user)
            if (signedIn) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            visibility = View.GONE
                            layoutParams = ViewGroup.LayoutParams(0, 0)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            val cookieManager = CookieManager.getInstance()
                            cookieManager.setAcceptCookie(true)
                            cookieManager.setAcceptThirdPartyCookies(this, true)
                            val userEmail = authPrefs.getString("email", "") ?: ""
                            val backendUrl = backend.trimEnd('/')
                            if (token.isNotBlank()) {
                                try {
                                    cookieManager.setCookie(backendUrl, "auth_token=$token; Path=/; Secure; SameSite=None")
                                    if (userEmail.isNotBlank()) {
                                        cookieManager.setCookie(backendUrl, "user_email=$userEmail; Path=/; Secure; SameSite=None")
                                    }
                                    cookieManager.flush()
                                } catch (_: Exception) {}
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    view?.evaluateJavascript("(function() { return document.body ? document.body.innerText : ''; })();") { rawResult ->
                                        try {
                                            val cleanText = if (rawResult != null && rawResult.startsWith("\"") && rawResult.endsWith("\"")) {
                                                org.json.JSONTokener(rawResult).nextValue().toString()
                                            } else {
                                                rawResult ?: ""
                                            }
                                            if (cleanText.contains("\"status\"") || cleanText.startsWith("{")) {
                                                val json = JSONObject(cleanText)
                                                val status = json.optString("status")
                                                val isAuthenticated = json.optBoolean("authenticated", false)
                                                val userId = json.optString("user_id", "")
                                                if (status == "ok" && isAuthenticated) {
                                                    Log.i("SmartDocManager", "Cloudflare session verified for user $userEmail: user_id=$userId")
                                                } else {
                                                    Log.w("SmartDocManager", "Cloudflare health returned unauthenticated: status=$status, authenticated=$isAuthenticated")
                                                }
                                            }
                                        } catch (e: Exception) {
                                            Log.d("SmartDocManager", "Cloudflare health check parsed response: $rawResult (${e.message})")
                                        }
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    errorResponse: WebResourceResponse?
                                ) {
                                    super.onReceivedHttpError(view, request, errorResponse)
                                    val statusCode = errorResponse?.statusCode ?: -1
                                    Log.w("SmartDocManager", "Cloudflare WebView HTTP error: $statusCode for ${request?.url}")
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    super.onReceivedError(view, request, error)
                                    Log.w("SmartDocManager", "Cloudflare WebView connection error: ${error?.description} (code ${error?.errorCode}) for ${request?.url}")
                                }
                            }
                            val headers = if (token.isNotBlank()) mapOf("Authorization" to "Bearer $token") else emptyMap()
                            loadUrl("$backendUrl/health", headers)
                            hiddenWebView = this
                        }
                    },
                    modifier = Modifier.size(0.dp)
                )
            }

            // TOP BAR: App Title + [Total Scanned / Total Eligible] with Loading Icon + 3 Horizontal Lines Context Menu
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Title and [Total Scanned / Total Eligible] badge
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isPickerMode) "Select Document" else "SmartDoc",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    // 4(i). Loading icon + [Total Scanned / Total Eligible files]
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isActivelyProcessing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Text("✓", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = "[$scannedCount/$totalEligibleCount]",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    // Active AI Provider Pill
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selectedAiProvider == "gemini") MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.height(24.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val aiLabel = if (selectedAiProvider == "gemini") "✨ Gemini" else "⚡ Groq"
                            Text(
                                text = "$aiLabel $quotaDisplayStr",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (selectedAiProvider == "gemini") MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }

                // 4(ii). Context menu at top right corner with 3 horizontal lines (≡) to select option to Share selected files, Signout Button
                Box {
                    var menuExpanded by remember { mutableStateOf(false) }
                    IconButton(
                        onClick = { menuExpanded = !menuExpanded },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Text(
                            text = "☰",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        val selectedCount = selectedUris.size
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (selectedCount > 0) "Share selected files ($selectedCount)" else "Share selected files",
                                    fontWeight = if (selectedCount > 0) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            leadingIcon = { Text("📤") },
                            enabled = selectedCount in 1..20,
                            onClick = {
                                menuExpanded = false
                                val selectedDocs = items.filter { selectedUris.contains(it.uri) }
                                shareMultipleFiles(context, selectedDocs)
                            }
                        )

                        DropdownMenuItem(
                            text = { Text("Rescan Storage") },
                            leadingIcon = { Text("🔄") },
                            onClick = {
                                menuExpanded = false
                                startFullDeviceScan(retainExisting = true)
                            }
                        )

                        HorizontalDivider()

                        DropdownMenuItem(
                            text = { Text("Sign out", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Text("🚪") },
                            onClick = {
                                menuExpanded = false
                                authPrefs.edit().clear().apply()
                                token = ""
                                signedIn = false
                                isOfflineMode = false
                                try {
                                    CookieManager.getInstance().removeAllCookies(null)
                                    CookieManager.getInstance().flush()
                                } catch (_: Exception) {}
                                hiddenWebView = null
                            }
                        )
                    }
                }
            }

            // 4(iii). Search field to search processed successfully files by name and metadata stored
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    placeholder = {
                        Text(
                            "Search successfully processed files by name and metadata...",
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    leadingIcon = { Text("🔍", fontSize = 16.sp) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Text("✕", fontSize = 14.sp)
                            }
                        }
                    },
                    singleLine = true
                )
            }

            // Progress bar when actively processing
            if (isActivelyProcessing) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }

            // Multi-select info bar & File Type Filter
            if (eligibleDocs.isNotEmpty() || shown.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val allSelected = shown.isNotEmpty() && shown.all { selectedUris.contains(it.uri) }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable(enabled = shown.isNotEmpty()) {
                            selectedUris = if (allSelected) emptySet() else shown.map { it.uri }.toSet()
                        }
                    ) {
                        Checkbox(
                            checked = allSelected,
                            enabled = shown.isNotEmpty(),
                            onCheckedChange = { checkAll ->
                                selectedUris = if (checkAll) shown.map { it.uri }.toSet() else emptySet()
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (allSelected) "Deselect All (${shown.size})" else "Select All (${shown.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (shown.isNotEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                    }

                    if (selectedUris.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "(${selectedUris.size} selected)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    // File Type Filter Dropdown placed next to select all, aligned as right of screen
                    Box(contentAlignment = Alignment.CenterEnd) {
                        Surface(
                            onClick = { fileTypeMenuExpanded = true },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selectedFileType != "ALL") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            border = BorderStroke(
                                1.dp,
                                if (selectedFileType != "ALL") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (selectedFileType == "ALL") "Type: ALL" else "Type: $selectedFileType",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selectedFileType != "ALL") FontWeight.Bold else FontWeight.Medium,
                                    color = if (selectedFileType != "ALL") MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "▾",
                                    fontSize = 11.sp,
                                    color = if (selectedFileType != "ALL") MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = fileTypeMenuExpanded,
                            onDismissRequest = { fileTypeMenuExpanded = false }
                        ) {
                            fileTypeItems.forEach { (typeKey, typeLabel) ->
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = typeLabel,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = if (typeKey == selectedFileType) FontWeight.Bold else FontWeight.Normal,
                                                color = if (typeKey == selectedFileType) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                            )
                                            if (typeKey == selectedFileType) {
                                                Spacer(Modifier.width(8.dp))
                                                Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    },
                                    onClick = {
                                        selectedFileType = typeKey
                                        fileTypeMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(top = 2.dp))

            // 4(ix). Cleaner and attractive modern card UI
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 14.dp, top = 8.dp, end = 14.dp, bottom = 80.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (shown.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (isScanning) {
                                    CircularProgressIndicator(modifier = Modifier.size(36.dp))
                                    Text(
                                        "Scanning Device Storage...",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Searching device storage for documents. Unscanned files will be queued automatically.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                } else {
                                    Text("📄", fontSize = 40.sp)
                                    Text(
                                        if (searchQuery.isNotBlank() || selectedFileType != "ALL") "No Matching Documents Found" else "No Documents Discovered",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        when {
                                            searchQuery.isNotBlank() && selectedFileType != "ALL" -> "No $selectedFileType documents matched '$searchQuery'."
                                            selectedFileType != "ALL" -> "No documents found matching file type '$selectedFileType'."
                                            searchQuery.isNotBlank() -> "No processed documents matched '$searchQuery'."
                                            else -> "No documents found on device storage."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (searchQuery.isNotBlank()) {
                                            OutlinedButton(onClick = { searchQuery = "" }) {
                                                Text("Clear Search")
                                            }
                                        }
                                        if (selectedFileType != "ALL") {
                                            OutlinedButton(onClick = { selectedFileType = "ALL" }) {
                                                Text("Reset Filter")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                items(
                    items = shown,
                    key = { it.uri }
                ) { d ->
                    val isExpanded = expandedDocUri == d.uri

                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Row 1: Checkbox + Badges (Format & Domain Category) + Expand chevron
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Checkbox(
                                        checked = selectedUris.contains(d.uri),
                                        onCheckedChange = { isChecked ->
                                            selectedUris = if (isChecked) selectedUris + d.uri else selectedUris - d.uri
                                        },
                                        modifier = Modifier.size(22.dp)
                                    )

                                    val fmtBadgeBg = when (d.type) {
                                        "Word" -> Color(0xFF2B579A)
                                        "Excel" -> Color(0xFF217346)
                                        "PowerPoint" -> Color(0xFFD24726)
                                        "Text" -> Color(0xFF5C6BC0)
                                        "Image" -> Color(0xFF1976D2)
                                        else -> Color(0xFFD32F2F)
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = fmtBadgeBg
                                    ) {
                                        Text(
                                            text = d.type.uppercase(),
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                        )
                                    }

                                    val catColor = getCategoryColor(d.category)
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = catColor.copy(alpha = 0.15f),
                                        border = BorderStroke(1.dp, catColor.copy(alpha = 0.5f))
                                    ) {
                                        Text(
                                            text = d.category.ifBlank { "Unclassified" },
                                            color = catColor,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }

                                    if (d.name == activeProcessingFile) {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                CircularProgressIndicator(modifier = Modifier.size(10.dp), strokeWidth = 1.5.dp)
                                                Text(
                                                    "Processing",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                        }
                                    } else if (d.status == "Error") {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = MaterialTheme.colorScheme.errorContainer
                                        ) {
                                            Text(
                                                text = "⚠️ Error",
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        expandedDocUri = if (expandedDocUri == d.uri) null else d.uri
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Text(
                                        text = if (isExpanded) "▲" else "▼",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            // Row 2: File Name (Clickable link to open document)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = d.name,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        textDecoration = TextDecoration.Underline,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable {
                                        if (isPickerMode && activity != null) {
                                            returnSingleFile(activity, d)
                                        } else {
                                            openDocument(context, d)
                                        }
                                    }
                                )
                            }

                            // Row 3: In-Place Rename (4(vii). Renamed files will rename at their existing location only)
                            val effectiveProposed = d.proposed.ifBlank { d.name }
                            if (effectiveProposed != "N/A") {
                                var renameText by remember(d.uri, d.custom, d.proposed) {
                                    mutableStateOf(d.custom.ifBlank { d.proposed })
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "Proposed Name [dd,MMM,yy]:",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = renameText,
                                                onValueChange = { renameText = it },
                                                modifier = Modifier.weight(1f),
                                                singleLine = true,
                                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                                placeholder = { Text("Proposed name...") },
                                                colors = OutlinedTextFieldDefaults.colors(
                                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                                                )
                                            )
                                            Button(
                                                onClick = {
                                                    val targetName = renameText.trim()
                                                    if (targetName.isNotBlank() && targetName != d.name) {
                                                        val renamedDoc = renameDocumentInPlace(context, d, targetName)
                                                        val updatedList = items.map { if (it.uri == d.uri) renamedDoc else it }
                                                        refresh(updatedList)
                                                        Toast.makeText(context, "Renamed in-place to $targetName", Toast.LENGTH_SHORT).show()
                                                    }
                                                },
                                                enabled = renameText.trim().isNotBlank() && renameText.trim() != d.name,
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier.height(36.dp)
                                            ) {
                                                Text("Rename", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }

                            // Row 4: File Size and Date info
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val sizeFormatted = formatFileSize(d.size)
                                val dateFormatted = formatDateTime(d.modified)
                                Text(
                                    text = "Size: $sizeFormatted",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Date: $dateFormatted",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            // Row 5: Expandable payload & response inspector
                            if (isExpanded) {
                                ExpandedCardPayloadResponseView(d)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpandedCardPayloadResponseView(d: Doc) {
    val targetProvider = when {
        d.promptSent.contains("\"provider\": \"groq\"", ignoreCase = true) || d.promptSent.contains("Primary AI: GROQ", ignoreCase = true) -> "Groq (openai/gpt-oss-20b)"
        d.promptSent.contains("\"provider\": \"gemini\"", ignoreCase = true) || d.promptSent.contains("Primary AI: GEMINI", ignoreCase = true) -> "Google Gemini 3.5 Flash Lite"
        d.responseReceived.contains("Groq", ignoreCase = true) -> "Groq (openai/gpt-oss-20b)"
        d.responseReceived.contains("Gemini", ignoreCase = true) -> "Google Gemini 3.5 Flash Lite"
        else -> "AI Engine"
    }

    val formattedPayload = remember(d.promptSent) {
        val trimmed = d.promptSent.trim()
        if (trimmed.isBlank()) return@remember "No payload recorded."
        try {
            val sanitized = if (trimmed.contains("\"file_data\":")) {
                trimmed.replace(Regex("\"file_data\"\\s*:\\s*\"[^\"]+\""), "\"file_data\": \"<base64 document bytes omitted for display>\"")
            } else trimmed

            val pretty = if (sanitized.startsWith("{")) JSONObject(sanitized).toString(2)
            else if (sanitized.startsWith("[")) org.json.JSONArray(sanitized).toString(2)
            else sanitized

            if (pretty.length > 4000) {
                pretty.take(4000) + "\n\n... [truncated for display, ${pretty.length} total chars]"
            } else {
                pretty
            }
        } catch (_: Exception) {
            if (trimmed.length > 4000) trimmed.take(4000) + "\n\n... [truncated]" else trimmed
        }
    }

    val formattedResponse = remember(d.responseReceived) {
        val trimmed = d.responseReceived.trim()
        if (trimmed.isBlank()) return@remember "No response recorded."
        try {
            val pretty = if (trimmed.startsWith("{")) JSONObject(trimmed).toString(2)
            else if (trimmed.startsWith("[")) org.json.JSONArray(trimmed).toString(2)
            else trimmed

            if (pretty.length > 4000) {
                pretty.take(4000) + "\n\n... [truncated for display, ${pretty.length} total chars]"
            } else {
                pretty
            }
        } catch (_: Exception) {
            if (trimmed.length > 4000) trimmed.take(4000) + "\n\n... [truncated]" else trimmed
        }
    }

    val isErrorResponse = d.status == "Error" ||
        d.responseReceived.contains("\"error\"", ignoreCase = true) ||
        d.responseReceived.contains("HTTP 4", ignoreCase = true) ||
        d.responseReceived.contains("HTTP 5", ignoreCase = true) ||
        d.responseReceived.contains("Exception", ignoreCase = true)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        ),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Block 1: Payload Sent to Gemini/Groq
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "📤 Payload Sent to $targetProvider",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer {
                        Text(
                            text = formattedPayload.ifBlank { "No payload recorded." },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp)
                        )
                    }
                }
            }

            // Block 2: Response Received from Gemini/Groq
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (isErrorResponse) "📥 Response / Error from $targetProvider" else "📥 Response Received from $targetProvider",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isErrorResponse) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (isErrorResponse) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer {
                        Text(
                            text = formattedResponse.ifBlank { "No response recorded." },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            ),
                            color = if (isErrorResponse) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp)
                        )
                    }
                }
            }

            if (isErrorResponse) {
                val ctx = LocalContext.current
                Button(
                    onClick = {
                        val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val report = buildString {
                            appendLine("SmartDocManager AI Classification Error Report")
                            appendLine("==============================================")
                            appendLine("File: ${d.name}")
                            appendLine("Provider: $targetProvider")
                            appendLine("Status: ${d.status}")
                            if (d.responseReceived.isNotBlank()) {
                                appendLine()
                                appendLine("Error Details & Server Response:")
                                appendLine(d.responseReceived)
                            }
                        }
                        val clip = ClipData.newPlainText("AI Error Report", report)
                        clipboard.setPrimaryClip(clip)
                        Toast.makeText(ctx, "Error details and reason copied to clipboard", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("📋 Copy Error & Reason", color = MaterialTheme.colorScheme.onError)
                }
            }
        }
    }
}

private data class ClassifierResultData(
    val result: Classifier.Result,
    val extractedText: String,
    val dimensions: String,
    val hash: String,
    val isDuplicate: Boolean = false,
    val relocatedDoc: Doc? = null
)
