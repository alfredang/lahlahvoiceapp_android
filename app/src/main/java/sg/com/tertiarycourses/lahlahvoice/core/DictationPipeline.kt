package sg.com.tertiarycourses.lahlahvoice.core

/** What the speaker said, what they meant, and whether the model helped. */
data class DictationResult(val raw: String, val text: String, val usedModel: Boolean)

/** raw transcript → rules → Gemini Nano → your dictionary */
object DictationPipeline {

    /**
     * A recogniser that heard only a pause can still write a lone "。". That isn't a dictation.
     * "?" and "!" stay, because a speaker can dictate them on their own.
     */
    fun isSilence(text: String): Boolean = text.all { it.isWhitespace() || it in "。．.，,、…·;；:：" }

    /** [heardTag] is the language the recogniser says it heard, when it says. */
    suspend fun process(raw: String, store: Store, heardTag: String? = null): DictationResult {
        val settings = store.settings.value
        val trimmed = raw.trim()
        if (isSilence(trimmed)) return DictationResult(raw, "", false)

        val language = Languages.of(trimmed, settings.languageTag, heardTag)
        val ruled = TranscriptCleaner.clean(trimmed, language, settings.style)
        // "Hmm…" is only punctuation once the hesitation is gone.
        if (isSilence(ruled)) return DictationResult(raw, "", false)

        var text = ruled
        var usedModel = false
        if (settings.useModel && (settings.style != WritingStyle.VERBATIM || ruled != trimmed)) {
            val terms = store.dictionary.value.map { it.term }
            val context = personalContext(store.notes.value, settings.writingSample, settings.style)
            GeminiEditor.edit(ruled, settings.style, terms, context, language)?.let {
                text = it
                usedModel = true
            }
        }
        text = applyDictionary(text, store.dictionary.value)
        return DictationResult(raw, text, usedModel)
    }

    /** About You: notes and a writing sample, used only to understand and match the speaker. */
    fun personalContext(notes: List<PersonalNote>, writingSample: String, style: WritingStyle): String {
        val parts = mutableListOf<String>()
        val texts = notes.map { it.text.trim() }.filter { it.isNotEmpty() }
        if (texts.isNotEmpty()) {
            parts += "About the speaker. Use this only to understand and spell what they said. Never add any of it to the text:\n" +
                texts.take(12).joinToString("\n") { "- $it" }
        }
        val sample = writingSample.trim()
        if (style != WritingStyle.VERBATIM && sample.split(Regex("\\s+")).size >= MIN_SAMPLE_WORDS) {
            parts += "How the speaker writes. Match its tone, punctuation and phrasing. Never copy its content:\n\"\"\"\n${sample.take(700)}\n\"\"\""
        }
        return parts.joinToString("\n\n")
    }

    const val MIN_SAMPLE_WORDS = 40

    fun applyDictionary(text: String, entries: List<DictionaryEntry>): String {
        var output = text
        for (entry in entries) {
            for (spoken in listOf(entry.term) + entry.soundsLike) {
                val form = spoken.trim()
                if (form.isEmpty()) continue
                output = Regex("\\b${Regex.escape(form)}\\b", RegexOption.IGNORE_CASE)
                    .replace(output) { entry.term }
            }
        }
        return output
    }
}
