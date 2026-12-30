package com.my.interview.data.settings

import androidx.datastore.preferences.core.mutablePreferencesOf
import com.my.interview.data.model.CaptureMode
import com.my.interview.data.model.ModelKey
import com.my.interview.data.model.ModelMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {

    @Test
    fun defaultsMatchRequirements() {
        val s = AppSettings()
        assertEquals(listOf(ModelKey.CLAUDE, ModelKey.GPT, ModelKey.GEMINI, ModelKey.OTHER), s.models.map { it.key })
        assertTrue("no model selected by default", s.selectedModels.isEmpty())
        assertTrue(s.models.all { it.timeoutSec == 30 })
        assertEquals(2, s.apiRetry)
        assertEquals(2, s.webRetry)
        assertEquals(CaptureMode.MANUAL, s.captureMode)
        assertEquals(25, s.autoIntervalSec)
        assertEquals(ImageSettings(retry = 5, timeoutSec = 30, pauseSec = 1, sizePx = 1280, jpegQuality = 85), s.image)
        assertEquals(DEFAULT_IMAGE_PROMPT, s.image.prompt)
        assertTrue(s.preferExternalCamera)
    }

    @Test
    fun sanitizedClampsEverythingIntoRange() {
        val bad = AppSettings(
            models = listOf(ModelSetting(ModelKey.GPT, ModelMode.API, timeoutSec = 1000)),
            apiRetry = -3,
            webRetry = 99,
            autoIntervalSec = 1,
            image = ImageSettings(retry = 50, timeoutSec = 0, pauseSec = 99, sizePx = 1500),
            floatingX = 2f,
            floatingY = -1f,
        ).sanitized()

        assertEquals(120, bad.modelSetting(ModelKey.GPT).timeoutSec)
        assertEquals(0, bad.apiRetry)
        assertEquals(10, bad.webRetry)
        assertEquals(10, bad.autoIntervalSec)
        assertEquals(10, bad.image.retry)
        assertEquals(5, bad.image.timeoutSec)
        assertEquals(10, bad.image.pauseSec)
        assertEquals(1600, bad.image.sizePx)
        assertEquals(1f, bad.floatingX)
        assertEquals(0f, bad.floatingY)
    }

    @Test
    fun sanitizedAlwaysHasEachModelOnceKeepingGivenOrder() {
        val s = AppSettings(
            models = listOf(
                ModelSetting(ModelKey.GEMINI, ModelMode.UI),
                ModelSetting(ModelKey.GEMINI, ModelMode.API),
                ModelSetting(ModelKey.CLAUDE),
            ),
        ).sanitized()
        assertEquals(listOf(ModelKey.GEMINI, ModelKey.CLAUDE, ModelKey.GPT, ModelKey.OTHER), s.models.map { it.key })
        assertEquals(ModelMode.UI, s.modelSetting(ModelKey.GEMINI).mode)
    }

    @Test
    fun otherModelCannotUseUiMode() {
        val s = AppSettings(models = listOf(ModelSetting(ModelKey.OTHER, ModelMode.UI))).sanitized()
        assertEquals(ModelMode.NONE, s.modelSetting(ModelKey.OTHER).mode)
    }

    @Test
    fun selectedAndWebModelsFollowSavedOrder() {
        val s = AppSettings(
            models = listOf(
                ModelSetting(ModelKey.GEMINI, ModelMode.UI),
                ModelSetting(ModelKey.OTHER, ModelMode.API),
                ModelSetting(ModelKey.CLAUDE, ModelMode.NONE),
                ModelSetting(ModelKey.GPT, ModelMode.UI),
            ),
        ).sanitized()
        assertEquals(listOf(ModelKey.GEMINI, ModelKey.OTHER, ModelKey.GPT), s.selectedModels.map { it.key })
        assertEquals(listOf(ModelKey.GEMINI, ModelKey.GPT), s.webModels.map { it.key })
    }

    @Test
    fun parseModelOrderDropsUnknownAndAppendsMissing() {
        assertEquals(
            listOf(ModelKey.GPT, ModelKey.CLAUDE, ModelKey.GEMINI, ModelKey.OTHER),
            parseModelOrder("GPT,BOGUS,CLAUDE,GPT"),
        )
        assertEquals(ModelKey.defaultOrder, parseModelOrder(null))
        assertEquals(ModelKey.defaultOrder, parseModelOrder(""))
    }

    @Test
    fun configurationSurvivesWriteAndRead() {
        val saved = AppSettings(
            models = listOf(
                ModelSetting(ModelKey.OTHER, ModelMode.API, 45),
                ModelSetting(ModelKey.GEMINI, ModelMode.UI, 60),
                ModelSetting(ModelKey.CLAUDE, ModelMode.NONE, 20),
                ModelSetting(ModelKey.GPT, ModelMode.API, 30),
            ),
            apiRetry = 4,
            webRetry = 3,
            captureMode = CaptureMode.AUTO,
            autoIntervalSec = 40,
            image = ImageSettings(retry = 7, timeoutSec = 50, pauseSec = 2, sizePx = 2048),
        )
        val prefs = mutablePreferencesOf()
        prefs.writeConfiguration(saved)
        assertEquals(saved.sanitized().copy(preferExternalCamera = true), prefs.toAppSettings())
    }

    @Test
    fun emptyStorageGivesDefaults() {
        assertEquals(AppSettings(), mutablePreferencesOf().toAppSettings())
    }

    @Test
    fun jpegQualityIsClampedToFiftyToHundred() {
        assertEquals(50, ImageSettings(jpegQuality = 10).sanitized().jpegQuality)
        assertEquals(100, ImageSettings(jpegQuality = 250).sanitized().jpegQuality)
        assertEquals(92, ImageSettings(jpegQuality = 92).sanitized().jpegQuality)
    }

    @Test
    fun largerPhotoSizesAreAvailable() {
        assertEquals(3072, ImageSettings(sizePx = 3000).sanitized().sizePx)
        assertEquals(2560, ImageSettings(sizePx = 2500).sanitized().sizePx)
    }

    @Test
    fun aBlankImagePromptFallsBackToTheDefault() {
        assertEquals(DEFAULT_IMAGE_PROMPT, ImageSettings(prompt = "   ").sanitized().prompt)
        assertEquals("Read everything.", ImageSettings(prompt = "  Read everything.  ").sanitized().prompt)
    }

    @Test
    fun imagePromptAndQualitySurviveWriteAndRead() {
        val saved = AppSettings(image = ImageSettings(jpegQuality = 95, prompt = "My own prompt\nsecond line"))
        val prefs = mutablePreferencesOf()
        prefs.writeConfiguration(saved)
        val loaded = prefs.toAppSettings()
        assertEquals(95, loaded.image.jpegQuality)
        assertEquals("My own prompt\nsecond line", loaded.image.prompt)
    }
}
