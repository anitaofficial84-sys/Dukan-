package com.example.core

/**
 * Component 6 of the Sinchan Business Brain: SinchanResponseFormatter.
 * Formats structured local BI replies in Hinglish by default, matching Devanagari Hindi
 * or English automatically. Always tags facts, metrics, estimates, recommendations,
 * and unavailable data separately — never presenting estimates as actual facts.
 */
object SinchanResponseFormatter {

    fun tr(lang: BiLanguage, hinglish: String, hindi: String, english: String): String = when (lang) {
        BiLanguage.HINGLISH -> hinglish
        BiLanguage.HINDI -> hindi
        BiLanguage.ENGLISH -> english
    }

    fun formatMessage(
        id: String,
        lang: BiLanguage,
        intent: BiQueryIntent,
        dateRange: BiDateRange,
        headline: String,
        blocks: List<BiAnswerBlock>,
        basis: String,
        freshness: String,
        references: List<String> = emptyList(),
        followUps: List<String> = emptyList(),
        links: List<BiNavigationLink> = emptyList(),
        candidates: List<BiQueryCandidate> = emptyList(),
        actionPreview: BiActionPreview? = null,
        ttsSummary: String = headline,
        nowMs: Long = System.currentTimeMillis()
    ): BiChatMessage = BiChatMessage(
        id = id,
        isUser = false,
        text = headline,
        language = lang,
        timestampMillis = nowMs,
        intent = intent,
        dateRange = dateRange,
        blocks = blocks,
        calculationBasis = basis,
        sourceFreshness = freshness,
        references = references.distinct().take(6),
        followUps = followUps.take(3),
        links = links,
        candidates = candidates,
        actionPreview = actionPreview,
        ttsSummary = ttsSummary
    )
}
