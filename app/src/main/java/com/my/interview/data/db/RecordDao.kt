package com.my.interview.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface RecordDao {

    @Insert
    suspend fun insertRecord(record: QuestionRecord): Long

    /** Insert or replace the answer of one model for one record. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnswer(answer: ModelAnswer)

    @Transaction
    @Query("SELECT * FROM question_record ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<RecordWithAnswers>>

    /** `pattern` must already be a LIKE pattern, for example `%text%`. */
    @Transaction
    @Query("SELECT * FROM question_record WHERE question LIKE :pattern ESCAPE '\\' ORDER BY createdAt DESC")
    fun observeSearch(pattern: String): Flow<List<RecordWithAnswers>>

    @Transaction
    @Query("SELECT * FROM question_record WHERE id = :id")
    suspend fun getById(id: Long): RecordWithAnswers?

    @Transaction
    @Query("SELECT * FROM question_record WHERE id = :id")
    fun observeById(id: Long): Flow<RecordWithAnswers?>

    @Query("SELECT COUNT(*) FROM question_record WHERE syncStatus IN ('NEW', 'FAILED')")
    fun observePendingCount(): Flow<Int>

    @Transaction
    @Query("SELECT * FROM question_record ORDER BY createdAt DESC, id DESC LIMIT 1")
    suspend fun getLatest(): RecordWithAnswers?

    @Transaction
    @Query("SELECT * FROM question_record WHERE syncStatus IN ('NEW', 'FAILED') ORDER BY createdAt ASC")
    suspend fun getPendingSync(): List<RecordWithAnswers>

    @Query("UPDATE question_record SET syncStatus = :status, syncError = :error WHERE id IN (:ids)")
    suspend fun updateSyncStatus(ids: List<Long>, status: String, error: String?)

    @Query("DELETE FROM question_record WHERE id = :id")
    suspend fun deleteById(id: Long)
}
