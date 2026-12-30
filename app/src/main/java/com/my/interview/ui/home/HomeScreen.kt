package com.my.interview.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.my.interview.ExamApp
import com.my.interview.data.model.CaptureMode
import com.my.interview.data.prompt.PromptJson
import com.my.interview.data.settings.AppSettings
import com.my.interview.ui.components.ScreenScaffold

@Composable
fun HomeScreen(onOpenPrompts: () -> Unit, onOpenConfig: () -> Unit) {
    val store = (LocalContext.current.applicationContext as ExamApp).container.settingsStore
    val settings by store.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val promptId by store.selectedPromptId.collectAsStateWithLifecycle(initialValue = null)
    val promptCache by store.promptCacheJson.collectAsStateWithLifecycle(initialValue = null)

    val promptName = PromptJson.decodeCache(promptCache).firstOrNull { it.id == promptId }?.name
    val promptSummary = when {
        promptName != null -> "Selected: $promptName"
        promptId != null -> "A prompt is selected"
        else -> "Loading prompts..."
    }

    val selected = settings.selectedModels.size
    val configSummary = buildString {
        append(if (selected == 0) "No models selected" else "$selected model${if (selected == 1) "" else "s"} selected")
        append(" - ")
        append(if (settings.captureMode == CaptureMode.MANUAL) "manual capture" else "auto every ${settings.autoIntervalSec} s")
    }

    ScreenScaffold(title = "Home", hasBottomBar = true) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            HomeCard(
                icon = Icons.Rounded.ChatBubble,
                title = "Prompts",
                summary = promptSummary,
                onClick = onOpenPrompts,
            )
            HomeCard(
                icon = Icons.Rounded.Tune,
                title = "Configurations",
                summary = configSummary,
                onClick = onOpenConfig,
            )
        }
    }
}

@Composable
private fun HomeCard(icon: ImageVector, title: String, summary: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
