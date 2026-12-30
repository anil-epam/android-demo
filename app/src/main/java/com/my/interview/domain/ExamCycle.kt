package com.my.interview.domain

import com.my.interview.data.model.ModelKey
import com.my.interview.data.model.ModelMode
import com.my.interview.data.settings.ImageSettings
import com.my.interview.data.settings.ModelSetting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ImageReadResult {
    data class Success(val question: ExtractedQuestion) : ImageReadResult
    /** [rawText] is the model's last reply (or error body), kept so the user can see what came back. */
    data class Failure(val reason: String, val rawText: String? = null) : ImageReadResult
}

interface ImageReader {
    suspend fun read(jpeg: ByteArray, settings: ImageSettings, onAttempt: (attempt: Int, total: Int) -> Unit): ImageReadResult
}

sealed interface ModelOutcome {
    data class Answer(val raw: String) : ModelOutcome
    data class Failed(val reason: String) : ModelOutcome
}

interface ModelRunner {
    /** [retry] = extra tries after the first attempt. [onStatus] reports "Sending", "Retry 1/2" and similar. */
    suspend fun run(model: ModelSetting, questionText: String, retry: Int, onStatus: (String) -> Unit): ModelOutcome
}

data class StoredQuestion(
    val recordId: Long,
    val scenario: String?,
    val question: String,
    val options: List<String>,
    val answers: Map<ModelKey, String?>,
)

data class NewQuestion(
    val promptName: String,
    val question: ExtractedQuestion,
    val photoPath: String?,
)

interface QuestionStore {
    suspend fun latest(): StoredQuestion?
    suspend fun create(new: NewQuestion): Long
    suspend fun saveAnswer(recordId: Long, model: ModelKey, answer: String)
}

interface PhotoSink {
    /** Returns where the photo was saved, or null when saving failed. */
    suspend fun save(jpeg: ByteArray, promptName: String, failed: Boolean): String?
}

sealed interface TileUpdate {
    data object Waiting : TileUpdate
    data class Status(val text: String) : TileUpdate
    data class Done(val answer: ParsedAnswer, val raw: String) : TileUpdate
    data class Failed(val reason: String) : TileUpdate
}

/** Everything the screen needs to hear about while a cycle runs. */
interface CycleSink {
    fun onReadingQuestion(attempt: Int, total: Int)
    fun onImageFailed(reason: String, rawText: String?)
    fun onNewQuestion(question: ExtractedQuestion)

    /** Same question as before: tiles keep (or get back) their earlier answers. */
    fun onSameQuestion(question: ExtractedQuestion, previousAnswers: Map<ModelKey, String?>)
    fun onTile(model: ModelKey, update: TileUpdate)
    fun toast(message: String)
}

data class CycleInput(
    val jpeg: ByteArray,
    val promptName: String,
    val promptText: String,
    /** Selected models in saved order. */
    val models: List<ModelSetting>,
    val apiRetry: Int,
    val webRetry: Int,
    val image: ImageSettings,
)

/** One run from photo to answers. Cancel the calling coroutine to cancel the cycle. */
class ExamCycle(
    private val imageReader: ImageReader,
    private val runner: ModelRunner,
    private val store: QuestionStore,
    private val photos: PhotoSink,
) {
    suspend fun run(input: CycleInput, sink: CycleSink) {
        // True once the photo has a final home (normal folder, or intentionally not saved as a duplicate).
        var photoHandled = false
        try {
            when (val read = imageReader.read(input.jpeg, input.image) { a, t -> sink.onReadingQuestion(a, t) }) {
                is ImageReadResult.Failure -> {
                    withContext(NonCancellable) {
                        photos.save(input.jpeg, input.promptName, failed = true)
                        photoHandled = true
                    }
                    sink.onImageFailed(read.reason, read.rawText)
                    sink.toast("Couldn't read question - gave up")
                }
                is ImageReadResult.Success -> {
                    val question = read.question
                    val previous = store.latest()
                    if (previous != null && isSame(previous, question)) {
                        photoHandled = true
                        sink.toast("Same question - showing previous answers")
                        sink.onSameQuestion(question, previous.answers)
                        val missing = input.models.filter { previous.answers[it.key].isNullOrBlank() }
                        runModels(previous.recordId, QuestionText.fill(input.promptText, question.block()), missing, input, sink)
                    } else {
                        sink.onNewQuestion(question)
                        val recordId = withContext(NonCancellable) {
                            val path = photos.save(input.jpeg, input.promptName, failed = false)
                            store.create(NewQuestion(input.promptName, question, path)).also { photoHandled = true }
                        }
                        sink.toast("Question read")
                        runModels(recordId, QuestionText.fill(input.promptText, question.block()), input.models, input, sink)
                    }
                }
            }
        } catch (e: CancellationException) {
            if (!photoHandled) {
                withContext(NonCancellable) { photos.save(input.jpeg, input.promptName, failed = true) }
            }
            throw e
        }
    }

    private fun isSame(previous: StoredQuestion, q: ExtractedQuestion) = Similarity.isSameQuestion(
        previous.scenario, previous.question, previous.options,
        q.scenario, q.question, q.options,
    )

    /** Every model runs as its own job. None waits for another. */
    private suspend fun runModels(
        recordId: Long,
        text: String,
        models: List<ModelSetting>,
        input: CycleInput,
        sink: CycleSink,
    ) = coroutineScope {
        models.forEach { model ->
            launch {
                sink.onTile(model.key, TileUpdate.Waiting)
                val retry = if (model.mode == ModelMode.UI) input.webRetry else input.apiRetry
                val outcome = runner.run(model, text, retry) { sink.onTile(model.key, TileUpdate.Status(it)) }
                when (outcome) {
                    is ModelOutcome.Failed -> sink.onTile(model.key, TileUpdate.Failed(outcome.reason))
                    is ModelOutcome.Answer -> {
                        val parsed = AnswerParser.parse(outcome.raw)
                        val stored = AnswerParser.storedText(parsed)
                        if (stored == null) {
                            sink.onTile(model.key, TileUpdate.Failed("Empty reply"))
                        } else {
                            withContext(NonCancellable) { store.saveAnswer(recordId, model.key, stored) }
                            sink.onTile(model.key, TileUpdate.Done(parsed, outcome.raw))
                        }
                    }
                }
            }
        }
    }
}
