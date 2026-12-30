package com.my.interview.ui.config

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.my.interview.ExamApp
import com.my.interview.data.model.CaptureMode
import com.my.interview.data.model.ModelKey
import com.my.interview.data.model.ModelMode
import com.my.interview.data.settings.DEFAULT_IMAGE_PROMPT
import com.my.interview.data.settings.Limits
import com.my.interview.ui.components.CompactNumberField
import com.my.interview.ui.components.NumberField
import com.my.interview.ui.components.ScreenScaffold
import com.my.interview.ui.components.SectionCard
import sh.calvin.reorderable.ReorderableColumn
import sh.calvin.reorderable.ReorderableItem

@Composable
fun ConfigScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as ExamApp
    val vm: ConfigViewModel = viewModel(
        factory = viewModelFactory { initializer { ConfigViewModel(app.container.settingsStore) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    var askDiscard by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        vm.toasts.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }

    val requestBack = { if (state.dirty) askDiscard = true else onBack() }
    BackHandler(onBack = requestBack)

    ScreenScaffold(
        title = "Configurations",
        onBack = requestBack,
        actions = {
            TextButton(onClick = vm::save, enabled = state.canSave) { Text("Save") }
        },
    ) { padding ->
        val draft = state.draft
        if (draft == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@ScreenScaffold
        }
        val errors = state.errors

        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionCard("MODELS - DRAG TO REORDER") {
                ModelColumnHeader()
                ReorderableColumn(
                    list = draft.models,
                    onSettle = { from, to -> vm.moveModel(from, to) },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) { _, model, isDragging ->
                    key(model.key) {
                        ReorderableItem {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                elevation = CardDefaults.cardElevation(defaultElevation = if (isDragging) 8.dp else 0.dp),
                            ) {
                                ModelRow(
                                    model = model,
                                    timeoutInvalid = errors[Field.timeout(model.key)] != null,
                                    dragHandle = Modifier.draggableHandle(),
                                    onMode = { vm.setMode(model.key, it) },
                                    onTimeout = { vm.setTimeout(model.key, it) },
                                )
                            }
                        }
                    }
                }
                if (draft.models.any { errors[Field.timeout(it.key)] != null }) {
                    Text(
                        "Timeout must be a number from 5 to 120 seconds",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            SectionCard("RETRIES") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberField(
                        label = "API retry",
                        value = draft.apiRetryText,
                        onValueChange = vm::setApiRetry,
                        error = errors[Field.API_RETRY],
                        modifier = Modifier.weight(1f),
                    )
                    NumberField(
                        label = "Web retry",
                        value = draft.webRetryText,
                        onValueChange = vm::setWebRetry,
                        error = errors[Field.WEB_RETRY],
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            SectionCard("CAPTURE") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = draft.captureMode == CaptureMode.MANUAL,
                        onClick = { vm.setCaptureMode(CaptureMode.MANUAL) },
                    )
                    Text("Manual", modifier = Modifier.padding(end = 20.dp))
                    RadioButton(
                        selected = draft.captureMode == CaptureMode.AUTO,
                        onClick = { vm.setCaptureMode(CaptureMode.AUTO) },
                    )
                    Text("Automatic")
                }
                if (draft.captureMode == CaptureMode.AUTO) {
                    NumberField(
                        label = "Interval",
                        value = draft.intervalText,
                        onValueChange = vm::setInterval,
                        error = errors[Field.INTERVAL],
                        suffix = "s",
                        modifier = Modifier.padding(top = 8.dp).width(160.dp),
                    )
                }
            }

            SectionCard("IMAGE READING") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberField(
                        label = "Retry",
                        value = draft.imageRetryText,
                        onValueChange = vm::setImageRetry,
                        error = errors[Field.IMAGE_RETRY],
                        modifier = Modifier.weight(1f),
                    )
                    NumberField(
                        label = "Timeout",
                        value = draft.imageTimeoutText,
                        onValueChange = vm::setImageTimeout,
                        error = errors[Field.IMAGE_TIMEOUT],
                        suffix = "s",
                        modifier = Modifier.weight(1f),
                    )
                    NumberField(
                        label = "Pause",
                        value = draft.imagePauseText,
                        onValueChange = vm::setImagePause,
                        error = errors[Field.IMAGE_PAUSE],
                        suffix = "s",
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    PhotoSizePicker(
                        selected = draft.imageSizePx,
                        onSelect = vm::setImageSize,
                        modifier = Modifier.weight(1f).padding(top = 8.dp),
                    )
                    NumberField(
                        label = "JPEG quality",
                        value = draft.imageQualityText,
                        onValueChange = vm::setImageQuality,
                        error = errors[Field.IMAGE_QUALITY],
                        suffix = "%",
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    "Bigger size and higher quality keep small print readable, but upload slower.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                OutlinedTextField(
                    value = draft.imagePrompt,
                    onValueChange = vm::setImagePrompt,
                    label = { Text("Image reading prompt") },
                    isError = errors[Field.IMAGE_PROMPT] != null,
                    supportingText = {
                        Text(errors[Field.IMAGE_PROMPT] ?: "The reply must be JSON with question.scenario, question.question, question.options and answer.")
                    },
                    minLines = 6,
                    maxLines = 14,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
                TextButton(
                    onClick = vm::resetImagePrompt,
                    enabled = draft.imagePrompt != DEFAULT_IMAGE_PROMPT,
                ) { Text("Reset prompt to default") }
            }
        }
    }

    if (askDiscard) {
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text("Discard changes?") },
            text = { Text("Your changes have not been saved.") },
            confirmButton = {
                TextButton(onClick = { askDiscard = false; onBack() }) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { askDiscard = false }) { Text("Keep editing") }
            },
        )
    }
}

