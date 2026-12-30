package com.my.interview

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.my.interview.data.db.AppDatabase
import com.my.interview.data.db.ModelAnswer
import com.my.interview.data.db.QuestionRecord
import com.my.interview.data.db.RecordDao
import com.my.interview.data.db.SyncStatus
import com.my.interview.data.results.ResultsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the real Room queries against an in-memory database (it never touches the app's saved data). */
@RunWith(AndroidJUnit4::class)
class RecordDaoTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: RecordDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.recordDao()
    }

    @After
    fun tearDown() = db.close()

    private fun record(question: String, at: Long, status: String = SyncStatus.NEW) = QuestionRecord(
        createdAt = at, promptName = "P", scenario = null, question = question,
        options = """["A. x","B. y"]""", questionText = "Question: $question",
        photoPath = null, imageAnswer = "A", syncStatus = status,
    )

    @Test
    fun listIsNewestFirstAndCarriesAnswers() = runBlocking {
        val older = dao.insertRecord(record("older", 1_000))
        val newer = dao.insertRecord(record("newer", 2_000))
        dao.upsertAnswer(ModelAnswer(recordId = newer, modelKey = "CLAUDE", answer = "B"))

        val rows = dao.observeAll().first()
        assertEquals(listOf("newer", "older"), rows.map { it.record.question })
        assertEquals(listOf("B"), rows.first().answers.map { it.answer })
        assertEquals(older, rows.last().record.id)
    }

    @Test
    fun searchMatchesPartsOfTheQuestionIgnoringCase() = runBlocking {
        dao.insertRecord(record("Which Kubernetes feature scales pods?", 1))
        dao.insertRecord(record("What is a PersistentVolumeClaim?", 2))

        val found = dao.observeSearch(ResultsRepository.likePattern("KUBERNETES")).first()
        assertEquals(listOf("Which Kubernetes feature scales pods?"), found.map { it.record.question })
        assertEquals(0, dao.observeSearch(ResultsRepository.likePattern("zzz")).first().size)
    }

    @Test
    fun percentAndUnderscoreInSearchAreTakenLiterally() = runBlocking {
        dao.insertRecord(record("Is it 100% sure?", 1))
        dao.insertRecord(record("Plain question", 2))
        dao.insertRecord(record("snake_case name", 3))

        assertEquals(1, dao.observeSearch(ResultsRepository.likePattern("100%")).first().size)
        assertEquals(1, dao.observeSearch(ResultsRepository.likePattern("_")).first().size)
        assertEquals(1, dao.observeSearch(ResultsRepository.likePattern("%")).first().size)
    }

    @Test
    fun deletingARecordDeletesItsAnswers() = runBlocking {
        val id = dao.insertRecord(record("q", 1))
        dao.upsertAnswer(ModelAnswer(recordId = id, modelKey = "GPT", answer = "A"))
        dao.deleteById(id)
        assertNull(dao.getById(id))
        assertEquals(0, db.query("SELECT COUNT(*) FROM model_answer", null).use { it.moveToFirst(); it.getInt(0) })
    }

    @Test
    fun savingAnAnswerTwiceKeepsOneRowPerModel() = runBlocking {
        val id = dao.insertRecord(record("q", 1))
        dao.upsertAnswer(ModelAnswer(recordId = id, modelKey = "GPT", answer = "A"))
        dao.upsertAnswer(ModelAnswer(recordId = id, modelKey = "GPT", answer = "C"))
        assertEquals(listOf("C"), dao.getById(id)!!.answers.map { it.answer })
    }

    @Test
    fun pendingCountAndStatusUpdatesFollowSync() = runBlocking {
        val a = dao.insertRecord(record("a", 1))
        val b = dao.insertRecord(record("b", 2, SyncStatus.FAILED))
        val c = dao.insertRecord(record("c", 3, SyncStatus.SYNCED))
        assertEquals(2, dao.observePendingCount().first())
        assertEquals(listOf(a, b), dao.getPendingSync().map { it.record.id })

        dao.updateSyncStatus(listOf(a, b), SyncStatus.SYNCED, null)
        assertEquals(0, dao.observePendingCount().first())

        dao.updateSyncStatus(listOf(c), SyncStatus.FAILED, "HTTP 500")
        assertEquals("HTTP 500", dao.getById(c)!!.record.syncError)
        assertEquals(1, dao.observePendingCount().first())
    }

    @Test
    fun latestIsTheNewestRecord() = runBlocking {
        dao.insertRecord(record("first", 10))
        dao.insertRecord(record("second", 20))
        assertEquals("second", dao.getLatest()!!.record.question)
    }

    @Test
    fun aDeletedRecordCanBeRestoredWithTheSameId() = runBlocking {
        val id = dao.insertRecord(record("restore me", 5, SyncStatus.SYNCED))
        dao.upsertAnswer(ModelAnswer(recordId = id, modelKey = "CLAUDE", answer = "D"))
        val row = dao.getById(id)!!

        dao.deleteById(id)
        dao.insertRecord(row.record)
        row.answers.forEach { dao.upsertAnswer(it) }

        val back = dao.getById(id)!!
        assertEquals("restore me", back.record.question)
        assertEquals(SyncStatus.SYNCED, back.record.syncStatus)
        assertEquals(listOf("D"), back.answers.map { it.answer })
    }
}
