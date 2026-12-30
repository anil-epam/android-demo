package com.my.interview.ui.config

import com.my.interview.data.model.CaptureMode
import com.my.interview.data.model.ModelKey
import com.my.interview.data.model.ModelMode
import com.my.interview.data.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigDraftTest {

    private val base = AppSettings()
    private val fresh = ConfigDraft.from(base)

    @Test
    fun freshDraftIsValidAndMatchesSettings() {
        assertTrue(fresh.isValid)
        assertEquals(base, fresh.toSettings(base))
    }

    @Test
    fun editingAndRestoringACheckboxIsNotADifference() {
        val edited = fresh.withMode(ModelKey.GPT, ModelMode.API).withMode(ModelKey.GPT, ModelMode.NONE)
        assertEquals(fresh, edited)
    }

    @Test
    fun invalidNumbersAreReportedPerField() {
        val bad = fresh
            .withTimeout(ModelKey.CLAUDE, "")
            .withTimeout(ModelKey.GPT, "4")
            .copy(apiRetryText = "11", imageTimeoutText = "121", imagePauseText = "11")
        val errors = bad.errors()
        assertEquals("Required", errors[Field.timeout(ModelKey.CLAUDE)])
        assertEquals("5-120", errors[Field.timeout(ModelKey.GPT)])
        assertEquals("0-10", errors[Field.API_RETRY])
        assertEquals("5-120", errors[Field.IMAGE_TIMEOUT])
        assertEquals("0-10", errors[Field.IMAGE_PAUSE])
        assertFalse(bad.isValid)
    }

    @Test
    fun intervalIsOnlyCheckedInAutomaticMode() {
        val manualWithBadInterval = fresh.copy(intervalText = "3")
        assertTrue(manualWithBadInterval.isValid)
        assertEquals(base.autoIntervalSec, manualWithBadInterval.toSettings(base).autoIntervalSec)

        val auto = manualWithBadInterval.copy(captureMode = CaptureMode.AUTO)
        assertEquals("10-300", auto.errors()[Field.INTERVAL])
        assertEquals("25", ConfigDraft.from(base).copy(captureMode = CaptureMode.AUTO).intervalText)
    }

    @Test
    fun movingModelsChangesSavedOrder() {
        val moved = fresh.moved(from = 3, to = 0)
        assertEquals(
            listOf(ModelKey.OTHER, ModelKey.CLAUDE, ModelKey.GPT, ModelKey.GEMINI),
            moved.toSettings(base).models.map { it.key },
        )
        assertEquals(fresh, fresh.moved(2, 9))
    }

    @Test
    fun selectedModelsComeOutInDraftOrder() {
        val draft = fresh
            .withMode(ModelKey.GEMINI, ModelMode.UI)
            .withMode(ModelKey.OTHER, ModelMode.API)
            .moved(from = 2, to = 0)
        val settings = draft.toSettings(base)
        assertEquals(listOf(ModelKey.GEMINI, ModelKey.OTHER), settings.selectedModels.map { it.key })
        assertEquals(listOf(ModelKey.GEMINI), settings.webModels.map { it.key })
    }

    @Test
    fun fullEditProducesExpectedSettings() {
        val draft = fresh
            .withMode(ModelKey.CLAUDE, ModelMode.API)
            .withTimeout(ModelKey.CLAUDE, "45")
            .copy(
                apiRetryText = "4",
                webRetryText = "1",
                captureMode = CaptureMode.AUTO,
                intervalText = "40",
                imageRetryText = "7",
                imageTimeoutText = "50",
                imagePauseText = "2",
                imageSizePx = 2048,
                imageQualityText = "92",
                imagePrompt = "Read the full question.",
            )
        val s = draft.toSettings(base)
        assertEquals(ModelMode.API, s.modelSetting(ModelKey.CLAUDE).mode)
        assertEquals(45, s.modelSetting(ModelKey.CLAUDE).timeoutSec)
        assertEquals(4, s.apiRetry)
        assertEquals(1, s.webRetry)
        assertEquals(CaptureMode.AUTO, s.captureMode)
        assertEquals(40, s.autoIntervalSec)
        assertEquals(7, s.image.retry)
        assertEquals(50, s.image.timeoutSec)
        assertEquals(2, s.image.pauseSec)
        assertEquals(2048, s.image.sizePx)
        assertEquals(92, s.image.jpegQuality)
        assertEquals("Read the full question.", s.image.prompt)
    }

    @Test
    fun savingKeepsCameraAndButtonPosition() {
        val withPosition = base.copy(preferExternalCamera = false, floatingX = 0.2f, floatingY = 0.3f)
        val saved = fresh.toSettings(withPosition)
        assertFalse(saved.preferExternalCamera)
        assertEquals(0.2f, saved.floatingX)
        assertEquals(0.3f, saved.floatingY)
    }

    @Test
    fun qualityMustBeFiftyToHundred() {
        assertEquals("50-100", fresh.copy(imageQualityText = "40").errors()[Field.IMAGE_QUALITY])
        assertEquals("50-100", fresh.copy(imageQualityText = "101").errors()[Field.IMAGE_QUALITY])
        assertEquals("Required", fresh.copy(imageQualityText = "").errors()[Field.IMAGE_QUALITY])
        assertTrue(fresh.copy(imageQualityText = "100").isValid)
    }

    @Test
    fun theImagePromptCannotBeEmpty() {
        val blank = fresh.copy(imagePrompt = "  \n ")
        assertTrue(blank.errors().containsKey(Field.IMAGE_PROMPT))
        assertFalse(blank.isValid)
        assertEquals(base.image.prompt, blank.toSettings(base).image.prompt)
    }

    @Test
    fun anEditedPromptIsADifferenceUntilItIsResetToTheSavedText() {
        val edited = fresh.copy(imagePrompt = "Something else")
        assertFalse(edited == fresh)
        assertEquals(fresh, edited.copy(imagePrompt = base.image.prompt))
    }
}
