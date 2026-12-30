package com.my.interview.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeButtonFilterTest {
    private val filter = VolumeButtonFilter(center = 7)

    @Test
    fun aVolumeUpAndDownAwayFromTheCentreAreHeadsetPresses() {
        assertTrue(filter.isHeadsetPress(value = 8, previous = 7, now = 1_000, phoneKeyRecent = false))
        assertTrue(filter.isHeadsetPress(value = 6, previous = 7, now = 2_000, phoneKeyRecent = false))
    }

    @Test
    fun theAppsOwnResetToTheCentreIsNotAPress() {
        filter.markOwnChange(now = 1_000)
        assertFalse(filter.isHeadsetPress(value = 7, previous = 8, now = 1_050, phoneKeyRecent = false))
        // even a different value inside the short window is ours (some phones step the volume)
        assertFalse(filter.isHeadsetPress(value = 6, previous = 7, now = 1_200, phoneKeyRecent = false))
    }

    @Test
    fun aPressAfterTheOwnChangeWindowCountsAgain() {
        filter.markOwnChange(now = 1_000)
        assertTrue(filter.isHeadsetPress(value = 8, previous = 7, now = 1_500, phoneKeyRecent = false))
    }

    @Test
    fun noChangeAndMissingValuesAreIgnored() {
        assertFalse(filter.isHeadsetPress(value = 9, previous = 9, now = 5_000, phoneKeyRecent = false))
        assertFalse(filter.isHeadsetPress(value = -1, previous = 7, now = 5_000, phoneKeyRecent = false))
        assertFalse("landing on the centre is the reset", filter.isHeadsetPress(value = 7, previous = 9, now = 5_000, phoneKeyRecent = false))
    }

    @Test
    fun theButtonsOnThePhoneItselfAreNotTakenForTheHeadset() {
        assertFalse(filter.isHeadsetPress(value = 8, previous = 7, now = 5_000, phoneKeyRecent = true))
    }

    @Test
    fun phoneKeyMemoryExpiresAfterAboutASecond() {
        PhoneVolumeKeys.mark(now = 50_000)
        assertTrue(PhoneVolumeKeys.recent(now = 50_400))
        assertTrue(PhoneVolumeKeys.recent(now = 50_999))
        assertFalse(PhoneVolumeKeys.recent(now = 51_100))
    }

    @Test
    fun volumePressesShareTheDebounceWithKeyPresses() {
        var clock = 10_000L
        val keys = HeadsetKeyFilter(now = { clock })
        assertEquals(KeyDecision.TRIGGER, keys.decide(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.ACTION_DOWN, 0))
        clock += 100
        assertFalse("a volume press right after a key press is the same button press", keys.allowPress())
        clock += 400
        assertTrue(keys.allowPress())
    }
}
