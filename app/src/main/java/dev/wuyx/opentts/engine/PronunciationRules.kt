package dev.wuyx.opentts.engine

import dev.wuyx.opentts.data.Rule
import dev.wuyx.opentts.data.Store

/** Applies user pronunciation rules (`regex = replacement`, top to bottom) to text before synthesis. */
class PronunciationRules(private val store: Store) {
    private var cachedFor: List<Rule>? = null
    private var compiled: List<Pair<Regex, String>> = emptyList()

    fun apply(text: String): String {
        val rules = store.rules.value
        if (cachedFor !== rules) {
            compiled = rules.filter { it.enabled }.mapNotNull { r ->
                runCatching { Regex(r.pattern) }.getOrNull()?.let { it to r.replacement }
            }
            cachedFor = rules
        }
        var out = text
        for ((regex, replacement) in compiled) out = regex.replace(out, replacement)
        return out
    }

    companion object {
        /** Returns null when [pattern] is a valid regex, else the error message. */
        fun validate(pattern: String): String? = runCatching { Regex(pattern); null }.getOrElse { it.message ?: "正则表达式语法错误" }
    }
}
