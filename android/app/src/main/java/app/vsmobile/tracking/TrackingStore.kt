package app.vsmobile.tracking

import androidx.room.withTransaction
import app.vsmobile.data.AnkiRefresh
import app.vsmobile.data.AnkiWord
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.LookupRow
import app.vsmobile.data.SeenCue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** The evidence tables. [today] is the local epoch day, so a lookup counts once per calendar day. */
class TrackingStore(private val db: AppDatabase, private val today: () -> Long) {
    private val dao = db.trackingDao()
    private val _version = MutableStateFlow(0)

    /** Bumped by [recordLookup] (when new), [replaceAnki] and [addAnki], not by [recordSeen]: colours change only on these. */
    val version: StateFlow<Int> = _version

    /** Counts [keys] for the cue; false (and nothing changes) when the cue was counted before. */
    suspend fun recordSeen(lang: String, bookId: String, chapter: String, startMs: Long, keys: List<String>): Boolean =
        db.withTransaction {
            if (dao.insertCue(SeenCue(lang, bookId, chapter, startMs)) == -1L) return@withTransaction false
            for ((lemma, n) in keys.groupingBy { it }.eachCount()) {
                dao.ensureSeen(lang, lemma)
                dao.addSeen(lang, lemma, n)
            }
            true
        }

    suspend fun recordLookup(lang: String, key: String) {
        if (dao.insertLookup(LookupRow(lang, key, today())) != -1L) _version.update { it + 1 }
    }

    /** Local evidence of [lang] merged with [profileId]'s Anki counts; with a null [profileId], the local evidence alone. */
    suspend fun records(lang: String, profileId: String?): Map<String, WordRecord> {
        val out = HashMap<String, WordRecord>()
        for (s in dao.seen(lang)) out[s.lemma] = WordRecord(seen = s.n)
        for (l in dao.lookups(lang)) out[l.lemma] = (out[l.lemma] ?: WordRecord()).copy(lookups = l.n)
        for (a in if (profileId == null) emptyList() else dao.ankiWords(profileId)) {
            out[a.lemma] = (out[a.lemma] ?: WordRecord()).copy(
                matureTgt = a.matureTgt, matureCtx = a.matureCtx, youngTgt = a.youngTgt, youngCtx = a.youngCtx,
                newTgt = a.newTgt, newCtx = a.newCtx,
            )
        }
        return out
    }

    /** Replaces [AnkiRefresh.profileId]'s counts and refresh row as one transaction. */
    suspend fun replaceAnki(refresh: AnkiRefresh, counts: Map<String, WordRecord>) {
        db.withTransaction {
            dao.deleteAnkiWords(refresh.profileId)
            dao.insertAnkiWords(counts.map { (lemma, r) -> ankiWord(refresh.profileId, lemma, r) })
            dao.putRefresh(refresh)
        }
        _version.update { it + 1 }
    }

    /** Adds the words of a note that was just added to Anki; the next [replaceAnki] counts them properly. */
    suspend fun addAnki(profileId: String, counts: Map<String, WordRecord>) {
        if (counts.isEmpty()) return
        db.withTransaction {
            val old = dao.ankiWords(profileId).filter { it.lemma in counts }.associateBy { it.lemma }
            dao.putAnkiWords(counts.map { (lemma, r) ->
                val o = old[lemma]?.let { WordRecord(0, 0, it.matureTgt, it.matureCtx, it.youngTgt, it.youngCtx, it.newTgt, it.newCtx) }
                ankiWord(profileId, lemma, if (o == null) r else add(o, r))
            })
        }
        _version.update { it + 1 }
    }

    private fun ankiWord(profileId: String, lemma: String, r: WordRecord) =
        AnkiWord(profileId, lemma, r.matureTgt, r.matureCtx, r.youngTgt, r.youngCtx, r.newTgt, r.newCtx)

    fun observeRefresh(profileId: String): Flow<AnkiRefresh?> = dao.observeRefresh(profileId)

    suspend fun refresh(profileId: String): AnkiRefresh? = dao.refresh(profileId)

    /** Drops the Anki data of every profile not in [keep] (profiles that were deleted). */
    suspend fun deleteOtherProfiles(keep: Set<String>) {
        db.withTransaction {
            dao.deleteAnkiWordsExcept(keep)
            dao.deleteRefreshesExcept(keep)
        }
    }
}
