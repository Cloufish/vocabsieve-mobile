package app.vsmobile.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.vsmobile.AppContainer
import app.vsmobile.R
import app.vsmobile.hardcover.details
import app.vsmobile.epub.EpubDoc
import app.vsmobile.lang.TokenizerMode
import app.vsmobile.lang.languageInfo
import app.vsmobile.settings.InterfacePrefs
import app.vsmobile.settings.MAX_TEXT_SCALE
import app.vsmobile.settings.MIN_TEXT_SCALE
import app.vsmobile.tracking.WordState
import app.vsmobile.transcript.Cue
import app.vsmobile.transcript.WordSpan
import app.vsmobile.ui.mining.BookDeckDialogHost
import app.vsmobile.ui.mining.MiningSheet
import app.vsmobile.ui.mining.MiningViewModel
import app.vsmobile.ui.mining.MiningViewModelFactory
import app.vsmobile.ui.mining.NO_FORVO_WARNING
import app.vsmobile.ui.player.BookmarksSheet
import app.vsmobile.ui.player.CueWords
import app.vsmobile.ui.player.highlighted
import app.vsmobile.ui.player.tapDictionaryOf
import app.vsmobile.ui.theme.ScaledText
import app.vsmobile.ui.theme.inLanguage
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What the app bar's menu opens on the reader screen. */
class ReaderSheets {
    var deck by mutableStateOf(false)
    var bookmarks by mutableStateOf(false)
    var find by mutableStateOf(false)
    var rate by mutableStateOf(false)
    var about by mutableStateOf(false)
}

/** The reader's view model in [owner], shared by the screen and the app bar. */
@Composable
fun readerViewModel(bookId: String, container: AppContainer, owner: ViewModelStoreOwner): ReaderViewModel {
    val context = LocalContext.current
    return viewModel(
        viewModelStoreOwner = owner,
        key = "reader:$bookId",
        factory = ReaderViewModel.Factory(
            bookId,
            ReaderDeps(
                books = container.libraryRepository.books,
                loaded = container.libraryRepository.loaded,
                ensureLoaded = container.libraryRepository::ensureLoaded,
                open = { uri ->
                    context.applicationContext.contentResolver.openInputStream(android.net.Uri.parse(uri))
                        ?: throw java.io.FileNotFoundException("The book's file is gone")
                },
                withCover = container.libraryRepository::withEmbeddedCover,
                bookStates = container.bookStateRepository,
                forvoKey = container.miningSettings.prefs.map { it.forvoKey }.distinctUntilChanged(),
                wordColours = container.wordStates::forCues,
                tapDictionary = { tapDictionaryOf(container) },
            ),
        ),
    )
}

