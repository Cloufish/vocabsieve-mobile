package app.vsmobile.ui.settings

import androidx.annotation.DrawableRes
import app.vsmobile.R

/** The settings screens a search result can open. */
enum class SettingsPage(
    val title: String,
    @param:DrawableRes val icon: Int,
    /** What is on the page, in the words someone looking for it would use. */
    val contents: String,
    val section: SettingsSection?,
) {
    PROFILES("Profiles", R.drawable.ic_account_circle, "One for each language you learn", null),
    GENERAL("General", R.drawable.ic_settings, "Target language, translation, web lookup", SettingsSection.WORDS),
    SOURCES("Sources", R.drawable.ic_book, "Which dictionaries and pronunciations to ask, and in what order", SettingsSection.WORDS),
    LOCAL_RESOURCES("Manage local resources", R.drawable.ic_folder_outline, "Download or import dictionaries", SettingsSection.WORDS),
    PROCESSING("Processing", R.drawable.ic_auto_fix_high, "How words and definitions are cleaned up", SettingsSection.WORDS),
    ANKI("Anki", R.drawable.ic_style, "Connection, deck, note type and fields", SettingsSection.CARDS),
    TRACKING("Tracking", R.drawable.ic_trending_up, "Word colours, and the cards they come from", SettingsSection.CARDS),
    PLAYER("Player", R.drawable.ic_headphones, "Library folders, speed, pauses, daily goal", SettingsSection.BOOKS),
    INTERFACE("Interface", R.drawable.ic_palette, "Theme, colours, text size", SettingsSection.BOOKS),
    HARDCOVER("Hardcover", R.drawable.ic_local_library, "Ratings and progress on hardcover.app", SettingsSection.BOOKS),
    NETWORK("Network", R.drawable.ic_wifi, "Translation server", SettingsSection.APP),
    MISC("Misc", R.drawable.ic_more_horiz, "Reset the settings, delete your data", SettingsSection.APP),
    ABOUT("About", R.drawable.ic_info, "Version, licence, privacy policy", SettingsSection.APP),
}

/** The headings of the settings menu, in its order. */
enum class SettingsSection(val title: String) {
    WORDS("Looking words up"),
    CARDS("Cards"),
    BOOKS("Listening and reading"),
    APP("The app"),
}

/** One setting: its label as the screen shows it, and extra words people may search for. */
data class SettingsEntry(val label: String, val page: SettingsPage, val keywords: String = "")

private fun e(label: String, page: SettingsPage, keywords: String = "") = SettingsEntry(label, page, keywords)

