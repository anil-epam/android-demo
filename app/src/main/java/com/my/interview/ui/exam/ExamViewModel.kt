package com.my.interview.ui.exam

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.my.interview.data.model.ModelKey
import com.my.interview.data.model.ModelMode
import com.my.interview.data.prompt.PromptRepository
import com.my.interview.data.settings.AppSettings
import com.my.interview.data.settings.ImageSettings
import com.my.interview.data.settings.SettingsStore
import com.my.interview.data.web.WebPages
import com.my.interview.domain.AnswerParser
import com.my.interview.domain.CycleInput
import com.my.interview.domain.CycleSink
import com.my.interview.domain.ExamCycle
import com.my.interview.domain.ExtractedQuestion
import com.my.interview.domain.ParsedAnswer
import com.my.interview.domain.TileUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TileStatus { IDLE, WAITING, DONE, FAILED }

data class TileState(
    val key: ModelKey,
    val mode: ModelMode,
    val status: TileStatus = TileStatus.IDLE,
    val statusText: String = "",
    val answer: ParsedAnswer? = null,
    /** Raw reply for finished tiles, or the failure reason. Shown when the tile is tapped. */
    val detail: String? = null,
    val startedAt: Long = 0,
    val finishedAt: Long = 0,
)

data class ExamUiState(
    val running: Boolean = false,
    val questionLine: String = "",
    /** "Reading question (attempt 2/6)" while reading, or the failure text. */
    val questionStatus: String? = null,
    val imageAnswer: ParsedAnswer? = null,
    val imageFailed: Boolean = false,
    /** What the image-read model replied (content.parts[0].text), or why reading failed. */
    val imageDetail: String? = null,
    val tiles: List<TileState> = emptyList(),
)

/** What the running (or last) cycle has produced so far. */
private data class CycleView(
    val running: Boolean = false,
    val questionLine: String = "",
    val questionStatus: String? = null,
    val imageAnswer: ParsedAnswer? = null,
    val imageFailed: Boolean = false,
    val imageDetail: String? = null,
    val tiles: Map<ModelKey, TileState> = emptyMap(),
)

