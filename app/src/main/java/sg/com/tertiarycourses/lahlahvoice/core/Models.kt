package sg.com.tertiarycourses.lahlahvoice.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** How finished text should read. Same styles as LahLah Voice for Mac and iPhone. */
enum class WritingStyle(val title: String, val summary: String) {
    CLEAR("Clear and concise", "Turns rambling into clear sentences that say what you meant, keeping every point. Good for AI chats."),
    CASUAL("Casual", "Natural and friendly, like a message to a colleague."),
    POLISHED("Polished", "Complete, professional sentences. Good for email."),
    VERY_CASUAL("Very casual", "Lowercase and relaxed, like texting a friend."),
    VERBATIM("As spoken", "Keeps your own words. Only removes fillers and fixes punctuation."),
}

/** A word you want spelled your way, plus what the recogniser hears instead. */
data class DictionaryEntry(val term: String, val soundsLike: List<String> = emptyList()) {
    fun toJson() = JSONObject().put("term", term).put("soundsLike", JSONArray(soundsLike))

    companion object {
        fun fromJson(o: JSONObject) = DictionaryEntry(
            o.getString("term"),
            o.optJSONArray("soundsLike")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
        )
    }
}

/** Something every dictation should know, such as "I teach group theory". */
data class PersonalNote(val id: String = UUID.randomUUID().toString(), val text: String) {
    fun toJson() = JSONObject().put("id", id).put("text", text)

    companion object {
        fun fromJson(o: JSONObject) = PersonalNote(o.optString("id", UUID.randomUUID().toString()), o.getString("text"))
    }
}

data class DictationRecord(
    val id: String = UUID.randomUUID().toString(),
    val date: Long = System.currentTimeMillis(),
    val raw: String,
    val text: String,
    val usedModel: Boolean,
) {
    fun toJson() = JSONObject().put("id", id).put("date", date).put("raw", raw).put("text", text)
        .put("usedModel", usedModel)

    companion object {
        fun fromJson(o: JSONObject) = DictationRecord(
            o.getString("id"), o.getLong("date"), o.getString("raw"), o.getString("text"),
            o.optBoolean("usedModel"),
        )
    }
}

data class Settings(
    val style: WritingStyle = WritingStyle.CLEAR,
    /** Use Gemini Nano to understand what you meant, when this phone has it. */
    val useModel: Boolean = true,
    val keepHistory: Boolean = true,
    /** The main language. */
    val languageTag: String = "en-US",
    /** Other languages to listen for at the same time (Android 14 and later), so nobody has to switch. */
    val alsoTags: List<String> = emptyList(),
    val writingSample: String = "",
)

/** The languages LahLah Voice listens for, and which one a piece of text is in. */
object Languages {
    val all = listOf(
        "en-US" to "English (US)", "en-GB" to "English (UK)", "en-AU" to "English (Australia)",
        "en-IN" to "English (India)", "zh-CN" to "Chinese (Mandarin)", "ms-MY" to "Malay",
    )

    /** "zh" for Mandarin whichever way it's written: recognisers also call it "cmn". */
    fun code(tag: String) = tag.substringBefore('-').lowercase().let { if (it == "cmn") "zh" else it }

    private fun region(tag: String) = tag.substringAfterLast('-', "").uppercase()

    /**
     * The name a recogniser uses for [tag], from the names it knows. Another country's variant will
     * do ("en-GB" for "en-US"), except for Chinese, where the country decides the characters.
     */
    fun match(tag: String, names: List<String>): String? {
        val same = names.filter { code(it) == code(tag) }
        return same.firstOrNull { it.equals(tag, ignoreCase = true) }
            ?: same.firstOrNull { region(it) == region(tag) }
            ?: same.firstOrNull().takeIf { code(tag) != "zh" }
    }

    /**
     * What to listen for besides the main language, before the speaker has chosen: the phone's other
     * languages, and Mandarin where English and Mandarin are both everyday languages.
     */
    fun suggested(main: String, phoneTags: List<String>, region: String): List<String> {
        val wanted = phoneTags.map(::code) + if (region in setOf("SG", "MY")) listOf("zh") else emptyList()
        return wanted.distinct().filter { it != code(main) }
            .mapNotNull { code -> all.firstOrNull { code(it.first) == code }?.first }.take(2)
    }

    fun isHan(c: Char) = c in '\u3400'..'\u4DBF' || c in '\u4E00'..'\u9FFF' || c in '\uF900'..'\uFAFF'

    /**
     * The language a transcript is in. Chinese shows in its characters, even with a few English
     * words among them. For the rest, the recogniser's own answer is used, then the main language.
     */
    fun of(text: String, main: String, detected: String?): String {
        val han = text.count(::isHan)
        val latinWords = Regex("[A-Za-z]+").findAll(text).count()
        if (han > 0 && han >= latinWords) return "zh-CN"
        val heard = detected?.takeIf { code(it) != "zh" } ?: main
        return if (code(heard) == "zh" && latinWords > 0) "en-US" else heard
    }
}