@Composable
fun ReaderScreen(
    vm: ReaderViewModel,
    sheets: ReaderSheets,
    container: AppContainer,
    onOpenSources: () -> Unit,
    onMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    onAdded: (text: String, browseQuery: String) -> Unit = { t, _ -> onMessage(t) },
) {
    val context = LocalContext.current
    val book by vm.book.collectAsStateWithLifecycle()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val doc by vm.doc.collectAsStateWithLifecycle()
    val position by vm.position.collectAsStateWithLifecycle()
    val wordColours by vm.wordColours.collectAsStateWithLifecycle()
    val banner by vm.forvoBanner.collectAsStateWithLifecycle()
    val mining by vm.mining.collectAsStateWithLifecycle()
    val interfacePrefs by remember(container) { container.interfaceSettings.prefs }.collectAsStateWithLifecycle(InterfacePrefs())
    val readerFont by remember(container) { container.playerSettings.prefs.map { it.readerFont }.distinctUntilChanged() }.collectAsStateWithLifecycle("DEFAULT")
    val fontVersion by container.fonts.version.collectAsStateWithLifecycle()
    val fontFamily = remember(readerFont, fontVersion) { container.fonts.family(app.vsmobile.ui.theme.ReaderFont.of(readerFont)) }
    val language by remember(container) { container.profileStore.active.map { languageInfo(it.lang) } }
        .collectAsStateWithLifecycle(languageInfo("de"))
    val tokenizerMode = language.tokenizer
    val hardcoverToken by container.hardcoverSettings.token.collectAsStateWithLifecycle("")
    val languageName by container.profileStore.active.collectAsStateWithLifecycle(null)

    val b = book
    if (b == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (!loaded) CircularProgressIndicator() else Text("Book not found")
        }
        return
    }
    ScaledText(interfacePrefs.textScale) {
        val typography = MaterialTheme.typography
        MaterialTheme(typography = typography.copy(bodyLarge = typography.bodyLarge.copy(fontFamily = fontFamily)).inLanguage(language.code)) {
            ReaderContent(
                doc = doc,
                position = position,
                forvoBanner = banner,
                onDismissBanner = vm::dismissForvoBanner,
                onOpenSources = onOpenSources,
                onScrolled = vm::onScrolled,
                onReachedEnd = vm::onReachedEnd,
                onWordTap = { c, p, t, w -> vm.onWordTap(c, p, t, w, tokenizerMode) },
                onSelection = { c, span -> vm.onSelection(c, span, tokenizerMode) },
                tokenizerMode = tokenizerMode,
                wordStates = wordColours?.states,
                wordPlaces = wordColours?.places.orEmpty(),
                ankiLabels = wordColours?.anki ?: true,
                modifier = modifier,
                onRate = if (hardcoverToken.isNotBlank()) { { sheets.rate = true } } else null,
                nextInSeries = if (hardcoverToken.isNotBlank()) remember(b.id) {
                    {
                        try {
                            container.hardcover.bookFor(b.id, app.vsmobile.hardcover.hardcoverRef(context, b), background = true)
                                ?.let { container.hardcover.details(it.id, background = true) }
                                ?.series?.let { app.vsmobile.hardcover.nextInSeriesLine(it, container.libraryRepository.books.value) }
                        } catch (e: app.vsmobile.hardcover.HardcoverException) {
                            null
                        }
                    }
                } else null,
            )
        }
    }

    mining?.let { session ->
        val miningVm: MiningViewModel = viewModel(
            key = "mining:${session.serial}",
            factory = MiningViewModelFactory(session.request, container, context),
        )
        MiningSheet(miningVm, interfacePrefs.textScale, onDismiss = vm::dismissMining, onMessage = onMessage, lang = language.code, onAdded = onAdded)
    }
    if (sheets.deck) BookDeckDialogHost(b, container, onDismiss = { sheets.deck = false }, onMessage = onMessage)
    if (sheets.about) {
        val library by container.libraryRepository.books.collectAsStateWithLifecycle()
        app.vsmobile.ui.hardcover.HardcoverBookInfo(container.hardcover, b.id, app.vsmobile.hardcover.hardcoverRef(context, b), library, onDismiss = { sheets.about = false })
    }
    if (sheets.rate) {
        app.vsmobile.ui.hardcover.HardcoverRateDialog(
            container.hardcover, b.id, app.vsmobile.hardcover.hardcoverRef(context, b),
            onDismiss = { sheets.rate = false }, onSaved = onMessage,
            language = languageName?.let { app.vsmobile.lang.languageInfo(it.lang).englishName },
        )
    }
    if (sheets.bookmarks) {
        BookmarksSheet(
            vm.bookmarks,
            onOpen = { sheets.bookmarks = false; vm.openBookmark(it) },
            onDelete = vm::deleteBookmark,
            onDismiss = { sheets.bookmarks = false },
            subtitle = { bookmarkSubtitle(it.chapterName, it.positionMs.toInt()) },
        )
    }
    if (sheets.find) {
        when (val d = doc) {
            is ReaderUi.Ready -> BookFindSheet(d.doc, onPick = { h -> sheets.find = false; vm.goTo(h.chapter, h.paragraph) }, onDismiss = { sheets.find = false })
            else -> LaunchedEffect(Unit) { sheets.find = false }
        }
    }
}

/** Under a bookmark in an e-book: "Chapter 3 · paragraph 12". */
internal fun bookmarkSubtitle(chapterName: String, paragraph: Int): String = "$chapterName \u00B7 paragraph ${paragraph + 1}"