val SETTINGS_INDEX: List<SettingsEntry> = listOf(
    e("Profiles", SettingsPage.PROFILES, "language add delete switch rename"),
    e("Target language", SettingsPage.GENERAL, "profile language"),
    e("Bold selected word", SettingsPage.GENERAL, "sentence highlight"),
    e("Translate to", SettingsPage.GENERAL, "translation language google"),
    e("Web lookup", SettingsPage.GENERAL, "url pattern browser"),
    e("Forvo audio format", SettingsPage.GENERAL, "mp3 ogg pronunciation"),
    e("Dictionary groups", SettingsPage.SOURCES, "group 1 group 2 dictionaries order"),
    e("Pronunciation sources", SettingsPage.SOURCES, "forvo wiktionary audio pronunciation"),
    e("Forvo API key", SettingsPage.SOURCES, "pronunciation key"),
    e("Lemmatization", SettingsPage.SOURCES, "lemma policy original"),
    e("Word preprocessing rules", SettingsPage.PROCESSING, "regex pattern replacement"),
    e("Dictionary processing", SettingsPage.PROCESSING, "skip top lines collapse newlines html"),
    e("Enable sending notes to Anki", SettingsPage.ANKI, "anki on off"),
    e("Connection", SettingsPage.ANKI, "ankidroid ankiconnect api url"),
    e("Deck", SettingsPage.ANKI, "anki deck"),
    e("Note type", SettingsPage.ANKI, "model anki"),
    e("Default tags", SettingsPage.ANKI, "tags anki"),
    e("Field mapping", SettingsPage.ANKI, "fields sentence word definition pronunciation sentence audio"),
    e("Hardcover API token", SettingsPage.HARDCOVER, "goodreads rating score stars currently reading shelf key"),
    e("Want to Read and Paused shelves", SettingsPage.HARDCOVER, "hardcover want to read pause paused shelf sync"),
    e("Lingva URL", SettingsPage.NETWORK, "google translate server translation"),
    e("Colour words in the transcript", SettingsPage.TRACKING, "color highlight known"),
    e("Colour words by", SettingsPage.TRACKING, "color anki score"),
    e("Tracked deck", SettingsPage.TRACKING, "deck anki tracking known words subdecks"),
    e("Anki tracking", SettingsPage.TRACKING, "mature young new query match fields"),
    e("Word scoring", SettingsPage.TRACKING, "points known learning"),
    e("Theme", SettingsPage.INTERFACE, "dark light"),
    e("Material You colours", SettingsPage.INTERFACE, "dynamic color"),
    e("Colours", SettingsPage.INTERFACE, "accent colour color theme paper sepia ink"),
    e("Text size", SettingsPage.INTERFACE, "font transcript"),
    e("Allow editing definitions", SettingsPage.INTERFACE, "edit definition"),
    e("Capitalize first letter", SettingsPage.MISC, "sentence"),
    e("Reset settings", SettingsPage.MISC, "defaults"),
    e("Delete all user data", SettingsPage.MISC, "erase wipe"),
    e("Library folders", SettingsPage.PLAYER, "audiobooks add remove library"),
    e("Pause after tapping a word", SettingsPage.PLAYER, "playback"),
    e("Play on after the lookup closes or the card is added", SettingsPage.PLAYER, "resume continue playback lookup card added"),
    e("Go back to the word's line after the lookup", SettingsPage.PLAYER, "rewind sentence line lookup replay back"),
    e("Follow playback again after scrolling the transcript", SettingsPage.PLAYER, "auto follow scroll transcript seconds"),
    e("Go back a little when resuming", SettingsPage.PLAYER, "rewind resume pause playback"),
    e("Skip silences", SettingsPage.PLAYER, "silence pause trim shorten faster playback"),
    e("Daily listening goal", SettingsPage.PLAYER, "goal minutes target streak listened today"),
    e("Remind me in the evening if the goal isn't reached", SettingsPage.PLAYER, "reminder notification goal evening"),
    e("Webhook when the goal is reached", SettingsPage.PLAYER, "n8n webhook notify automation post goal reached"),
    e("Download missing covers", SettingsPage.PLAYER, "cover image"),
    e("Headset \"next\" button mines the current sentence", SettingsPage.PLAYER, "bluetooth headphones"),
    e("Clip padding", SettingsPage.PLAYER, "audio clip sentence audio extra"),
    e("Skip interval", SettingsPage.PLAYER, "rewind forward seek seconds"),
    e("Default speed", SettingsPage.PLAYER, "playback rate tempo"),
    e("\"Mine this moment\" length", SettingsPage.PLAYER, "last seconds"),
    e("Dictionaries", SettingsPage.LOCAL_RESOURCES, "import delete dictionary"),
    e("Conjugations", SettingsPage.LOCAL_RESOURCES, "conjugations.json migaku import"),
    e("Cognates", SettingsPage.LOCAL_RESOURCES, "cognet download similar words"),
    e("Privacy policy", SettingsPage.ABOUT, "data sent online tracking"),
    e("Licence", SettingsPage.ABOUT, "license gpl free software copyright source"),
    e("Libraries, data and fonts", SettingsPage.ABOUT, "licence license credits attribution"),
    e("Version", SettingsPage.ABOUT, "about source code github"),
)

/** Entries whose label, page or keywords contain every word of [query], ignoring case; labels that start with it first. */
fun searchSettings(query: String, index: List<SettingsEntry> = SETTINGS_INDEX): List<SettingsEntry> {
    val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    val q = query.trim().lowercase()
    return index
        .filter { entry ->
            val text = "${entry.label} ${entry.page.title} ${entry.keywords}".lowercase()
            words.all { it in text }
        }
        .sortedBy { if (it.label.lowercase().startsWith(q)) 0 else if (q in it.label.lowercase()) 1 else 2 }
}
