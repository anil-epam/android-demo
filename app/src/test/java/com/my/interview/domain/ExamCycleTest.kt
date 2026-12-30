package com.my.interview.domain

import com.my.interview.data.model.ModelKey
import com.my.interview.data.model.ModelMode
import com.my.interview.data.settings.ImageSettings
import com.my.interview.data.settings.ModelSetting
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExamCycleTest {

    private val question = ExtractedQuestion(
        scenario = "A scenario about billing.",
        question = "What is the right move?",
        options = listOf("A. One", "B. Two", "C. Three", "D. Four"),
        answer = "B",
    )

    private val claude = ModelSetting(ModelKey.CLAUDE, ModelMode.API)
    private val gpt = ModelSetting(ModelKey.GPT, ModelMode.API)
    private val gemini = ModelSetting(ModelKey.GEMINI, ModelMode.UI)

    private fun input(vararg models: ModelSetting, apiRetry: Int = 2, webRetry: Int = 3) = CycleInput(
        jpeg = byteArrayOf(1, 2, 3),
        promptName = "Android Developer",
        promptText = "Answer this: {{question}}",
        models = models.toList(),
        apiRetry = apiRetry,
        webRetry = webRetry,
        image = ImageSettings(),
    )

    // ---- fakes ----

    private class FakeReader(var result: ImageReadResult, val delayMs: Long = 0) : ImageReader {
        var calls = 0
        override suspend fun read(jpeg: ByteArray, settings: ImageSettings, onAttempt: (Int, Int) -> Unit): ImageReadResult {
            calls++
            onAttempt(1, 1 + settings.retry)
            delay(delayMs)
            return result
        }
    }

    private class FakeRunner(
        val delayMs: Long = 0,
        val outcomes: MutableMap<ModelKey, ModelOutcome> = mutableMapOf(),
    ) : ModelRunner {
        val called = mutableListOf<ModelKey>()
        val retries = mutableMapOf<ModelKey, Int>()
        val texts = mutableListOf<String>()
        override suspend fun run(model: ModelSetting, questionText: String, retry: Int, onStatus: (String) -> Unit): ModelOutcome {
            called += model.key
            retries[model.key] = retry
            texts += questionText
            onStatus("Sending")
            delay(delayMs)
            return outcomes[model.key] ?: ModelOutcome.Answer("A")
        }
    }

    private class FakeStore : QuestionStore {
        val created = mutableListOf<NewQuestion>()
        val answers = mutableListOf<Triple<Long, ModelKey, String>>()
        var previous: StoredQuestion? = null
        override suspend fun latest() = previous
        override suspend fun create(new: NewQuestion): Long {
            created += new
            return created.size.toLong()
        }
        override suspend fun saveAnswer(recordId: Long, model: ModelKey, answer: String) {
            answers += Triple(recordId, model, answer)
        }
    }

    private class FakePhotos : PhotoSink {
        val saved = mutableListOf<Pair<String, Boolean>>()
        override suspend fun save(jpeg: ByteArray, promptName: String, failed: Boolean): String? {
            saved += promptName to failed
            return "content://photo/${saved.size}"
        }
    }

    private class RecordingSink : CycleSink {
        val toasts = mutableListOf<String>()
        val tiles = mutableMapOf<ModelKey, TileUpdate>()
        var imageFailedReason: String? = null
        var imageFailedRaw: String? = null
        var newQuestion: ExtractedQuestion? = null
        var sameQuestion = false
        var attempts = 0
        override fun onReadingQuestion(attempt: Int, total: Int) { attempts = attempt }
        override fun onImageFailed(reason: String, rawText: String?) { imageFailedReason = reason; imageFailedRaw = rawText }
        override fun onNewQuestion(question: ExtractedQuestion) { newQuestion = question }
        override fun onSameQuestion(question: ExtractedQuestion, previousAnswers: Map<ModelKey, String?>) { sameQuestion = true }
        override fun onTile(model: ModelKey, update: TileUpdate) { tiles[model] = update }
        override fun toast(message: String) { toasts += message }
    }

    private fun cycle(reader: ImageReader, runner: ModelRunner, store: QuestionStore, photos: PhotoSink) =
        ExamCycle(reader, runner, store, photos)

    // ---- tests ----

    @Test
    fun newQuestionRunsEveryModelInParallelAndStoresEverything() = runTest {
        val runner = FakeRunner(delayMs = 1000).apply {
            outcomes[ModelKey.CLAUDE] = ModelOutcome.Answer("""{"answer":"A"}""")
            outcomes[ModelKey.GPT] = ModelOutcome.Answer("B, D")
        }
        val store = FakeStore()
        val photos = FakePhotos()
        val sink = RecordingSink()

        val started = currentTime
        cycle(FakeReader(ImageReadResult.Success(question)), runner, store, photos)
            .run(input(claude, gpt), sink)

        assertEquals("both models ran at the same time", 1000L, currentTime - started)
        assertEquals(listOf("Android Developer" to false), photos.saved)
        assertEquals(1, store.created.size)
        assertEquals("content://photo/1", store.created[0].photoPath)
        assertEquals("B", store.created[0].question.answer)
        assertEquals(
            setOf(Triple(1L, ModelKey.CLAUDE, "A"), Triple(1L, ModelKey.GPT, "B,D")),
            store.answers.toSet(),
        )
        assertEquals(question, sink.newQuestion)
        assertTrue(sink.tiles[ModelKey.CLAUDE] is TileUpdate.Done)
        assertTrue("Question read" in sink.toasts)
    }

    @Test
    fun promptTextReachesTheModelsWithTheQuestionBlock() = runTest {
        val runner = FakeRunner()
        cycle(FakeReader(ImageReadResult.Success(question)), runner, FakeStore(), FakePhotos())
            .run(input(claude), RecordingSink())
        assertEquals("Answer this: ${question.block()}", runner.texts.single())
    }

    @Test
    fun apiAndWebModelsGetTheirOwnRetryCount() = runTest {
        val runner = FakeRunner()
        cycle(FakeReader(ImageReadResult.Success(question)), runner, FakeStore(), FakePhotos())
            .run(input(claude, gemini, apiRetry = 2, webRetry = 7), RecordingSink())
        assertEquals(2, runner.retries[ModelKey.CLAUDE])
        assertEquals(7, runner.retries[ModelKey.GEMINI])
    }

    @Test
    fun imageReadFailureSavesToFailedFolderAndCallsNoModel() = runTest {
        val runner = FakeRunner()
        val store = FakeStore()
        val photos = FakePhotos()
        val sink = RecordingSink()

        cycle(FakeReader(ImageReadResult.Failure("HTTP 403: key rejected", rawText = "{body}")), runner, store, photos)
            .run(input(claude, gpt), sink)

        assertEquals(listOf("Android Developer" to true), photos.saved)
        assertTrue(runner.called.isEmpty())
        assertTrue(store.created.isEmpty())
        assertEquals("HTTP 403: key rejected", sink.imageFailedReason)
        assertEquals("{body}", sink.imageFailedRaw)
        assertTrue("Couldn't read question - gave up" in sink.toasts)
    }

    @Test
    fun sameQuestionOnlyRerunsModelsWithoutAnAnswerAndSavesNothingNew() = runTest {
        val store = FakeStore().apply {
            previous = StoredQuestion(
                recordId = 7,
                scenario = question.scenario,
                question = question.question,
                options = question.options,
                answers = mapOf(ModelKey.CLAUDE to "A", ModelKey.GPT to null),
            )
        }
        val runner = FakeRunner()
        val photos = FakePhotos()
        val sink = RecordingSink()

        cycle(FakeReader(ImageReadResult.Success(question)), runner, store, photos)
            .run(input(claude, gpt), sink)

        assertEquals(listOf(ModelKey.GPT), runner.called)
        assertTrue(photos.saved.isEmpty())
        assertTrue(store.created.isEmpty())
        assertEquals(listOf(Triple(7L, ModelKey.GPT, "A")), store.answers)
        assertTrue(sink.sameQuestion)
        assertTrue("Same question - showing previous answers" in sink.toasts)
    }

    @Test
    fun aLittleReadingNoiseStillCountsAsTheSameQuestion() = runTest {
        val store = FakeStore().apply {
            previous = StoredQuestion(
                recordId = 1, scenario = question.scenario, question = question.question + " ",
                options = question.options.map { it.replace("One", "0ne") },
                answers = mapOf(ModelKey.CLAUDE to "A"),
            )
        }
        val runner = FakeRunner()
        cycle(FakeReader(ImageReadResult.Success(question)), runner, store, FakePhotos())
            .run(input(claude), RecordingSink())
        assertTrue(runner.called.isEmpty())
    }

    @Test
    fun aDifferentQuestionIsNewEvenIfThePreviousOneExists() = runTest {
        val store = FakeStore().apply {
            previous = StoredQuestion(
                recordId = 1, scenario = "Totally different", question = "Something else entirely?",
                options = listOf("A. x", "B. y"), answers = mapOf(ModelKey.CLAUDE to "A"),
            )
        }
        val runner = FakeRunner()
        cycle(FakeReader(ImageReadResult.Success(question)), runner, store, FakePhotos())
            .run(input(claude), RecordingSink())
        assertEquals(1, store.created.size)
        assertEquals(listOf(ModelKey.CLAUDE), runner.called)
    }

    @Test
    fun cancelBeforeTheQuestionIsReadSavesThePhotoToFailed() = runTest {
        val photos = FakePhotos()
        val store = FakeStore()
        val runner = FakeRunner()
        val job = launch {
            cycle(FakeReader(ImageReadResult.Success(question), delayMs = 10_000), runner, store, photos)
                .run(input(claude), RecordingSink())
        }
        advanceTimeBy(1000)
        job.cancel()
        advanceUntilIdle()

        assertEquals(listOf("Android Developer" to true), photos.saved)
        assertTrue(store.created.isEmpty())
        assertTrue(runner.called.isEmpty())
    }

    @Test
    fun cancelAfterTheQuestionIsReadKeepsTheRecordAndDoesNotSaveAFailedPhoto() = runTest {
        val photos = FakePhotos()
        val store = FakeStore()
        val runner = FakeRunner(delayMs = 10_000)
        val job = launch {
            cycle(FakeReader(ImageReadResult.Success(question)), runner, store, photos)
                .run(input(claude, gpt), RecordingSink())
        }
        advanceTimeBy(1000)
        job.cancel()
        advanceUntilIdle()

        assertEquals(1, store.created.size)
        assertEquals(listOf("Android Developer" to false), photos.saved)
        assertTrue("no answer arrived before the cancel", store.answers.isEmpty())
    }

    @Test
    fun failedAndEmptyModelsStoreNothing() = runTest {
        val runner = FakeRunner().apply {
            outcomes[ModelKey.CLAUDE] = ModelOutcome.Failed("HTTP 401")
            outcomes[ModelKey.GPT] = ModelOutcome.Answer("   ")
        }
        val store = FakeStore()
        val sink = RecordingSink()
        cycle(FakeReader(ImageReadResult.Success(question)), runner, store, FakePhotos())
            .run(input(claude, gpt), sink)

        assertTrue(store.answers.isEmpty())
        assertEquals(TileUpdate.Failed("HTTP 401"), sink.tiles[ModelKey.CLAUDE])
        assertEquals(TileUpdate.Failed("Empty reply"), sink.tiles[ModelKey.GPT])
    }

    @Test
    fun longTextAnswersAreStoredAsText() = runTest {
        val runner = FakeRunner().apply { outcomes[ModelKey.CLAUDE] = ModelOutcome.Answer("Because it is cheaper") }
        val store = FakeStore()
        val sink = RecordingSink()
        cycle(FakeReader(ImageReadResult.Success(question)), runner, store, FakePhotos())
            .run(input(claude), sink)

        assertEquals(listOf(Triple(1L, ModelKey.CLAUDE, "Because it is cheaper")), store.answers)
        val done = sink.tiles[ModelKey.CLAUDE] as TileUpdate.Done
        assertEquals(ParsedAnswer.LongText("Because it is cheaper"), done.answer)
    }

    @Test
    fun noModelsSelectedStillReadsTheQuestion() = runTest {
        val store = FakeStore()
        val sink = RecordingSink()
        cycle(FakeReader(ImageReadResult.Success(question)), FakeRunner(), store, FakePhotos())
            .run(input(), sink)
        assertEquals(1, store.created.size)
        assertEquals(question, sink.newQuestion)
    }
}
