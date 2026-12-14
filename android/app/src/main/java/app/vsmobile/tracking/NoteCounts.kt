package app.vsmobile.tracking

import app.vsmobile.anki.NoteInfo
import app.vsmobile.dict.htmlToPlain
import app.vsmobile.settings.FieldMatch

private val WORD_FIELDS = listOf("Word", "Term")
private val CONTEXT_FIELDS = listOf("Sentence", "Context", "Example")

/**
 * The fields of a [model] note that hold the word and its context: the [chosen] ones, else the defaults. Resolved,
 * so "" means ignore: a chosen "" and a chosen field the note type lacks both end up there.
 */
fun matchFor(model: String, fieldNames: Set<String>, chosen: Map<String, FieldMatch>): FieldMatch {
    val c = chosen[model]
    fun resolve(pick: String?, defaults: List<String>): String =
        if (pick == null) defaults.firstOrNull { it in fieldNames } ?: "" else pick.takeIf { it in fieldNames } ?: ""
    return FieldMatch(resolve(c?.word, WORD_FIELDS), resolve(c?.context, CONTEXT_FIELDS))
}

// Braces are escaped on purpose: Android's ICU regex engine rejects an unescaped } (the JVM accepts it), and the
// pattern would then fail at class initialisation on the phone only.
private val SOUND = Regex("\\[sound:[^\\]]*\\]")

/** An innermost cloze: its body holds no further "{{". Group 1 is the answer, an optional ::hint follows. */
private val CLOZE = Regex("\\{\\{c\\d+::((?:(?!\\{\\{)[\\s\\S])*?)(?:::(?:(?!\\{\\{)[\\s\\S])*?)?\\}\\}")
private const val MAX_CLOZE_DEPTH = 10
private val TAG = Regex("<[^>]*>")

/** Plain text of a note field: sounds dropped, clozes reduced to their answer, every tag a word break, entities decoded. */
internal fun cleanField(html: String): String =
    htmlToPlain(TAG.replace(unCloze(SOUND.replace(html, " "))) { " ${it.value} " })

/** Replaces clozes by their answers, innermost first so nested ones work; bounded, so odd input can't loop. */
private fun unCloze(text: String): String {
    var s = text
    repeat(MAX_CLOZE_DEPTH) {
        val next = CLOZE.replace(s, "$1")
        if (next == s) return s
        s = next
    }
    return s
}

/**
 * Adds one chunk of [notes] to [into]: the word as target, and each distinct other word of the context once per note.
 * Phrases as words are dropped. [mature] picks the columns.
 */
suspend fun addNotes(
    into: MutableMap<String, WordRecord>,
    notes: List<NoteInfo>,
    mature: Boolean,
    chosen: Map<String, FieldMatch>,
    keys: WordKeys,
) {
    for (note in notes) {
        val match = matchFor(note.modelName, note.fields.keys, chosen)
        val word = match.word?.takeIf { it.isNotEmpty() }?.let { cleanField(note.fields.getValue(it)) }
        val target = word?.takeIf { w -> w.isNotEmpty() && w.none { it.isWhitespace() } }?.let { keys.key(it) }
        if (target != null) into.merge(target, tgt(mature)) { a, b -> add(a, b) }
        val context = match.context?.takeIf { it.isNotEmpty() }?.let { cleanField(note.fields.getValue(it)) } ?: continue
        for (k in keys.keys(context).toSet()) {
            if (k != target) into.merge(k, ctx(mature)) { a, b -> add(a, b) }
        }
    }
}

private fun tgt(mature: Boolean) = if (mature) WordRecord(matureTgt = 1) else WordRecord(youngTgt = 1)
private fun ctx(mature: Boolean) = if (mature) WordRecord(matureCtx = 1) else WordRecord(youngCtx = 1)
private fun add(a: WordRecord, b: WordRecord) = a.copy(
    matureTgt = a.matureTgt + b.matureTgt, matureCtx = a.matureCtx + b.matureCtx,
    youngTgt = a.youngTgt + b.youngTgt, youngCtx = a.youngCtx + b.youngCtx,
)
