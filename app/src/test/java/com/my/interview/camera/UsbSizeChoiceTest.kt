package com.my.interview.camera

import com.my.interview.domain.PhotoNaming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsbSizeChoiceTest {
    private val mjpeg = 7
    private val yuyv = 5

    @Test
    fun picksTheSharpestMjpegModeUpToFullHd() {
        val modes = listOf(
            FrameMode(mjpeg, 640, 480), FrameMode(mjpeg, 1280, 720), FrameMode(mjpeg, 1920, 1080),
            FrameMode(yuyv, 640, 480), FrameMode(yuyv, 1280, 720),
        )
        assertEquals(FrameMode(mjpeg, 1920, 1080), UsbSizeChoice.pick(modes))
    }

    @Test
    fun prefersMjpegOverAnUncompressedModeOfTheSameSize() {
        val modes = listOf(FrameMode(yuyv, 1280, 720), FrameMode(mjpeg, 1280, 720))
        assertEquals(FrameMode(mjpeg, 1280, 720), UsbSizeChoice.pick(modes))
    }

    @Test
    fun aCameraWithoutMjpegUsesItsBestUncompressedMode() {
        val modes = listOf(FrameMode(yuyv, 640, 480), FrameMode(yuyv, 1280, 720), FrameMode(yuyv, 320, 240))
        assertEquals(FrameMode(yuyv, 1280, 720), UsbSizeChoice.pick(modes))
    }

    @Test
    fun aHigherResolutionThanFullHdIsSkippedWhenAnythingSmallerExists() {
        val modes = listOf(FrameMode(mjpeg, 3840, 2160), FrameMode(mjpeg, 1920, 1080), FrameMode(mjpeg, 1280, 720))
        assertEquals(FrameMode(mjpeg, 1920, 1080), UsbSizeChoice.pick(modes))
    }

    @Test
    fun aCameraThatOnlyOffersHugeModesGetsItsSmallest() {
        val modes = listOf(FrameMode(mjpeg, 3840, 2160), FrameMode(mjpeg, 2560, 1440))
        assertEquals(FrameMode(mjpeg, 2560, 1440), UsbSizeChoice.pick(modes))
    }

    @Test
    fun nothingUsableGivesNull() {
        assertNull(UsbSizeChoice.pick(emptyList()))
        assertNull(UsbSizeChoice.pick(listOf(FrameMode(mjpeg, 0, 0))))
    }

    // ---- digital zoom crop ----

    @Test
    fun noZoomKeepsTheWholePhoto() {
        assertEquals(CropBoxOf(0, 0, 1920, 1080), PhotoNaming.centerCrop(1920, 1080, 1f).asTuple())
        assertEquals(CropBoxOf(0, 0, 1920, 1080), PhotoNaming.centerCrop(1920, 1080, 1.005f).asTuple())
    }

    @Test
    fun zoomKeepsTheCentreAreaThatIsVisible() {
        assertEquals(CropBoxOf(480, 270, 960, 540), PhotoNaming.centerCrop(1920, 1080, 2f).asTuple())
        assertEquals(CropBoxOf(720, 405, 480, 270), PhotoNaming.centerCrop(1920, 1080, 4f).asTuple())
    }

    @Test
    fun theCropAlwaysStaysInsideThePhoto() {
        listOf(1.3f, 1.7f, 2.9f, 3.99f, 4f).forEach { zoom ->
            val c = PhotoNaming.centerCrop(1001, 563, zoom)
            assertEquals(true, c.left >= 0 && c.top >= 0 && c.left + c.width <= 1001 && c.top + c.height <= 563)
        }
    }

    private data class CropBoxOf(val l: Int, val t: Int, val w: Int, val h: Int)
    private fun com.my.interview.domain.CropBox.asTuple() = CropBoxOf(left, top, width, height)
}
