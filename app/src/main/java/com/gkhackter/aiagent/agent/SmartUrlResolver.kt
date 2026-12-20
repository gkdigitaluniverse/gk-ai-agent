package com.gkhackter.aiagent.agent

import java.net.URLEncoder

/**
 * Pure-Kotlin Smart Web & Portal URL Resolver (Phase 4):
 * Routes portal names like "Google Flow", "Kaggle", "GitHub Trending", or plain search queries
 * directly into Chrome browser URLs without ever failing on the Android Home Screen.
 */
object SmartUrlResolver {

    private val KNOWN_PORTAL_URLS = mapOf(
        "google flow" to "https://labs.google/fx/tools/flow",
        "flow" to "https://labs.google/fx/tools/flow",
        "गूगल फ्लो" to "https://labs.google/fx/tools/flow",
        "kaggle" to "https://www.kaggle.com",
        "कैगल" to "https://www.kaggle.com",
        "github trending" to "https://github.com/trending",
        "github" to "https://github.com",
        "गिटहब" to "https://github.com",
        "chatgpt" to "https://chatgpt.com",
        "gemini" to "https://gemini.google.com",
        "youtube studio" to "https://studio.youtube.com",
        "instagram" to "https://www.instagram.com",
        "canva" to "https://www.canva.com",
        "google labs" to "https://labs.google"
    )

    fun resolve(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return ""
        val lower = trimmed.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            KNOWN_PORTAL_URLS.entries.firstOrNull { lower == it.key || lower.contains(it.key) }?.let {
                return it.value
            }
        }
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return trimmed
        }
        if (!trimmed.contains(" ") && trimmed.contains(".")) {
            return "https://$trimmed"
        }
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        return "https://www.google.com/search?q=$encoded"
    }
}
