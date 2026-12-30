package com.my.interview.data.db

import com.my.interview.data.model.ModelKey
import com.my.interview.domain.NewQuestion
import com.my.interview.domain.QuestionStore
import com.my.interview.domain.StoredQuestion
import org.json.JSONArray

class RecordRepository(
    private val dao: RecordDao,
    private val clock: () -> Long = System::currentTimeMillis,
) : QuestionStore {

    override suspend fun latest(): StoredQuestion? = dao.getLatest()?.let { row ->
        val options = runCatching {
            val array = JSONArray(row.record.options)
            (0 until array.length()).map { array.getString(it) }
        }.getOrDefault(emptyList())
        StoredQuestion(
            recordId = row.record.id,
            scenario = row.record.scenario,
            question = row.record.question,
            options = options,
            answers = row.answers.mapNotNull { a ->
                ModelKey.entries.firstOrNull { it.name == a.modelKey }?.let { it to a.answer }
            }.toMap(),
        )
    }

    override suspend fun create(new: NewQuestion): Long {
        val q = new.question
        return dao.insertRecord(
            QuestionRecord(
                createdAt = clock(),
                promptName = new.promptName,
                scenario = q.scenario.ifBlank { null },
                question = q.question,
                options = JSONArray(q.options).toString(),
                questionText = q.block(),
                photoPath = new.photoPath,
                imageAnswer = q.answer.ifBlank { null },
            ),
        )
    }

    override suspend fun saveAnswer(recordId: Long, model: ModelKey, answer: String) {
        dao.upsertAnswer(ModelAnswer(recordId = recordId, modelKey = model.name, answer = answer))
    }
}
