package com.planner.android.ui.utils

import android.net.Uri
import java.util.Locale

data class LearningPlatform(
    val key: String,
    val label: String
)

object LearningPlatforms {
    private val knownDomains = linkedMapOf(
        "youtube.com" to "YouTube",
        "youtu.be" to "YouTube",
        "youtube-nocookie.com" to "YouTube",
        "coursera.org" to "Coursera",
        "udemy.com" to "Udemy",
        "frontendmasters.com" to "Frontend Masters",
        "facebook.com" to "Facebook",
        "fb.com" to "Facebook",
        "fb.watch" to "Facebook",
        "instagram.com" to "Instagram",
        "instagr.am" to "Instagram",
        "linkedin.com" to "LinkedIn",
        "lnkd.in" to "LinkedIn",
        "tiktok.com" to "TikTok",
        "twitter.com" to "X",
        "x.com" to "X",
        "t.co" to "X",
        "vimeo.com" to "Vimeo",
        "twitch.tv" to "Twitch",
        "reddit.com" to "Reddit",
        "redd.it" to "Reddit",
        "medium.com" to "Medium",
        "github.com" to "GitHub",
        "edx.org" to "edX",
        "pluralsight.com" to "Pluralsight",
        "skillshare.com" to "Skillshare",
        "freecodecamp.org" to "freeCodeCamp",
        "khanacademy.org" to "Khan Academy",
        "udacity.com" to "Udacity",
        "datacamp.com" to "DataCamp",
        "codecademy.com" to "Codecademy"
    )

    private val knownLabels = knownDomains.values.associateBy { it.lowercase(Locale.US) } + mapOf(
        "twitter" to "X",
        "fb" to "Facebook",
        "frontendmasters" to "Frontend Masters",
        "freecodecamp" to "freeCodeCamp"
    )

    fun normalizedUrl(url: String?): String? {
        val cleaned = url?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val scheme = runCatching { Uri.parse(cleaned).scheme }.getOrNull()
        return if (scheme == null) "https://$cleaned" else cleaned
    }

    fun fromUrl(url: String?): LearningPlatform {
        val host = normalizedUrl(url)?.let {
            runCatching { Uri.parse(it).host?.lowercase(Locale.US) }.getOrNull()
        }.orEmpty().removePrefix("www.")

        if (host.isBlank()) return LearningPlatform("other", "Other")

        val match = knownDomains.entries.firstOrNull { (domain, _) ->
            host == domain || host.endsWith(".$domain")
        }
        if (match != null) {
            return LearningPlatform(match.value.lowercase(Locale.US), match.value)
        }

        // Generic support for any other app/site that shares a web URL.
        return LearningPlatform(host, host)
    }

    fun fromResource(provider: String?, url: String?): LearningPlatform {
        val cleanedProvider = provider?.trim().orEmpty()
        if (cleanedProvider.isNotEmpty() && !cleanedProvider.equals("other", ignoreCase = true)) {
            val label = knownLabels[cleanedProvider.lowercase(Locale.US)] ?: cleanedProvider
            return LearningPlatform(label.lowercase(Locale.US), label)
        }
        return fromUrl(url)
    }

    fun defaultTitle(url: String, platform: LearningPlatform): String {
        if (platform.key in setOf("youtube", "instagram", "facebook", "tiktok", "x", "linkedin")) {
            return "${platform.label} saved link"
        }

        val segment = runCatching {
            Uri.parse(normalizedUrl(url) ?: url).path?.trim('/')?.split('/')?.lastOrNull { it.isNotBlank() }
        }.getOrNull().orEmpty()
        val readableSegment = segment.replace(Regex("[-_]+"), " ").trim()

        return if (readableSegment.contains(' ')) {
            readableSegment.replaceFirstChar { it.uppercase() }.take(180)
        } else {
            "${platform.label} saved link"
        }
    }
}
