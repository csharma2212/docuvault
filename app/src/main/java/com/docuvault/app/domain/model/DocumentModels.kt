package com.docuvault.app.domain.model

/**
 * Seven core life domains plus structured data and fallback.
 */
enum class DocumentCategory(val displayName: String, val prefix: String) {
    IDENTITY("Identity", ""),
    MEDICAL("Medical", ""),
    FINANCE("Finance", "Finance"),
    BILLING("Billing", "Invoice"),
    CAREER("Career", "Career"),
    PROPERTY("Property", "Property"),
    TRAVEL("Travel", "Travel"),
    DATA("JSON / Data", "Config"),
    OTHER("Document", "Doc")
}

/**
 * Represents a tracked document on device storage.
 */
data class DocumentEntity(
    val id: String,
    val originalPath: String,
    val originalName: String,
    val currentPath: String,
    val currentName: String,
    val category: DocumentCategory,
    val subType: String,
    val aiReason: String,
    val contentSummary: String = "",
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val sha256: String? = null,
    val isRenamed: Boolean = false,
    val processingSource: String = "Local",
    val apiPrompt: String? = null,
    val apiResponse: String? = null,
    val backPath: String? = null,
    val backName: String? = null,
    val originalBackPath: String? = null,
    val originalBackName: String? = null,
    val pdfPath: String? = null
) {
    val hasBackSide: Boolean
        get() = !backPath.isNullOrBlank()

    val sideCount: Int
        get() = if (hasBackSide) 2 else 1
}

/**
 * Represents a detected exact binary duplicate via SHA-256.
 */
data class DuplicateEntry(
    val id: String,
    val duplicatePath: String,
    val duplicateName: String,
    val primaryPath: String,
    val primaryName: String,
    val sizeBytes: Long,
    val sha256: String
)

/**
 * Dynamic progress state for thermal-aware batch processing.
 */
data class ProcessingProgress(
    val totalInBatch: Int = 0,
    val completedInBatch: Int = 0,
    val currentFileName: String = "",
    val averageMsPerItem: Long = 1400L // 650ms inference + 750ms thermal cooldown
) {
    val pendingCount: Int
        get() = (totalInBatch - completedInBatch).coerceAtLeast(0)

    val progressFraction: Float
        get() = if (totalInBatch > 0) completedInBatch.toFloat() / totalInBatch else 0f

    val estimatedSecondsRemaining: Long
        get() = (pendingCount * averageMsPerItem) / 1000L
}

/**
 * Top-level UI state for the DocuVault dashboard.
 */
sealed interface DashboardUiState {
    data class Idle(
        val totalFiles: Int,
        val renamedFiles: Int,
        val pendingAiFiles: Int,
        val documents: List<DocumentEntity>,
        val pendingDocuments: List<DocumentEntity> = emptyList()
    ) : DashboardUiState

    data class ProcessingBatch(
        val progress: ProcessingProgress,
        val documents: List<DocumentEntity>,
        val pendingDocuments: List<DocumentEntity> = emptyList()
    ) : DashboardUiState

    data class Error(val message: String) : DashboardUiState
}
