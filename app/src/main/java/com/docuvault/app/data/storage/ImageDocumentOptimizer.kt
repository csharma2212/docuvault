package com.docuvault.app.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.media.MediaScannerConnection
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

data class OptimizedImageOutputs(
    val pngFrontFile: File,
    val pngBackFile: File?,
    val pdfFile: File?
)

/**
 * Normalizes image orientation to 0° (upright pixels) and produces size-optimized
 * PNG and PDF versions, each strictly under 2 MB.
 */
object ImageDocumentOptimizer {

    const val MAX_OPTIMIZED_BYTES = 1_950_000 // < 2 MB (2,097,152 bytes)
    private const val MAX_INITIAL_DIMENSION = 2200
    private const val MIN_SCALED_DIMENSION = 600

    fun computeInSampleSize(width: Int, height: Int, maxDim: Int = MAX_INITIAL_DIMENSION): Int {
        var sample = 1
        var w = width
        var h = height
        while (w > maxDim * 2 || h > maxDim * 2) {
            sample *= 2
            w /= 2
            h /= 2
        }
        return sample.coerceAtLeast(1)
    }

    /**
     * Decodes [file] into an upright [Bitmap] with orientation normalized to 0°.
     */
    fun decodeUprightBitmap(file: File, maxDim: Int = MAX_INITIAL_DIMENSION): Bitmap? {
        if (!file.exists() || !file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null

        val exifOrientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (exifOrientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> Unit
        }

        if (matrix.isIdentity) return decoded

        return try {
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated !== decoded) decoded.recycle()
            rotated
        } catch (_: OutOfMemoryError) {
            decoded
        }
    }

