package app.vsmobile

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import app.vsmobile.library.LibraryRepository
import app.vsmobile.settings.PlayerSettings

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** Manual DI: owns app-wide singletons. Later tasks add the DB and the player. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val playerSettings = PlayerSettings(appContext.settingsDataStore)
    val libraryRepository = LibraryRepository(appContext, playerSettings)
}
