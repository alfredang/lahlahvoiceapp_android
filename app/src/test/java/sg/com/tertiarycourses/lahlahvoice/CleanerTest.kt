package sg.com.tertiarycourses.lahlahvoice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sg.com.tertiarycourses.lahlahvoice.core.DictationPipeline
import sg.com.tertiarycourses.lahlahvoice.core.DictionaryEntry
import sg.com.tertiarycourses.lahlahvoice.core.Faithfulness
import sg.com.tertiarycourses.lahlahvoice.core.HeardText
import sg.com.tertiarycourses.lahlahvoice.core.Languages
import sg.com.tertiarycourses.lahlahvoice.core.TranscriptCleaner
import sg.com.tertiarycourses.lahlahvoice.core.WritingStyle

class CleanerTest {
    private fun clean(text: String) = TranscriptCleaner.clean(text)

    @Test fun fillersAndStutters() =
        assertEquals("So can you send me the report by Friday?", clean("um so can you uh can you send me the the report by friday"))

    @Test fun spokenCorrections() {
        assertEquals("The meeting is on Wednesday at three.", clean("the meeting is on tuesday no wait wednesday at three"))
        assertEquals("Let's get sushi for dinner tonight.", clean("let's get pizza actually no let's get sushi for dinner tonight"))
    }

    @Test fun scratchThat() = assertEquals("Call me later.", clean("I hate this. scratch that. call me later"))

    @Test fun keepsMeaningfulLike() = assertEquals("I like tea.", clean("I like tea"))

    @Test fun numberedList() = assertEquals(
        "We need three things:\n1. The budget\n2. The timeline\n3. The team",
        clean("we need three things first the budget second the timeline third the team"),
    )

    @Test fun spokenPunctuation() = assertEquals("Are you coming?", clean("are you coming question mark"))

    @Test fun aPauseAloneIsNotSpeech() {
        for (text in listOf("", "。", ".", " 。 ", "，", "…", "。。")) assertTrue(text, DictationPipeline.isSilence(text))
        for (text in listOf("好。", "OK", "5", "?", "！", "👍")) assertFalse(text, DictationPipeline.isSilence(text))
    }

    @Test fun hesitationAloneLeavesNothing() {
        for (said in listOf("Um.", "uh, um.", "Hmm…")) {
            val cleaned = clean(said)
            assertTrue("$said became $cleaned", DictationPipeline.isSilence(cleaned))
        }
    }

    @Test fun veryCasual() = assertEquals(
        "see you tomorrow",
        TranscriptCleaner.clean("see you tomorrow", style = WritingStyle.VERY_CASUAL),
    )

    @Test fun dictionaryFixesSpelling() = assertEquals(
        "Ask Priya about LahLah Voice.",
        DictationPipeline.applyDictionary("Ask priya about lala voice.", listOf(DictionaryEntry("Priya"), DictionaryEntry("LahLah Voice", listOf("lala voice")))),
    )

    @Test fun faithfulnessRejectsAnswersAndInventedNumbers() {
        val said = "what is the capital of france"
        assertTrue(Faithfulness.isFaithful("What is the capital of France?", said, WritingStyle.CASUAL))
        assertFalse(Faithfulness.isFaithful("Paris.", said, WritingStyle.CASUAL))
        assertFalse(Faithfulness.isFaithful("It's 1 + 2 + 3, which gives 7.", "it's one plus two plus three which gives six", WritingStyle.CASUAL))
        assertTrue(Faithfulness.isFaithful("It's 1 + 2 + 3, which gives 6.", "it's one plus two plus three which gives six", WritingStyle.CASUAL))
    }

    @Test fun personalContextOnlyWhenThereIsSomething() {
        assertEquals("", DictationPipeline.personalContext(emptyList(), "too short", WritingStyle.CASUAL))
    }

    @Test fun sameKindSaidAgainReplacesTheFirst() {
        for ((said, expected) in listOf(
            "book a table for five no six people at seven" to "book a table for six people at seven",
            "come at eight thirty no eight fifteen" to "come at eight fifteen",
            "send it on Monday sorry Tuesday" to "send it on Tuesday",
            "remove the second chart no the third chart and send it" to "remove the third chart and send it",
            "it wasn't the first time actually the second time" to "it wasn't the first time actually the second time",
            "there are five no problem" to "there are five no problem",
        )) assertEquals(expected, TranscriptCleaner.applyLikeForLikeCorrections(said))
    }

