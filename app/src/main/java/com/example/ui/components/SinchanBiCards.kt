package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Preview
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.BiActionPreview
import com.example.core.BiActionTarget
import com.example.core.BiChatMessage
import com.example.core.BiConfidenceLevel
import com.example.core.BiEvidenceKind
import com.example.core.BiInsight
import com.example.core.BiInsightSeverity
import com.example.core.BiInsightStatus
import com.example.core.BiRecommendation
import com.example.core.formatInr
import com.example.core.formatQty
import com.example.core.istShortDate
import com.example.ui.theme.AccentOrange
import com.example.ui.theme.AccentOrangeContainer
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonError
import com.example.ui.theme.InterFamily
import com.example.ui.theme.PaleBlueContainer
import com.example.ui.theme.SuccessContainer
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TealBlueDark

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BiChatMessageCard(
    message: BiChatMessage,
    ttsEnabled: Boolean,
    onSpeak: (String, String) -> Unit,
    onAskFollowUp: (String) -> Unit,
    onNavigate: (BiActionTarget) -> Unit,
    onPreviewAction: (BiActionPreview) -> Unit,
    modifier: Modifier = Modifier
) {
    if (message.isUser) {
        Row(horizontalArrangement = Arrangement.End, modifier = modifier.fillMaxWidth()) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp),
                modifier = Modifier.padding(start = 40.dp)
            ) {
                Text(
                    text = message.text,
                    fontFamily = InterFamily,
                    fontSize = 14.sp,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
        return
    }

    var showBasis by rememberSaveable(message.id) { mutableStateOf(false) }

    SoftCard(
        shape = RoundedCornerShape(20.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier.fillMaxWidth().padding(end = 12.dp).testTag("bi_answer_${message.id}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    StatusPill(
                        text = message.language.label,
                        containerColor = PaleBlueContainer,
                        contentColor = TealBlueDark
                    )
                    message.dateRange?.let { range ->
                        StatusPill(
                            text = range.shortLabel,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (ttsEnabled && message.ttsSummary.isNotBlank()) {
                    IconButton(
                        onClick = { onSpeak(message.ttsSummary, message.language.ttsLocaleTag) },
                        modifier = Modifier.testTag("bi_speak_${message.id}")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "Read answer aloud",
                            tint = AccentOrange,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Text(
                text = message.text,
                fontFamily = InterFamily,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )

            message.blocks.forEach { block ->
                val (bg, fg) = when (block.kind) {
                    BiEvidenceKind.ACTUAL_FACT -> PaleBlueContainer.copy(alpha = 0.65f) to TealBlueDark
                    BiEvidenceKind.CALCULATED_METRIC -> SuccessContainer.copy(alpha = 0.7f) to SuccessGreen
                    BiEvidenceKind.ESTIMATED_TREND -> AccentOrangeContainer.copy(alpha = 0.85f) to AccentOrange
                    BiEvidenceKind.RECOMMENDATION -> AccentOrangeContainer to AccentOrange
                    BiEvidenceKind.UNAVAILABLE_DATA -> CrimsonContainer.copy(alpha = 0.65f) to CrimsonError
                }
                Surface(
                    color = bg,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = block.title,
                                fontFamily = InterFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = block.kind.label,
                                fontFamily = InterFamily,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = fg
                            )
                        }
                        Text(
                            text = block.body,
                            fontFamily = InterFamily,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (message.candidates.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    message.candidates.forEach { cand ->
                        OutlinedButton(
                            onClick = { onAskFollowUp(cand.resolvedQuery) },
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(cand.label, fontFamily = InterFamily, fontSize = 12.sp)
                        }
                    }
                }
            }

            message.actionPreview?.let { preview ->
                Button(
                    onClick = { onPreviewAction(preview) },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("bi_preview_action_${preview.id}")
                ) {
                    Icon(Icons.Default.Preview, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Preview & Confirm: ${preview.title}", fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            if (message.links.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    message.links.forEach { link ->
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(50.dp),
                            onClick = { onNavigate(link.target) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = link.label,
                                    fontFamily = InterFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = link.label,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (message.followUps.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    message.followUps.forEach { q ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(50.dp),
                            onClick = { onAskFollowUp(q) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = q,
                                fontFamily = InterFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)
                            )
                        }
                    }
                }
            }

            if (message.calculationBasis.isNotBlank() || message.references.isNotEmpty()) {
                Surface(
                    color = Color.Transparent,
                    onClick = { showBasis = !showBasis },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(vertical = 4.dp)
                    ) {
                        Text(
                            text = "Calculation basis & sources",
                            fontFamily = InterFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            imageVector = if (showBasis) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (showBasis) "Hide basis" else "Show basis",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                AnimatedVisibility(visible = showBasis) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (message.calculationBasis.isNotBlank()) {
                            Text(message.calculationBasis, fontFamily = InterFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (message.sourceFreshness.isNotBlank()) {
                            Text("Freshness: ${message.sourceFreshness}", fontFamily = InterFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (message.references.isNotEmpty()) {
                            Text("Records: ${message.references.joinToString(", ")}", fontFamily = InterFamily, fontSize = 10.sp, color = TealBlueDark)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BiInsightCard(
    insight: BiInsight,
    onReviewAndOpen: (BiInsight) -> Unit,
    onDismiss: (BiInsight) -> Unit,
    modifier: Modifier = Modifier
) {
    val (bg, tint, icon) = when (insight.severity) {
        BiInsightSeverity.CRITICAL -> Triple(CrimsonContainer.copy(alpha = 0.5f), CrimsonError, Icons.Default.ErrorOutline)
        BiInsightSeverity.WARNING -> Triple(AccentOrangeContainer.copy(alpha = 0.65f), AccentOrange, Icons.Default.WarningAmber)
        BiInsightSeverity.INFO -> Triple(PaleBlueContainer.copy(alpha = 0.65f), TealBlueDark, Icons.Default.Info)
    }
    val isActive = insight.status == BiInsightStatus.ACTIVE

    SoftCard(
        shape = RoundedCornerShape(20.dp),
        containerColor = if (isActive) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, if (isActive) tint.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth().testTag("bi_insight_${insight.category.name.lowercase()}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Surface(color = bg, shape = RoundedCornerShape(10.dp)) {
                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(6.dp).size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(insight.title, fontFamily = InterFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "${insight.severity.label} • ${istShortDate(insight.generatedAtMillis)}",
                            fontFamily = InterFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusPill(
                    text = insight.status.name,
                    containerColor = when (insight.status) {
                        BiInsightStatus.ACTIVE -> bg
                        BiInsightStatus.REVIEWED -> SuccessContainer
                        BiInsightStatus.DISMISSED -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = when (insight.status) {
                        BiInsightStatus.ACTIVE -> tint
                        BiInsightStatus.REVIEWED -> SuccessGreen
                        BiInsightStatus.DISMISSED -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Text(insight.summary, fontFamily = InterFamily, fontSize = 13.sp, lineHeight = 18.sp)
            Surface(
                color = PaleBlueContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Evidence: ${insight.supportingEvidence}",
                    fontFamily = InterFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = { onReviewAndOpen(insight) },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(insight.actionLabel, fontFamily = InterFamily, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (isActive) {
                    OutlinedButton(
                        onClick = { onDismiss(insight) },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("bi_dismiss_${insight.category.name.lowercase()}")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss insight", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Dismiss", fontFamily = InterFamily, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun BiRecommendationCard(
    rec: BiRecommendation,
    onOpenTarget: (BiActionTarget) -> Unit,
    onPreviewAction: (BiActionPreview) -> Unit,
    modifier: Modifier = Modifier
) {
    val (confBg, confFg) = when (rec.confidence) {
        BiConfidenceLevel.HIGH -> SuccessContainer to SuccessGreen
        BiConfidenceLevel.MEDIUM -> AccentOrangeContainer to AccentOrange
        BiConfidenceLevel.LOW -> CrimsonContainer to CrimsonError
    }

    SoftCard(
        shape = RoundedCornerShape(20.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, AccentOrange.copy(alpha = 0.2f)),
        modifier = modifier.fillMaxWidth().testTag("bi_rec_${rec.id}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "#${rec.priority} ${rec.title}",
                    fontFamily = InterFamily,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                StatusPill(text = rec.confidence.label.substringBefore(" "), containerColor = confBg, contentColor = confFg)
            }

            RecFieldRow("1. What is happening", rec.whatIsHappening)
            RecFieldRow("2. Why it happened", rec.whyItHappened)
            RecFieldRow("3. Supporting records", rec.supportingRecords.joinToString(" • ").ifBlank { "No records linked" })
            RecFieldRow("4. Consider doing (Suggestion only)", rec.suggestedAction)
            RecFieldRow("5. Risk if ignored", rec.riskIfIgnored)
            RecFieldRow("6. Confidence / data completeness", rec.confidence.label)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                val preview = rec.actionPreview
                if (preview != null) {
                    Button(
                        onClick = { onPreviewAction(preview) },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.Preview, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Preview Action", fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { onOpenTarget(rec.actionTarget) },
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(rec.actionLabel, fontFamily = InterFamily, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    Button(
                        onClick = { onOpenTarget(rec.actionTarget) },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text(rec.actionLabel, fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun RecFieldRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, fontFamily = InterFamily, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TealBlueDark)
        Text(value, fontFamily = InterFamily, fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun BiActionPreviewDialog(
    preview: BiActionPreview,
    isExecuting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isExecuting) onDismiss() },
        title = {
            Text(preview.title, fontFamily = InterFamily, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(preview.description, fontFamily = InterFamily, fontSize = 13.sp)
                Surface(
                    color = AccentOrangeContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = preview.impactSummary,
                        fontFamily = InterFamily,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                if (preview.poLines.isNotEmpty()) {
                    HorizontalDivider()
                    preview.poLines.take(6).forEach { line ->
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "${line.name} × ${formatQty(line.qty)}",
                                fontFamily = InterFamily,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (line.unitCost > 0.01) formatInr(line.qty * line.unitCost) else "Cost N/A",
                                fontFamily = InterFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Text(
                    "Nothing is changed until you tap Confirm.",
                    fontFamily = InterFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isExecuting,
                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 48.dp).testTag("bi_confirm_action_btn")
            ) {
                Text(if (isExecuting) "Saving…" else "Confirm", fontFamily = InterFamily, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isExecuting,
                modifier = Modifier.heightIn(min = 48.dp).testTag("bi_cancel_action_btn")
            ) {
                Text("Cancel", fontFamily = InterFamily)
            }
        }
    )
}
