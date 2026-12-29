package app.vsmobile.anki

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import app.vsmobile.lang.isRightToLeft
import app.vsmobile.lang.textLocale
import app.vsmobile.settings.FieldMap
import com.ichi2.anki.api.AddContentApi

/** A note type's name, its one card's two sides and their CSS. */
data class NoteTemplate(val name: String, val front: String, val back: String, val css: String)

/**
 * The note types VocabSieve ships; the field names match the desktop app's defaults and are the same in all of them.
 *
 * Most languages share [NAME]. A language whose cards need more than a plain font has a note type of its own, for example
 * "vocabsieve-notes-ja": Chinese, Japanese and Korean, because a card must say which of them its characters belong to and
 * they are hard to read small; and the languages written from right to left. A second note type rather than a change to the
 * first, so cards people already have stay as they are and Anki doesn't ask for a full sync.
 */
object DefaultNoteType {
    const val NAME = "vocabsieve-notes"
    val FIELDS = listOf("Sentence", "Word", "Definition", "Definition#2", "Pronunciation", "Image", "Sentence audio")

    private const val CSS = ".card{font-family:sans-serif;font-size:20px;text-align:start}" +
        ".sentence b{color:#1565C0}.word{font-size:24px;font-weight:bold}"

    /** Fonts of AnkiDroid, AnkiMobile and desktop Anki, in that order; without them the system picks one by the card's language. */
    private val FONTS = mapOf(
        "ja" to "\"Noto Sans CJK JP\",\"Noto Sans JP\",\"Hiragino Sans\",\"Yu Gothic\",sans-serif",
        "zh" to "\"Noto Sans CJK SC\",\"Noto Sans SC\",\"PingFang SC\",\"Microsoft YaHei\",sans-serif",
        "ko" to "\"Noto Sans CJK KR\",\"Noto Sans KR\",\"Apple SD Gothic Neo\",\"Malgun Gothic\",sans-serif",
        "ar" to "\"Noto Naskh Arabic\",\"Geeza Pro\",\"Traditional Arabic\",serif",
    )

    private fun isSpecial(lang: String) = lang in FONTS || isRightToLeft(lang)

    /** The name of the note type for notes in [lang]. */
    fun nameFor(lang: String): String = if (isSpecial(lang)) "$NAME-$lang" else NAME

    fun forLanguage(lang: String): NoteTemplate {
        // "auto" goes by the text, so one note type serves every language that needs nothing else.
        val attributes = when {
            !isSpecial(lang) -> "dir=\"auto\""
            isRightToLeft(lang) -> "lang=\"${textLocale(lang)}\" dir=\"rtl\""
            else -> "lang=\"${textLocale(lang)}\""
        }
        val more = when {
            !isSpecial(lang) -> ""
            // The vowel marks above and below the letters need room between the lines.
            isRightToLeft(lang) -> font(lang) + ".sentence{font-size:28px;line-height:1.8}.word{font-size:34px;line-height:1.8}"
            // Korean puts spaces between its words, so a line should end there and not inside a word.
            lang == "ko" -> font(lang) + ".sentence{font-size:24px;line-height:1.6;word-break:keep-all}.word{font-size:30px}"
            else -> font(lang) + ".sentence{font-size:26px;line-height:1.6}.word{font-size:36px}"
        }
        return NoteTemplate(
            name = nameFor(lang),
            front = "<div class=\"sentence\" $attributes>{{Sentence}}</div>",
            back = "{{FrontSide}}<hr id=answer><div class=\"word\" $attributes>{{Word}}</div><div dir=\"auto\">{{Definition}}</div>" +
                "<div dir=\"auto\">{{Definition#2}}</div>{{Pronunciation}}{{Image}}{{Sentence audio}}",
            css = CSS + more,
        )
    }

    private fun font(lang: String) = FONTS[lang]?.let { ".sentence,.word{font-family:$it}" }.orEmpty()

    fun fieldMap() = FieldMap(
        sentence = "Sentence",
        word = "Word",
        definition = "Definition",
        definition2 = "Definition#2",
        pronunciation = "Pronunciation",
        image = "Image",
        sentenceAudio = "Sentence audio",
    )
}

sealed class DefaultModelResult {
    data class Created(val modelId: Long, val deckCreated: Boolean) : DefaultModelResult()
    data class AlreadyExists(val deckCreated: Boolean) : DefaultModelResult()
    data object AnkiDroidMissing : DefaultModelResult()
    data object PermissionNeeded : DefaultModelResult()
    data class Failed(val message: String) : DefaultModelResult()
}

/** The slice of AnkiDroid's AddContentApi that note-type creation needs; null returns mean the call failed. */
interface AnkiDroidGateway {
    fun isInstalled(): Boolean
    fun hasPermission(): Boolean
    fun modelNames(): Map<Long, String>?
    fun deckNames(): Map<Long, String>?
    fun addCustomModel(name: String, fields: List<String>, front: String, back: String, css: String): Long?
    fun addDeck(name: String): Long?
}

/** Creates the [DefaultNoteType] for [lang] (and [deck] if missing) in AnkiDroid. Blocking: call off the main thread. */
fun createDefaultNoteType(gw: AnkiDroidGateway, deck: String, lang: String): DefaultModelResult {
    val template = DefaultNoteType.forLanguage(lang)
    if (!gw.isInstalled()) return DefaultModelResult.AnkiDroidMissing
    if (!gw.hasPermission()) return DefaultModelResult.PermissionNeeded
    val models = gw.modelNames() ?: return DefaultModelResult.Failed("Couldn't read note types from AnkiDroid. Open AnkiDroid once, then try again")
    val decks = gw.deckNames() ?: return DefaultModelResult.Failed("Couldn't read decks from AnkiDroid")
    val deckMissing = deck.isNotBlank() && deck !in decks.values
    if (template.name in models.values) {
        if (deckMissing && gw.addDeck(deck) == null) {
            return DefaultModelResult.Failed("AnkiDroid couldn't create the deck")
        }
        return DefaultModelResult.AlreadyExists(deckCreated = deckMissing)
    }
    val id = gw.addCustomModel(template.name, DefaultNoteType.FIELDS, template.front, template.back, template.css)
        ?: return DefaultModelResult.Failed("AnkiDroid refused to create the note type")
    if (deckMissing && gw.addDeck(deck) == null) {
        return DefaultModelResult.Failed("Created the note type but AnkiDroid refused to create the deck")
    }
    return DefaultModelResult.Created(id, deckCreated = deckMissing)
}

class AddContentApiGateway(private val context: Context) : AnkiDroidGateway {
    private val api by lazy { AddContentApi(context) }

    override fun isInstalled() = AddContentApi.getAnkiDroidPackageName(context) != null

    override fun hasPermission() =
        ContextCompat.checkSelfPermission(context, AddContentApi.READ_WRITE_PERMISSION) == PackageManager.PERMISSION_GRANTED

    // AnkiDroid can throw (provider missing, permission revoked); the gateway contract is null on failure.
    private fun <T> safe(block: () -> T?): T? = try { block() } catch (e: Exception) { null }

    override fun modelNames(): Map<Long, String>? = safe { api.modelList }
    override fun deckNames(): Map<Long, String>? = safe { api.deckList }

    override fun addCustomModel(name: String, fields: List<String>, front: String, back: String, css: String): Long? =
        safe {
            api.addNewCustomModel(
                name, fields.toTypedArray(), arrayOf("Card 1"), arrayOf(front), arrayOf(back), css, null, null,
            )
        }

    override fun addDeck(name: String): Long? = safe { api.addNewDeck(name) }
}
