package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.BusinessAlert
import com.example.core.BusinessAlertSeverity
import com.example.core.DailyActionTask
import com.example.core.DashboardActionTarget
import com.example.core.DashboardDateRange
import com.example.core.DashboardPreferences
import com.example.core.DashboardQuickActionId
import com.example.core.DashboardSectionId
import com.example.core.SinchanDashboardAnswer
import com.example.core.SinchanQuestionId
import com.example.ui.theme.AccentOrange
import com.example.ui.theme.AccentOrangeContainer
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonError
import com.example.ui.theme.InterFamily
import com.example.ui.theme.PaleBlueContainer
import com.example.ui.theme.SuccessContainer
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TealBlueDark

/**
 * Section E: Daily Action Center — prioritized tasks linked directly to existing screens.
 */
@Composable
fun DailyActionCenterCard(
    tasks: List<DailyActionTask>,
    onAction: (DashboardActionTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    SoftCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth().testTag("dashboard_action_center_card")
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Checklist, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Daily Action Center", fontFamily = InterFamily, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                StatusPill(
                    text = if (tasks.isEmpty()) "All done" else "${tasks.size} pending",
                    containerColor = if (tasks.isEmpty()) SuccessContainer else AccentOrangeContainer,
                    contentColor = if (tasks.isEmpty()) SuccessGreen else AccentOrange
                )
            }

            if (tasks.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 6.dp)
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "No urgent daily actions detected from current local records.",
                        fontFamily = InterFamily,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                tasks.forEachIndexed { idx, task ->
                    Surface(
                        color = if (task.isUrgent) CrimsonContainer.copy(alpha = 0.42f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(14.dp),
                        onClick = { onAction(task.target) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("action_task_${task.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${idx + 1}. ${task.title}",
                                    fontFamily = InterFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = task.subtitle,
                                    fontFamily = InterFamily,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusPill(
                                    text = task.badgeText,
                                    containerColor = if (task.isUrgent) CrimsonError else MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = if (task.isUrgent) Color.White else MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "Open ${task.title}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Section F: Business Alerts — notification-style cards explaining WHY each alert appeared.
 */
@Composable
fun BusinessAlertsCard(
    alerts: List<BusinessAlert>,
    onAction: (DashboardActionTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    SoftCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth().testTag("dashboard_alerts_card")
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Business Alerts", fontFamily = InterFamily, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    text = "${alerts.size} active",
                    fontFamily = InterFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (alerts.isEmpty()) {
                Text(
                    "No unusual swings, expense spikes, stock risks, expiry issues, or sync failures detected.",
                    fontFamily = InterFamily,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            } else {
                alerts.forEach { alert ->
                    val (bg, tint, icon) = when (alert.severity) {
                        BusinessAlertSeverity.CRITICAL -> Triple(CrimsonContainer.copy(alpha = 0.65f), CrimsonError, Icons.Default.ErrorOutline)
                        BusinessAlertSeverity.WARNING -> Triple(AccentOrangeContainer.copy(alpha = 0.8f), AccentOrange, Icons.Default.WarningAmber)
                        BusinessAlertSeverity.INFO -> Triple(PaleBlueContainer.copy(alpha = 0.8f), TealBlueDark, Icons.Default.Info)
                    }
                    Surface(
                        color = bg,
                        shape = RoundedCornerShape(14.dp),
                        onClick = { onAction(alert.target) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("biz_alert_${alert.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp).padding(top = 1.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = alert.title,
                                        fontFamily = InterFamily,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = alert.metricText,
                                        fontFamily = InterFamily,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = tint
                                    )
                                }
                                Text(
                                    text = alert.whyAppeared,
                                    fontFamily = InterFamily,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Sinchan Dashboard Integration — compact inline rule-based Q&A chips with explicit data basis
 * and voice button opening the existing Sinchan voice dialog.
 */
@Composable
fun SinchanDashboardCard(
    answers: Map<SinchanQuestionId, SinchanDashboardAnswer>,
    onOpenVoiceSinchan: () -> Unit,
    onOpenSinchanBi: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedQuestion by rememberSaveable { mutableStateOf(SinchanQuestionId.PERFORMANCE) }
    val activeAnswer = answers[selectedQuestion]

    SoftCard(
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, AccentOrange.copy(alpha = 0.25f)),
        modifier = modifier.fillMaxWidth().testTag("dashboard_sinchan_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ask Sinchan", fontFamily = InterFamily, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Local data • Rule-based (no external AI)",
                        fontFamily = InterFamily,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        onClick = onOpenSinchanBi,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("dashboard_sinchan_bi_btn")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                "Full BI",
                                fontFamily = InterFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Surface(
                        color = AccentOrange,
                        shape = CircleShape,
                        onClick = onOpenVoiceSinchan,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("dashboard_sinchan_voice_btn")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = "Open Sinchan Voice", tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Voice", fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        }
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SinchanQuestionId.entries, key = { it.name }) { q ->
                    val isSelected = q == selectedQuestion
                    Surface(
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(50.dp),
                        border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                        onClick = { selectedQuestion = q },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("sinchan_chip_${q.name.lowercase()}")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(
                                text = q.shortLabel,
                                fontFamily = InterFamily,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (activeAnswer != null) {
                AnimatedContent(targetState = activeAnswer, label = "sinchan_answer") { ans ->
                    Surface(
                        color = PaleBlueContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("sinchan_answer_box")
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Text(
                                text = ans.questionText,
                                fontFamily = InterFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = TealBlueDark
                            )
                            Text(
                                text = ans.answerText,
                                fontFamily = InterFamily,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = ans.basisText,
                                fontFamily = InterFamily,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Customization Bottom Sheet: reorder sections, toggle optional sections, select quick actions,
 * pick preferred date range, and restore defaults.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CustomizeDashboardSheet(
    preferences: DashboardPreferences,
    onDismiss: () -> Unit,
    onSelectDateRange: (DashboardDateRange) -> Unit,
    onToggleSection: (DashboardSectionId) -> Unit,
    onMoveSection: (DashboardSectionId, Int) -> Unit,
    onToggleQuickAction: (DashboardQuickActionId) -> Unit,
    onRestoreDefaults: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Text("Customize Dashboard", fontFamily = InterFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Saved locally on this device", fontFamily = InterFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(
                    onClick = onRestoreDefaults,
                    shape = RoundedCornerShape(50.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("customize_restore_defaults")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset", fontFamily = InterFamily, fontSize = 12.sp)
                }
            }

            // Preferred Date Range
            Text("Preferred Date Range", fontFamily = InterFamily, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                DashboardDateRange.entries.forEach { range ->
                    val selected = preferences.preferredDateRange == range
                    Surface(
                        color = if (selected) AccentOrange else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(50.dp),
                        onClick = { onSelectDateRange(range) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                            Text(
                                range.shortLabel,
                                fontFamily = InterFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Quick Actions selector
            Text("Quick Action Shortcuts", fontFamily = InterFamily, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DashboardQuickActionId.entries.forEach { action ->
                    val enabled = action in preferences.selectedQuickActions
                    Surface(
                        color = if (enabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(50.dp),
                        border = if (enabled) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                        onClick = { onToggleQuickAction(action) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(
                                action.label,
                                fontFamily = InterFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Reorder & show/hide sections
            Text("Sections Order & Visibility", fontFamily = InterFamily, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            val ordered = preferences.normalized().sectionOrder
            ordered.forEachIndexed { idx, section ->
                val isVisible = !section.isOptional || section !in preferences.hiddenSections
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(section.title, fontFamily = InterFamily, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (section.isOptional) section.description else "${section.description} (required)",
                                fontFamily = InterFamily,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onMoveSection(section, -1) },
                            enabled = idx > 0
                        ) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = "Move ${section.title} up", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { onMoveSection(section, 1) },
                            enabled = idx < ordered.lastIndex
                        ) {
                            Icon(Icons.Default.ArrowDownward, contentDescription = "Move ${section.title} down", modifier = Modifier.size(18.dp))
                        }
                        Switch(
                            checked = isVisible,
                            enabled = section.isOptional,
                            onCheckedChange = { onToggleSection(section) },
                            modifier = Modifier.testTag("toggle_section_${section.name.lowercase()}")
                        )
                    }
                }
            }

            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = Color.White),
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Done", fontFamily = InterFamily, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun DashboardStatusBanner(
    message: String,
    isError: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (isError) CrimsonContainer else PaleBlueContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Icon(
                imageVector = if (isError) Icons.Default.ErrorOutline else Icons.Default.Info,
                contentDescription = null,
                tint = if (isError) CrimsonError else TealBlueDark,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = message,
                fontFamily = InterFamily,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun DashboardLoadingPlaceholder(modifier: Modifier = Modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier.fillMaxWidth()) {
        repeat(3) { idx ->
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (idx == 0) 150.dp else 110.dp)
            ) {
                Box(modifier = Modifier.clip(RoundedCornerShape(24.dp)).padding(16.dp)) {
                    Text(
                        text = if (idx == 0) "Loading today's business summary…" else "Calculating metrics…",
                        fontFamily = InterFamily,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
