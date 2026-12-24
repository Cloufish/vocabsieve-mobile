package app.vsmobile.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.TypeConverter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class NoteStatusConverters {
    @TypeConverter fun fromStatus(status: NoteStatus): String = status.name
    @TypeConverter fun toStatus(name: String): NoteStatus = NoteStatus.valueOf(name)
}

data class StatusCount(val status: NoteStatus, val count: Int)

@Dao
interface NoteDao {
    @Insert
    suspend fun insert(n: NoteEntity): Long

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun get(id: Long): NoteEntity?

    @Query("SELECT status, COUNT(*) AS count FROM notes GROUP BY status")
    fun observeStatusCounts(): Flow<List<StatusCount>>

    fun observeCounts(): Flow<Map<NoteStatus, Int>> =
        observeStatusCounts().map { rows -> rows.associate { it.status to it.count } }

    @Query("SELECT * FROM notes WHERE status = 'SENT' ORDER BY updatedAt DESC, id DESC LIMIT 1")
    fun observeLastSent(): Flow<NoteEntity?>

    @Query("SELECT id FROM notes WHERE status IN ('PENDING', 'FAILED') ORDER BY id")
    suspend fun pendingIds(): List<Long>

    /** For automatic drains: pending notes, and failed ones only while they have had fewer than [maxAttempts] tries. */
    @Query("SELECT id FROM notes WHERE status = 'PENDING' OR (status = 'FAILED' AND attempts < :maxAttempts) ORDER BY id")
    suspend fun autoRetryIds(maxAttempts: Int): List<Long>

    /** Atomically takes a PENDING/FAILED note for sending; returns 0 if someone else already has it. */
    @Query("UPDATE notes SET status = 'SENDING', attempts = attempts + 1, updatedAt = :now WHERE id = :id AND status IN ('PENDING', 'FAILED')")
    suspend fun claim(id: Long, now: Long): Int

    @Query("UPDATE notes SET status = 'SENT', ankiNoteId = :ankiNoteId, lastError = NULL, updatedAt = :now WHERE id = :id AND status = 'SENDING'")
    suspend fun markSent(id: Long, ankiNoteId: Long, now: Long): Int

    @Query("UPDATE notes SET status = 'FAILED', lastError = :error, updatedAt = :now WHERE id = :id AND status = 'SENDING'")
    suspend fun markFailed(id: Long, error: String, now: Long): Int

    /** Gives a claimed note back (SENDING to PENDING), e.g. when Anki was unreachable; a no-op for any other state. */
    @Query("UPDATE notes SET status = 'PENDING', updatedAt = :now WHERE id = :id AND status = 'SENDING'")
    suspend fun release(id: Long, now: Long): Int

    /** Run at app start: a SENDING note means the process died mid-send. */
    @Query("UPDATE notes SET status = 'PENDING', updatedAt = :now WHERE status = 'SENDING'")
    suspend fun resetSending(now: Long)

    @Query("SELECT lastError FROM notes WHERE status = 'FAILED' AND lastError IS NOT NULL ORDER BY updatedAt DESC, id DESC LIMIT 1")
    fun observeLatestError(): Flow<String?>

    /** When each note mined since [since] (epoch ms) was added, for the daily card counts. */
    @Query("SELECT createdAt FROM notes WHERE createdAt >= :since")
    fun observeCreatedSince(since: Long): Flow<List<Long>>

    /** The newest [limit] mined notes, for the card list. */
    @Query("SELECT * FROM notes ORDER BY createdAt DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<NoteEntity>>
}
