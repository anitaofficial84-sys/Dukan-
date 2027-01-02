package com.example.data

import android.content.Context
import com.example.core.BiActionTarget
import com.example.core.BiAnswerBlock
import com.example.core.BiChatMessage
import com.example.core.BiDateRange
import com.example.core.BiEvidenceKind
import com.example.core.BiInsight
import com.example.core.BiInsightCategory
import com.example.core.BiInsightSeverity
import com.example.core.BiInsightStatus
import com.example.core.BiLanguage
import com.example.core.BiNavigationLink
import com.example.core.BiQueryIntent
import com.example.core.SinchanBiRules
import org.json.JSONArray
import org.json.JSONObject

private const val SINCHAN_BI_PREFS_NAME = "dukan_sinchan_bi_v1"

data class SinchanBiPersistedState(
    val chatMessages: List<BiChatMessage> = emptyList(),
    val insightHistory: List<BiInsight> = emptyList(),
    val ttsEnabled: Boolean = false
)

/**
 * Component 7 of the Sinchan Business Brain: SinchanInsightHistoryStore.
 * Strictly local, user-scoped SharedPreferences JSON storage with:
 * - Zero cloud uploads of chat/insight records
 * - Strict account isolation via userId key
 * - Duplicate insight fingerprint tracking & dismiss/review persistence
 * - Bounded retention & corruption-safe decoding
 * - Zero Room schema migrations
 */
class SinchanInsightHistoryStore(context: Context, userId: String) {
    private val prefs = context.applicationContext.getSharedPreferences(SINCHAN_BI_PREFS_NAME, Context.MODE_PRIVATE)
    private val storageKey = "sinchan_bi_${userId.ifBlank { "default" }}"

    @Synchronized
    fun load(): SinchanBiPersistedState {
        val raw = prefs.getString(storageKey, null) ?: return SinchanBiPersistedState()
        return runCatching { decodeSinchanBiState(JSONObject(raw)) }
            .getOrDefault(SinchanBiPersistedState())
    }

    @Synchronized
    fun save(state: SinchanBiPersistedState) {
        val bounded = state.copy(
            chatMessages = state.chatMessages.takeLast(SinchanBiRules.MAX_CHAT_MESSAGES),
            insightHistory = state.insightHistory.take(SinchanBiRules.MAX_STORED_INSIGHTS)
        )
        prefs.edit().putString(storageKey, encodeSinchanBiState(bounded).toString()).commit()
    }

    /**
     * Merges freshly detected insights with stored history without creating duplicate
     * fingerprints or resurrecting already-dismissed/reviewed insights.
     */
    @Synchronized
    fun mergeProactiveInsights(detected: List<BiInsight>): List<BiInsight> {
        val current = load()
        val existingByFp = current.insightHistory.associateBy { it.fingerprint }.toMutableMap()
        var changed = false

        detected.forEach { fresh ->
            val existing = existingByFp[fresh.fingerprint]
            if (existing == null) {
                existingByFp[fresh.fingerprint] = fresh
                changed = true
            } else if (existing.status == BiInsightStatus.ACTIVE &&
                (existing.summary != fresh.summary || existing.supportingEvidence != fresh.supportingEvidence)
            ) {
                existingByFp[fresh.fingerprint] = existing.copy(
                    title = fresh.title,
                    summary = fresh.summary,
                    supportingEvidence = fresh.supportingEvidence,
                    severity = fresh.severity
                )
                changed = true
            }
        }

        val merged = existingByFp.values
            .sortedWith(
                compareBy<BiInsight> { it.status != BiInsightStatus.ACTIVE }
                    .thenBy {
                        when (it.severity) {
                            BiInsightSeverity.CRITICAL -> 0
                            BiInsightSeverity.WARNING -> 1
                            BiInsightSeverity.INFO -> 2
                        }
                    }
                    .thenByDescending { it.generatedAtMillis }
            )
            .take(SinchanBiRules.MAX_STORED_INSIGHTS)

        if (changed) {
            save(current.copy(insightHistory = merged))
        }
        return merged
    }

    @Synchronized
    fun updateInsightStatus(fingerprint: String, newStatus: BiInsightStatus): List<BiInsight> {
        val current = load()
        val updated = current.insightHistory.map { item ->
            if (item.fingerprint == fingerprint) item.copy(status = newStatus) else item
        }
        save(current.copy(insightHistory = updated))
        return updated
    }

    @Synchronized
    fun appendMessages(newMessages: List<BiChatMessage>): List<BiChatMessage> {
        val current = load()
        val merged = (current.chatMessages + newMessages).takeLast(SinchanBiRules.MAX_CHAT_MESSAGES)
        save(current.copy(chatMessages = merged))
        return merged
    }

    @Synchronized
    fun clearChat(): List<BiChatMessage> {
        val current = load()
        save(current.copy(chatMessages = emptyList()))
        return emptyList()
    }

    @Synchronized
    fun setTtsEnabled(enabled: Boolean) {
        val current = load()
        save(current.copy(ttsEnabled = enabled))
    }
}

