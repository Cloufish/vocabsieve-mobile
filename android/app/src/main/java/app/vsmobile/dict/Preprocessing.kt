package app.vsmobile.dict

data class PreprocessRule(val pattern: String, val replacement: String)

/** Each rule gets this long; catastrophic-backtracking patterns are abandoned (skipped) after it. */
internal const val RULE_BUDGET_MS = 200L

private class RuleTimeout : RuntimeException()

/** A view of [inner] whose reads fail once [deadlineNs] has passed, so a runaway regex stops. */
private class DeadlineSeq(private val inner: CharSequence, private val deadlineNs: Long) : CharSequence {
    override val length get() = inner.length
    override fun get(index: Int): Char {
        if (System.nanoTime() > deadlineNs) throw RuleTimeout()
        return inner[index]
    }
    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = DeadlineSeq(inner.subSequence(startIndex, endIndex), deadlineNs)
    override fun toString() = inner.toString()
}

private fun compile(pattern: String): Regex? = if (pattern.isEmpty()) null else try { Regex(pattern) } catch (e: Exception) { null }

/** Null when [rule] is usable, else why not. */
fun ruleError(rule: PreprocessRule): String? {
    if (rule.pattern.isEmpty()) return "Pattern is empty"
    return try {
        Regex(rule.pattern); null
    } catch (e: Exception) {
        "Invalid regex: ${(e.message ?: "syntax error").lineSequence().first()}"
    }
}

/**
 * Applies [rules] in order. A rule that doesn't compile, throws, runs out of its time budget or would leave the word
 * blank is skipped. May burn up to [RULE_BUDGET_MS] per rule: call it off the main thread.
 */
fun applyPreprocessing(word: String, rules: List<PreprocessRule>): String {
    var w = word
    for (r in rules) {
        val re = compile(r.pattern) ?: continue
        val next = try {
            re.replace(DeadlineSeq(w, System.nanoTime() + RULE_BUDGET_MS * 1_000_000), r.replacement)
        } catch (e: Exception) {
            continue
        } catch (e: StackOverflowError) {
            continue
        }
        if (next.isNotBlank()) w = next
    }
    return w
}
