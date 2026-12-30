package app.vsmobile

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.MIGRATION_1_2
import app.vsmobile.data.MIGRATION_2_3
import app.vsmobile.data.MIGRATION_3_4
import app.vsmobile.data.MIGRATION_4_5
import app.vsmobile.data.MIGRATION_5_6
import app.vsmobile.data.MIGRATION_6_7
import app.vsmobile.data.MIGRATION_7_8
import app.vsmobile.data.MIGRATION_8_9
import app.vsmobile.data.MIGRATION_9_10
import app.vsmobile.dict.HttpUrlStream
import app.vsmobile.pron.ForvoSource
import app.vsmobile.pron.Pronunciation
import app.vsmobile.pron.PronunciationLookup
import app.vsmobile.pron.WiktionaryAudioSource
import app.vsmobile.pron.downloadPronunciation
import app.vsmobile.data.cleanupIncomplete
import app.vsmobile.dict.local.DictionaryImporter
import app.vsmobile.dict.local.DictionaryRegistry
import app.vsmobile.dict.local.ImportManager
import app.vsmobile.data.BookStateRepository
import app.vsmobile.library.LibraryCache
import app.vsmobile.library.LibraryRepository
import app.vsmobile.mining.Outbox
import app.vsmobile.playback.PlayerConnection
import app.vsmobile.anki.AnkiClient
import app.vsmobile.anki.AnkiConnect
import app.vsmobile.anki.AnkiDroidClient
import app.vsmobile.anki.HttpTransport
import app.vsmobile.anki.SwitchingAnkiClient
import app.vsmobile.settings.AnkiConnection
import app.vsmobile.dict.DictionaryLookup
import app.vsmobile.dict.HttpUrlGet
import app.vsmobile.dict.LingvaSource
import app.vsmobile.dict.WiktionarySource
import app.vsmobile.lang.Conjugations
import app.vsmobile.lang.LemmatizerRegistry
import app.vsmobile.settings.InterfaceSettings
import app.vsmobile.settings.MiningSettings
import app.vsmobile.settings.ProcessingSettings
import app.vsmobile.settings.TrackingSettings
import app.vsmobile.tracking.AnkiTracker
import app.vsmobile.tracking.Cognates
import app.vsmobile.tracking.TrackingStore
import app.vsmobile.tracking.WordKeys
import app.vsmobile.tracking.WordStates
import app.vsmobile.lang.languageInfo
import java.time.LocalDate
import app.vsmobile.settings.AnkiSettings
import app.vsmobile.settings.PlayerSettings
import app.vsmobile.settings.ProfileStore
import app.vsmobile.status.StatusMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import java.io.File

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** How often, at most, the progress in started books is sent to Hardcover. */
private const val HARDCOVER_PROGRESS_EVERY_MS = 5L * 60 * 1000