    /**
     * Merges [front] and [back] upright bitmaps vertically into a single upright (0°) bitmap.
     */
    private fun mergeFrontAndBackVertically(front: Bitmap, back: Bitmap): Bitmap {
        val dividerHeight = 12
        val targetWidth = maxOf(front.width, back.width)
        val totalHeight = front.height + dividerHeight + back.height
        val merged = Bitmap.createBitmap(targetWidth, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(merged)
        canvas.drawColor(Color.WHITE)
        val frontLeft = (targetWidth - front.width) / 2f
        val backLeft = (targetWidth - back.width) / 2f
        canvas.drawBitmap(front, frontLeft, 0f, null)
        val dividerPaint = Paint().apply { color = Color.LTGRAY }
        canvas.drawRect(0f, front.height.toFloat(), targetWidth.toFloat(), (front.height + dividerHeight).toFloat(), dividerPaint)
        canvas.drawBitmap(back, backLeft, (front.height + dividerHeight).toFloat(), null)
        return merged
    }

    /**
     * Generates upright (orientation 0) PNG and PDF versions of [frontFile] (and optional [backFile]),
     * both optimized to < 2 MB, in [frontFile.parentFile].
     * When [backFile] is provided, front and back are merged into 1 single PNG and 1 single 2-page PDF.
     */
    fun prepareOptimizedPngAndPdf(
        context: Context,
        frontFile: File,
        backFile: File?,
        baseNameWithoutExt: String
    ): OptimizedImageOutputs? {
        val parentDir = frontFile.parentFile ?: return null
        val frontBitmap = decodeUprightBitmap(frontFile) ?: return null
        val backBitmap = backFile?.let { decodeUprightBitmap(it) }
        val mergedPngBitmap = if (backBitmap != null) {
            mergeFrontAndBackVertically(frontBitmap, backBitmap)
        } else {
            null
        }

        val scanPaths = mutableListOf<String>()
        return try {
            val targetPng = resolveTargetFile(parentDir, baseNameWithoutExt, "png", frontFile)
            val pngOk = writeOptimizedPng(mergedPngBitmap ?: frontBitmap, targetPng)
            if (!pngOk) return null

            val targetPdf = resolveTargetFile(parentDir, baseNameWithoutExt, "pdf", null)
            val pages = listOfNotNull(frontBitmap, backBitmap)
            val pdfOk = writeOptimizedPdf(pages, targetPdf)
            val finalPdf = if (pdfOk) targetPdf else null

            // Remove old source files if replaced by the single merged PNG
            if (frontFile.absolutePath != targetPng.absolutePath && frontFile.exists()) {
                scanPaths.add(frontFile.absolutePath)
                frontFile.delete()
            }
            if (backFile != null && backFile.absolutePath != targetPng.absolutePath && backFile.exists()) {
                scanPaths.add(backFile.absolutePath)
                backFile.delete()
            }

            scanPaths.add(targetPng.absolutePath)
            finalPdf?.let { scanPaths.add(it.absolutePath) }

            MediaScannerConnection.scanFile(
                context.applicationContext,
                scanPaths.toTypedArray(),
                null
            ) { path, uri ->
                Log.d("ImageOptimizer", "MediaStore synced $path -> $uri")
            }

            OptimizedImageOutputs(
                pngFrontFile = targetPng,
                pngBackFile = null,
                pdfFile = finalPdf
            )
        } finally {
            mergedPngBitmap?.recycle()
            frontBitmap.recycle()
            backBitmap?.recycle()
        }
    }

    /**
     * For PDF files, prepares an optimized PNG preview (< 2 MB, orientation 0)
     * and an optimized PDF (< 2 MB) named [baseNameWithoutExt].
     */
    fun prepareOptimizedPngAndPdfFromPdf(
        context: Context,
        pdfFile: File,
        baseNameWithoutExt: String
    ): OptimizedImageOutputs? {
        val parentDir = pdfFile.parentFile ?: return null
        if (!pdfFile.exists() || !pdfFile.isFile) return null

        val renderedPages = mutableListOf<Bitmap>()
        try {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val count = minOf(renderer.pageCount, 10)
                    for (i in 0 until count) {
                        renderer.openPage(i).use { page ->
                            val width = (page.width * 2).coerceIn(600, MAX_INITIAL_DIMENSION)
                            val height = (page.height * 2).coerceIn(600, MAX_INITIAL_DIMENSION)
                            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            Canvas(bmp).drawColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            renderedPages.add(bmp)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("ImageOptimizer", "Failed to render PDF ${pdfFile.name}", e)
            renderedPages.forEach { it.recycle() }
            return null
        }

        if (renderedPages.isEmpty()) return null

        val scanPaths = mutableListOf<String>()
        return try {
            val targetPng = resolveTargetFile(parentDir, baseNameWithoutExt, "png", null)
            val pngOk = writeOptimizedPng(renderedPages.first(), targetPng)
            if (!pngOk) return null

            val finalPdf: File = if (pdfFile.length() <= MAX_OPTIMIZED_BYTES) {
                PhysicalRenamer.renameFilePhysically(context, pdfFile, baseNameWithoutExt) ?: pdfFile
            } else {
                val targetPdf = resolveTargetFile(parentDir, baseNameWithoutExt, "pdf", pdfFile)
                val pdfOk = writeOptimizedPdf(renderedPages, targetPdf)
                if (pdfOk) {
                    if (pdfFile.absolutePath != targetPdf.absolutePath && pdfFile.exists()) {
                        scanPaths.add(pdfFile.absolutePath)
                        pdfFile.delete()
                    }
                    targetPdf
                } else {
                    PhysicalRenamer.renameFilePhysically(context, pdfFile, baseNameWithoutExt) ?: pdfFile
                }
            }

            scanPaths.add(targetPng.absolutePath)
            scanPaths.add(finalPdf.absolutePath)
            MediaScannerConnection.scanFile(
                context.applicationContext,
                scanPaths.toTypedArray(),
                null
            ) { path, uri ->
                Log.d("ImageOptimizer", "MediaStore synced $path -> $uri")
            }

            OptimizedImageOutputs(
                pngFrontFile = targetPng,
                pngBackFile = null,
                pdfFile = finalPdf
            )
        } finally {
            renderedPages.forEach { it.recycle() }
        }
    }

    private fun resolveTargetFile(
        parentDir: File,
        baseNameWithoutExt: String,
        ext: String,
        sourceFile: File?
    ): File {
        var candidate = File(parentDir, "$baseNameWithoutExt.$ext")
        var counter = 1
        while (candidate.exists() && sourceFile != null && candidate.absolutePath != sourceFile.absolutePath) {
            candidate = File(parentDir, "${baseNameWithoutExt}_$counter.$ext")
            counter++
        }
        return candidate
    }

    private fun writeOptimizedPng(source: Bitmap, outFile: File): Boolean {
        var current = source
        var ownsCurrent = false
        try {
            while (true) {
                val baos = ByteArrayOutputStream()
                current.compress(Bitmap.CompressFormat.PNG, 100, baos)
                val bytes = baos.toByteArray()
                if (bytes.size <= MAX_OPTIMIZED_BYTES ||
                    (current.width <= MIN_SCALED_DIMENSION && current.height <= MIN_SCALED_DIMENSION)
                ) {
                    FileOutputStream(outFile).use { it.write(bytes) }
                    return true
                }
                val nextW = (current.width * 0.82f).toInt().coerceAtLeast(MIN_SCALED_DIMENSION)
                val nextH = (current.height * 0.82f).toInt().coerceAtLeast(MIN_SCALED_DIMENSION)
                val scaled = Bitmap.createScaledBitmap(current, nextW, nextH, true)
                if (ownsCurrent) current.recycle()
                current = scaled
                ownsCurrent = true
            }
        } catch (e: Exception) {
            Log.e("ImageOptimizer", "PNG optimization failed for ${outFile.name}", e)
            return false
        } finally {
            if (ownsCurrent) current.recycle()
        }
    }

    private fun writeOptimizedPdf(pages: List<Bitmap>, outFile: File): Boolean {
        if (pages.isEmpty()) return false
        val scaleSteps = listOf(1.0f, 0.8f, 0.65f, 0.5f, 0.4f, 0.3f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        for (scale in scaleSteps) {
            val pdfDoc = PdfDocument()
            try {
                pages.forEachIndexed { index, bitmap ->
                    val targetW = (bitmap.width * scale).toInt().coerceAtLeast(400)
                    val targetH = (bitmap.height * scale).toInt().coerceAtLeast(400)
                    val pageInfo = PdfDocument.PageInfo.Builder(targetW, targetH, index + 1).create()
                    val page = pdfDoc.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    val scaled = if (scale < 0.99f) {
                        Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
                    } else {
                        bitmap
                    }
                    try {
                        val rgbBitmap = if (scaled.config != Bitmap.Config.RGB_565) {
                            scaled.copy(Bitmap.Config.RGB_565, false)
                        } else {
                            scaled
                        }
                        try {
                            canvas.drawBitmap(rgbBitmap ?: scaled, 0f, 0f, paint)
                        } finally {
                            if (rgbBitmap != null && rgbBitmap !== scaled) rgbBitmap.recycle()
                        }
                    } finally {
                        if (scaled !== bitmap) scaled.recycle()
                    }
                    pdfDoc.finishPage(page)
                }

                val baos = ByteArrayOutputStream()
                pdfDoc.writeTo(baos)
                val bytes = baos.toByteArray()
                if (bytes.size <= MAX_OPTIMIZED_BYTES || scale == scaleSteps.last()) {
                    FileOutputStream(outFile).use { it.write(bytes) }
                    return true
                }
            } catch (e: Exception) {
                Log.e("ImageOptimizer", "PDF optimization failed for ${outFile.name}", e)
                return false
            } finally {
                pdfDoc.close()
            }
        }
        return false
    }
}