/** The reader's page: the Forvo banner, then the whole book as one scrolling column of tappable paragraphs. */
@Composable
internal fun ReaderContent(
    doc: ReaderUi,
    position: ReaderPosition,
    forvoBanner: Boolean,
    onDismissBanner: () -> Unit,
    onOpenSources: () -> Unit,
    onScrolled: (chapter: Int, paragraph: Int) -> Unit,
    onReachedEnd: () -> Unit,
    onWordTap: (chapter: Int, paragraph: Int, tokenIndex: Int, word: String) -> Unit,
    onSelection: (chapter: Int, WordSpan) -> Unit,
    modifier: Modifier = Modifier,
    tokenizerMode: TokenizerMode = TokenizerMode.SPACED,
    wordStates: Map<String, WordState>? = null,
    /** For text without spaces between its words: a paragraph -> where a token starts -> its word's state. */
    wordPlaces: Map<String, Map<Int, WordState>> = emptyMap(),
    ankiLabels: Boolean = true,
    /** Rates the book on Hardcover, offered at the end; null when no Hardcover token is set. */
    onRate: (() -> Unit)? = null,
    /** The next book in its series and whether the library has it, shown at the end; null when unknown. */
    nextInSeries: (suspend () -> String?)? = null,
) {
    // Reading moves the page rarely, so the screen stays on; after a long while without scrolling it may sleep again.
    val view = LocalView.current
    LaunchedEffect(view, position.chapter, position.paragraph) {
        view.keepScreenOn = true
        delay(SCREEN_ON_IDLE_MS)
        view.keepScreenOn = false
    }
    DisposableEffect(view) { onDispose { view.keepScreenOn = false } }
    Column(modifier.fillMaxSize()) {
        if (forvoBanner) ForvoBanner(onDismissBanner, onOpenSources)
        when (doc) {
            ReaderUi.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            is ReaderUi.Failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(doc.message, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(24.dp).testTag("reader-error"))
            }
            is ReaderUi.Ready -> Book(
                doc.doc, position, onScrolled, onReachedEnd, onWordTap, onSelection, tokenizerMode, wordStates, wordPlaces, ankiLabels, onRate, nextInSeries,
            )
        }
    }
}

@Composable
private fun ForvoBanner(onDismiss: () -> Unit, onOpenSources: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().testTag("forvo-banner")) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(NO_FORVO_WARNING, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onOpenSources, modifier = Modifier.testTag("forvo-setup")) { Text("Set up") }
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("forvo-dismiss")) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = "Dismiss")
            }
        }
    }
}

/**
 * The whole book as one scrolling list: reading on past a chapter's end goes straight into the next, with a divider
 * between them. The first paragraph on screen is the position, so the app bar's chapter follows the scrolling.
 */
@Composable
private fun Book(
    doc: EpubDoc,
    position: ReaderPosition,
    onScrolled: (chapter: Int, paragraph: Int) -> Unit,
    onReachedEnd: () -> Unit,
    onWordTap: (chapter: Int, paragraph: Int, tokenIndex: Int, word: String) -> Unit,
    onSelection: (chapter: Int, WordSpan) -> Unit,
    tokenizerMode: TokenizerMode,
    wordStates: Map<String, WordState>?,
    wordPlaces: Map<String, Map<Int, WordState>>,
    ankiLabels: Boolean,
    onRate: (() -> Unit)?,
    nextInSeries: (suspend () -> String?)?,
) {
    val items = remember(doc) { BookItems(doc) }
    val listState = remember(items) { LazyListState(items.indexOf(position.chapter, position.paragraph)) }
    // Selections are kept by paragraph number through the book, so a span never shows in another chapter's paragraph.
    var selected by remember { mutableStateOf<WordSpan?>(null) }
    // The book opened, or a chapter, bookmark or Find result was picked: go there.
    LaunchedEffect(position.jump) {
        if (position.jump > 0) listState.scrollToItem(items.indexOf(position.chapter, position.paragraph))
    }
    LaunchedEffect(listState, items) {
        snapshotFlow { listState.firstVisibleItemIndex }.distinctUntilChanged().collect { i ->
            val (c, p) = items.positionAt(i)
            onScrolled(c, p)
        }
    }
    LaunchedEffect(listState, items) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .distinctUntilChanged()
            .collect { last -> if (last != null && last >= items.lastParagraphItem) onReachedEnd() }
    }
    val read = readFraction(doc, position.chapter, position.paragraph)
    LinearProgressIndicator(
        progress = { read },
        modifier = Modifier.fillMaxWidth().height(3.dp).testTag("reader-progress"),
        drawStopIndicator = {},
        gapSize = 0.dp,
    )
    LazyColumn(Modifier.fillMaxSize().testTag("reader-list"), state = listState) {
        doc.chapters.forEachIndexed { c, chapter ->
            if (c > 0) item(key = "d:$c", contentType = "divider") { ChapterDivider(c, doc.chapters.size) }
            itemsIndexed(chapter.paragraphs, key = { i, _ -> "$c:$i" }, contentType = { _, _ -> "paragraph" }) { i, text ->
                val n = items.bookParagraph(c, i)
                ChapterHeading(isHeading(chapter.title, i, text)) {
                    CueWords(
                        cue = Cue(0, 0, text, false), cueIndex = n, current = false,
                        selected = selected?.takeIf { it.cueIndex == n },
                        onSelected = { selected = it },
                        onWordTap = { _, t, w -> onWordTap(c, i, t, w) },
                        onSelection = { span -> onSelection(c, span.copy(cueIndex = i)) },
                        tokenizerMode = tokenizerMode, wordStates = wordStates, places = wordPlaces[text], ankiLabels = ankiLabels,
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
                    )
                }
            }
        }
        // A screen tall, so even a short last chapter can scroll up to the top when picked.
        item(key = "end") {
            Box(Modifier.fillMaxWidth().fillParentMaxHeight().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("The end", style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("the-end"))
                    if (onRate != null) {
                        androidx.compose.material3.OutlinedButton(onClick = onRate, modifier = Modifier.padding(top = 16.dp)) { Text("Rate on Hardcover") }
                    }
                    if (nextInSeries != null) {
                        val next by androidx.compose.runtime.produceState<String?>(null, nextInSeries) { value = nextInSeries() }
                        next?.let { Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 16.dp)) }
                    }
                }
            }
        }
    }
}

