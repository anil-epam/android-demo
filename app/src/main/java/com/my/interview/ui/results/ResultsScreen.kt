package com.my.interview.ui.results

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil3.compose.AsyncImage
import com.my.interview.ExamApp
import com.my.interview.data.db.RecordWithAnswers
import com.my.interview.data.db.SyncStatus
import com.my.interview.data.model.ModelKey
import com.my.interview.domain.AnswerParser
import com.my.interview.ui.components.AnswerChip
import com.my.interview.ui.components.ScreenScaffold
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val rowTime = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault())

fun formatTime(epochMillis: Long): String =
    rowTime.format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))

@Composable
fun ResultsScreen(onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as ExamApp).container
    val vm: ResultsViewModel = viewModel(
        factory = viewModelFactory { initializer { ResultsViewModel(container.resultsRepository, container.settingsStore) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is ResultsEvent.Message -> Toast.makeText(context, event.text, Toast.LENGTH_SHORT).show()
                ResultsEvent.Deleted -> scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar("Deleted", actionLabel = "Undo", duration = SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) vm.undoDelete()
                }
            }
        }
    }

    ScreenScaffold(
        title = "Results",
        hasBottomBar = true,
        snackbarHost = { SnackbarHost(snackbar) },
        actions = {
            TextButton(onClick = vm::sync, enabled = !state.syncing) {
                if (state.syncing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Text(
                    if (state.pendingCount > 0) "Sync (${state.pendingCount})" else "Sync",
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = state.query,
                onValueChange = vm::onQueryChange,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                placeholder = { Text("Search by question") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { vm.onQueryChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
            )
            when {
                state.records.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp),
                        )
                        Text(
                            if (state.query.isBlank()) "No questions yet - capture one in Exam." else "No question matches your search.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
                else -> LazyColumn(
                    state = rememberLazyListState(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.records, key = { it.record.id }) { row ->
                        SwipeToDelete(onDelete = { vm.delete(row) }) {
                            RecordRow(row, state.modelOrder, onClick = { onOpen(row.record.id) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwipeToDelete(onDelete: () -> Unit, content: @Composable () -> Unit) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { target ->
            if (target == SwipeToDismissBoxValue.EndToStart) {
                onDelete()
                true
            } else {
                false
            }
        },
    )
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.error)
                    .padding(end = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onError)
            }
        },
    ) { content() }
}

/** The answers of a record as chips: the image-read answer first, then each model in the saved order. */
@Composable
fun AnswerChips(row: RecordWithAnswers, modelOrder: List<ModelKey>, modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AnswerChip("Image", AnswerParser.parse(row.record.imageAnswer))
        modelOrder.forEach { key ->
            row.answers.firstOrNull { it.modelKey == key.name }?.let { a ->
                AnswerChip(key.displayName.take(6), AnswerParser.parse(a.answer))
            }
        }
    }
}

@Composable
fun SyncStatusIcon(status: String, modifier: Modifier = Modifier) {
    when (status) {
        SyncStatus.SYNCED -> Icon(
            Icons.Rounded.CloudDone, contentDescription = "Synced",
            tint = MaterialTheme.colorScheme.secondary, modifier = modifier,
        )
        SyncStatus.FAILED -> Icon(
            Icons.Rounded.Warning, contentDescription = "Sync failed",
            tint = MaterialTheme.colorScheme.error, modifier = modifier,
        )
        else -> Icon(
            Icons.Rounded.CloudUpload, contentDescription = "Not synced yet",
            tint = MaterialTheme.colorScheme.primary, modifier = modifier,
        )
    }
}

@Composable
private fun RecordRow(row: RecordWithAnswers, modelOrder: List<ModelKey>, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Thumbnail(row.record.photoPath, Modifier.size(72.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    row.record.question,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                AnswerChips(row, modelOrder, Modifier.horizontalScroll(rememberScrollState()))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        formatTime(row.record.createdAt),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    SyncStatusIcon(row.record.syncStatus, Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
fun Thumbnail(photoPath: String?, modifier: Modifier = Modifier) {
    val shape = MaterialTheme.shapes.medium
    if (photoPath == null) {
        Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        AsyncImage(
            model = Uri.parse(photoPath),
            contentDescription = "Photo of the question",
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        )
    }
}