private val HandleWidth = 40.dp
private val CheckColumnWidth = 52.dp
private val TimeoutColumnWidth = 84.dp

@Composable
private fun ModelColumnHeader() {
    val style = MaterialTheme.typography.labelMedium
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(HandleWidth))
        Spacer(Modifier.weight(1f))
        Text("API", style = style, color = color, textAlign = TextAlign.Center, modifier = Modifier.width(CheckColumnWidth))
        Text("UI", style = style, color = color, textAlign = TextAlign.Center, modifier = Modifier.width(CheckColumnWidth))
        Text("Timeout", style = style, color = color, textAlign = TextAlign.Center, modifier = Modifier.width(TimeoutColumnWidth))
    }
}

@Composable
private fun ModelRow(
    model: ModelDraft,
    timeoutInvalid: Boolean,
    dragHandle: Modifier,
    onMode: (ModelMode) -> Unit,
    onTimeout: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(HandleWidth), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Rounded.DragHandle,
                contentDescription = "Drag to reorder ${model.key.displayName}",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = dragHandle.padding(8.dp).size(24.dp),
            )
        }
        Text(
            model.key.displayName,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Box(modifier = Modifier.width(CheckColumnWidth), contentAlignment = Alignment.Center) {
            Checkbox(
                checked = model.mode == ModelMode.API,
                onCheckedChange = { onMode(if (it) ModelMode.API else ModelMode.NONE) },
            )
        }
        Box(modifier = Modifier.width(CheckColumnWidth), contentAlignment = Alignment.Center) {
            if (model.key.supportsUi) {
                Checkbox(
                    checked = model.mode == ModelMode.UI,
                    onCheckedChange = { onMode(if (it) ModelMode.UI else ModelMode.NONE) },
                )
            } else {
                Text("-", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        CompactNumberField(
            value = model.timeoutText,
            onValueChange = onTimeout,
            isError = timeoutInvalid,
            suffix = "s",
            modifier = Modifier.width(TimeoutColumnWidth),
        )
    }
}

@Composable
private fun PhotoSizePicker(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        OutlinedButton(onClick = { open = true }, shape = MaterialTheme.shapes.medium) {
            Text("Size: $selected px")
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Limits.PHOTO_SIZES_PX.forEach { size ->
                DropdownMenuItem(
                    text = { Text("$size px") },
                    onClick = { onSelect(size); open = false },
                )
            }
        }
    }
}
