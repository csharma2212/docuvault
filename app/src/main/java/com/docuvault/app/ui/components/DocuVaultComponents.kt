package com.docuvault.app.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docuvault.app.domain.model.DocumentCategory
import com.docuvault.app.domain.model.DocumentEntity
import com.docuvault.app.domain.model.DuplicateEntry
import com.docuvault.app.domain.model.ProcessingProgress
import com.docuvault.app.ui.theme.DocuVaultColors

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
        MetricCard("Pending AI", pendingFiles.toString(), DocuVaultColors.AccentAmber, Modifier.weight(1f))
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
    onOpenFile: (DocumentEntity) -> Unit,
    onUndo: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tagColor = when (doc.category) {
        DocumentCategory.MEDICAL -> DocuVaultColors.AccentRose
        DocumentCategory.IDENTITY -> DocuVaultColors.Primary
        DocumentCategory.FINANCE -> DocuVaultColors.AccentGreen
        DocumentCategory.DATA -> DocuVaultColors.AccentPurple
        else -> DocuVaultColors.AccentAmber
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onOpenFile(doc) },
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
                Text(
                    text = if (doc.isRenamed) "Synced" else "Pending",
                    color = DocuVaultColors.TextMuted,
                    fontSize = 11.sp
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = doc.currentName,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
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
                    fontSize = 11.sp
                )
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
