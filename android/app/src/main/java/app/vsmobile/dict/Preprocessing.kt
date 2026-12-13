package app.vsmobile.dict

data class PreprocessRule(val pattern: String, val replacement: String)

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

/** Applies [rules] in order. A rule that doesn't compile, throws, or would leave the word blank is skipped. */
fun applyPreprocessing(word: String, rules: List<PreprocessRule>): String {
    var w = word
    for (r in rules) {
        val re = compile(r.pattern) ?: continue
        val next = try { re.replace(w, r.replacement) } catch (e: Exception) { continue }
        if (next.isNotBlank()) w = next
    }
    return w
}
