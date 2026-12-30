package com.my.interview.data.results

import com.my.interview.data.db.RecordDao
import com.my.interview.data.db.RecordWithAnswers
import com.my.interview.data.db.SyncStatus
import com.my.interview.data.prompt.ApiResult
import com.my.interview.data.sync.SyncApi
import com.my.interview.data.sync.SyncPayload
import kotlinx.coroutines.flow.Flow

sealed interface SyncOutcome {
    data object NothingToSync : SyncOutcome
    data class Synced(val count: Int) : SyncOutcome
    data class Failed(val count: Int, val message: String) : SyncOutcome
}

/** Everything the Results screens do with stored questions: list, search, delete, undo and sync. */
class ResultsRepository(
    private val dao: RecordDao,
    private val sync: SyncApi,
    private val fileName: (String?) -> String?,
) {
    fun observe(query: String): Flow<List<RecordWithAnswers>> =
        if (query.isBlank()) dao.observeAll() else dao.observeSearch(likePattern(query))

    fun observeRecord(id: Long): Flow<RecordWithAnswers?> = dao.observeById(id)

    fun observePendingCount(): Flow<Int> = dao.observePendingCount()

    /** Removes the record and its answers. The photo file stays in the gallery. */
    suspend fun delete(row: RecordWithAnswers) = dao.deleteById(row.record.id)

    /** Puts a deleted record back exactly as it was (same id, same sync status). */
    suspend fun restore(row: RecordWithAnswers) {
        dao.insertRecord(row.record)
        row.answers.forEach { dao.upsertAnswer(it) }
    }

    /** Sends every New and Failed record in one request and marks them all by the result. */
    suspend fun syncPending(): SyncOutcome {
        val pending = dao.getPendingSync()
        if (pending.isEmpty()) return SyncOutcome.NothingToSync
        val ids = pending.map { it.record.id }
        return when (val result = sync.post(SyncPayload.build(pending, fileName))) {
            is ApiResult.Ok -> {
                dao.updateSyncStatus(ids, SyncStatus.SYNCED, null)
                SyncOutcome.Synced(ids.size)
            }
            is ApiResult.Fail -> {
                dao.updateSyncStatus(ids, SyncStatus.FAILED, result.message)
                SyncOutcome.Failed(ids.size, result.message)
            }
        }
    }

    companion object {
        /** LIKE pattern for "contains [text]" where %, _ and \ in the text are taken literally. */
        fun likePattern(text: String): String {
            val escaped = text.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
            return "%$escaped%"
        }
    }
}
