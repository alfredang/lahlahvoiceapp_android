package sg.com.tertiarycourses.lahlahvoice.core

/**
 * Everything heard since the recogniser started listening.
 *
 * Its running text isn't enough: when it hears several languages, it starts that text again after a
 * pause and at each change of language, and may finish with nothing. This keeps the earlier parts.
 */
class HeardText {
    private var earlier = ""
    private var current = ""

    val text: String get() = join(earlier, current)

    /** The recogniser's latest running text. */
    fun update(heard: String) {
        val next = heard.trim()
        if (next.isEmpty()) return
        if (startsAgain(current, next)) earlier = text
        current = next
    }

    /** A change of language. One word before it is only the wrong language's guess at the next one. */
    fun languageChanged() {
        if (units(current) > 1) earlier = text
        current = ""
    }

    private fun startsAgain(before: String, after: String) =
        units(before) > 1 && after.length * 2 <= before.length &&
            !before.startsWith(after.substringBefore(' '), ignoreCase = true)

    /** The recogniser can hear the same words again after starting over, so those aren't repeated. */
    private fun join(first: String, second: String): String {
        if (first.isEmpty()) return second
        if (second.startsWith(first, ignoreCase = true)) return second
        val repeated = (minOf(first.length, second.length) downTo 2).firstOrNull {
            first.endsWith(second.take(it), ignoreCase = true) && units(second.take(it)) > 1 &&
                atWordEdge(first, first.length - it) && atWordEdge(second, it)
        } ?: 0
        return "$first ${second.drop(repeated).trim()}".trim()
    }

    /** Whether the text can be cut at [index] without splitting a word. */
    private fun atWordEdge(text: String, index: Int): Boolean {
        if (index <= 0 || index >= text.length) return true
        val (left, right) = text[index - 1] to text[index]
        return !left.isLetterOrDigit() || !right.isLetterOrDigit() || Languages.isHan(left) || Languages.isHan(right)
    }

    private fun units(text: String) =
        text.count(Languages::isHan) + Regex("[\\p{L}\\p{N}']+").findAll(text.filterNot(Languages::isHan)).count()
}
