package com.jobhunter2.pages

/** The part of a `robots.txt` that is about us (RFC 9309, spec 002 FR-19). */
internal class RobotsRules private constructor(
    private val rules: List<Rule>,
) {
    /** The longest matching rule wins, `Allow` wins between equal ones. [path] includes the query. */
    fun allows(path: String): Boolean {
        val normal = path.normalized()
        val best = rules.filter { it.matches(normal) }.maxWithOrNull(compareBy({ it.pattern.length }, { it.allow }))
        return best?.allow ?: true
    }

    private class Rule(
        val allow: Boolean,
        val pattern: String,
    ) {
        private val isExact = pattern.endsWith('$')
        private val parts = pattern.removeSuffix("$").split('*')

        /** Without a regular expression: a file with many `*` could make it run for hours. */
        fun matches(path: String): Boolean {
            if (!path.startsWith(parts.first())) return false
            if (parts.size == 1) return !isExact || path.length == parts.first().length
            var position = parts.first().length
            for (part in parts.subList(1, parts.lastIndex)) {
                val found = path.indexOf(part, position)
                if (found < 0) return false
                position = found + part.length
            }
            val last = parts.last()
            return if (isExact) {
                path.endsWith(last) && path.length - last.length >= position
            } else {
                path.indexOf(last, position) >= 0
            }
        }
    }

    companion object {
        val ALLOW_ALL = RobotsRules(emptyList())

        /** A site can name [product] or give rules for all programs (`*`). Its own rules replace the common ones. */
        fun parse(text: String, product: String): RobotsRules {
            val own = mutableListOf<Rule>()
            val common = mutableListOf<Rule>()
            var hasOwn = false
            var agents = mutableSetOf<String>()
            var inRules = false
            for (line in text.removePrefix("\uFEFF").lineSequence()) {
                val content = line.substringBefore('#')
                if (':' !in content) continue
                val value = content.substringAfter(':').trim()
                when (val key = content.substringBefore(':').trim().lowercase()) {
                    "user-agent" -> {
                        if (inRules) agents = mutableSetOf()
                        inRules = false
                        agents += value.takeWhile { it.isLetterOrDigit() || it in "-_*" }.lowercase()
                        if (product in agents) hasOwn = true
                    }

                    "allow", "disallow" -> {
                        inRules = true
                        // An empty `Disallow` means that everything is allowed.
                        if (value.isEmpty()) continue
                        val rule = Rule(key == "allow", value.normalized())
                        if (product in agents) own += rule
                        if ("*" in agents) common += rule
                    }
                }
            }
            return RobotsRules(if (hasOwn) own else common)
        }
    }
}

private const val UNRESERVED = "-._~"

/** The same address can be written as `/ó`, `/%c3%b3` and `/%C3%B3`. */
private fun String.normalized(): String {
    val bytes = encodeToByteArray()
    val result = StringBuilder(bytes.size)
    var index = 0
    while (index < bytes.size) {
        val char = (bytes[index].toInt() and 0xFF).toChar()
        val code = if (char == '%' && index + 2 < bytes.size) hexAt(bytes, index + 1) else null
        if (code != null) {
            result.appendByte(code)
            index += 3
        } else {
            if (char.code > 0x7F) result.appendByte(char.code) else result.append(char)
            index++
        }
    }
    return result.toString()
}

private fun hexAt(bytes: ByteArray, index: Int): Int? =
    bytes.decodeToString(index, index + 2).takeIf { text -> text.all { it in "0123456789abcdefABCDEF" } }?.toInt(16)

private fun StringBuilder.appendByte(code: Int) {
    val char = code.toChar()
    if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in UNRESERVED) {
        append(char)
    } else {
        append('%').append(code.toString(16).uppercase().padStart(2, '0'))
    }
}
