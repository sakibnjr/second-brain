package com.planner.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.planner.android.ui.screens.ShareSaveScreen
import com.planner.android.ui.theme.SecondBrainTheme
import com.planner.android.ui.theme.ThemePreferences
import com.planner.android.ui.utils.LearningPlatform
import com.planner.android.ui.utils.LearningPlatforms
import com.planner.android.ui.viewmodels.ShareSaveViewModel

class ShareReceiverActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val sharedLink = parseSharedLink(intent)
        if (sharedLink == null) {
            Toast.makeText(this, "No web link found in the shared text", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setContent {
            val context = LocalContext.current
            val themeMode = remember { ThemePreferences(context).getMode() }
            SecondBrainTheme(
                darkTheme = themeMode.isDark(isSystemInDarkTheme()),
                window = window
            ) {
                val saveViewModel: ShareSaveViewModel = viewModel()
                val isSaving by saveViewModel.isSaving.collectAsState()
                val success by saveViewModel.success.collectAsState()
                val errorMessage by saveViewModel.errorMessage.collectAsState()

                LaunchedEffect(success) {
                    val result = success ?: return@LaunchedEffect
                    Toast.makeText(
                        this@ShareReceiverActivity,
                        if (result.duplicate) "Already in Learn" else "Saved to Learn",
                        Toast.LENGTH_SHORT
                    ).show()
                    startActivity(
                        Intent(this@ShareReceiverActivity, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                            putExtra(MainActivity.EXTRA_OPEN_LEARN, true)
                            putExtra(MainActivity.EXTRA_LEARNING_RESOURCE_ID, result.resourceId)
                            putExtra(MainActivity.EXTRA_LEARNING_STATUS, result.status)
                        }
                    )
                    finish()
                }

                BackHandler(enabled = isSaving) {
                    // Prevent cancelling an in-flight database transaction.
                }

                ShareSaveScreen(
                    initialTitle = sharedLink.title,
                    url = sharedLink.url,
                    platform = sharedLink.platform,
                    isSaving = isSaving,
                    errorMessage = errorMessage,
                    onSave = { title ->
                        saveViewModel.save(
                            title = title,
                            url = sharedLink.url,
                            provider = sharedLink.platform.label
                        )
                    },
                    onCancel = {
                        if (!isSaving) finish()
                    }
                )
            }
        }
    }
}

private data class SharedLink(
    val url: String,
    val title: String,
    val platform: LearningPlatform
)

private val sharedUrlRegex = Regex("https?://[^\\s]+", RegexOption.IGNORE_CASE)

private fun sanitizeSharedUrl(raw: String): String {
    var result = raw.trim()
    while (true) {
        when (result.lastOrNull()) {
            ',', '.', ';', '!' -> result = result.dropLast(1)
            else -> break
        }
    }
    listOf(')' to '(', ']' to '[', '}' to '{').forEach { (close, open) ->
        while (result.endsWith(close) &&
            result.count { it == close } > result.count { it == open }
        ) {
            result = result.dropLast(1)
        }
    }
    return result
}

private fun parseSharedLink(intent: Intent?): SharedLink? {
    if (intent?.action != Intent.ACTION_SEND ||
        intent.type?.startsWith("text/", ignoreCase = true) != true
    ) {
        return null
    }

    val sharedText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
    val url = sharedUrlRegex.find(sharedText)?.value
        ?.let(::sanitizeSharedUrl)
        ?.takeIf { it.isNotBlank() }
        ?: return null

    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
    val scheme = uri.scheme
    if (!(scheme.equals("http", ignoreCase = true) || scheme.equals("https", ignoreCase = true))) {
        return null
    }
    if (uri.host.isNullOrBlank()) return null

    val platform = LearningPlatforms.fromUrl(url)
    val subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString().orEmpty()
    val textTitle = sharedText.replace(url, " ")
    val title = cleanSharedTitle(subject, platform)
        .ifBlank { cleanSharedTitle(textTitle, platform) }
        .ifBlank { LearningPlatforms.defaultTitle(url, platform) }

    return SharedLink(url = url, title = title, platform = platform)
}

private fun cleanSharedTitle(rawTitle: String, platform: LearningPlatform): String {
    val cleaned = rawTitle
        .replace(Regex("\\s+"), " ")
        .trim()
        .removeSuffix(" - ${platform.label}")
        .trim()

    return if (cleaned.contains("http://", ignoreCase = true) ||
        cleaned.contains("https://", ignoreCase = true)
    ) {
        ""
    } else {
        cleaned.take(180)
    }
}