/** Manual DI: owns app-wide singletons. */
@OptIn(kotlinx.coroutines.FlowPreview::class)
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val dataStore = appContext.settingsDataStore

    /** Settings → Misc → Reset settings. */
    suspend fun resetSettings() = app.vsmobile.settings.resetSettings(dataStore)

    val playerSettings = PlayerSettings(dataStore)
    val interfaceSettings = InterfaceSettings(dataStore)
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, e -> Log.e("VsApp", "Uncaught exception in appScope", e) },
    )
    val profileStore = ProfileStore(dataStore)

    /**
     * Completes once an A4 install has been migrated into profile "German" (at once when it already was). Reads are
     * right before that too (legacy mode reads the old keys), so only launch-time work that may write waits for it:
     * the library scan, the status monitor and the outbox drain. A failed migration is logged and still completes
     * [ready]: the app then keeps working in legacy mode and the next launch retries.
     */
    val ready: Deferred<Unit> = appScope.async {
        try {
            profileStore.migrateIfNeeded()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("VsApp", "Profile migration failed", e)
        }
    }
    val ankiSettings = AnkiSettings(dataStore).also { it.track(appScope) }
    private val ankiDroid = AnkiDroidClient(appContext)
    private val httpTransport = HttpTransport()

    /** Anki, through the connection chosen in the settings. */
    val anki: AnkiClient = SwitchingAnkiClient {
        val target = ankiSettings.awaitTarget()
        when (target.connection) {
            AnkiConnection.ANKIDROID -> ankiDroid
            AnkiConnection.ANKICONNECT -> AnkiConnect(httpTransport) { target.apiUrl }
        }
    }
    val statusMonitor = StatusMonitor(anki, ankiSettings, appScope, awaitReady = ready::await)
    val miningSettings = MiningSettings(dataStore).also { it.track(appScope) }
    val processingSettings = ProcessingSettings(dataStore)
    val conjugations = Conjugations(File(appContext.filesDir, "conjugations"))
    val fonts = app.vsmobile.ui.theme.FontStore(File(appContext.filesDir, "fonts"))
    val lemmatizers: LemmatizerRegistry = LemmatizerRegistry(openAsset = { appContext.assets.open(it) })

    init {
        // Leftover from 0.5.0, which downloaded the fr/es/it/ru tables here; they ship in the APK now.
        appScope.launch(Dispatchers.IO) { runCatching { File(appContext.filesDir, "lang").deleteRecursively() } }
    }

    val httpGet = HttpUrlGet()
    val libraryRepository = LibraryRepository(appContext, playerSettings, ready::await, LibraryCache(File(appContext.filesDir, "library-cache"), legacy = File(appContext.filesDir, "library-cache.json")))
    val database = Room.databaseBuilder(appContext, AppDatabase::class.java, "vsmobile.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
        .build()
    val dictionaryRegistry = DictionaryRegistry(
        listOf(WiktionarySource(httpGet), LingvaSource(httpGet, miningSettings::lingvaUrlNow, BuildConfig.GOOGLE_TRANSLATE_URL)),
        database.dictDao(),
    )
    val dictionaryLookup = DictionaryLookup(dictionaryRegistry::sources, conjugations::rules)
    private val httpStream = HttpUrlStream()
    val dictionaryCatalog by lazy { app.vsmobile.dict.download.DictionaryCatalog(httpStream) }
    val dictionaryDownloader by lazy { app.vsmobile.dict.download.DictionaryDownloader(httpStream, File(appContext.cacheDir, "dict-downloads")) }
    val pronunciationLookup = PronunciationLookup(
        listOf(ForvoSource(miningSettings::forvoKeyNow, miningSettings::forvoFormatNow, httpGet), WiktionaryAudioSource(httpGet)),
    )
    suspend fun fetchPronunciation(p: Pronunciation): File = downloadPronunciation(httpStream, appContext.cacheDir, p)
    val dictionaryImporter = DictionaryImporter(database, database.dictDao())
    val importManager = ImportManager(appScope, dictionaryImporter)
    val bookStateRepository = BookStateRepository(database)

    /** The sentence a book was left at, for the library. */
    val lastLine = app.vsmobile.library.LastLine(
        cues = { uri -> app.vsmobile.transcript.readTranscript(appContext.contentResolver, uri) { profileStore.active.first().lang } },
        offsetMs = { id -> playerSettings.cueOffsetMs(id).first() },
        doc = { uri ->
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                try {
                    app.vsmobile.ui.reader.ReaderViewModel.parsedEpub(uri) {
                        appContext.contentResolver.openInputStream(android.net.Uri.parse(it)) ?: throw java.io.FileNotFoundException(it)
                    }
                } catch (e: Exception) {
                    Log.w("LastLine", "Couldn't read $uri", e)
                    null
                }
            }
        },
    )
    val hardcoverSettings = app.vsmobile.settings.HardcoverSettings(dataStore)
    val hardcover = app.vsmobile.hardcover.Hardcover(
        app.vsmobile.hardcover.UrlHardcoverHttp(), token = hardcoverSettings::tokenNow, store = hardcoverSettings, cacheDir = appContext.cacheDir,
        language = { profileStore.active.first().lang },
    )
    private val shelfSync = app.vsmobile.hardcover.ShelfSync(hardcover, synced = hardcoverSettings::shelvesSynced, markSynced = hardcoverSettings::setShelfSynced)
    private val progressSync = app.vsmobile.hardcover.ProgressSync(hardcover, sent = hardcoverSettings::progressSent, markSent = hardcoverSettings::setProgressSent)

    // Before anything is synced, once: forget what 0.14.3 and earlier sent for loosely matched books, so it is sent again
    // for the right ones.
    private val strictMatching = appScope.async { runCatching { hardcoverSettings.forgetLooseMatchSyncs() } }

    init {
        // The day each book is first seen started, for its start date on Hardcover. Books already started when this
        // first runs get no day: when they were started isn't known.
        appScope.launch {
            ready.await()
            bookStateRepository.allStates().map { it.keys }.distinctUntilChanged().collect { ids ->
                val known = hardcoverSettings.startedOn()
                val day: Long? = if (known.isEmpty()) null else LocalDate.now().toEpochDay()
                hardcoverSettings.noteStarted((if (known.isEmpty()) mapOf("" to null) else emptyMap()) + ids.filter { it !in known }.associateWith { day })
            }
        }
        // Each book goes on the Hardcover shelf its state says (Currently Reading, Read, Paused, Want to Read), once.
        appScope.launch {
            ready.await()
            strictMatching.await()
            kotlinx.coroutines.flow.combine(
                hardcoverSettings.token, libraryRepository.books, bookStateRepository.allStates(), hardcoverSettings.wantToRead, hardcoverSettings.pause,
            ) { token, books, states, want, pause ->
                if (token.isBlank()) emptyList()
                else app.vsmobile.hardcover.shelvesFor(books, states, want, pause, hardcoverSettings.startedOn()).map { (b, s) -> Triple(b, s.first, s.second) }
            }
                .distinctUntilChanged()
                .conflate()
                .collect { shelves ->
                    if (shelves.isNotEmpty()) shelfSync.sync(shelves.map { (b, status, date) -> app.vsmobile.hardcover.ShelfItem(b.id, app.vsmobile.hardcover.hardcoverRef(appContext, b), status, date) })
                }
        }
        // How far the user is into each started book goes to its read on Hardcover, at most every few minutes.
        appScope.launch {
            ready.await()
            strictMatching.await()
            kotlinx.coroutines.flow.combine(hardcoverSettings.token, libraryRepository.books, bookStateRepository.allStates()) { token, books, states ->
                if (token.isBlank()) emptyList() else books.mapNotNull { b -> states[b.id]?.takeIf { !it.finished }?.let { b to it } }
            }
                .sample(HARDCOVER_PROGRESS_EVERY_MS)
                .collect { started ->
                    if (started.isEmpty()) return@collect
                    val items = started.mapNotNull { (book, state) ->
                        val durations = if (book.isEbook) null else app.vsmobile.library.chapterDurations(appContext, book, appContext.cacheDir)
                        app.vsmobile.hardcover.progressPercent(book, state, durations)?.let {
                            app.vsmobile.hardcover.ProgressItem(book.id, app.vsmobile.hardcover.hardcoverRef(appContext, book), it, audio = !book.isEbook)
                        }
                    }
                    progressSync.sync(items)
                }
        }
    }
    val trackingSettings = TrackingSettings(dataStore)
    val trackingStore = TrackingStore(database) { LocalDate.now().toEpochDay() }
    val listeningStats = app.vsmobile.stats.ListeningStats(dataStore) { LocalDate.now().toEpochDay() }
    val goalWebhook = app.vsmobile.stats.GoalWebhook(
        dataStore, listeningStats, playerSettings,
        cardsToday = { database.noteDao().observeCreatedSince(LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()).first().size },
        today = { LocalDate.now().toEpochDay() }, clock = System::currentTimeMillis,
    ).also { it.start(appScope) }
    val goalCelebration = app.vsmobile.stats.GoalCelebration(dataStore, listeningStats, playerSettings, today = { LocalDate.now().toEpochDay() }) { text ->
        app.vsmobile.stats.postGoalReminder(appContext, text, title = app.vsmobile.stats.GOAL_REACHED)
    }.also { it.start(appScope) }
    val cognates = Cognates(File(appContext.filesDir, "cognates"), httpStream)

    suspend fun wordKeysFor(lang: String): WordKeys = WordKeys(languageInfo(lang), lemmatizers.forLanguage(lang))
    val wordStates = WordStates(trackingStore, trackingSettings, ankiSettings, profileStore, ::wordKeysFor, cognates)
    val ankiTracker = AnkiTracker(
        anki, trackingStore, trackingSettings, ankiSettings, profileStore, statusMonitor.status,
        keysFor = ::wordKeysFor, scope = appScope, awaitReady = ready::await,
    )
    val outbox = Outbox(
        database.noteDao(), anki, File(appContext.filesDir, "outbox"), System::currentTimeMillis, appScope, { ankiSettings.prefs.first().enabled },
        globalDeck = ankiSettings::deckFor,
        awaitReady = ready::await,
        onSent = { profileId, note -> appScope.launch { ankiTracker.noteAdded(profileId, note.model, note.fields) } },
    )

    /**
     * App-scoped and never released: the process owns it. [PlayerConnection] polls only while its state has
     * a collector. Only the player UI may collect it (lifecycle-aware, via the ViewModel's WhileSubscribed flows),
     * so polling stops in the background; the controller binding dies with the process.
     */
    val playerConnection: PlayerConnection by lazy { PlayerConnection(appContext) }
}
