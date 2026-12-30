package app.vsmobile.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import app.vsmobile.R
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import app.vsmobile.status.FixIt
import app.vsmobile.status.transcriptCounts
import app.vsmobile.data.NoteStatus
import app.vsmobile.ui.status.StatusDot
import app.vsmobile.ui.status.LastNote
import app.vsmobile.ui.status.OutboxSummary
import app.vsmobile.ui.status.StatusScreen
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vsmobile.ui.library.LibraryScreen
import app.vsmobile.ui.library.LibraryViewModel
import app.vsmobile.ui.player.PlayerBarMenu
import app.vsmobile.ui.player.PlayerBarTitle
import app.vsmobile.ui.player.PlayerScreen
import app.vsmobile.ui.player.PlayerSheets
import app.vsmobile.ui.player.PlayerViewModel
import app.vsmobile.ui.player.playerViewModel
import app.vsmobile.ui.reader.ReaderBarMenu
import app.vsmobile.ui.reader.ReaderBarTitle
import app.vsmobile.ui.reader.ReaderScreen
import app.vsmobile.ui.reader.ReaderSheets
import app.vsmobile.ui.reader.ReaderViewModel
import app.vsmobile.ui.reader.readerViewModel
import app.vsmobile.anki.AddContentApiGateway
import app.vsmobile.anki.AnkiProblem
import app.vsmobile.ui.anki.AnkiAccessDialog
import app.vsmobile.ui.anki.rememberAnkiDroidAccess
import app.vsmobile.ui.settings.AnkiSettingsScreen
import app.vsmobile.ui.settings.GeneralScreen
import app.vsmobile.ui.settings.InterfaceScreen
import app.vsmobile.ui.settings.MiscScreen
import app.vsmobile.ui.settings.AboutScreen
import app.vsmobile.ui.settings.NetworkScreen
import app.vsmobile.ui.settings.PlayerSettingsScreen
import app.vsmobile.ui.settings.BUILT_IN_NAMES
import app.vsmobile.ui.settings.LocalResourcesScreen
import app.vsmobile.ui.settings.LocalResourcesViewModel
import app.vsmobile.lang.languageInfo
import app.vsmobile.ui.settings.ProcessingScreen
import app.vsmobile.ui.settings.SourcesScreen
import app.vsmobile.ui.settings.TrackingAnki
import app.vsmobile.ui.settings.TrackingScreen
import app.vsmobile.ui.settings.SettingsHome
import app.vsmobile.ui.profiles.ProfileEditDialog
import app.vsmobile.ui.profiles.ProfileSwitcher
import app.vsmobile.ui.profiles.ProfilesScreen
import app.vsmobile.BuildConfig
import app.vsmobile.dict.LingvaSource
import app.vsmobile.dict.local.dictionaryNamesFor
import app.vsmobile.settings.Profile
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val PLAYER_ROUTE = "player/{bookId}"
private const val READER_ROUTE = "reader/{bookId}"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNav(container: AppContainer) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val libraryFactory = remember {
        LibraryViewModel.Factory(
            container.libraryRepository, container.playerSettings, container.bookStateRepository,
            container.profileStore.active.map { it.id },
        )
    }
    // The library screen's view model, shared with the app bar for its search and refresh actions.
    val libraryVm: LibraryViewModel? = backStack?.takeIf { route == "library" }?.let { viewModel(viewModelStoreOwner = it, factory = libraryFactory) }
    // The same for the player: its title, chapter list and menu sit in the app bar.
    val playerVm: PlayerViewModel? = backStack?.takeIf { route == PLAYER_ROUTE }?.let { playerViewModel(it.arguments?.getString("bookId").orEmpty(), container, it) }
    val playerSheets = remember(playerVm) { PlayerSheets() }
    // The e-book reader's, likewise.
    val readerVm: ReaderViewModel? = backStack?.takeIf { route == READER_ROUTE }?.let { readerViewModel(it.arguments?.getString("bookId").orEmpty(), container, it) }
    val readerSheets = remember(readerVm) { ReaderSheets() }
    val snackbar = remember { SnackbarHostState() }
    var controlsHeight by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val hardcoverToken by container.hardcoverSettings.token.collectAsStateWithLifecycle("")
    val ankiStatus by container.statusMonitor.status.collectAsStateWithLifecycle()
    val profiles by container.profileStore.profiles.collectAsStateWithLifecycle(emptyList())
    val activeProfile by container.profileStore.active.collectAsStateWithLifecycle(null)
    // The new/edit profile dialog, open from the library's profile menu or the Profiles screen.
    var profileDialog by remember { mutableStateOf<ProfileDialog?>(null) }
    val showMessage: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
    // A note was added: the message with a "View in Anki" button that opens the Anki browser on it.
    val showAdded: (String, String) -> Unit = { msg, query ->
        scope.launch {
            val r = snackbar.showSnackbar(msg, actionLabel = VIEW_IN_ANKI, duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) container.anki.guiBrowse(query).onFailure { showMessage("Couldn't open AnkiDroid: ${it.message}") }
        }
    }
    // The daily goal reached while the app is on screen; otherwise it comes as a notification.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { container.goalCelebration.messages.collect { showMessage(it) } }
    }
    val profileFailed: (Throwable) -> Unit = { e -> showMessage("Couldn't save the profile: ${e.message}") }
    // Imports finish in the app scope, on any screen: the outcome is shown here, whichever screen is up.
    val importMessage by container.importManager.message.collectAsStateWithLifecycle()
    LaunchedEffect(importMessage) {
        importMessage?.let { showMessage(it); container.importManager.clearMessage(it) }
    }
    val allowAccess = rememberAnkiDroidAccess { granted ->
        if (granted) scope.launch { container.statusMonitor.checkNow() } else showMessage("VocabSieve still has no access to AnkiDroid")
    }
    val accessAsked by container.ankiSettings.accessAsked.collectAsStateWithLifecycle(true)
    if (ankiStatus.problem == AnkiProblem.NO_ACCESS && !accessAsked) {
        AnkiAccessDialog(
            onAllow = { scope.launch { container.ankiSettings.setAccessAsked() }; allowAccess() },
            onLater = { scope.launch { container.ankiSettings.setAccessAsked() } },
        )
    }
    Scaffold(
        snackbarHost = { Messages(snackbar, if (playerVm != null) controlsHeight else 0) },
        topBar = {
            TopAppBar(
                title = {
                    val query = libraryVm?.query?.collectAsStateWithLifecycle()?.value
                    if (libraryVm != null && query != null) {
                        val focus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { focus.requestFocus() }
                        TextField(
                            value = query,
                            onValueChange = libraryVm::setQuery,
                            placeholder = { Text("Search books") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    } else if (route == "library") {
                        ProfileSwitcher(
                            profiles = profiles,
                            active = activeProfile,
                            onSwitch = { id -> scope.launch { runCatching { container.profileStore.switchTo(id) }.onFailure { showMessage("Couldn't switch: ${it.message}") } } },
                            onNew = { profileDialog = ProfileDialog(null, switchAfterCreate = true) },
                            onManage = { nav.navigate("settings/profiles") },
                        )
                    } else if (playerVm != null) {
                        PlayerBarTitle(playerVm)
                    } else if (readerVm != null) {
                        ReaderBarTitle(readerVm)
                    } else Text(
                        when (route) {
                            "settings" -> "Settings"
                            "settings/player" -> "Player settings"
                            "settings/anki" -> "Anki settings"
                            "settings/interface" -> "Interface"
                            "settings/general" -> "General"
                            "settings/network" -> "Network"
                            "settings/tracking" -> "Tracking"
                            "settings/misc" -> "Misc"
                            "settings/sources" -> "Sources"
                            "settings/processing" -> "Processing"
                            "settings/local" -> "Local resources"
                            "settings/hardcover" -> "Hardcover"
                            "settings/about" -> "About"
                            "settings/profiles" -> "Profiles"
                            "status" -> "Anki status"
                            "cards" -> "Cards added"
                            else -> "VocabSieve"
                        },
                    )
                },
                navigationIcon = {
                    if (route != null && route != "library") IconButton(onClick = { nav.navigateUp() }) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back") }
                },
                actions = {
                    StatusDot(
                        ankiStatus.conn,
                        hasConfigIssues = !ankiStatus.configIssues.isNullOrEmpty() || ankiStatus.configError != null,
                        onClick = { if (route != "status") nav.navigate("status") },
                    )
                    if (playerVm != null) {
                        val showTranscript by remember { container.playerSettings.prefs.map { it.showTranscript } }.collectAsStateWithLifecycle(true)
                        PlayerBarMenu(
                            playerSheets, playerVm.pauseEachLine.collectAsStateWithLifecycle().value, playerVm::togglePauseEachLine,
                            showTranscript = showTranscript,
                            onToggleTranscript = { scope.launch { container.playerSettings.setShowTranscript(!showTranscript) } },
                            canRate = hardcoverToken.isNotBlank(),
                        )
                    }
                    if (readerVm != null) {
                        val textScale by remember { container.interfaceSettings.prefs.map { it.textScale } }.collectAsStateWithLifecycle(1f)
                        ReaderBarMenu(
                            readerSheets, onAddBookmark = { readerVm.addBookmark(); showMessage("Bookmark added") },
                            textScale = textScale,
                            onTextScale = { scope.launch { container.interfaceSettings.setTextScale(it) } },
                            canRate = hardcoverToken.isNotBlank(),
                        )
                    }
                    if (libraryVm != null) {
                        val searching = libraryVm.query.collectAsStateWithLifecycle().value != null
                        val refreshing by libraryVm.refreshing.collectAsStateWithLifecycle()
                        IconButton(onClick = { libraryVm.setQuery(if (searching) null else "") }) {
                            Icon(
                                painterResource(if (searching) R.drawable.ic_close else R.drawable.ic_search),
                                contentDescription = if (searching) "Close search" else "Search",
                            )
                        }
                        if (!searching) IconButton(
                            enabled = !refreshing,
                            onClick = {
                                libraryVm.refresh { n ->
                                    showMessage(if (n == 0) "No new books found" else if (n == 1) "Found 1 new book" else "Found $n new books")
                                }
                            },
                        ) { Icon(painterResource(R.drawable.ic_refresh), contentDescription = "Find new books") }
                    }
                    if (route == "library") IconButton(onClick = { nav.navigate("settings") }) { Icon(painterResource(R.drawable.ic_tune), contentDescription = "Settings") }
                },
            )
        },
    ) { padding ->
        NavHost(nav, startDestination = "library", modifier = Modifier.padding(padding)) {
            composable("library") {
                val vm: LibraryViewModel = viewModel(factory = libraryFactory)
                val listened by container.listeningStats.todayMs.collectAsStateWithLifecycle(0L)
                val listeningDays by container.listeningStats.byDay.collectAsStateWithLifecycle(emptyMap())
                val playerPrefs by container.playerSettings.prefs.collectAsStateWithLifecycle(null)
                val cardsByDay by remember {
                    val since = System.currentTimeMillis() - 400L * 86_400_000L
                    container.database.noteDao().observeCreatedSince(since).map { app.vsmobile.stats.cardsPerDay(it, java.time.ZoneId.systemDefault()) }
                }.collectAsStateWithLifecycle(emptyMap())
                val hardcoverRatings by container.hardcoverSettings.ratings.collectAsStateWithLifecycle(emptyMap())
                LibraryScreen(
                    vm, onOpenBook = { book -> nav.navigate((if (book.isEbook) "reader/" else "player/") + Uri.encode(book.id)) }, onMessage = showMessage,
                    listenedTodayMs = listened, listeningDays = listeningDays, cardsByDay = cardsByDay, dailyGoalMinutes = playerPrefs?.dailyGoalMinutes ?: 0,
                    onResume = { book ->
                        if (!book.isEbook) container.playerConnection.openBook(book, play = true)
                        nav.navigate((if (book.isEbook) "reader/" else "player/") + Uri.encode(book.id))
                    },
                    lastLine = container.lastLine::of, lang = activeProfile?.lang ?: "de",
                    onOpenCards = { nav.navigate("cards") },
                    hardcover = container.hardcover.takeIf { hardcoverToken.isNotBlank() }, hardcoverRatings = hardcoverRatings,
                    hardcoverLanguage = activeProfile?.let { app.vsmobile.lang.languageInfo(it.lang).englishName },
                )
            }
            composable(PLAYER_ROUTE, arguments = listOf(navArgument("bookId") { type = NavType.StringType })) { entry ->
                val bookId = entry.arguments?.getString("bookId").orEmpty()
                PlayerScreen(
                    playerViewModel(bookId, container, entry), playerSheets, container, onMessage = showMessage, onAdded = showAdded,
                    onControlsHeight = { controlsHeight = it },
                )
            }
            composable(READER_ROUTE, arguments = listOf(navArgument("bookId") { type = NavType.StringType })) { entry ->
                val bookId = entry.arguments?.getString("bookId").orEmpty()
                ReaderScreen(readerViewModel(bookId, container, entry), readerSheets, container, onOpenSources = { nav.navigate("settings/sources") }, onMessage = showMessage, onAdded = showAdded)
            }
            composable("cards") {
                val notes by remember { container.database.noteDao().observeRecent(app.vsmobile.ui.stats.RECENT_CARDS_LIMIT) }.collectAsStateWithLifecycle(null)
                app.vsmobile.ui.stats.RecentCardsScreen(notes, onOpenInAnki = { n ->
                    scope.launch {
                        val q = n.ankiNoteId?.let { "nid:$it" } ?: "\"${n.word.replace("\"", "")}\""
                        container.anki.guiBrowse(q).onFailure { showMessage("Couldn't open Anki: ${it.message}") }
                    }
                })
            }
            composable("settings/player") { PlayerSettingsScreen(container.playerSettings, container.miningSettings, onMessage = showMessage, fonts = container.fonts, onTestWebhook = container.goalWebhook::sendTest) }
            composable("settings") {
                SettingsHome(
                    onOpenProfiles = { nav.navigate("settings/profiles") },
                    activeProfile = activeProfile?.name,
                    onOpenPlayer = { nav.navigate("settings/player") },
                    onOpenAnki = { nav.navigate("settings/anki") },
                    onOpenInterface = { nav.navigate("settings/interface") },
                    onOpenGeneral = { nav.navigate("settings/general") },
                    onOpenNetwork = { nav.navigate("settings/network") },
                    onOpenTracking = { nav.navigate("settings/tracking") },
                    onOpenMisc = { nav.navigate("settings/misc") },
                    onOpenSources = { nav.navigate("settings/sources") },
                    onOpenProcessing = { nav.navigate("settings/processing") },
                    onOpenLocalResources = { nav.navigate("settings/local") },
                    onOpenHardcover = { nav.navigate("settings/hardcover") },
                    onOpenAbout = { nav.navigate("settings/about") },
                )
            }
            composable("settings/interface") { InterfaceScreen(container.interfaceSettings, container.miningSettings) }
            composable("settings/general") {
                GeneralScreen(container.miningSettings, activeProfile, onOpenProfiles = { nav.navigate("settings/profiles") })
            }
            composable("settings/network") {
                NetworkScreen(
                    container.miningSettings, activeProfile,
                    testLingva = { url, lang -> LingvaSource(container.httpGet, { url }, BuildConfig.GOOGLE_TRANSLATE_URL).lookup("Haus", lang) },
                    googleDirect = BuildConfig.GOOGLE_TRANSLATE_URL.isNotEmpty(),
                )
            }
            composable("settings/tracking") {
                val anki = remember {
                    TrackingAnki(
                        count = container.ankiTracker::count,
                        modelNames = container.anki::modelNames,
                        modelFieldNames = container.anki::modelFieldNames,
                        guiBrowse = container.anki::guiBrowse,
                        deckNames = container.anki::deckNames,
                    )
                }
                TrackingScreen(container.trackingSettings, activeProfile, container.ankiTracker.state, anki, container.appScope, onMessage = showMessage)
            }
            composable("settings/misc") {
                MiscScreen(container.miningSettings, onReset = container::resetSettings, onMessage = showMessage)
            }
            composable("settings/sources") {
                val names = remember { combine(container.dictionaryRegistry.installed, container.profileStore.active) { l, p -> dictionaryNamesFor(l, p?.lang) } }
                SourcesScreen(container.miningSettings, names, BUILT_IN_NAMES, profileName = activeProfile?.name, googleDirect = BuildConfig.GOOGLE_TRANSLATE_URL.isNotEmpty())
            }
            composable("settings/processing") {
                val names = remember { combine(container.dictionaryRegistry.installed, container.profileStore.active) { l, p -> dictionaryNamesFor(l, p?.lang) } }
                ProcessingScreen(container.processingSettings, container.miningSettings, names, BUILT_IN_NAMES)
            }
            composable("settings/profiles") {
                ProfilesScreen(
                    profiles = profiles,
                    activeId = activeProfile?.id,
                    onNew = { profileDialog = ProfileDialog(null, switchAfterCreate = false) },
                    onEdit = { profileDialog = ProfileDialog(it, switchAfterCreate = false) },
                    onDelete = { p ->
                        scope.launch {
                            runCatching { container.profileStore.delete(p.id) }
                                .onFailure { showMessage("Couldn't delete the profile: ${it.message}") }
                        }
                    },
                )
            }
            composable("settings/hardcover") {
                app.vsmobile.ui.settings.HardcoverScreen(container.hardcoverSettings, check = container.hardcover::username)
            }
            composable("settings/about") {
                val context = LocalContext.current
                val notices = remember { context.assets.open("LICENSES-data.txt").bufferedReader().use { it.readText() } }
                AboutScreen(
                    BuildConfig.VERSION_NAME, notices, onOpen = { app.vsmobile.ui.hardcover.openUrl(context, it) },
                    licence = { context.assets.open("GPL-3.0.txt").bufferedReader().use { it.readText() } },
                )
            }
            composable("settings/local") {
                val vm: LocalResourcesViewModel = viewModel(
                    factory = LocalResourcesViewModel.Factory(
                        container.importManager, container.database.dictDao(),
                        activeLang = { container.profileStore.active.first().lang },
                        appScope = container.appScope,
                        conjugations = container.conjugations,
                        cognates = container.cognates,
                        catalog = container.dictionaryCatalog,
                        downloader = container.dictionaryDownloader,
                        translateTo = { container.profileStore.active.first().translateTo },
                    ) {
                        container.miningSettings.prefs.first().let { it.group1 to it.group2 }
                    },
                )
                LocalResourcesScreen(vm, languageInfo(activeProfile?.lang ?: "de").englishName)
            }
            composable("settings/anki") {
                val context = LocalContext.current
                val gateway = remember(context) { AddContentApiGateway(context) }
                val mining by container.miningSettings.prefs.collectAsStateWithLifecycle(initialValue = null)
                AnkiSettingsScreen(
                    settings = container.ankiSettings,
                    client = container.anki,
                    gateway = gateway,
                    appScope = container.appScope,
                    onRecheckConfig = { container.statusMonitor.recheckConfig() },
                    onAccessGranted = { container.statusMonitor.checkNow() },
                    noPronSource = mining?.pronSources?.isEmpty() == true,
                    onOpenSources = { nav.navigate("settings/sources") },
                    onMessage = showMessage,
                    lang = activeProfile?.lang ?: "de",
                )
            }
            composable("status") {
                val status by container.statusMonitor.status.collectAsStateWithLifecycle()
                val books by container.libraryRepository.books.collectAsStateWithLifecycle()
                val context = LocalContext.current
                val fixIt = remember(context) { FixIt(context) }
                val noteDao = remember { container.database.noteDao() }
                val counts by remember { noteDao.observeCounts() }.collectAsStateWithLifecycle(emptyMap())
                val lastSent by remember { noteDao.observeLastSent() }.collectAsStateWithLifecycle(null)
                val latestError by remember { noteDao.observeLatestError() }.collectAsStateWithLifecycle(null)
                val activeId = activeProfile?.id
                val trackingRefresh by remember(activeId) { activeId?.let { container.trackingStore.observeRefresh(it) } ?: flowOf(null) }
                    .collectAsStateWithLifecycle(null)
                val trackerState by container.ankiTracker.state.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) { container.libraryRepository.ensureLoaded() }
                StatusScreen(
                    status = status,
                    counts = transcriptCounts(books),
                    onRetry = { scope.launch { container.statusMonitor.checkNow() } },
                    onRecheckConfig = { scope.launch { container.statusMonitor.recheckConfig() } },
                    fixIt = fixIt,
                    outbox = OutboxSummary(
                        queued = (counts[NoteStatus.PENDING] ?: 0) + (counts[NoteStatus.SENDING] ?: 0),
                        failed = counts[NoteStatus.FAILED] ?: 0,
                        localOnly = counts[NoteStatus.LOCAL_ONLY] ?: 0,
                        latestError = latestError,
                    ),
                    lastNote = lastSent?.let { n -> n.ankiNoteId?.let { LastNote(n.word, n.updatedAt, it) } },
                    onRetryOutbox = { scope.launch { container.outbox.retryNow() } },
                    refresh = trackingRefresh,
                    tracker = trackerState,
                    onRefreshTracking = { container.appScope.launch { container.ankiTracker.refreshNow() } },
                    onAllowAccess = allowAccess,
                    onOpenInAnki = { nid ->
                        scope.launch {
                            container.anki.guiBrowse("nid:$nid").onFailure { showMessage("Couldn't open AnkiDroid: ${it.message}") }
                        }
                    },
                )
            }
        }
    }
    profileDialog?.let { d ->
        ProfileEditDialog(
            initial = d.editing,
            existingNames = profiles.map { it.name },
            onSave = { name, lang, translateTo ->
                profileDialog = null
                scope.launch {
                    runCatching {
                        val store = container.profileStore
                        if (d.editing == null) {
                            store.create(name, lang, translateTo, switchTo = d.switchAfterCreate)
                        } else {
                            store.update(d.editing.copy(name = name, lang = lang, translateTo = translateTo))
                        }
                    }.onFailure(profileFailed)
                }
            },
            onDismiss = { profileDialog = null },
        )
    }
}

/** The open profile dialog: [editing] is null for a new profile, which [switchAfterCreate] makes active once saved. */
private class ProfileDialog(val editing: Profile?, val switchAfterCreate: Boolean)

const val VIEW_IN_ANKI = "View in Anki"
