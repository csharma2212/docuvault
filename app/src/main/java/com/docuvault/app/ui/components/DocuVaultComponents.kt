package com.docuvault.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docuvault.app.data.storage.ImageDocumentOptimizer
import com.docuvault.app.domain.model.DocumentCategory
import com.docuvault.app.domain.model.DocumentEntity
import com.docuvault.app.domain.model.DuplicateEntry
import com.docuvault.app.domain.model.ProcessingProgress
import com.docuvault.app.domain.search.DocumentFileTypeFilter
import com.docuvault.app.domain.search.DocumentSearchEngine
import com.docuvault.app.ui.theme.DocuVaultColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun MetricRow(
    totalFiles: Int,
    renamedFiles: Int,
    pendingFiles: Int,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MetricCard("Target Files", totalFiles.toString(), DocuVaultColors.Primary, Modifier.weight(1f))
        MetricCard("Renamed", renamedFiles.toString(), DocuVaultColors.AccentGreen, Modifier.weight(1f))
        MetricCard("Pending", pendingFiles.toString(), DocuVaultColors.AccentAmber, Modifier.weight(1f))
    }
}

@Composable
private fun MetricCard(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DocuVaultColors.Surface1),
        border = BorderStroke(1.dp, DocuVaultColors.Border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = valueColor)
            Spacer(modifier = Modifier.height(2.dp))
            Text(text = label, fontSize = 11.sp, color = DocuVaultColors.TextMuted)
        }
    }
}

