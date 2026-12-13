package app.vsmobile.ui.mining

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import app.vsmobile.AppContainer
import app.vsmobile.anki.NewNote
import app.vsmobile.data.NoteStatus
import app.vsmobile.lang.languageInfo
import app.vsmobile.lang.normalizeWord
import app.vsmobile.mining.cutClip
import app.vsmobile.settings.AnkiPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private const val MAX_COVER_EDGE = 1600

/** Builds the sheet's view model from the app's singletons. */
class MiningViewModelFactory(
    private val request: MiningRequest,
    private val container: AppContainer,
    context: Context,
) : ViewModelProvider.Factory {
    private val appContext = context.applicationContext

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = MiningViewModel(request, deps()) as T

    private fun deps(): MiningDeps {
        val clips = File(appContext.cacheDir, "clips")
        val mp3Uri = request.book.chapters.getOrNull(request.chapterIndex)?.mp3Uri
        return MiningDeps(
            miningPrefs = { container.miningSettings.prefs.first() },
            ankiPrefs = { container.ankiSettings.prefs.first() },
            profile = {
                val p = container.profileStore.active.first()
                MiningProfile(languageInfo(p.lang), p.translateTo, container.lemmatizers.forLanguage(p.lang), p.id)
            },
            plainLemma = { profile, word ->
                val w = normalizeWord(word).ifEmpty { word }
                profile.lemmatizer?.lemmas(w)?.firstOrNull()
            },
            lookup = { profile, names, word, tokens, policy, useLemma ->
                container.dictionaryLookup.lookupGroup(
                    names, word, tokens, policy, profile.language, profile.translateTo, profile.lemmatizer, useLemma,
                )
            },
            cut = { start, end, out ->
                val uri = mp3Uri ?: throw IOException("No audio for this chapter")
                cutClip(
                    { appContext.contentResolver.openInputStream(Uri.parse(uri)) ?: throw IOException("Can't open audio") },
                    start, end, out,
                )
            },
            prepareCover = { uri, quality -> withContext(Dispatchers.IO) { writeCover(uri, quality, File(clips, "cover.jpg")) } },
            outbox = object : MiningOutbox {
                override suspend fun enqueue(draft: app.vsmobile.mining.NoteDraft, anki: AnkiPrefs, deck: String, allowDuplicate: Boolean, profileId: String?) =
                    container.outbox.enqueue(draft, anki, deck, allowDuplicate, profileId)
                override suspend fun checkDuplicate(note: NewNote) = container.outbox.checkDuplicate(note)
            },
            bookPrefs = container.database.bookPrefsDao(),
            deckNames = { container.ankiConnect.deckNames().getOrNull() },
            connection = { container.statusMonitor.status.value.conn },
            lastSentNoteId = {
                container.database.noteDao().observeLastSent().first()?.takeIf { it.status == NoteStatus.SENT }?.ankiNoteId
            },
            openNote = { id -> container.ankiConnect.guiBrowse("nid:$id") },
            clipFile = File(clips, "current.mp3"),
        )
    }

    private fun writeCover(uri: String, quality: Int, dst: File): File? {
        val resolver = appContext.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_COVER_EDGE || bounds.outHeight / sample > MAX_COVER_EDGE) sample *= 2
        val bitmap = resolver.openInputStream(Uri.parse(uri))?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        dst.parentFile?.mkdirs()
        val ok = dst.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(1, 100), it) }
        bitmap.recycle()
        return dst.takeIf { ok }
    }
}
