package com.my.interview.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

object SyncStatus {
    const val NEW = "NEW"
    const val SYNCED = "SYNCED"
    const val FAILED = "FAILED"
}

/** One row per accepted question. */
@Entity(tableName = "question_record")
data class QuestionRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val promptName: String,
    val scenario: String?,
    val question: String,
    /** JSON array of option strings, original order and letters. */
    val options: String,
    /** The question block exactly as sent to the models. */
    val questionText: String,
    val photoPath: String?,
    val imageAnswer: String?,
    val syncStatus: String = SyncStatus.NEW,
    val syncError: String? = null,
)

/** One row per selected model per record. `answer` is null while waiting or when the model failed. */
@Entity(
    tableName = "model_answer",
    foreignKeys = [
        ForeignKey(
            entity = QuestionRecord::class,
            parentColumns = ["id"],
            childColumns = ["recordId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["recordId", "modelKey"], unique = true)],
)
data class ModelAnswer(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recordId: Long,
    val modelKey: String,
    val answer: String?,
)

data class RecordWithAnswers(
    @Embedded val record: QuestionRecord,
    @Relation(parentColumn = "id", entityColumn = "recordId")
    val answers: List<ModelAnswer>,
)
