package app.vsmobile.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.vsmobile.AppContainer
import app.vsmobile.ui.library.LibraryScreen
import app.vsmobile.ui.library.LibraryViewModel
import app.vsmobile.ui.settings.PlayerSettingsScreen
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNav(container: AppContainer) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showMessage: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(if (route == "settings/player") "Player settings" else "VocabSieve Mobile") },
                navigationIcon = {
                    if (route != null && route != "library") TextButton(onClick = { nav.navigateUp() }) { Text("Back") }
                },
                actions = {
                    if (route == "library") TextButton(onClick = { nav.navigate("settings/player") }) { Text("Settings") }
                },
            )
        },
    ) { padding ->
        NavHost(nav, startDestination = "library", modifier = Modifier.padding(padding)) {
            composable("library") {
                val vm: LibraryViewModel = viewModel(
                    factory = LibraryViewModel.Factory(container.libraryRepository, container.playerSettings),
                )
                LibraryScreen(vm, onOpenBook = { book -> nav.navigate("player/${Uri.encode(book.id)}") }, onMessage = showMessage)
            }
            composable("player/{bookId}", arguments = listOf(navArgument("bookId") { type = NavType.StringType })) { entry ->
                val bookId = entry.arguments?.getString("bookId").orEmpty()
                val title = container.libraryRepository.books.value.firstOrNull { it.id == bookId }?.title ?: bookId
                // Placeholder: Task 8 implements the player screen.
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(title) }
            }
            composable("settings/player") { PlayerSettingsScreen(container.playerSettings, onMessage = showMessage) }
        }
    }
}