@Composable
fun BatchProcessingBanner(
    progress: ProcessingProgress,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DocuVaultColors.Surface1),
        border = BorderStroke(1.dp, DocuVaultColors.Primary.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "⚡ Processing: ${progress.completedInBatch} of ${progress.totalInBatch} (${progress.pendingCount} pending)",
                    color = DocuVaultColors.Primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (progress.pendingCount > 0) "Est. ${progress.estimatedSecondsRemaining}s left" else "Finalizing...",
                    color = DocuVaultColors.AccentAmber,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = DocuVaultColors.Primary,
                trackColor = DocuVaultColors.Surface2
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = progress.currentFileName.takeLast(32),
                    color = DocuVaultColors.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "750ms Cooldown active",
                    color = DocuVaultColors.TextDim,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
fun DocumentCard(
    doc: DocumentEntity,
    onOpenFile: (DocumentEntity, String?) -> Unit,
    onUndo: (String) -> Unit,
    modifier: Modifier = Modifier,
    activeFileTypeFilter: DocumentFileTypeFilter = DocumentFileTypeFilter.ALL,
    onReview: (() -> Unit)? = null
) {
    val tagColor = when (doc.category) {
        DocumentCategory.MEDICAL -> DocuVaultColors.AccentRose
        DocumentCategory.IDENTITY -> DocuVaultColors.Primary
        DocumentCategory.FINANCE -> DocuVaultColors.AccentGreen
        DocumentCategory.DATA -> DocuVaultColors.AccentPurple
        else -> DocuVaultColors.AccentAmber
    }

    val isApiProcessed = doc.processingSource.equals("API", ignoreCase = true) ||
        doc.processingSource.equals("Gemini", ignoreCase = true)
    val sourceLabel = when {
        isApiProcessed -> "API"
        doc.isRenamed -> "LOCAL"
        else -> "PENDING"
    }
    val sourceColor = when {
        isApiProcessed -> DocuVaultColors.AccentPurple
        doc.isRenamed -> DocuVaultColors.AccentGreen
        else -> DocuVaultColors.AccentAmber
    }
    var showApiDialog by remember { mutableStateOf(false) }
    var showSideChooserDialog by remember { mutableStateOf(false) }
    var filesExpanded by remember { mutableStateOf(false) }

    val fileVersions = remember(doc.currentPath, doc.backPath, doc.pdfPath) {
        buildList {
            val primaryExt = doc.currentName.substringAfterLast('.', "").uppercase()
            val primaryLabel = if (doc.hasBackSide) "Front ($primaryExt)" else primaryExt.ifBlank { "File" }
            add(Triple(primaryLabel, doc.currentName, doc.currentPath))
            if (!doc.backPath.isNullOrBlank()) {
                val backExt = (doc.backName ?: "Back").substringAfterLast('.', "").uppercase()
                add(Triple("Back ($backExt)", doc.backName ?: "Back Side", doc.backPath))
            }
            if (!doc.pdfPath.isNullOrBlank()) {
                val compFile = java.io.File(doc.pdfPath)
                val compExt = compFile.extension.uppercase().ifBlank { "PDF" }
                add(Triple(compExt, compFile.name, doc.pdfPath))
            }
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable {
                if (onReview != null) {
                    onReview()
                } else if (doc.hasBackSide) {
                    showSideChooserDialog = true
                } else {
                    onOpenFile(doc, null)
                }
            },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = DocuVaultColors.Surface1),
        border = BorderStroke(1.dp, DocuVaultColors.Border)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(tagColor.copy(alpha = 0.15f))
                            .border(1.dp, tagColor.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = doc.subType.uppercase(),
                            color = tagColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(sourceColor.copy(alpha = 0.16f))
                            .border(1.dp, sourceColor.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = sourceLabel,
                            color = sourceColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (doc.hasBackSide) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(DocuVaultColors.Primary.copy(alpha = 0.16f))
                                .border(1.dp, DocuVaultColors.Primary.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "2 SIDES",
                                color = DocuVaultColors.Primary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Text(
                    text = if (doc.isRenamed) "Synced" else "Pending",
                    color = DocuVaultColors.TextMuted,
                    fontSize = 11.sp
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            val preferredPath = DocumentSearchEngine.resolveDisplayPathForFilter(doc, activeFileTypeFilter)
            val preferredName = File(preferredPath).name
            Text(
                text = preferredName,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            if (!doc.backName.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Back: ${doc.backName}",
                    color = DocuVaultColors.Primary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Original: ${doc.originalPath}",
                color = DocuVaultColors.TextDim,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(DocuVaultColors.Surface2)
                    .padding(10.dp)
            ) {
                Text(
                    text = doc.aiReason,
                    color = Color(0xFFCBD5E1),
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }

            if (fileVersions.size > 1) {
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(DocuVaultColors.Surface2)
                        .border(1.dp, DocuVaultColors.Border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { filesExpanded = !filesExpanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Files (${fileVersions.size}): ${fileVersions.joinToString(" + ") { it.first }}",
                            color = DocuVaultColors.Primary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (filesExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (filesExpanded) "Collapse files" else "Expand files",
                            tint = DocuVaultColors.Primary
                        )
                    }
                    if (filesExpanded) {
                        Spacer(modifier = Modifier.height(6.dp))
                        fileVersions.forEach { (label, fileName, path) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onOpenFile(doc, path) }
                                    .padding(vertical = 4.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "$label: $fileName",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Open",
                                    color = DocuVaultColors.AccentGreen,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (doc.isRenamed) {
                        "✓ Physically Renamed (MediaStore Synced)"
                    } else {
                        "⏳ Pending AI (Tap to open)"
                    },
                    color = if (doc.isRenamed) DocuVaultColors.AccentGreen else DocuVaultColors.AccentAmber,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onReview != null) {
                        OutlinedButton(
                            onClick = onReview,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, DocuVaultColors.Primary.copy(alpha = 0.6f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = DocuVaultColors.Primary)
                        ) {
                            Text(text = "Review", fontSize = 11.sp)
                        }
                        if (doc.isRenamed) {
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                    }
                    if (!doc.apiPrompt.isNullOrBlank() || !doc.apiResponse.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = { showApiDialog = true },
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, DocuVaultColors.AccentPurple.copy(alpha = 0.6f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = DocuVaultColors.AccentPurple)
                        ) {
                            Text(text = "Prompt & Reply", fontSize = 10.sp)
                        }
                        if (doc.isRenamed) {
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                    }
                    if (doc.isRenamed) {
                        OutlinedButton(
                            onClick = { onUndo(doc.id) },
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, DocuVaultColors.TextDim),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = DocuVaultColors.TextMuted)
                        ) {
                            Text(text = "Undo", fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }

    if (showApiDialog) {
        AlertDialog(
            onDismissRequest = { showApiDialog = false },
            containerColor = DocuVaultColors.Surface1,
            title = {
                Text(
                    text = "Gemini Prompt & Response",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "PROMPT SENT",
                            color = DocuVaultColors.AccentPurple,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(DocuVaultColors.Surface2)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = doc.apiPrompt ?: "(No prompt recorded)",
                                color = Color(0xFFE2E8F0),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Text(
                            text = "RESPONSE RECEIVED",
                            color = DocuVaultColors.AccentGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(DocuVaultColors.Surface2)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = doc.apiResponse ?: "(No response recorded)",
                                color = Color(0xFFE2E8F0),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showApiDialog = false }) {
                    Text("Close", color = DocuVaultColors.Primary)
                }
            }
        )
    }

    if (showSideChooserDialog && doc.hasBackSide) {
        AlertDialog(
            onDismissRequest = { showSideChooserDialog = false },
            containerColor = DocuVaultColors.Surface1,
            title = {
                Text(
                    text = "Open Document Side",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            showSideChooserDialog = false
                            onOpenFile(doc, doc.currentPath)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, DocuVaultColors.Primary.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = "Front: ${doc.currentName}",
                            color = Color.White,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            showSideChooserDialog = false
                            onOpenFile(doc, doc.backPath)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, DocuVaultColors.Primary.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = "Back: ${doc.backName ?: "Back Side"}",
                            color = Color.White,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSideChooserDialog = false }) {
                    Text("Cancel", color = DocuVaultColors.TextMuted)
                }
            }
        )
    }
}

@Composable
fun DuplicateCard(
    entry: DuplicateEntry,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = DocuVaultColors.Surface1),
        border = BorderStroke(1.dp, DocuVaultColors.Border)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "EXACT MATCH (SHA-256)",
                    color = DocuVaultColors.AccentAmber,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${(entry.sizeBytes / 1024).coerceAtLeast(1)} KB",
                    color = DocuVaultColors.TextMuted,
                    fontSize = 11.sp
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Duplicate: ${entry.duplicatePath}",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Matches primary: ${entry.primaryPath}",
                color = Color(0xFFCBD5E1),
                fontSize = 11.sp
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Hash: ${entry.sha256.take(12)}...",
                    color = DocuVaultColors.TextMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                OutlinedButton(
                    onClick = { onDelete(entry.id) },
                    border = BorderStroke(1.dp, DocuVaultColors.AccentRose),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DocuVaultColors.AccentRose)
                ) {
                    Text(text = "Delete Copy", fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
fun DocumentReviewDialog(
    documents: List<DocumentEntity>,
    currentIndex: Int,
    activeFileTypeFilter: DocumentFileTypeFilter = DocumentFileTypeFilter.ALL,
    onIndexChange: (Int) -> Unit,
    onOpenFile: (DocumentEntity, String?) -> Unit,
    onDismiss: () -> Unit
) {
    val doc = documents.getOrNull(currentIndex) ?: return
    val preferredPath = remember(doc, activeFileTypeFilter) {
        DocumentSearchEngine.resolveDisplayPathForFilter(doc, activeFileTypeFilter)
    }
    var previewBitmap by remember(preferredPath) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(preferredPath) {
        previewBitmap = withContext(Dispatchers.IO) {
            loadDocumentPreviewBitmap(File(preferredPath))
        }
    }

    val fileVersions = remember(doc.currentPath, doc.backPath, doc.pdfPath) {
        buildList {
            val primaryExt = doc.currentName.substringAfterLast('.', "").uppercase()
            val primaryLabel = if (doc.hasBackSide) "Front ($primaryExt)" else primaryExt.ifBlank { "File" }
            add(Triple(primaryLabel, doc.currentName, doc.currentPath))
            if (!doc.backPath.isNullOrBlank()) {
                val backExt = (doc.backName ?: "Back").substringAfterLast('.', "").uppercase()
                add(Triple("Back ($backExt)", doc.backName ?: "Back Side", doc.backPath))
            }
            if (!doc.pdfPath.isNullOrBlank()) {
                val compFile = File(doc.pdfPath)
                val compExt = compFile.extension.uppercase().ifBlank { "PDF" }
                add(Triple(compExt, compFile.name, doc.pdfPath))
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DocuVaultColors.Surface1,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Preview (${currentIndex + 1} of ${documents.size})",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = doc.category.displayName.uppercase(),
                    color = DocuVaultColors.Primary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val preferredFile = File(preferredPath)
                val sizeKb = (preferredFile.length() / 1024L).coerceAtLeast(1L)
                Text(
                    text = "${preferredFile.name} (${sizeKb} KB)",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                previewBitmap?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Preview of ${preferredFile.name}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                    )
                }
                Text(
                    text = doc.aiReason,
                    color = Color(0xFFCBD5E1),
                    fontSize = 11.sp
                )
                if (doc.contentSummary.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(DocuVaultColors.Surface2)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = doc.contentSummary,
                            color = Color(0xFFE2E8F0),
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
                fileVersions.forEach { (label, fileName, path) ->
                    OutlinedButton(
                        onClick = { onOpenFile(doc, path) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, DocuVaultColors.Primary.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = "Open $label: $fileName",
                            color = Color.White,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { if (currentIndex > 0) onIndexChange(currentIndex - 1) },
                    enabled = currentIndex > 0,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("◀", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onDismiss) {
                    Text("Close", color = DocuVaultColors.TextMuted, fontSize = 11.sp)
                }
                Button(
                    onClick = { if (currentIndex < documents.lastIndex) onIndexChange(currentIndex + 1) },
                    enabled = currentIndex < documents.lastIndex,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DocuVaultColors.Primary,
                        contentColor = Color(0xFF030712)
                    )
                ) {
                    Text("▶", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    )
}

private fun loadDocumentPreviewBitmap(file: File): Bitmap? {
    if (!file.exists() || !file.isFile) return null
    val ext = file.extension.lowercase()
    if (ext in setOf("jpg", "jpeg", "png")) {
        return ImageDocumentOptimizer.decodeUprightBitmap(file, maxDim = 1200)
    }
    if (ext == "pdf") {
        return runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return null
                    renderer.openPage(0).use { page ->
                        val width = (page.width * 2).coerceIn(400, 1200)
                        val height = (page.height * 2).coerceIn(400, 1600)
                        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        }.getOrNull()
    }
    return null
}
