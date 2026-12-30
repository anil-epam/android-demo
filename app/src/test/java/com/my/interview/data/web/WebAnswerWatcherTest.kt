package com.my.interview.data.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebAnswerWatcherTest {

    /** Feeds the samples one by one and returns the first accepted reply and how many samples it took. */
    private fun run(vararg samples: Pair<String, Boolean>): Pair<String?, Int> {
        val watcher = WebAnswerWatcher()
        samples.forEachIndexed { i, (text, busy) ->
            watcher.feed(text, busy)?.let { return it to (i + 1) }
        }
        return null to samples.size
    }

    private fun idle(text: String) = text to false
    private fun busy(text: String) = text to true

    @Test
    fun completeJsonIsAcceptedAtOnce() {
        assertEquals("""{"answer":"C"}""" to 1, run(busy("""{"answer":"C"}""")))
    }

    @Test
    fun jsonInsideACodeBlockWithChromeTextIsFound() {
        val shown = "JSON\nCopy code\n{\"answer\": \"A,C\"}\nHope that helps"
        assertEquals("""{"answer": "A,C"}""", run(busy(shown)).first)
    }

    @Test
    fun anEchoedEmptyTemplateIsNotAnAnswer() {
        val (accepted, _) = run(idle("""Use this format {"answer":""}"""), idle("""Use this format {"answer":""}"""))
        assertNull(accepted)
    }

    @Test
    fun plainLetterWaitsUntilTheTextStopsChanging() {
        // "A" shows up first, then the model continues with ", C": the first "A" must not be taken.
        val (accepted, samples) = run(busy("A"), busy("A, C"), idle("A, C"), idle("A, C"), idle("A, C"))
        assertEquals("A, C", accepted)
        assertEquals("accepted once 'A, C' was unchanged for two checks", 4, samples)
    }

    @Test
    fun plainLetterIsAcceptedAfterTwoUnchangedChecksWhenNotBusy() {
        assertEquals("B" to 3, run(idle("B"), idle("B"), idle("B")))
    }

    @Test
    fun plainLetterIsStillAcceptedIfTheBusyMarkerIsStuck() {
        val stuck = List(8) { busy("D") }.toTypedArray()
        assertEquals("D" to 7, run(*stuck))
    }

    @Test
    fun longTextWaitsForTheModelToFinish() {
        val text = "Because the horizontal pod autoscaler follows the demand."
        assertNull(run(busy(text), busy(text), busy(text), busy(text), busy(text)).first)
        assertEquals(text to 4, run(idle(text), idle(text), idle(text), idle(text)))
    }

    @Test
    fun longTextFallbackWhenBusyNeverClears() {
        val text = "A long explanation that never settles on a busy flag"
        val samples = List(14) { busy(text) }.toTypedArray()
        assertEquals(text to 13, run(*samples))
    }

    @Test
    fun emptyTextKeepsWaitingAndResetsStability() {
        assertNull(run(idle(""), idle("   "), idle("")).first)
        // an answer that appears after empty samples must still need its own stable checks
        assertEquals("A" to 5, run(idle(""), idle(""), idle("A"), idle("A"), idle("A")))
    }

    @Test
    fun findJsonAnswerOnlyReturnsRealAnswers() {
        assertEquals("""{"answer":"B"}""", WebAnswerWatcher.findJsonAnswer("""x {"answer":"B"} y"""))
        assertNull(WebAnswerWatcher.findJsonAnswer("""{"answer":""}"""))
        assertNull(WebAnswerWatcher.findJsonAnswer("no json here"))
        assertEquals("""{"answer":"C"}""", WebAnswerWatcher.findJsonAnswer("""{"answer":""} then {"answer":"C"}"""))
    }
}
