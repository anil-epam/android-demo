package com.my.interview.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionTextTest {

    private val full = ExtractedQuestion(
        scenario = "Your agent handles a billing dispute.",
        question = "How should the workflow handle this?",
        options = listOf("A. Call escalate.", "B. Refund anyway.", "C. Persist history.", "D. Compile a handoff."),
        answer = "D",
    )

    @Test
    fun blockHasScenarioQuestionAndOptions() {
        assertEquals(
            "Scenario: Your agent handles a billing dispute.\n" +
                "Question: How should the workflow handle this?\n" +
                "Options:\nA. Call escalate.\nB. Refund anyway.\nC. Persist history.\nD. Compile a handoff.",
            full.block(),
        )
    }

    @Test
    fun scenarioLineIsDroppedWhenEmpty() {
        val block = full.copy(scenario = "  ").block()
        assertFalse(block.contains("Scenario"))
        assertTrue(block.startsWith("Question: "))
    }

    @Test
    fun placeholderIsReplacedEverywhere() {
        val prompt = "Expert here.\nQ: {{question}}\nAgain: {{question}}"
        val filled = QuestionText.fill(prompt, "BLOCK")
        assertEquals("Expert here.\nQ: BLOCK\nAgain: BLOCK", filled)
    }

    @Test
    fun promptWithoutPlaceholderGetsBlockAtTheEnd() {
        assertEquals("You are an expert.\n\nBLOCK", QuestionText.fill("You are an expert.\n", "BLOCK"))
    }

    @Test
    fun defaultPromptIsJustTheBlock() {
        assertEquals("BLOCK", QuestionText.fill("{{question}}", "BLOCK"))
    }

    // ---- similarity ----

    @Test
    fun identicalAndEmptyTextsAreFullySimilar() {
        assertEquals(1.0, Similarity.ratio("Hello  World", "hello world"), 0.0)
        assertEquals(1.0, Similarity.ratio("", "  "), 0.0)
    }

    @Test
    fun unrelatedTextsAreNotSimilar() {
        assertTrue(Similarity.ratio("kubernetes pods", "billing dispute refund") < 0.5)
    }

    @Test
    fun sameQuestionToleratesSmallReadingDifferences() {
        val noisy = full.copy(question = "How should the workflow handle this ?", options = full.options.map { it.replace("Call", "Cal") })
        assertTrue(
            Similarity.isSameQuestion(
                full.scenario, full.question, full.options,
                noisy.scenario, noisy.question, noisy.options,
            ),
        )
    }

    @Test
    fun sameScenarioButDifferentQuestionIsNotTheSame() {
        val next = ExtractedQuestion(
            scenario = full.scenario,
            question = "Which tool should be called first in the dispute flow?",
            options = listOf("A. get_customer", "B. lookup_order", "C. process_refund", "D. escalate_to_human"),
            answer = "A",
        )
        assertFalse(
            Similarity.isSameQuestion(
                full.scenario, full.question, full.options,
                next.scenario, next.question, next.options,
            ),
        )
    }

    @Test
    fun sameQuestionWithDifferentOptionsIsNotTheSame() {
        val other = full.copy(options = listOf("A. Yes.", "B. No.", "C. Maybe.", "D. Never."))
        assertFalse(
            Similarity.isSameQuestion(
                full.scenario, full.question, full.options,
                other.scenario, other.question, other.options,
            ),
        )
    }

    // ---- photo naming ----

    @Test
    fun folderNameReplacesUnsafeCharacters() {
        assertEquals("Android Developer", PhotoNaming.folderName("Android Developer"))
        assertEquals("a_b_c_d", PhotoNaming.folderName("a/b:c*d"))
        assertEquals("prompt", PhotoNaming.folderName("   "))
        assertEquals("prompt", PhotoNaming.folderName("..."))
        assertEquals(60, PhotoNaming.folderName("x".repeat(100)).length)
    }

    @Test
    fun resizeKeepsRatioAndNeverEnlarges() {
        assertEquals(1280 to 720, PhotoNaming.scaledSize(4000, 2250, 1280))
        assertEquals(720 to 1280, PhotoNaming.scaledSize(2250, 4000, 1280))
        assertEquals(800 to 600, PhotoNaming.scaledSize(800, 600, 1280))
    }
}
