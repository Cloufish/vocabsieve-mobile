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
    fun formatSentence(sentence: String, selection: String, bold: Boolean, capitalize: Boolean, selectionStart: Int? = null): String {
        var text = sentence
        val start = selectionStart?.takeIf {
            selection.isNotEmpty() && it >= 0 && sentence.regionMatches(it, selection, 0, selection.length, ignoreCase = true)
        }
        var capital = -1
        if (capitalize) {
            capital = text.indexOfFirst { it.isLetter() }
            if (capital >= 0) text = text.substring(0, capital) + text[capital].uppercase() + text.substring(capital + 1)
        }
        if (!bold || selection.isEmpty()) return escapeHtml(text)
        if (start != null) {
            // Uppercasing can change the length (ß → SS): offsets after the capitalised letter move with it.
            val grow = text.length - sentence.length
            fun shifted(at: Int) = if (capital in 0 until at) at + grow else at
            val a = shifted(start)
            val b = shifted(start + selection.length)
            return escapeHtml(text.substring(0, a)) + "<b>" + escapeHtml(text.substring(a, b)) + "</b>" + escapeHtml(text.substring(b))
        }
        var from = 0
        while (true) {
            val i = text.indexOf(selection, from, ignoreCase = true)
            if (i < 0) return escapeHtml(text)
            val end = i + selection.length
            val startOk = i == 0 || !text[i - 1].isLetterOrDigit()
            val endOk = end == text.length || !text[end].isLetterOrDigit()
            if (startOk && endOk) return escapeHtml(text.substring(0, i)) + "<b>" + escapeHtml(text.substring(i, end)) + "</b>" + escapeHtml(text.substring(end))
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

        // Without a dedicated audio field AnkiConnect appends [sound:…] to the Sentence field.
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