/** A chapter's first paragraph that repeats its title, which the reader sets larger as the chapter's heading. */
internal fun isHeading(chapterTitle: String, paragraph: Int, text: String): Boolean =
    paragraph == 0 && text.trim().equals(chapterTitle.trim(), ignoreCase = true)

/** [content] in a larger size when [heading]: words stay tappable, only the type grows. */
@Composable
private fun ChapterHeading(heading: Boolean, content: @Composable () -> Unit) {
    if (!heading) return content()
    val t = MaterialTheme.typography
    val big = t.bodyLarge.copy(fontSize = t.bodyLarge.fontSize * HEADING_SCALE, lineHeight = t.bodyLarge.lineHeight * HEADING_SCALE)
    MaterialTheme(typography = t.copy(bodyLarge = big)) { content() }
}

private const val HEADING_SCALE = 1.4f

/** The break before a chapter: a rule and "Chapter 2 of 12". */
@Composable
private fun ChapterDivider(chapter: Int, chapters: Int) {
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 16.dp).testTag("chapter-divider-$chapter"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HorizontalDivider(Modifier.fillMaxWidth(0.4f))
        Text(
            chapterCount(chapter, chapters),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** "Chapter 2 of 12". */
internal fun chapterCount(chapter: Int, chapters: Int): String = "Chapter ${chapter + 1} of $chapters"

/** How long the reader keeps the screen on without the page moving. */
internal const val SCREEN_ON_IDLE_MS = 10 * 60_000L

/** The title the reader shows: the book's own title from the EPUB, else the file's name. */
internal fun readerTitle(book: app.vsmobile.library.Book, doc: ReaderUi): String =
    (doc as? ReaderUi.Ready)?.doc?.title?.trim()?.takeIf { it.isNotEmpty() } ?: book.title

/** The app bar's title on the reader screen: the book and chapter; tapping it lists the chapters. */
@Composable
fun ReaderBarTitle(vm: ReaderViewModel) {
    val book by vm.book.collectAsStateWithLifecycle()
    val doc by vm.doc.collectAsStateWithLifecycle()
    val position by vm.position.collectAsStateWithLifecycle()
    val b = book ?: return
    val chapters = (doc as? ReaderUi.Ready)?.doc?.chapters?.map { it.title }.orEmpty()
    ReaderChapterTitle(readerTitle(b, doc), chapters, position.chapter, onPick = { vm.goTo(it) })
}

@Composable
internal fun ReaderChapterTitle(bookTitle: String, chapters: List<String>, selected: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.heightIn(min = 48.dp).clickable(enabled = chapters.isNotEmpty(), onClickLabel = "Choose a chapter", role = Role.DropdownList) { open = true }
                .testTag("reader-title"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                app.vsmobile.ui.player.playerTitle(bookTitle, chapters.getOrNull(selected).orEmpty()),
                style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (chapters.isNotEmpty()) Text(" \u25BE", style = MaterialTheme.typography.titleMedium)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            chapters.forEachIndexed { i, title ->
                DropdownMenuItem(
                    text = { Text(title) },
                    onClick = { open = false; onPick(i) },
                    modifier = Modifier.testTag("reader-chapter-$i"),
                )
            }
        }
    }
}

/** The app bar's ⋮ menu on the reader screen. */
@Composable
fun ReaderBarMenu(
    sheets: ReaderSheets,
    onAddBookmark: () -> Unit,
    textScale: Float = 1f,
    onTextScale: (Float) -> Unit = {},
    /** Offers "Rate on Hardcover" and "About this book" when a Hardcover token is set. */
    canRate: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_more), contentDescription = "Book menu") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Add bookmark") }, onClick = { open = false; onAddBookmark() }, modifier = Modifier.testTag("add-bookmark"))
            DropdownMenuItem(text = { Text("Bookmarks") }, onClick = { open = false; sheets.bookmarks = true })
            DropdownMenuItem(text = { Text("Find in book") }, onClick = { open = false; sheets.find = true }, modifier = Modifier.testTag("find-in-book"))
            DropdownMenuItem(text = { Text("Deck for this book\u2026") }, onClick = { open = false; sheets.deck = true })
            if (canRate) DropdownMenuItem(text = { Text("Rate on Hardcover\u2026") }, onClick = { open = false; sheets.rate = true })
            if (canRate) DropdownMenuItem(text = { Text("About this book\u2026") }, onClick = { open = false; sheets.about = true })
            TextSizeRow(textScale, onTextScale)
        }
    }
}

