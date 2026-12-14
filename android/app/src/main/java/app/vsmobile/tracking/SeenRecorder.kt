package app.vsmobile.tracking

import android.util.Log
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.lang.languageInfo
import app.vsmobile.transcript.Cue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** A chapter as the player names it: the book's id and the chapter's base name (the media item title). */
data class ChapterKey(val bookId: String, val chapterName: String)

/**
 * Feeds heard sentences to the evidence store. Called from the playback service's main thread with player state;
 * everything slow (loading the transcript, computing keys, writing) runs in [scope], so a call never waits. A chapter
 * is counted under the language the profile had when it was loaded. Failures are logged and never reach the caller.
 */
class SeenRecorder(
    private val scope: CoroutineScope,
    private val language: suspend () -> String,
    private val keysFor: suspend (lang: String) -> WordKeys,
    /** The chapter's cues, or null when it has no readable transcript. */
    private val cuesFor: suspend (bookId: String, chapterName: String) -> List<Cue>?,
    private val record: suspend (lang: String, bookId: String, chapter: String, startMs: Long, keys: List<String>) -> Boolean,
    private val clock: () -> Long,
    private val log: (message: String, e: Throwable) -> Unit = { m, e -> Log.w("SeenRecorder", m, e) },
) {
    private class Chapter(val key: ChapterKey) {
        val heard = HeardCues()
        var lang: String? = null
        var keys: WordKeys? = null
        /** False for CJK, a missing transcript and failures: nothing is counted; the next play start tries to load again. */
        var counting = true
        var loading = false
    }

    private var current: Chapter? = null
    private var lastCallAt = 0L

    /** Once a second: [chapter] is what the player has loaded (null for nothing), at [positionMs] and [speed]. */
    @Synchronized fun tick(chapter: ChapterKey?, isPlaying: Boolean, positionMs: Long, speed: Float) {
        val ch = enter(chapter) ?: return
        val now = clock()
        if (isPlaying && ch.counting) write(ch, ch.heard.onPlaying(positionMs, speed, now - lastCallAt))
        lastCallAt = now
    }

    /** Playback started or resumed (buffering, focus and seeks included) at [positionMs]. */
    @Synchronized fun onPlayStart(chapter: ChapterKey?, positionMs: Long) {
        val known = chapter != null && current?.key == chapter
        val ch = enter(chapter) ?: return
        ch.heard.onPlayStart(positionMs)
        // Nothing loaded (a profile switch, a transcript added later): try again, once per play start.
        if (known && ch.keys == null && !ch.loading) { ch.counting = true; load(ch) }
        lastCallAt = clock()
    }

    @Synchronized fun onPaused(chapter: ChapterKey?, positionMs: Long) {
        val ch = enter(chapter) ?: return
        if (ch.counting) write(ch, ch.heard.onStopped(positionMs))
    }

    /**
     * A seek discontinuity from [previous] at [oldPositionMs] to [next] at [toMs]. What played up to the seek counts,
     * also when it leaves the chapter; the rest of the old chapter does not.
     */
    @Synchronized fun onSeek(previous: ChapterKey?, oldPositionMs: Long, next: ChapterKey?, toMs: Long) {
        current?.takeIf { it.key == previous && it.counting }?.let { write(it, it.heard.onStopped(oldPositionMs)) }
        val ch = enter(next) ?: return
        ch.heard.onSeek(toMs)
        lastCallAt = clock()
    }

    /** The chapter [previous] played to its end ([oldPositionMs] is where) and [next] started at [newPositionMs]. */
    @Synchronized fun onAutoTransition(previous: ChapterKey?, next: ChapterKey?, newPositionMs: Long, oldPositionMs: Long) {
        current?.takeIf { it.key == previous && it.counting }?.let {
            write(it, it.heard.onStopped(oldPositionMs) + it.heard.onChapterEnd())
        }
        current = null
        val ch = enter(next) ?: return
        ch.heard.onSeek(newPositionMs)
        lastCallAt = clock()
    }

    /** Playback ended after the last chapter, at [positionMs]. */
    @Synchronized fun onEnded(positionMs: Long) {
        val ch = current ?: return
        if (ch.counting) write(ch, ch.heard.onStopped(positionMs) + ch.heard.onChapterEnd())
    }

    /** The current chapter for [key]; a different one (another book included) starts fresh and is loaded. */
    private fun enter(key: ChapterKey?): Chapter? {
        if (key == null) { current = null; return null }
        current?.takeIf { it.key == key }?.let { return it }
        val ch = Chapter(key)
        current = ch
        lastCallAt = clock()
        load(ch)
        return ch
    }

    private fun load(ch: Chapter) {
        ch.loading = true
        scope.launch {
            try {
                val lang = language()
                if (languageInfo(lang).tokenizer == TokenizerMode.CJK) return@launch stop(ch)
                val cues = cuesFor(ch.key.bookId, ch.key.chapterName) ?: return@launch stop(ch)
                val keys = keysFor(lang)
                val credited = synchronized(this@SeenRecorder) {
                    ch.lang = lang
                    ch.keys = keys
                    ch.loading = false
                    ch.heard.setCues(cues)
                }
                write(ch, credited)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("Could not load ${ch.key} for tracking", e)
                stop(ch)
            }
        }
    }

    private fun stop(ch: Chapter) = synchronized(this) { ch.counting = false; ch.loading = false }

    private fun write(ch: Chapter, cues: List<Cue>) {
        if (cues.isEmpty()) return
        val lang = ch.lang
        val keys = ch.keys
        if (lang == null || keys == null) return
        scope.launch {
            // One failing sentence must not lose the rest of the batch.
            for (cue in cues) {
                try {
                    val k = keys.keys(cue.text)
                    if (k.isNotEmpty()) record(lang, ch.key.bookId, ch.key.chapterName, cue.startMs, k)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("Could not record the sentence at ${cue.startMs} of ${ch.key}", e)
                }
            }
        }
    }
}
