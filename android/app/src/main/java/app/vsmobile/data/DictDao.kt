package app.vsmobile.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DictDao {
    @Insert suspend fun insertDictionary(d: DictionaryEntity): Long

    @Insert suspend fun insertEntries(entries: List<DictEntryEntity>)

    /** Entries of one dictionary for [key], in insertion (file) order. */
    @Query("SELECT * FROM dict_entries WHERE dictId = :dictId AND `key` = :key ORDER BY id")
    suspend fun entries(dictId: Long, key: String): List<DictEntryEntity>

    /** Like [entries], restricted to rows with id <= [maxId] (the rows that existed at some earlier point). */
    @Query("SELECT * FROM dict_entries WHERE dictId = :dictId AND `key` = :key AND id <= :maxId ORDER BY id")
    suspend fun entriesUpTo(dictId: Long, key: String, maxId: Long): List<DictEntryEntity>

    /** True when any of [dictIds] has an entry for [key] (already trimmed and lowercased); one probe of the (dictId, key) index. */
    @Query("SELECT EXISTS(SELECT 1 FROM dict_entries WHERE dictId IN (:dictIds) AND `key` = :key LIMIT 1)")
    suspend fun hasKey(dictIds: List<Long>, key: String): Boolean

    @Query("SELECT MAX(id) FROM dict_entries WHERE dictId = :dictId")
    suspend fun maxEntryId(dictId: Long): Long?

    @Query("SELECT * FROM dictionaries WHERE complete = 1 ORDER BY name")
    fun observeComplete(): Flow<List<DictionaryEntity>>

    @Query("UPDATE dictionaries SET lang = :lang WHERE id = :id")
    suspend fun setLang(id: Long, lang: String?)

    @Query("SELECT * FROM dictionaries WHERE name = :name AND complete = 1")
    suspend fun getByName(name: String): DictionaryEntity?

    @Query("DELETE FROM dictionaries WHERE id = :id")
    suspend fun deleteDictionary(id: Long)

    @Query("SELECT COUNT(*) FROM dictionaries WHERE complete = 0")
    suspend fun countIncomplete(): Int

    @Query("DELETE FROM dictionaries WHERE complete = 0")
    suspend fun deleteIncomplete()

    @Query("UPDATE dictionaries SET name = :name, entryCount = :count, complete = 1 WHERE id = :id")
    suspend fun markComplete(id: Long, name: String, count: Int)
}

/** Removes every dictionary left incomplete by a crash or kill (cascades to its entries); returns how many. */
suspend fun DictDao.cleanupIncomplete(): Int = countIncomplete().also { deleteIncomplete() }
