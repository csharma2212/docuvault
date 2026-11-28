package com.docuvault.app.data.extractor

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Multi-modal on-device text extractor:
 * - Images (jpg, jpeg, png): ML Kit Latin + Devanagari (Hindi) OCR v2 (printed & handwritten)
 * - PDFs: PDFBox Android (first 3 pages)
 * - Office OpenXML (docx, xlsx, pptx): ZIP/XML text extraction
 * - Plain/Structured text (txt, csv, json): Bounded 8KB head read
 */
object DocumentTextExtractor {

    @Volatile
    private var pdfBoxInitialized = false

    private val latinRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val devanagariRecognizer by lazy {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }

    suspend fun extractText(context: Context, file: File): String = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.canRead()) return@withContext ""
        val ext = file.extension.lowercase(Locale.ROOT)
        return@withContext when (ext) {
            "jpg", "jpeg", "png" -> extractFromImage(context, file)
            "pdf" -> extractFromPdf(context, file)
            "docx" -> extractFromZipXml(file, listOf("word/document.xml"))
            "xlsx" -> extractFromZipXml(file, listOf("xl/sharedStrings.xml"))
            "pptx" -> extractFromZipXml(file, listOf("ppt/slides/slide1.xml", "ppt/slides/slide2.xml"))
            "txt", "csv", "json" -> readHeadText(file)
            else -> ""
        }
    }

    private suspend fun extractFromImage(context: Context, file: File): String {
        return try {
            val image = InputImage.fromFilePath(context, Uri.fromFile(file))
            val latinText = runCatching { latinRecognizer.process(image).await().text }.getOrDefault("")
            val hindiText = runCatching { devanagariRecognizer.process(image).await().text }.getOrDefault("")

            val hasDevanagari = hindiText.any { it in '\u0900'..'\u097F' }
            when {
                latinText.isBlank() -> hindiText
                hasDevanagari -> "$latinText\n$hindiText"
                else -> latinText
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractFromPdf(context: Context, file: File): String {
        return try {
            if (!pdfBoxInitialized) {
                PDFBoxResourceLoader.init(context.applicationContext)
                pdfBoxInitialized = true
            }
            PDDocument.load(file).use { doc ->
                val stripper = PDFTextStripper().apply {
                    startPage = 1
                    endPage = minOf(3, doc.numberOfPages)
                }
                stripper.getText(doc).take(8192)
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractFromZipXml(file: File, entryNames: List<String>): String {
        return try {
            val sb = StringBuilder()
            ZipFile(file).use { zip ->
                for (name in entryNames) {
                    val entry = zip.getEntry(name) ?: continue
                    val xml = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                    val plain = xml.replace(Regex("<[^>]+>"), " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                    sb.append(plain).append(' ')
                    if (sb.length >= 8192) break
                }
            }
            sb.toString().take(8192)
        } catch (_: Exception) {
            ""
        }
    }

    private fun readHeadText(file: File): String {
        return try {
            file.bufferedReader().use { reader ->
                val buffer = CharArray(8192)
                val read = reader.read(buffer)
                if (read > 0) String(buffer, 0, read) else ""
            }
        } catch (_: Exception) {
            ""
        }
    }
}
