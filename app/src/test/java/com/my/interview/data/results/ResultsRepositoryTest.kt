package com.my.interview.data.results

import com.my.interview.data.db.ModelAnswer
import com.my.interview.data.db.QuestionRecord
import com.my.interview.data.db.RecordDao
import com.my.interview.data.db.RecordWithAnswers
import com.my.interview.data.db.SyncStatus
import com.my.interview.data.sync.SyncApi
import com.my.interview.data.sync.SyncPayload
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** In-memory stand-in for the Room DAO. */
private class FakeDao : RecordDao {
    val records = mutableListOf<QuestionRecord>()
    val answers = mutableListOf<ModelAnswer>()

    private fun rows() = records.map { r -> RecordWithAnswers(r, answers.filter { it.recordId == r.id }) }

    override suspend fun insertRecord(record: QuestionRecord): Long {
        records += record
        return record.id
    }

    override suspend fun upsertAnswer(answer: ModelAnswer) {
        answers.removeAll { it.recordId == answer.recordId && it.modelKey == answer.modelKey }
        answers += answer
    }

    override fun observeAll(): Flow<List<RecordWithAnswers>> = flowOf(rows().sortedByDescending { it.record.createdAt })
    override fun observeSearch(pattern: String): Flow<List<RecordWithAnswers>> = flowOf(rows())
    override suspend fun getById(id: Long) = rows().firstOrNull { it.record.id == id }
    override fun observeById(id: Long): Flow<RecordWithAnswers?> = flowOf(rows().firstOrNull { it.record.id == id })
    override fun observePendingCount(): Flow<Int> = flowOf(records.count { it.syncStatus != SyncStatus.SYNCED })
    override suspend fun getLatest() = rows().maxByOrNull { it.record.createdAt }
    override suspend fun getPendingSync() = rows().filter { it.record.syncStatus != SyncStatus.SYNCED }

    override suspend fun updateSyncStatus(ids: List<Long>, status: String, error: String?) {
        records.replaceAll { if (it.id in ids) it.copy(syncStatus = status, syncError = error) else it }
    }

    override suspend fun deleteById(id: Long) {
        records.removeAll { it.id == id }
        answers.removeAll { it.recordId == id }
    }
}

class ResultsRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var dao: FakeDao
    private lateinit var repo: ResultsRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        dao = FakeDao()
        repo = ResultsRepository(
            dao = dao,
            sync = SyncApi(OkHttpClient(), server.url("/sync").toString(), apiKey = "sync-key", timeoutSec = 5),
            fileName = { path -> path?.substringAfterLast('/')?.let { "IMG_$it.jpg" } },
        )
    }

    @After
    fun tearDown() = server.close()

    private fun record(id: Long, status: String = SyncStatus.NEW, question: String = "Question $id?") = QuestionRecord(
        id = id,
        createdAt = 1_767_000_000_000L + id,
        promptName = "Android Developer",
        scenario = if (id % 2 == 0L) "A scenario" else null,
        question = question,
        options = """["A. one","B. two"]""",
        questionText = "Question: $question",
        photoPath = "content://media/external/images/media/$id",
        imageAnswer = "B",
        syncStatus = status,
    )

    private fun add(r: QuestionRecord, vararg answers: Pair<String, String?>) {
        dao.records += r
        answers.forEach { (model, answer) -> dao.answers += ModelAnswer(recordId = r.id, modelKey = model, answer = answer) }
    }

    private fun ok(code: Int = 201) = MockResponse.Builder().code(code).body("""{"id":101}""").build()

    // ---- sync ----

    @Test
    fun nothingPendingMakesNoRequest() = runBlocking {
        add(record(1, SyncStatus.SYNCED))
        assertEquals(SyncOutcome.NothingToSync, repo.syncPending())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun successMarksEveryRecordSyncedAfterOneRequest() = runBlocking {
        add(record(1), "CLAUDE" to "A")
        add(record(2, SyncStatus.FAILED).copy(syncError = "old"), "GPT" to "A,C")
        server.enqueue(ok())

        val outcome = repo.syncPending()
        val request = server.takeRequest()
        val sent = JSONObject(request.body!!.utf8()).getJSONArray("records")

        assertEquals(SyncOutcome.Synced(2), outcome)
        assertEquals(1, server.requestCount)
        assertEquals("POST", request.method)
        assertEquals("sync-key", request.headers["X-API-Key"])
        assertEquals(2, sent.length())
        assertTrue(dao.records.all { it.syncStatus == SyncStatus.SYNCED && it.syncError == null })
    }

    @Test
    fun failureMarksRecordsFailedWithTheReasonAndTheyAreRetriedNextTime() = runBlocking {
        add(record(1))
        server.enqueue(MockResponse.Builder().code(500).body("""{"error":"database down"}""").build())

        val first = repo.syncPending() as SyncOutcome.Failed
        assertEquals(1, first.count)
        assertTrue(first.message.startsWith("HTTP 500"))
        assertEquals(SyncStatus.FAILED, dao.records.single().syncStatus)
        assertTrue(dao.records.single().syncError!!.startsWith("HTTP 500"))

        server.enqueue(ok())
        assertEquals(SyncOutcome.Synced(1), repo.syncPending())
        assertEquals(SyncStatus.SYNCED, dao.records.single().syncStatus)
        assertNull(dao.records.single().syncError)
    }

    @Test
    fun alreadySyncedRecordsAreNotSentAgain() = runBlocking {
        add(record(1, SyncStatus.SYNCED))
        add(record(2))
        server.enqueue(ok())

        repo.syncPending()
        val sent = JSONObject(server.takeRequest().body!!.utf8()).getJSONArray("records")

        assertEquals(1, sent.length())
        assertEquals(2, sent.getJSONObject(0).getInt("id"))
    }

    @Test
    fun unreachableServerMarksRecordsFailed() = runBlocking {
        add(record(1))
        server.close()
        val outcome = repo.syncPending()
        assertTrue(outcome is SyncOutcome.Failed)
        assertEquals(SyncStatus.FAILED, dao.records.single().syncStatus)
    }

    @Test
    fun missingSyncUrlFailsClearly() = runBlocking {
        val noUrl = ResultsRepository(dao, SyncApi(OkHttpClient(), "", ""), fileName = { null })
        add(record(1))
        val outcome = noUrl.syncPending() as SyncOutcome.Failed
        assertTrue(outcome.message.contains("SYNC_URL"))
    }

    // ---- payload ----

    @Test
    fun payloadHasEveryFieldInTheFixedModelOrder() {
        val rows = listOf(
            RecordWithAnswers(
                record(2),
                listOf(
                    ModelAnswer(1, 2, "GEMINI", "C"),
                    ModelAnswer(2, 2, "CLAUDE", "A,C"),
                    ModelAnswer(3, 2, "OTHER", null),
                ),
            ),
        )
        val json = JSONObject(SyncPayload.build(rows) { path -> path?.substringAfterLast('/')?.let { "IMG_$it.jpg" } })
        val r = json.getJSONArray("records").getJSONObject(0)

        assertEquals(2, r.getInt("id"))
        assertTrue(r.getString("createdAt").endsWith("Z"))
        assertEquals("Android Developer", r.getString("promptName"))
        assertEquals("A scenario", r.getString("scenario"))
        assertEquals("Question 2?", r.getString("question"))
        assertEquals(2, r.getJSONArray("options").length())
        assertEquals("IMG_2.jpg", r.getString("photoFile"))
        assertEquals("B", r.getString("imageAnswer"))
        val answers = r.getJSONArray("answers")
        assertEquals(listOf("CLAUDE", "GEMINI", "OTHER"), (0 until answers.length()).map { answers.getJSONObject(it).getString("model") })
        assertEquals("A,C", answers.getJSONObject(0).getString("answer"))
        assertTrue(answers.getJSONObject(2).isNull("answer"))
    }

    @Test
    fun missingScenarioAndPhotoBecomeNull() {
        val row = RecordWithAnswers(record(1).copy(photoPath = null), emptyList())
        val r = JSONObject(SyncPayload.build(listOf(row)) { null }).getJSONArray("records").getJSONObject(0)
        assertTrue(r.isNull("scenario"))
        assertTrue(r.isNull("photoFile"))
        assertEquals(0, r.getJSONArray("answers").length())
    }

    // ---- delete, undo, search ----

    @Test
    fun deleteRemovesTheRecordAndItsAnswersAndUndoPutsEverythingBack() = runBlocking {
        add(record(5, SyncStatus.SYNCED), "CLAUDE" to "B", "GPT" to "D")
        val row = dao.getById(5)!!

        repo.delete(row)
        assertTrue(dao.records.isEmpty())
        assertTrue(dao.answers.isEmpty())

        repo.restore(row)
        val back = dao.getById(5)!!
        assertEquals(row.record, back.record)
        assertEquals(SyncStatus.SYNCED, back.record.syncStatus)
        assertEquals(setOf("CLAUDE" to "B", "GPT" to "D"), back.answers.map { it.modelKey to it.answer }.toSet())
    }

    @Test
    fun searchPatternTakesSpecialCharactersLiterally() {
        assertEquals("%pods%", ResultsRepository.likePattern("  pods "))
        assertEquals("%100\\% sure%", ResultsRepository.likePattern("100% sure"))
        assertEquals("%a\\_b%", ResultsRepository.likePattern("a_b"))
        assertEquals("%c\\\\d%", ResultsRepository.likePattern("c\\d"))
    }
}