    @Test fun clearRewriteMustKeepPhrasesAndNumbers() {
        val said = "the projector is broken so please order another bulb and tell the twelve students class starts late"
        val good = "The projector broke. Please order another bulb and tell the 12 students that class is starting late."
        assertTrue(Faithfulness.isFaithful(good, said, WritingStyle.CLEAR))
        assertFalse(Faithfulness.isFaithful("The projector is broken. Tell the twelve students.", said, WritingStyle.CLEAR))
        assertFalse(Faithfulness.isFaithful(good.replace("the 12 ", ""), said, WritingStyle.CLEAR))
    }

    @Test fun knowsWhichLanguageWasSpoken() {
        assertEquals("zh-CN", Languages.of("我明天要去 meeting，你可以帮我 book 一个 room 吗？", "en-US", null))
        assertEquals("en-US", Languages.of("Can we meet at three?", "en-US", "en-US"))
        // Mandarin is the main language, but this was English.
        assertEquals("en-US", Languages.of("Okay, thank you.", "zh-CN", null))
        assertEquals("ms-MY", Languages.of("Saya sudah sampai di rumah.", "en-US", "ms-MY"))
    }

    @Test fun usesTheRecognisersOwnNames() {
        val names = listOf("en-AU", "en-US", "cmn-Hant-TW", "cmn-Hans-CN")
        assertEquals("cmn-Hans-CN", Languages.match("zh-CN", names))
        assertEquals("en-US", Languages.match("en-US", names))
        assertEquals("en-AU", Languages.match("en-GB", names))
        assertEquals(null, Languages.match("ms-MY", names))
        assertEquals(null, Languages.match("zh-CN", listOf("cmn-Hant-TW")))
        assertEquals("en-US", Languages.of("Okay, thank you.", "en-US", "cmn-Hans-CN"))
    }

    private fun hear(vararg steps: String?) = HeardText().apply {
        steps.forEach { if (it == null) languageChanged() else update(it) }
    }.text

    @Test fun keepsEveryPartOfWhatWasHeard() {
        // Ordinary running text, with a word corrected along the way.
        assertEquals("Hi can we meet", hear("I", "Hi can", "Hi can we meat", "Hi can we meet", ""))
        // It starts again after a pause, guesses, then changes language.
        assertEquals(
            "Hello everyone thanks for coming today 我们先讨论下个星期的计划",
            hear("Hello everyone", "Hello everyone thanks for coming today", "Women", null, "我", "我们先讨论下个星期的计划"),
        )
        assertEquals("thanks for coming", hear("很", null, "thanks", "thanks for coming"))
        assertEquals("Please send the report today Thank you", hear("Please send the report today", "Thank", "Thank you"))
        // Heard again after the change, not said twice.
        assertEquals(
            "Hello everyone thanks for coming today 我们先讨论",
            hear("Hello everyone thanks for coming today", null, "thanks for", "thanks for coming today 我们先讨论"),
        )
        assertEquals("send me the report portal is down", hear("send me the report", null, "portal is down"))
        assertEquals("Hi can we meet", hear("Hi can", null, "Hi", "Hi can we meet"))
    }

    @Test fun suggestsMandarinInSingapore() {
        assertEquals(listOf("zh-CN"), Languages.suggested("en-US", listOf("en-SG"), "SG"))
        assertEquals(emptyList<String>(), Languages.suggested("en-US", listOf("en-US"), "US"))
        assertEquals(listOf("en-US"), Languages.suggested("zh-CN", listOf("zh-Hans-SG", "en-SG"), "SG"))
    }

    @Test fun chineseEditsAreKeptAndTranslationsAreNot() {
        val said = "那个我明天要去 meeting 不能来吃饭了"
        assertTrue(Faithfulness.isFaithful("我明天要去 meeting，不能来吃饭了。", said, WritingStyle.CLEAR))
        assertFalse(Faithfulness.isFaithful("我明天要去开会，不能来吃饭了。", said, WritingStyle.CLEAR))
        assertFalse(Faithfulness.isFaithful("I have a meeting tomorrow and can't come to dinner.", said, WritingStyle.CLEAR))
    }
}
