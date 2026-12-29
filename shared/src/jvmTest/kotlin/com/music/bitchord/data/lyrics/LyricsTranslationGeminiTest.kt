package com.music.bitchord.data.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The Gemini answer's shape rules: a translation is only usable when every
 * promised line came back, in order, under a detected source language.
 * Anything else must fall through to the Google path rather than put the
 * wrong words on the wrong lines.
 */
class LyricsTranslationGeminiTest {

    @Test
    fun wellFormedAnswerIsCutToSourceAndLines() {
        val answer = LyricsTranslation.parseGeminiAnswer(
            """{"source_language":"en","lines":["سلام دنیا","خداحافظ"]}""",
            expected = 2,
        )
        assertEquals("en" to listOf("سلام دنیا", "خداحافظ"), answer)
    }

    @Test
    fun misalignedAnswerIsRejected() {
        assertNull(
            LyricsTranslation.parseGeminiAnswer(
                """{"source_language":"en","lines":["فقط یکی"]}""",
                expected = 2,
            ),
        )
    }

    @Test
    fun blankLinesAndBlankSourceAreRejected() {
        assertNull(
            LyricsTranslation.parseGeminiAnswer(
                """{"source_language":"en","lines":["سلام",""]}""",
                expected = 2,
            ),
        )
        assertNull(
            LyricsTranslation.parseGeminiAnswer(
                """{"source_language":"","lines":["سلام","دنیا"]}""",
                expected = 2,
            ),
        )
    }

    @Test
    fun malformedAnswerIsRejected() {
        assertNull(LyricsTranslation.parseGeminiAnswer("not json", expected = 1))
        assertNull(LyricsTranslation.parseGeminiAnswer("""{"lines":["سلام"]}""", expected = 1))
        assertNull(LyricsTranslation.parseGeminiAnswer("""["سلام"]""", expected = 1))
    }
}
