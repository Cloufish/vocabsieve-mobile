package app.vsmobile

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.BookStateRepository
import app.vsmobile.library.LibraryRepository
import app.vsmobile.playback.PlayerConnection
import app.vsmobile.settings.PlayerSettings

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** Manual DI: owns app-wide singletons. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val playerSettings = PlayerSettings(appContext.settingsDataStore)
    val libraryRepository = LibraryRepository(appContext, playerSettings)
    val database = Room.databaseBuilder(appContext, AppDatabase::class.java, "vsmobile.db").build()
    val bookStateRepository = BookStateRepository(database)

    /**
     * App-scoped and never released: the process owns it. [PlayerConnection] polls only while its state has
     * a collector. Only the player UI may collect it (lifecycle-aware, via the ViewModel's WhileSubscribed flows),
     * so polling stops in the background; the controller binding dies with the process.
     */
    val playerConnection: PlayerConnection by lazy { PlayerConnection(appContext) }
}
