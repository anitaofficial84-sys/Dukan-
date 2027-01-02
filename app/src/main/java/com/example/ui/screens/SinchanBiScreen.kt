package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.BiActionPreview
import com.example.core.BiActionTarget
import com.example.core.BiDateRange
import com.example.core.BiInsight
import com.example.core.BiInsightStatus
import com.example.core.SinchanBiUiState
import com.example.core.SinchanMicState
import com.example.core.SinchanSpeechController
import com.example.core.SinchanTtsController
import com.example.ui.components.BiActionPreviewDialog
import com.example.ui.components.BiChatMessageCard
import com.example.ui.components.BiInsightCard
import com.example.ui.components.BiRecommendationCard
import com.example.ui.components.DashboardStatusBanner
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.StatusPill
import com.example.ui.theme.AccentOrange
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonError
import com.example.ui.theme.InterFamily
import com.example.ui.theme.PaleBlueContainer
import com.example.ui.theme.TealBlueDark
import kotlinx.coroutines.launch

@Composable
fun SinchanBiScreen(
    state: SinchanBiUiState,
    onAskQuery: (String) -> Unit,
    onSelectDateRange: (BiDateRange) -> Unit,
    onToggleTts: (Boolean) -> Unit,
    onClearChat: () -> Unit,
    onDismissInsight: (String) -> Unit,
    onReviewInsight: (String) -> Unit,
    onNavigateTarget: (BiActionTarget) -> Unit,
    onExecuteConfirmedAction: suspend (BiActionPreview) -> Result<String>,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var inputText by rememberSaveable { mutableStateOf("") }
    var showHistoryInsights by rememberSaveable { mutableStateOf(false) }
    var voiceFeedbackBanner by remember { mutableStateOf<String?>(null) }
    var pendingPreview by remember { mutableStateOf<BiActionPreview?>(null) }
    var isExecutingAction by remember { mutableStateOf(false) }

    val ttsController = remember(context) { SinchanTtsController(context.applicationContext) }
    val ttsSpeaking by ttsController.isSpeaking.collectAsStateWithLifecycle()
    val ttsStatus by ttsController.statusMessage.collectAsStateWithLifecycle()

    val speechController = remember(context) {
        SinchanSpeechController(
            context = context.applicationContext,
            onFinalTranscript = { transcript ->
                val clean = transcript.trim()
                if (clean.isNotBlank()) {
                    inputText = ""
                    voiceFeedbackBanner = null
                    onAskQuery(clean)
                }
            },
            onPartialTranscript = { partial ->
                if (partial.isNotBlank()) inputText = partial
            },
            onStatusOrError = { msg, isErr ->
                if (isErr) {
                    voiceFeedbackBanner = msg
                }
            }
        )
    }
    val micState by speechController.state.collectAsStateWithLifecycle()

    DisposableEffect(speechController, ttsController) {
        onDispose {
            speechController.destroy()
            ttsController.shutdown()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voiceFeedbackBanner = null
            speechController.startListening(localeCode = "hi-IN", handsFree = false)
        } else {
            voiceFeedbackBanner = "Microphone permission denied. Type your business question below."
        }
    }

    val submitQuery: (String) -> Unit = { q ->
        val clean = q.trim()
        if (clean.isNotBlank()) {
            selectedTab = 0
            onAskQuery(clean)
            inputText = ""
        }
    }

    // Auto-speak only the latest Sinchan answer when the optional TTS toggle is enabled.
    var lastSpokenMsgId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.chatMessages.lastOrNull()?.id, state.ttsEnabled) {
        val last = state.chatMessages.lastOrNull()
        if (state.ttsEnabled && last != null && !last.isUser && last.id != lastSpokenMsgId && last.ttsSummary.isNotBlank()) {
            lastSpokenMsgId = last.id
            ttsController.speak(last.ttsSummary, last.language.ttsLocaleTag)
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(state.chatMessages.size) {
        if (state.chatMessages.isNotEmpty() && selectedTab == 0) {
            listState.animateScrollToItem(state.chatMessages.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Top Header
        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("bi_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Sinchan BI",
                            fontFamily = InterFamily,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = state.freshnessLabel,
                            fontFamily = InterFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = {
                            if (ttsSpeaking) {
                                ttsController.stop()
                            } else {
                                onToggleTts(!state.ttsEnabled)
                            }
                        },
                        modifier = Modifier.testTag("bi_tts_toggle")
                    ) {
                        Icon(
                            imageVector = if (state.ttsEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = if (state.ttsEnabled) "Disable spoken summaries" else "Enable spoken summaries",
                            tint = if (state.ttsEnabled) AccentOrange else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (selectedTab == 0 && state.chatMessages.isNotEmpty()) {
                        IconButton(onClick = onClearChat, modifier = Modifier.testTag("bi_clear_chat_btn")) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = "Clear conversation")
                        }
                    }
                }

                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = AccentOrange
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("bi_tab_ask"),
                        text = { Text("Ask", fontFamily = InterFamily, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("bi_tab_insights"),
                        text = {
                            Text(
                                if (state.activeInsightCount > 0) "Insights (${state.activeInsightCount})" else "Insights",
                                fontFamily = InterFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("bi_tab_recs"),
                        text = {
                            val cnt = state.report.recommendations.size
                            Text(
                                if (cnt > 0) "Tips ($cnt)" else "Tips",
                                fontFamily = InterFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    )
                }
            }
        }

        // Centered responsive container for phone & tablet
        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize()
            ) {
                if (state.errorMessage != null) {
                    DashboardStatusBanner(
                        message = "Some records could not refresh: ${state.errorMessage}. Answers use local cached data.",
                        isError = true,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                } else if (state.isOffline) {
                    DashboardStatusBanner(
                        message = "Offline mode • Sinchan BI runs 100% locally on your saved records.",
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
                if (voiceFeedbackBanner != null || (state.ttsEnabled && ttsStatus != null)) {
                    Surface(
                        color = CrimsonContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = voiceFeedbackBanner ?: ttsStatus.orEmpty(),
                            fontFamily = InterFamily,
                            fontSize = 11.sp,
                            color = CrimsonError,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                when (selectedTab) {
                    0 -> {
                        // Date range chips
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(BiDateRange.entries, key = { it.name }) { range ->
                                FilterChip(
                                    selected = state.selectedDateRange == range,
                                    onClick = { onSelectDateRange(range) },
                                    label = { Text(range.shortLabel, fontFamily = InterFamily, fontSize = 12.sp) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }

                        // Chat stream
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        ) {
                            if (state.chatMessages.isEmpty()) {
                                item(key = "welcome_card") {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(22.dp),
                                        border = BorderStroke(1.dp, AccentOrange.copy(alpha = 0.25f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.padding(16.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.Lightbulb, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(20.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    "Ask Sinchan Anything (Local BI)",
                                                    fontFamily = InterFamily,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            Text(
                                                "Hindi, Hinglish ya English mein poochein — sales, collections, profit, low stock, dead stock, expiry, udhaar, supplier dues, ya expenses. 100% on-device, zero cloud AI.",
                                                fontFamily = InterFamily,
                                                fontSize = 13.sp,
                                                lineHeight = 18.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            } else {
                                items(state.chatMessages, key = { it.id }) { msg ->
                                    BiChatMessageCard(
                                        message = msg,
                                        ttsEnabled = state.ttsEnabled,
                                        onSpeak = { txt, locale -> ttsController.speak(txt, locale) },
                                        onAskFollowUp = submitQuery,
                                        onNavigate = onNavigateTarget,
                                        onPreviewAction = { preview -> pendingPreview = preview }
                                    )
                                }
                            }
                        }

                        // Suggested Questions Row
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(state.suggestedQuestions, key = { it }) { suggestion ->
                                Surface(
                                    color = PaleBlueContainer,
                                    shape = RoundedCornerShape(50.dp),
                                    onClick = { submitQuery(suggestion) },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("bi_suggestion_chip")
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                        Text(
                                            text = suggestion,
                                            fontFamily = InterFamily,
                                            fontSize = 12.sp,
                                            color = TealBlueDark,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        // Bottom Input Bar
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shadowElevation = 4.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                OutlinedTextField(
                                    value = inputText,
                                    onValueChange = { inputText = it },
                                    placeholder = { Text("Aaj ki sale, profit, udhaar…", fontFamily = InterFamily, fontSize = 13.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(24.dp),
                                    modifier = Modifier.weight(1f).testTag("bi_query_input")
                                )
                                Surface(
                                    color = if (micState == SinchanMicState.LISTENING) CrimsonError else PaleBlueContainer,
                                    shape = CircleShape,
                                    onClick = {
                                        if (micState == SinchanMicState.LISTENING) {
                                            speechController.stopListening()
                                        } else {
                                            val granted = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.RECORD_AUDIO
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (granted) {
                                                voiceFeedbackBanner = null
                                                speechController.startListening(localeCode = "hi-IN", handsFree = false)
                                            } else {
                                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            }
                                        }
                                    },
                                    modifier = Modifier.size(48.dp).testTag("bi_mic_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (micState == SinchanMicState.LISTENING) Icons.Default.Stop else Icons.Default.Mic,
                                            contentDescription = if (micState == SinchanMicState.LISTENING) "Stop listening" else "Ask by voice",
                                            tint = if (micState == SinchanMicState.LISTENING) Color.White else TealBlueDark,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                Surface(
                                    color = if (inputText.isNotBlank()) AccentOrange else MaterialTheme.colorScheme.surfaceVariant,
                                    shape = CircleShape,
                                    onClick = { submitQuery(inputText) },
                                    enabled = inputText.isNotBlank(),
                                    modifier = Modifier.size(48.dp).testTag("bi_send_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Send,
                                            contentDescription = "Send question",
                                            tint = if (inputText.isNotBlank()) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        val visibleInsights = remember(state.insights, showHistoryInsights) {
                            if (showHistoryInsights) state.insights else state.insights.filter { it.status == BiInsightStatus.ACTIVE }
                        }
                        LazyColumn(
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            item(key = "insights_filter") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "${visibleInsights.size} insight(s) shown",
                                        fontFamily = InterFamily,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FilterChip(
                                        selected = showHistoryInsights,
                                        onClick = { showHistoryInsights = !showHistoryInsights },
                                        label = { Text(if (showHistoryInsights) "Hide reviewed/dismissed" else "Show history", fontFamily = InterFamily, fontSize = 11.sp) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    )
                                }
                            }
                            if (visibleInsights.isEmpty()) {
                                item(key = "insights_empty") {
                                    EmptyStatePanel(
                                        icon = Icons.Default.Lightbulb,
                                        title = "No active insights",
                                        description = "Threshold rules monitor 5% margin, 25% sales drop, 1.5× expense spike, 30d dead stock, 15d expiry, dues, and sync issues."
                                    )
                                }
                            } else {
                                items(visibleInsights, key = { it.fingerprint }) { ins: BiInsight ->
                                    BiInsightCard(
                                        insight = ins,
                                        onReviewAndOpen = {
                                            onReviewInsight(it.fingerprint)
                                            onNavigateTarget(it.actionTarget)
                                        },
                                        onDismiss = { onDismissInsight(it.fingerprint) }
                                    )
                                }
                            }
                        }
                    }

                    2 -> {
                        LazyColumn(
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            item(key = "rec_header") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "Prioritized Recommendations",
                                        fontFamily = InterFamily,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    StatusPill(
                                        text = "Suggestions only",
                                        containerColor = PaleBlueContainer,
                                        contentColor = TealBlueDark
                                    )
                                }
                            }
                            if (state.report.recommendations.isEmpty()) {
                                item(key = "rec_empty") {
                                    EmptyStatePanel(
                                        icon = Icons.Default.Lightbulb,
                                        title = "All metrics look steady",
                                        description = "Recommendations appear only when actual sales, cost, stock, expiry, due, or expense records trigger a rule."
                                    )
                                }
                            } else {
                                items(state.report.recommendations, key = { it.id }) { rec ->
                                    BiRecommendationCard(
                                        rec = rec,
                                        onOpenTarget = onNavigateTarget,
                                        onPreviewAction = { preview -> pendingPreview = preview }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingPreview?.let { preview ->
        BiActionPreviewDialog(
            preview = preview,
            isExecuting = isExecutingAction,
            onDismiss = { pendingPreview = null },
            onConfirm = {
                isExecutingAction = true
                scope.launch {
                    val res = onExecuteConfirmedAction(preview)
                    isExecutingAction = false
                    pendingPreview = null
                    res.onSuccess { msg ->
                        onShowMessage(msg)
                    }.onFailure { err ->
                        onShowMessage(err.localizedMessage ?: "Action could not be completed.")
                    }
                }
            }
        )
    }
}
