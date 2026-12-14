package app.vsmobile.anki

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import app.vsmobile.settings.FieldMap
import com.ichi2.anki.api.AddContentApi

/** The note type VocabSieve ships; matches the desktop app's default field names. */
object DefaultNoteType {
    const val NAME = "vocabsieve-notes"
    val FIELDS = listOf("Sentence", "Word", "Definition", "Definition#2", "Pronunciation", "Image", "Sentence audio")
    const val FRONT = "<div class=\"sentence\">{{Sentence}}</div>"
    const val BACK = "{{FrontSide}}<hr id=answer><div class=\"word\">{{Word}}</div><div>{{Definition}}</div>" +
        "<div>{{Definition#2}}</div>{{Pronunciation}}{{Image}}{{Sentence audio}}"
    const val CSS = ".card{font-family:sans-serif;font-size:20px;text-align:left}" +
        ".sentence b{color:#1565C0}.word{font-size:24px;font-weight:bold}"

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

/** Creates [DefaultNoteType] (and [deck] if missing) in AnkiDroid. Blocking: call off the main thread. */
fun createDefaultNoteType(gw: AnkiDroidGateway, deck: String): DefaultModelResult {
    if (!gw.isInstalled()) return DefaultModelResult.AnkiDroidMissing
    if (!gw.hasPermission()) return DefaultModelResult.PermissionNeeded
    val models = gw.modelNames() ?: return DefaultModelResult.Failed("Couldn't read note types from AnkiDroid. Open AnkiDroid once, then try again")
    val decks = gw.deckNames() ?: return DefaultModelResult.Failed("Couldn't read decks from AnkiDroid")
    val deckMissing = deck.isNotBlank() && deck !in decks.values
    if (DefaultNoteType.NAME in models.values) {
        if (deckMissing && gw.addDeck(deck) == null) {
            return DefaultModelResult.Failed("AnkiDroid couldn't create the deck")
        }
        return DefaultModelResult.AlreadyExists(deckCreated = deckMissing)
    }
    val id = gw.addCustomModel(
        DefaultNoteType.NAME, DefaultNoteType.FIELDS, DefaultNoteType.FRONT, DefaultNoteType.BACK, DefaultNoteType.CSS,
    ) ?: return DefaultModelResult.Failed("AnkiDroid refused to create the note type")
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
