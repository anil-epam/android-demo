package com.my.interview.data.web

import com.my.interview.data.model.ModelKey
import com.my.interview.data.model.ModelMode
import com.my.interview.data.settings.ModelSetting
import com.my.interview.domain.ModelOutcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WebModelRunnerTest {

    private val gemini = ModelSetting(ModelKey.GEMINI, ModelMode.UI, timeoutSec = 30)

    /** A scripted page. [reloads] counts how often the runner restarted it. */
    private class FakeSession(
        var pageAfter: (reloads: Int) -> PageState = { PageState.READY },
        var pageDelayMs: Long = 0,
        var inputPresent: (reloads: Int) -> Boolean = { true },
        var samples: (reloads: Int, poll: Int) -> WebSample = { _, _ -> WebSample("A", false) },
    ) : WebSession {
        var reloads = 0
        var typed: String? = null
        private var polls = 0
        private var steps = 0
        override var lastError: String? = "net::ERR_NAME_NOT_RESOLVED"

        override fun reload() { reloads++; polls = 0; steps = 0 }
        override suspend fun awaitPage(timeoutMs: Long): PageState {
            delay(minOf(pageDelayMs, timeoutMs))
            return if (pageDelayMs > timeoutMs) PageState.LOADING else pageAfter(reloads)
        }
        override suspend fun prepare() { steps = 0 }
        override suspend fun hasInput() = inputPresent(reloads)
        override suspend fun sendStep(text: String): SendStep {
            typed = text
            steps++
            return if (steps >= 2) SendStep.SENT else SendStep.TYPED
        }
        override suspend fun readAnswer() = samples(reloads, polls++)
    }

    private class Sessions(private val session: WebSession?) : WebSessions {
        override fun session(key: ModelKey) = session
    }

    private fun runner(session: WebSession?) = WebModelRunner(Sessions(session))

    @Test
    fun happyPathTypesTheQuestionAndReturnsTheAnswer() = runTest {
        val session = FakeSession(samples = { _, poll -> if (poll < 1) WebSample("", true) else WebSample("""{"answer":"B"}""", false) })
        val statuses = mutableListOf<String>()

        val outcome = runner(session).run(gemini, "the question", 2) { statuses += it }

        assertEquals(ModelOutcome.Answer("""{"answer":"B"}"""), outcome)
        assertEquals("the question", session.typed)
        assertEquals(0, session.reloads)
        assertEquals(listOf("Loading page", "Sending", "Waiting"), statuses)
    }

    @Test
    fun plainLetterAnswerIsReturnedOnceStable() = runTest {
        val session = FakeSession(samples = { _, _ -> WebSample("C", false) })
        assertEquals(ModelOutcome.Answer("C"), runner(session).run(gemini, "q", 0) {})
    }

    @Test
    fun noInputBoxWaitsFiveSecondsThenReloadsAndRetries() = runTest {
        val session = FakeSession(inputPresent = { reloads -> reloads >= 1 })
        val statuses = mutableListOf<String>()

        val outcome = runner(session).run(gemini, "q", 2) { statuses += it }

        assertTrue(outcome is ModelOutcome.Answer)
        assertEquals(1, session.reloads)
        assertTrue("Retry 1/2" in statuses)
        assertTrue("the first attempt waited about five seconds for the input box", currentTime in 5_000L..6_500L)
    }

    @Test
    fun failsAfterAllRetriesWithTheReason() = runTest {
        val session = FakeSession(inputPresent = { false })
        val outcome = runner(session).run(gemini, "q", 2) {}

        assertEquals(2, session.reloads)
        assertEquals(ModelOutcome.Failed("Input box not found - is the page signed in?"), outcome)
    }

    @Test
    fun noRetriesMeansNoReload() = runTest {
        val session = FakeSession(inputPresent = { false })
        runner(session).run(gemini, "q", 0) {}
        assertEquals(0, session.reloads)
    }

    @Test
    fun answerThatNeverComesTimesOutPerAttempt() = runTest {
        val session = FakeSession(samples = { _, _ -> WebSample("", true) })
        val outcome = runner(session).run(gemini.copy(timeoutSec = 10), "q", 1) {}

        assertEquals(ModelOutcome.Failed("Timed out"), outcome)
        assertEquals(1, session.reloads)
        assertTrue("two attempts of about 10 s each", currentTime in 20_000L..21_000L)
    }

    @Test
    fun pageLoadTimeDoesNotCountAgainstTheModelTimeout() = runTest {
        val session = FakeSession(pageDelayMs = 20_000, samples = { _, _ -> WebSample("D", false) })
        val outcome = runner(session).run(gemini.copy(timeoutSec = 10), "q", 0) {}
        assertEquals(ModelOutcome.Answer("D"), outcome)
        assertTrue(currentTime >= 20_000)
    }

    @Test
    fun aPageThatFailsToLoadIsRetriedWithItsError() = runTest {
        val session = FakeSession(pageAfter = { PageState.ERROR })
        val outcome = runner(session).run(gemini, "q", 1) {}
        assertEquals(1, session.reloads)
        assertEquals(ModelOutcome.Failed("Page failed to load: net::ERR_NAME_NOT_RESOLVED"), outcome)
    }

    @Test
    fun aPageThatNeverFinishesLoadingIsGivenUpOn() = runTest {
        val session = FakeSession(pageDelayMs = 10 * 60_000L)
        val outcome = runner(session).run(gemini, "q", 0) {}
        assertEquals(ModelOutcome.Failed("Page did not finish loading"), outcome)
    }

    @Test
    fun missingPageGivesAClearMessage() = runTest {
        val outcome = runner(null).run(gemini, "q", 2) {}
        assertTrue((outcome as ModelOutcome.Failed).reason.contains("not loaded"))
    }
}