private fun encodeSinchanBiState(state: SinchanBiPersistedState): JSONObject = JSONObject().apply {
    put("version", 1)
    put("ttsEnabled", state.ttsEnabled)
    put("chatMessages", JSONArray().apply {
        state.chatMessages.forEach { msg ->
            put(JSONObject().apply {
                put("id", msg.id)
                put("isUser", msg.isUser)
                put("text", msg.text)
                put("language", msg.language.name)
                put("timestampMillis", msg.timestampMillis)
                put("intent", msg.intent?.name.orEmpty())
                put("dateRange", msg.dateRange?.name.orEmpty())
                put("calculationBasis", msg.calculationBasis)
                put("sourceFreshness", msg.sourceFreshness)
                put("ttsSummary", msg.ttsSummary)
                put("blocks", JSONArray().apply {
                    msg.blocks.forEach { b ->
                        put(JSONObject().apply {
                            put("kind", b.kind.name)
                            put("title", b.title)
                            put("body", b.body)
                        })
                    }
                })
                put("references", JSONArray().apply { msg.references.forEach(::put) })
                put("followUps", JSONArray().apply { msg.followUps.forEach(::put) })
                put("links", JSONArray().apply {
                    msg.links.forEach { l ->
                        put(JSONObject().apply {
                            put("label", l.label)
                            put("target", l.target.name)
                        })
                    }
                })
            })
        }
    })
    put("insightHistory", JSONArray().apply {
        state.insightHistory.forEach { ins ->
            put(JSONObject().apply {
                put("id", ins.id)
                put("fingerprint", ins.fingerprint)
                put("category", ins.category.name)
                put("severity", ins.severity.name)
                put("title", ins.title)
                put("summary", ins.summary)
                put("supportingEvidence", ins.supportingEvidence)
                put("generatedAtMillis", ins.generatedAtMillis)
                put("businessDateIso", ins.businessDateIso)
                put("status", ins.status.name)
                put("actionTarget", ins.actionTarget.name)
                put("actionLabel", ins.actionLabel)
            })
        }
    })
}

private fun decodeSinchanBiState(json: JSONObject): SinchanBiPersistedState {
    val ttsEnabled = json.optBoolean("ttsEnabled", false)
    val messages = buildList {
        val arr = json.optJSONArray("chatMessages") ?: return@buildList
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val blocks = buildList {
                val bArr = o.optJSONArray("blocks") ?: return@buildList
                for (j in 0 until bArr.length()) {
                    val bo = bArr.optJSONObject(j) ?: continue
                    val kind = BiEvidenceKind.entries.firstOrNull { it.name == bo.optString("kind") }
                        ?: BiEvidenceKind.ACTUAL_FACT
                    add(BiAnswerBlock(kind, bo.optString("title"), bo.optString("body")))
                }
            }
            val links = buildList {
                val lArr = o.optJSONArray("links") ?: return@buildList
                for (j in 0 until lArr.length()) {
                    val lo = lArr.optJSONObject(j) ?: continue
                    val target = BiActionTarget.entries.firstOrNull { it.name == lo.optString("target") } ?: continue
                    add(BiNavigationLink(lo.optString("label"), target))
                }
            }
            val refs = o.optJSONArray("references").toStringList()
            val followUps = o.optJSONArray("followUps").toStringList()
            add(
                BiChatMessage(
                    id = o.optString("id"),
                    isUser = o.optBoolean("isUser"),
                    text = o.optString("text"),
                    language = BiLanguage.entries.firstOrNull { it.name == o.optString("language") } ?: BiLanguage.HINGLISH,
                    timestampMillis = o.optLong("timestampMillis", 0L),
                    intent = BiQueryIntent.entries.firstOrNull { it.name == o.optString("intent") },
                    dateRange = BiDateRange.entries.firstOrNull { it.name == o.optString("dateRange") },
                    blocks = blocks,
                    calculationBasis = o.optString("calculationBasis"),
                    sourceFreshness = o.optString("sourceFreshness"),
                    references = refs,
                    followUps = followUps,
                    links = links,
                    ttsSummary = o.optString("ttsSummary")
                )
            )
        }
    }

    val insights = buildList {
        val arr = json.optJSONArray("insightHistory") ?: return@buildList
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val cat = BiInsightCategory.entries.firstOrNull { it.name == o.optString("category") } ?: continue
            val sev = BiInsightSeverity.entries.firstOrNull { it.name == o.optString("severity") } ?: BiInsightSeverity.INFO
            val st = BiInsightStatus.entries.firstOrNull { it.name == o.optString("status") } ?: BiInsightStatus.ACTIVE
            val target = BiActionTarget.entries.firstOrNull { it.name == o.optString("actionTarget") } ?: BiActionTarget.PROFIT_REPORTS
            add(
                BiInsight(
                    id = o.optString("id"),
                    fingerprint = o.optString("fingerprint"),
                    category = cat,
                    severity = sev,
                    title = o.optString("title"),
                    summary = o.optString("summary"),
                    supportingEvidence = o.optString("supportingEvidence"),
                    generatedAtMillis = o.optLong("generatedAtMillis", 0L),
                    businessDateIso = o.optString("businessDateIso"),
                    status = st,
                    actionTarget = target,
                    actionLabel = o.optString("actionLabel", "Review")
                )
            )
        }
    }

    return SinchanBiPersistedState(
        chatMessages = messages,
        insightHistory = insights,
        ttsEnabled = ttsEnabled
    )
}

private fun JSONArray?.toStringList(): List<String> = buildList {
    if (this@toStringList == null) return@buildList
    for (i in 0 until length()) {
        val s = optString(i)
        if (s.isNotBlank()) add(s)
    }
}