class ExamViewModel(
    private val settingsStore: SettingsStore,
    private val prompts: PromptRepository,
    private val cycle: ExamCycle,
    private val webPages: WebPages,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val view = MutableStateFlow(CycleView())

    val state: StateFlow<ExamUiState> = combine(settingsStore.settings, view) { settings, v ->
        ExamUiState(
            running = v.running,
            questionLine = v.questionLine,
            questionStatus = v.questionStatus,
            imageAnswer = v.imageAnswer,
            imageFailed = v.imageFailed,
            imageDetail = v.imageDetail,
            tiles = settings.selectedModels.map { m ->
                (v.tiles[m.key] ?: TileState(m.key, m.mode)).copy(mode = m.mode)
            },
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ExamUiState())

    private val _toasts = Channel<String>(Channel.BUFFERED)
    val toasts = _toasts.receiveAsFlow()

    private var job: Job? = null

    private val _autoRunning = MutableStateFlow(false)
    /** True while the timer is running (Automatic mode, after Start). Never starts by itself. */
    val autoRunning: StateFlow<Boolean> = _autoRunning

    fun setAuto(running: Boolean) {
        if (_autoRunning.value == running) return
        _autoRunning.value = running
        toast(if (running) "Auto capture started" else "Auto capture stopped")
    }

    /**
     * Starts a cycle. A cycle that is still running is cancelled first.
     * [capture] takes the photo (longest side in pixels given) and is called once the old cycle has stopped.
     */
    fun trigger(capture: suspend (image: ImageSettings) -> ByteArray?) = start(capture, fromTimer = false)

    /** A timer tick: skipped while the previous cycle is still running. */
    fun triggerFromTimer(capture: suspend (image: ImageSettings) -> ByteArray?) = start(capture, fromTimer = true)

    private fun start(capture: suspend (image: ImageSettings) -> ByteArray?, fromTimer: Boolean) {
        if (fromTimer && job?.isActive == true) return
        // Pages start loading now, so they are ready by the time the question has been read.
        webPages.reloadAll()
        val previous = job
        val interrupted = previous?.isActive == true
        if (interrupted) {
            previous?.cancel()
            toast("Previous request cancelled - sending new")
        }
        job = viewModelScope.launch {
            previous?.join()
            if (interrupted) view.update { it.copy(tiles = emptyMap()) }
            try {
                runCycle(capture)
            } catch (e: CancellationException) {
                throw e
            } finally {
                view.update { it.copy(running = false) }
            }
        }
    }

    private suspend fun runCycle(capture: suspend (ImageSettings) -> ByteArray?) {
        val prompt = prompts.currentPrompt()
        if (prompt == null) {
            toast("No prompt selected - open Home > Prompts")
            return
        }
        val settings = settingsStore.settings.first()
        view.update { it.copy(running = true, questionStatus = "Taking photo...", imageFailed = false) }

        val jpeg = capture(settings.image)
        if (jpeg == null) {
            view.update { it.copy(questionStatus = "Couldn't take the photo") }
            toast("Couldn't take the photo - is the camera ready?")
            return
        }
        toast("Photo captured")

        cycle.run(
            CycleInput(
                jpeg = jpeg,
                promptName = prompt.name,
                promptText = prompt.prompt,
                models = settings.selectedModels,
                apiRetry = settings.apiRetry,
                webRetry = settings.webRetry,
                image = settings.image,
            ),
            sink(settings),
        )
    }

    private fun toast(message: String) {
        _toasts.trySend(message)
    }

    private fun sink(settings: AppSettings) = object : CycleSink {
        private fun modeOf(key: ModelKey) = settings.modelSetting(key).mode

        private fun updateTile(key: ModelKey, change: (TileState) -> TileState) = view.update { v ->
            val old = v.tiles[key] ?: TileState(key, modeOf(key))
            v.copy(tiles = v.tiles + (key to change(old)))
        }

        override fun onReadingQuestion(attempt: Int, total: Int) {
            view.update { it.copy(questionStatus = "Reading question (attempt $attempt/$total)", imageFailed = false) }
            if (attempt > 1) toast("Couldn't read question (attempt ${attempt - 1}/$total)")
        }

        override fun onImageFailed(reason: String, rawText: String?) {
            view.update {
                it.copy(
                    questionStatus = "Image read failed: $reason",
                    imageFailed = true,
                    imageAnswer = null,
                    questionLine = "",
                    imageDetail = "Reason: $reason" + (rawText?.let { raw -> "\n\nResponse:\n$raw" } ?: ""),
                )
            }
        }

        override fun onNewQuestion(question: ExtractedQuestion) {
            val now = clock()
            view.update { v ->
                v.copy(
                    questionLine = question.question,
                    questionStatus = null,
                    imageFailed = false,
                    imageAnswer = answerOrNull(question.answer),
                    imageDetail = question.rawText.ifBlank { null },
                    tiles = settings.selectedModels.associate { m ->
                        m.key to TileState(m.key, m.mode, TileStatus.WAITING, "Waiting", startedAt = now)
                    },
                )
            }
        }

        override fun onSameQuestion(question: ExtractedQuestion, previousAnswers: Map<ModelKey, String?>) {
            val now = clock()
            view.update { v ->
                v.copy(
                    questionLine = question.question,
                    questionStatus = null,
                    imageFailed = false,
                    imageAnswer = answerOrNull(question.answer),
                    imageDetail = question.rawText.ifBlank { null },
                    tiles = settings.selectedModels.associate { m ->
                        val stored = previousAnswers[m.key]
                        val parsed = AnswerParser.parse(stored)
                        m.key to if (stored.isNullOrBlank() || parsed == ParsedAnswer.Empty) {
                            TileState(m.key, m.mode, TileStatus.WAITING, "Waiting", startedAt = now)
                        } else {
                            TileState(m.key, m.mode, TileStatus.DONE, "Done", parsed, stored, now, now)
                        }
                    },
                )
            }
        }

        override fun onTile(model: ModelKey, update: TileUpdate) {
            val now = clock()
            updateTile(model) { tile ->
                when (update) {
                    TileUpdate.Waiting ->
                        TileState(model, modeOf(model), TileStatus.WAITING, "Waiting", startedAt = now)
                    is TileUpdate.Status -> tile.copy(status = TileStatus.WAITING, statusText = update.text)
                    is TileUpdate.Done ->
                        tile.copy(status = TileStatus.DONE, statusText = "Done", answer = update.answer, detail = update.raw, finishedAt = now)
                    is TileUpdate.Failed ->
                        tile.copy(status = TileStatus.FAILED, statusText = "Failed", answer = null, detail = update.reason, finishedAt = now)
                }
            }
        }

        override fun toast(message: String) = this@ExamViewModel.toast(message)
    }

    private fun answerOrNull(raw: String): ParsedAnswer? =
        AnswerParser.parse(raw).takeIf { it != ParsedAnswer.Empty }
}
