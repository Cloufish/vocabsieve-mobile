package app.vsmobile.mining

import app.vsmobile.anki.MediaAttachment
import app.vsmobile.dict.escapeHtml
import app.vsmobile.anki.NewNote
import app.vsmobile.settings.AnkiPrefs

const val UNVERIFIED_TAG = "vs-unverified"

object NoteBuilder {
    /**
     * HTML for the Sentence field: [sentence] escaped, with the first case-insensitive whole-word occurrence of
     * [selection] in `<b>…</b>` (keeping the sentence's own casing) and the first letter capitalised if asked.
     * A selection that isn't found leaves the text unbolded.
     */
    fun formatSentence(sentence: String, selection: String, bold: Boolean, capitalize: Boolean): String {
        var text = sentence
        if (capitalize) {
            val i = text.indexOfFirst { it.isLetter() }
            if (i >= 0) text = text.substring(0, i) + text[i].uppercase() + text.substring(i + 1)
        }
        if (!bold || selection.isEmpty()) return escapeHtml(text)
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
        val picture = if (imageFilename != null && imageBase64 != null && f.image.isNotEmpty()) {
            listOf(MediaAttachment(imageFilename, imageBase64, listOf(f.image)))
        } else emptyList()

        val tags = (draft.tags + if (draft.unverified) listOf(UNVERIFIED_TAG) else emptyList()).distinct()
        return NewNote(deck, anki.noteType, fields, tags, audio, picture)
    }
}

fun resolveDeck(global: String, override: String?): String = override ?: global

/** Replaces the last `::` segment of [global] with [bookFolder]; appends one when [global] has no `::`. */
fun suggestedBookDeck(global: String, bookFolder: String): String =
    if ("::" in global) global.substringBeforeLast("::") + "::" + bookFolder else "$global::$bookFolder"