/** The menu's text size row: smaller and larger by 10%, staying open so the page behind shows the change. */
@Composable
internal fun TextSizeRow(scale: Float, onScale: (Float) -> Unit) {
    Row(Modifier.padding(start = 12.dp, end = 4.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Text ${(scale * 100).roundToInt()}%", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).testTag("text-size"))
        TextButton(onClick = { onScale(stepScale(scale, -1)) }, enabled = scale > MIN_TEXT_SCALE + 0.01f, modifier = Modifier.testTag("text-smaller")) {
            Text("A\u2212", style = MaterialTheme.typography.bodyMedium)
        }
        TextButton(onClick = { onScale(stepScale(scale, 1)) }, enabled = scale < MAX_TEXT_SCALE - 0.01f, modifier = Modifier.testTag("text-larger")) {
            Text("A+", style = MaterialTheme.typography.titleLarge)
        }
    }
}

/** [scale] one 10% step up or down, kept within the text size setting's range. */
internal fun stepScale(scale: Float, direction: Int): Float =
    ((scale * 10).roundToInt() + direction).div(10f).coerceIn(MIN_TEXT_SCALE, MAX_TEXT_SCALE)

/** Up to [radius] characters either side of the first match of [query] in [text], with "…" where it was cut. */
internal fun snippet(text: String, query: String, radius: Int = 80): String {
    val at = app.vsmobile.ui.player.fold(text).indexOf(app.vsmobile.ui.player.fold(query.trim()))
    if (at < 0 || text.length <= radius * 2) return text
    val from = (at - radius).coerceAtLeast(0)
    val to = (at + query.trim().length + radius).coerceAtMost(text.length)
    return (if (from > 0) "\u2026" else "") + text.substring(from, to) + (if (to < text.length) "\u2026" else "")
}

/** Find a word or phrase in the whole book; tapping a result opens it there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookFindSheet(doc: EpubDoc, onPick: (BookHit) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val hits = remember(doc, query) { findInBook(doc, query) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Find in book") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("find-query"),
        )
        if (query.isNotBlank()) {
            Text(
                app.vsmobile.ui.theme.numerals(
                    when (hits.size) {
                        1 -> "1 paragraph"
                        200 -> "200+ paragraphs"
                        else -> "${hits.size} paragraphs"
                    },
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(bottom = 24.dp)) {
            items(hits, key = { "${it.chapter}:${it.paragraph}" }) { h ->
                Column(
                    Modifier.fillMaxWidth().clickable { onPick(h) }.padding(horizontal = 16.dp, vertical = 10.dp).testTag("find-hit-${h.chapter}-${h.paragraph}"),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(doc.chapters[h.chapter].title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(highlighted(snippet(h.text, query), query, app.vsmobile.ui.theme.markedWord()), style = MaterialTheme.typography.bodyMedium.copy(fontFamily = app.vsmobile.ui.theme.ReadingFamily))
                }
            }
        }
    }
}
