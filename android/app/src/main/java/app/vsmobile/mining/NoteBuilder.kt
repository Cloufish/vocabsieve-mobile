package app.vsmobile.mining

import app.vsmobile.anki.MediaAttachment
import app.vsmobile.dict.escapeHtml
import app.vsmobile.anki.NewNote
import app.vsmobile.settings.AnkiPrefs

const val UNVERIFIED_TAG = "vs-unverified"
const val PRON_FILE_PREFIX = "vs-pron-"

object NoteBuilder {
    /**
     * HTML for the Sentence field: [sentence] escaped, with [selection] in `<b>…</b>` (keeping the sentence's own
     * casing) and the first letter capitalised if asked. With [selectionStart] (the selection's offset in the cue)
     * still pointing at the selection, exactly that span is bolded, which works for unspaced CJK text and repeated
     * words. Otherwise (no offset, or the user edited the sentence) the first case-insensitive whole-word occurrence
     * is bolded; a selection that isn't found leaves the text unbolded.
     */
    fun formatSentence(
        sentence: String, selection: String, bold: Boolean, capitalize: Boolean, selectionStart: Int? = null,
        /** A second span to bold, in [sentence]'s offsets: a separated verb particle. Only bolded with the selection. */
        alsoBold: IntRange? = null,
    ): String {
        var text = sentence
        var capital = -1
        if (capitalize) {
            capital = text.indexOfFirst { it.isLetter() }
            if (capital >= 0) text = text.substring(0, capital) + text[capital].uppercase() + text.substring(capital + 1)
        }
        if (!bold || selection.isEmpty()) return escapeHtml(text)
        val primary = selectionRange(sentence, selection, selectionStart) ?: return escapeHtml(text)
        val spans = listOfNotNull(primary, alsoBold?.takeIf { it.first >= 0 && it.last < sentence.length && (it.first > primary.last || it.last < primary.first) })
            .sortedBy { it.first }
        // Uppercasing can change the length (ß → SS): offsets after the capitalised letter move with it.
        val grow = text.length - sentence.length
        fun shifted(at: Int) = if (capital in 0 until at) at + grow else at
        val out = StringBuilder()
        var at = 0
        for (r in spans) {
            val a = shifted(r.first)
            val b = shifted(r.last + 1)
            out.append(escapeHtml(text.substring(at, a))).append("<b>").append(escapeHtml(text.substring(a, b))).append("</b>")
            at = b
        }
        return out.append(escapeHtml(text.substring(at))).toString()
    }

    /**
     * The selection's span in [sentence]: at [selectionStart] while that still points at it (exact for unspaced CJK
     * text and repeated words), else the first case-insensitive whole-word occurrence; null when it isn't there.
     */
    fun selectionRange(sentence: String, selection: String, selectionStart: Int? = null): IntRange? {
        if (selection.isEmpty()) return null
        selectionStart?.takeIf { it >= 0 && sentence.regionMatches(it, selection, 0, selection.length, ignoreCase = true) }
            ?.let { return it until it + selection.length }
        var from = 0
        while (true) {
            val i = sentence.indexOf(selection, from, ignoreCase = true)
            if (i < 0) return null
            val end = i + selection.length
            val startOk = i == 0 || !sentence[i - 1].isLetterOrDigit()
            val endOk = end == sentence.length || !sentence[end].isLetterOrDigit()
            if (startOk && endOk) return i until end
            from = i + 1
        }
    }

    fun bookTag(title: String): String = title.trim().replace(Regex("\\s+"), "_")

    /**
     * Maps the draft onto the configured fields. Media is attached only when its filename and base64 are given;
     * pass an empty base64 to describe the attachment without loading the file.
     */
    fun build(
        draft: NoteDraft,
        anki: AnkiPrefs,
        deck: String,
        audioFilename: String?,
        imageFilename: String?,
        audioBase64: String?,
        imageBase64: String?,
        /** Base64 of the pronunciation file (empty to describe it only); null leaves it out. */
        pronBase64: String? = null,
    ): NewNote {
        val f = anki.fields
        val fields = linkedMapOf<String, String>()
        fun put(name: String, value: String) { if (name.isNotEmpty()) fields[name] = value }
        put(f.sentence, draft.sentence)
        put(f.word, escapeHtml(draft.word))
        put(f.definition, draft.definition1)
        put(f.definition2, draft.definition2)
        put(f.pronunciation, draft.pronunciationHtml)
        put(f.image, "")

        // Without a dedicated audio field, [sound:…] is appended to the Sentence field.
        val audioField = f.sentenceAudio.ifEmpty { f.sentence }
        val audio = if (audioFilename != null && audioBase64 != null && audioField.isNotEmpty()) {
            listOf(MediaAttachment(audioFilename, audioBase64, listOf(audioField)))
        } else emptyList()
        val pronFile = draft.pronunciationFile
        val pron = if (pronFile != null && pronBase64 != null && f.pronunciation.isNotEmpty()) {
            listOf(MediaAttachment(PRON_FILE_PREFIX + pronFile.name, pronBase64, listOf(f.pronunciation)))
        } else emptyList()
        val picture = if (imageFilename != null && imageBase64 != null && f.image.isNotEmpty()) {
            listOf(MediaAttachment(imageFilename, imageBase64, listOf(f.image)))
        } else emptyList()

        val tags = (draft.tags + if (draft.unverified) listOf(UNVERIFIED_TAG) else emptyList()).distinct()
        return NewNote(deck, anki.noteType, fields, tags, audio + pron, picture)
    }
}

fun resolveDeck(global: String, override: String?): String = override ?: global

/** Replaces the last `::` segment of [global] with [bookFolder]; appends one when [global] has no `::`. */
fun suggestedBookDeck(global: String, bookFolder: String): String =
    if ("::" in global) global.substringBeforeLast("::") + "::" + bookFolder else "$global::$bookFolder"

/** Whether [deck] is named after the book in [bookFolder]: it has every word of the book's title. */
fun deckNamesBook(deck: String, bookFolder: String): Boolean {
    val deckWords = deckTitleWords(deck).toSet()
    val title = bookFolder.replace(Regex("""\([^)]*\)|\[[^\]]*]"""), " ")
    // "Author - Title" folders: the title alone is enough.
    val candidates = listOf(title, title.substringAfter(" - ", "")).map { c ->
        deckTitleWords(c).let { w -> if (w.size > 1 && w[0].all(Char::isDigit)) w.drop(1) else w }
    }.filter { it.isNotEmpty() }
    return candidates.isEmpty() || candidates.any { deckWords.containsAll(it) }
}

private fun deckTitleWords(s: String): List<String> = s.lowercase().split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() }
