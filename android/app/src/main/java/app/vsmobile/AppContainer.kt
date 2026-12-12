package app.vsmobile

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import app.vsmobile.data.AppDatabase
import app.vsmobile.data.BookStateRepository
import app.vsmobile.library.LibraryRepository
import app.vsmobile.settings.PlayerSettings

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** Manual DI: owns app-wide singletons. Later tasks add the player. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val playerSettings = PlayerSettings(appContext.settingsDataStore)
    val libraryRepository = LibraryRepository(appContext, playerSettings)
    val database = Room.databaseBuilder(appContext, AppDatabase::class.java, "vsmobile.db").build()
    val bookStateRepository = BookStateRepository(database)
}
