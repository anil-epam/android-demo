package com.my.interview.ui.results

import android.net.Uri
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.my.interview.ExamApp
import com.my.interview.data.db.RecordWithAnswers
import com.my.interview.data.db.SyncStatus
import com.my.interview.data.model.ModelKey
import com.my.interview.domain.AnswerParser
import com.my.interview.domain.ParsedAnswer
import com.my.interview.ui.components.AnswerChip
import com.my.interview.ui.components.ScreenScaffold
import com.my.interview.ui.components.SectionCard
import org.json.JSONArray

@Composable
fun ResultDetailScreen(id: Long, onBack: () -> Unit) {
    val container = (LocalContext.current.applicationContext as ExamApp).container
    val flow = remember(id) { container.resultsRepository.observeRecord(id) }
    val row by flow.collectAsStateWithLifecycle(initialValue = null)
    val settings by container.settingsStore.settings.collectAsStateWithLifecycle(initialValue = null)

    ScreenScaffold(title = "Question", onBack = onBack) { padding ->
        val record = row
        if (record == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@ScreenScaffold
        }
        val modelOrder = settings?.models?.map { it.key } ?: ModelKey.defaultOrder
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            record.record.photoPath?.let { ZoomablePhoto(it) }
            Meta(record)
            SectionCard("QUESTION") {
                record.record.scenario?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Box(Modifier.height(8.dp))
                }
                Text(record.record.question, style = MaterialTheme.typography.titleMedium)
                optionsOf(record.record.options).forEach {
                    Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                }
            }
            SectionCard("ANSWERS") {
                AnswerLine("Image read", record.record.imageAnswer)
                modelOrder.forEach { key ->
                    record.answers.firstOrNull { it.modelKey == key.name }?.let { AnswerLine(key.displayName, it.answer) }
                }
            }
        }
    }
}

private fun optionsOf(stored: String): List<String> = try {
    val array = JSONArray(stored)
    (0 until array.length()).map { array.getString(it) }
} catch (e: Exception) {
    emptyList()
}

@Composable
private fun Meta(row: RecordWithAnswers) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                row.record.promptName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                formatTime(row.record.createdAt),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (row.record.syncStatus == SyncStatus.FAILED && !row.record.syncError.isNullOrBlank()) {
                Text(
                    "Sync failed: ${row.record.syncError}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        SyncStatusIcon(row.record.syncStatus, Modifier.size(24.dp))
    }
}

@Composable
private fun AnswerLine(label: String, stored: String?) {
    val parsed = AnswerParser.parse(stored)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(88.dp))
        when (parsed) {
            is ParsedAnswer.LongText -> Text(
                parsed.text,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f),
            )
            else -> AnswerChip("", parsed)
        }
    }
}

/** The question photo. Pinch to zoom, drag when zoomed, double-tap to reset. */
@Composable
private fun ZoomablePhoto(photoPath: String) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().height(220.dp).clip(MaterialTheme.shapes.large),
    ) {
        AsyncImage(
            model = Uri.parse(photoPath),
            contentDescription = "Photo of the question",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        if (scale > 1f) {
                            offsetX += pan.x
                            offsetY += pan.y
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { scale = 1f; offsetX = 0f; offsetY = 0f })
                }
                .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offsetX, translationY = offsetY),
        )
    }
}
