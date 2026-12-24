package com.docuvault.app.domain.taxonomy

import java.io.File
import java.util.Locale
import kotlin.math.abs

/**
 * Represents a logical document consisting of a primary (front) file and an optional
 * companion back-side file so both sides are kept together and counted as 1 document.
 */
data class DocumentSidePair(
    val primaryFile: File,
    val backFile: File? = null
) {
    val sideCount: Int
        get() = if (backFile != null) 2 else 1
}

/**
 * Pairs front and back face image files belonging to the same physical document
 * using explicit filename side markers, shared document identifiers, and
 * complementary front/back OCR signals.
 */
object DocumentSidePairer {

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png")
    private const val CLOSE_TIMESTAMP_WINDOW_MS = 10 * 60 * 1000L

    private enum class SideHint { FRONT, BACK }

    private data class FilenameSideKey(
        val stem: String,
        val side: SideHint
    )

    private val trailingSideRegex = Regex(
        """^(.*?)[_\-\s]*(front|back|side[_\-\s]?1|side[_\-\s]?2|page[_\-\s]?1|page[_\-\s]?2|pg[_\-\s]?1|pg[_\-\s]?2|p1|p2|s1|s2|f|b|1|2)$""",
        RegexOption.IGNORE_CASE
    )
    private val leadingSideRegex = Regex(
        """^(front|back|side[_\-\s]?1|side[_\-\s]?2|page[_\-\s]?1|page[_\-\s]?2)[_\-\s]+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val aadhaarNumberRegex = Regex("""\b\d{4}[\s-]?\d{4}[\s-]?\d{4}\b""")
    private val panRegex = Regex("""\b[A-Z]{5}\d{4}[A-Z]\b""")
    private val vehicleRegRegex = Regex("""\b[A-Z]{2}[\s-]?\d{1,2}[\s-]?[A-Z]{1,3}[\s-]?\d{4}\b""")
    private val genericIdRegex = Regex(
        """\b(?:dl|licen[cs]e|passport|epic|voter|policy|card|id)[\s:#.\-]*([A-Z0-9\-]{6,18})\b""",
        RegexOption.IGNORE_CASE
    )

    private val frontCues = listOf(
        "government of india", "dob", "date of birth", "year of birth", "yob",
        "male", "female", "income tax", "permanent account", "driving licence",
        "driving license", "passport", "election commission", "voter", "aadhaar",
        "aadhar", "आधार", "जन्म", "identity card"
    )

    private val backCues = listOf(
        "address", "पता", "s/o", "d/o", "w/o", "c/o", "pincode", "pin code",
        "uidai", "help@uidai", "www.uidai", "unique identification authority",
        "valid till", "validity", "class of vehicle", "cov", "emergency",
        "blood group", "signature", "issued by", "instructions", "helpline",
        "toll free", "1947", "terms and conditions"
    )

    fun isImageFile(file: File): Boolean =
        file.extension.lowercase(Locale.ROOT) in IMAGE_EXTENSIONS

    /**
     * Groups [files] into logical [DocumentSidePair] units.
     * Persisted links ([persistedBackByPrimary]), explicit filename markers, shared IDs,
     * and complementary OCR cues are evaluated in priority order.
     */
    fun pairFiles(
        files: List<File>,
        persistedBackByPrimary: Map<String, String> = emptyMap(),
        textProvider: (File) -> String? = { null }
    ): List<DocumentSidePair> {
        if (files.isEmpty()) return emptyList()

        val byPath = files.associateBy { it.absolutePath }
        val consumed = mutableSetOf<String>()
        val pairs = mutableListOf<DocumentSidePair>()

        // 1. Honor already-persisted primary -> back links first
        for (file in files) {
            if (file.absolutePath in consumed) continue
            val backPath = persistedBackByPrimary[file.absolutePath] ?: continue
            val backFile = byPath[backPath]
            if (backFile != null && backFile.absolutePath != file.absolutePath && backFile.absolutePath !in consumed) {
                consumed.add(file.absolutePath)
                consumed.add(backFile.absolutePath)
                pairs.add(DocumentSidePair(primaryFile = file, backFile = backFile))
            }
        }

        // 2. Pair remaining image files within the same directory
        val remainingImagesByDir = files
            .filter { it.absolutePath !in consumed && isImageFile(it) }
            .groupBy { it.parentFile?.absolutePath.orEmpty() }

        for ((_, dirImages) in remainingImagesByDir) {
            // 2a. Explicit filename front/back markers
            val sideKeys = dirImages.associateWith { parseFilenameSideKey(it) }
            for (i in dirImages.indices) {
                val a = dirImages[i]
                if (a.absolutePath in consumed) continue
                val keyA = sideKeys[a] ?: continue
                for (j in (i + 1) until dirImages.size) {
                    val b = dirImages[j]
                    if (b.absolutePath in consumed) continue
                    val keyB = sideKeys[b] ?: continue
                    if (keyA.stem == keyB.stem && keyA.side != keyB.side) {
                        val (front, back) = if (keyA.side == SideHint.FRONT) a to b else b to a
                        consumed.add(front.absolutePath)
                        consumed.add(back.absolutePath)
                        pairs.add(DocumentSidePair(primaryFile = front, backFile = back))
                        break
                    }
                }
            }

            // 2b. OCR-based pairing (shared strong IDs or complementary front/back cues)
            val unconsumedImages = dirImages.filter { it.absolutePath !in consumed }
            val texts = unconsumedImages.associateWith { textProvider(it)?.trim().orEmpty() }
            for (i in unconsumedImages.indices) {
                val a = unconsumedImages[i]
                if (a.absolutePath in consumed) continue
                val textA = texts[a].orEmpty()
                if (textA.isBlank()) continue

                for (j in (i + 1) until unconsumedImages.size) {
                    val b = unconsumedImages[j]
                    if (b.absolutePath in consumed) continue
                    val textB = texts[b].orEmpty()
                    if (textB.isBlank()) continue

                    if (shouldPairByOcr(a, textA, b, textB)) {
                        val (front, back) = orderFrontAndBack(a, textA, b, textB)
                        consumed.add(front.absolutePath)
                        consumed.add(back.absolutePath)
                        pairs.add(DocumentSidePair(primaryFile = front, backFile = back))
                        break
                    }
                }
            }
        }

        // 3. Preserve original order for all remaining single-sided files
        val pairByPrimary = pairs.associateBy { it.primaryFile.absolutePath }
        val result = mutableListOf<DocumentSidePair>()
        val emitted = mutableSetOf<String>()
        for (file in files) {
            if (file.absolutePath in emitted) continue
            val pair = pairByPrimary[file.absolutePath]
            if (pair != null) {
                result.add(pair)
                emitted.add(pair.primaryFile.absolutePath)
                pair.backFile?.let { emitted.add(it.absolutePath) }
            } else if (file.absolutePath !in consumed) {
                result.add(DocumentSidePair(primaryFile = file, backFile = null))
                emitted.add(file.absolutePath)
            }
        }
        return result
    }

    /**
     * Checks whether [primaryFile] (with [primaryText]) pairs with any candidate in [candidates]
     * using filename or OCR signals. Returns the companion file if found.
     */
    fun findCompanionBackFile(
        primaryFile: File,
        primaryText: String,
        candidates: List<File>,
        textProvider: (File) -> String?
    ): File? {
        if (!isImageFile(primaryFile)) return null
        val parentPath = primaryFile.parentFile?.absolutePath.orEmpty()
        val keyA = parseFilenameSideKey(primaryFile)

        for (candidate in candidates) {
            if (candidate.absolutePath == primaryFile.absolutePath) continue
            if (!isImageFile(candidate)) continue
            if (candidate.parentFile?.absolutePath.orEmpty() != parentPath) continue

            val keyB = parseFilenameSideKey(candidate)
            if (keyA != null && keyB != null && keyA.stem == keyB.stem && keyA.side != keyB.side) {
                return candidate
            }

            val candText = textProvider(candidate)?.trim().orEmpty()
            if (primaryText.isNotBlank() && candText.isNotBlank() &&
                shouldPairByOcr(primaryFile, primaryText, candidate, candText)
            ) {
                return candidate
            }
        }
        return null
    }

    internal fun shouldPairByOcr(
        fileA: File,
        textA: String,
        fileB: File,
        textB: String
    ): Boolean {
        val idsA = extractStrongIdentifiers(textA)
        val idsB = extractStrongIdentifiers(textB)
        if (idsA.isNotEmpty() && idsB.isNotEmpty() && idsA.intersect(idsB).isNotEmpty()) {
            return true
        }

        val closeInTime = abs(fileA.lastModified() - fileB.lastModified()) <= CLOSE_TIMESTAMP_WINDOW_MS
        if (!closeInTime) return false

        val anchorA = DocumentAnchorDetector.detectStrongAnchor(textA)
        val anchorB = DocumentAnchorDetector.detectStrongAnchor(textB)
        if (anchorA != null && anchorB != null) {
            return anchorA.category == anchorB.category && anchorA.docType == anchorB.docType
        }

        val frontScoreA = countCues(textA, frontCues)
        val backScoreA = countCues(textA, backCues)
        val frontScoreB = countCues(textB, frontCues)
        val backScoreB = countCues(textB, backCues)

        val aIsFrontBIsBack = (frontScoreA >= 2 || anchorA != null) && backScoreB >= 2 && frontScoreA >= backScoreA
        val bIsFrontAIsBack = (frontScoreB >= 2 || anchorB != null) && backScoreA >= 2 && frontScoreB >= backScoreB
        return aIsFrontBIsBack || bIsFrontAIsBack
    }

    internal fun orderFrontAndBack(
        fileA: File,
        textA: String,
        fileB: File,
        textB: String
    ): Pair<File, File> {
        val keyA = parseFilenameSideKey(fileA)
        val keyB = parseFilenameSideKey(fileB)
        if (keyA != null && keyB != null && keyA.side != keyB.side) {
            return if (keyA.side == SideHint.FRONT) fileA to fileB else fileB to fileA
        }

        val netFrontA = countCues(textA, frontCues) - countCues(textA, backCues)
        val netFrontB = countCues(textB, frontCues) - countCues(textB, backCues)
        if (netFrontA != netFrontB) {
            return if (netFrontA > netFrontB) fileA to fileB else fileB to fileA
        }

        val anchorA = DocumentAnchorDetector.detectStrongAnchor(textA)?.score ?: 0
        val anchorB = DocumentAnchorDetector.detectStrongAnchor(textB)?.score ?: 0
        if (anchorA != anchorB) {
            return if (anchorA > anchorB) fileA to fileB else fileB to fileA
        }

        return if (fileA.lastModified() <= fileB.lastModified()) fileA to fileB else fileB to fileA
    }

    private fun parseFilenameSideKey(file: File): FilenameSideKey? {
        val base = file.nameWithoutExtension.trim()
        if (base.isBlank()) return null

        trailingSideRegex.matchEntire(base)?.let { match ->
            val stem = match.groupValues[1].trim('_', '-', ' ').lowercase(Locale.ROOT)
            val token = match.groupValues[2].lowercase(Locale.ROOT)
            if (stem.isNotBlank()) {
                return FilenameSideKey(stem, classifySideToken(token))
            }
        }

        leadingSideRegex.matchEntire(base)?.let { match ->
            val token = match.groupValues[1].lowercase(Locale.ROOT)
            val stem = match.groupValues[2].trim('_', '-', ' ').lowercase(Locale.ROOT)
            if (stem.isNotBlank()) {
                return FilenameSideKey(stem, classifySideToken(token))
            }
        }

        return null
    }

    private fun classifySideToken(token: String): SideHint {
        val clean = token.replace(Regex("[_\\-\\s]"), "").lowercase(Locale.ROOT)
        return when (clean) {
            "front", "f", "side1", "s1", "page1", "pg1", "p1", "1" -> SideHint.FRONT
            else -> SideHint.BACK
        }
    }

    private fun extractStrongIdentifiers(text: String): Set<String> {
        val ids = mutableSetOf<String>()
        aadhaarNumberRegex.findAll(text).forEach { m ->
            val normalized = m.value.replace(Regex("[\\s-]"), "")
            if (normalized.length == 12) ids.add("AADHAAR:$normalized")
        }
        panRegex.findAll(text).forEach { m ->
            ids.add("PAN:${m.value.uppercase(Locale.ROOT)}")
        }
        vehicleRegRegex.findAll(text).forEach { m ->
            val normalized = m.value.replace(Regex("[\\s-]"), "").uppercase(Locale.ROOT)
            ids.add("VEH:$normalized")
        }
        genericIdRegex.findAll(text).forEach { m ->
            val value = m.groupValues[1].replace("-", "").uppercase(Locale.ROOT)
            if (value.count { it.isDigit() } >= 2) {
                ids.add("ID:$value")
            }
        }
        return ids
    }

    private fun countCues(text: String, cues: List<String>): Int {
        val lower = text.lowercase(Locale.ROOT)
        return cues.count { lower.contains(it) }
    }
}
