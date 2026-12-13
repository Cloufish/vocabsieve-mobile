package app.vsmobile

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.MIGRATION_1_2
import app.vsmobile.data.MIGRATION_2_3
import app.vsmobile.data.cleanupIncomplete
import app.vsmobile.dict.local.DictionaryImporter
import app.vsmobile.dict.local.DictionaryRegistry
import app.vsmobile.dict.local.ImportManager
import app.vsmobile.data.BookStateRepository
import app.vsmobile.library.LibraryRepository
import app.vsmobile.mining.Outbox
import app.vsmobile.playback.PlayerConnection
import app.vsmobile.anki.AnkiConnect
import app.vsmobile.anki.HttpTransport
import app.vsmobile.dict.DictionaryLookup
import app.vsmobile.dict.HttpUrlGet
import app.vsmobile.dict.LingvaSource
import app.vsmobile.dict.WiktionarySource
import app.vsmobile.lang.Lemmatizer
import app.vsmobile.settings.MiningSettings
import app.vsmobile.settings.AnkiSettings
import app.vsmobile.settings.PlayerSettings
import app.vsmobile.status.StatusMonitor
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import java.io.File

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** Manual DI: owns app-wide singletons. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val playerSettings = PlayerSettings(appContext.settingsDataStore)
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, e -> Log.e("VsApp", "Uncaught exception in appScope", e) },
    )
    val ankiSettings = AnkiSettings(appContext.settingsDataStore).also { it.track(appScope) }
    val ankiConnect = AnkiConnect(HttpTransport(), ankiSettings::apiUrlNow)
    val statusMonitor = StatusMonitor(ankiConnect, ankiSettings, appScope)
    val miningSettings = MiningSettings(appContext.settingsDataStore).also { it.track(appScope) }
    val lemmatizer = Lemmatizer { appContext.assets.open("lemmas-de.bin") }
    private val httpGet = HttpUrlGet()
    val libraryRepository = LibraryRepository(appContext, playerSettings)
    val database = Room.databaseBuilder(appContext, AppDatabase::class.java, "vsmobile.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
        .build()
    val dictionaryRegistry = DictionaryRegistry(
        listOf(WiktionarySource(httpGet), LingvaSource(httpGet, miningSettings::lingvaUrlNow)),
        database.dictDao(),
    )
    val dictionaryLookup = DictionaryLookup(dictionaryRegistry::sources, lemmatizer)
    val dictionaryImporter = DictionaryImporter(database, database.dictDao())
    val importManager = ImportManager(appScope, dictionaryImporter)
    val bookStateRepository = BookStateRepository(database)
    val outbox = Outbox(
        database.noteDao(), ankiConnect, File(appContext.filesDir, "outbox"), System::currentTimeMillis, appScope, { ankiSettings.prefs.first().enabled },
        globalDeck = { ankiSettings.prefs.first().deck },
    )

    /**
     * App-scoped and never released: the process owns it. [PlayerConnection] polls only while its state has
     * a collector. Only the player UI may collect it (lifecycle-aware, via the ViewModel's WhileSubscribed flows),
     * so polling stops in the background; the controller binding dies with the process.
     */
    val playerConnection: PlayerConnection by lazy { PlayerConnection(appContext) }
}
