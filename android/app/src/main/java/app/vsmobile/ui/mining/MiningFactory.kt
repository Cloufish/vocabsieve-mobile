package app.vsmobile.ui.mining

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import app.vsmobile.AppContainer
import app.vsmobile.anki.NewNote
import app.vsmobile.data.NoteStatus
import app.vsmobile.lang.languageInfo
import app.vsmobile.lang.normalizeWord
import app.vsmobile.lang.plainLemma
import app.vsmobile.mining.cutClip
import app.vsmobile.settings.AnkiPrefs
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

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
            processing = { MiningProcessing(container.processingSettings.rules.first(), container.processingSettings.processing.first()) },
            profile = {
                val p = container.profileStore.active.first()
                MiningProfile(languageInfo(p.lang), p.translateTo, container.lemmatizers.forLanguage(p.lang), p.id)
            },
            plainLemma = { profile, word ->
                val w = normalizeWord(word).ifEmpty { word }
                profile.lemmatizer?.plainLemma(w)
            },
            freqRank = { profile, list, word, lemmatize ->
                val w = normalizeWord(word).ifEmpty { word }
                val lemmas = if (lemmatize) profile.lemmatizer?.lemmas(w).orEmpty() else emptyList()
                container.frequencyLists.rank(list, w, lemmas, lemmatize)
            },
            pronounce = { profile, enabled, word, policy ->
                val w = normalizeWord(word).ifEmpty { word }
                container.pronunciationLookup.lookup(enabled, w, profile.lemmatizer?.lemmas(w).orEmpty(), policy, profile.language.code)
            },
            downloadPron = { container.fetchPronunciation(it) },
            // In appScope so closing the sheet at once still records the lookup; the sheet never waits for it.
            recordLookup = { profile, word ->
                container.appScope.launch {
                    try {
                        val lang = profile.language.code
                        container.wordKeysFor(lang).key(word)?.let { container.trackingStore.recordLookup(lang, it) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("MiningViewModelFactory", "Could not record the lookup of \"$word\"", e)
                    }
                }
            },
            lookup = { profile, names, word, tokens, policy, useLemma, policyFor ->
                container.dictionaryLookup.lookupGroup(
                    names, word, tokens, policy, profile.language, profile.translateTo, profile.lemmatizer, useLemma, policyFor,
                )
            },
            cut = { start, end, out ->
                val uri = mp3Uri ?: throw IOException("No audio for this chapter")
                cutClip(
                    { appContext.contentResolver.openInputStream(Uri.parse(uri)) ?: throw IOException("Can't open audio") },
                    start, end, out,
                )
            },
            prepareCover = { uri, format, quality -> withContext(Dispatchers.IO) { writeCover(appContext.contentResolver, uri, format, quality, clips) } },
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
            appScope = container.appScope,
        )
    }
}
