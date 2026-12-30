package com.my.interview.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class HeadsetKeyFilterTest {
    private var clock = 10_000L
    private val filter = HeadsetKeyFilter(now = { clock })

    private fun down(key: Int, repeat: Int = 0) = filter.decide(key, KeyEvent.ACTION_DOWN, repeat)

    @Test
    fun mediaKeysStartAPhoto() {
        listOf(
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_HEADSETHOOK,
        ).forEach { key ->
            clock += 1_000
            assertEquals("key $key", KeyDecision.TRIGGER, down(key))
        }
    }

    @Test
    fun otherKeysAreLeftToTheSystem() {
        assertEquals(KeyDecision.PASS_ON, down(KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(KeyDecision.PASS_ON, down(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertEquals(KeyDecision.PASS_ON, down(KeyEvent.KEYCODE_BACK))
    }

    @Test
    fun keyUpAndHeldRepeatsAreSwallowed() {
        assertEquals(KeyDecision.SWALLOW, filter.decide(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.ACTION_UP, 0))
        assertEquals(KeyDecision.SWALLOW, down(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, repeat = 2))
        assertEquals("a swallowed key must not use up the debounce window", KeyDecision.TRIGGER, down(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
    }

    @Test
    fun theSamePressSentTwiceQuicklyCountsOnce() {
        assertEquals(KeyDecision.TRIGGER, down(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        clock += 40
        assertEquals(KeyDecision.SWALLOW, down(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        clock += 250
        assertEquals(KeyDecision.SWALLOW, down(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
    }

    @Test
    fun aDoubleClickAboutHalfASecondApartIsTwoPhotos() {
        assertEquals(KeyDecision.TRIGGER, down(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        clock += 500
        assertEquals(KeyDecision.TRIGGER, down(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
    }
}
