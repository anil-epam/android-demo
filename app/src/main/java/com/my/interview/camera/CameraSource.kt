package com.my.interview.camera

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager

/** What the Exam screen needs from a camera, whether it is the phone's own or a USB webcam. */
interface CameraSource {
    /** Multiplies the current zoom by [factor] (a pinch gesture). */
    fun zoomBy(factor: Float)

    /** Takes a photo of what is visible, resized to [maxSidePx] on the longest side, as JPEG bytes at [quality] percent. */
    suspend fun capture(maxSidePx: Int, quality: Int): ByteArray?
}

object UsbDevices {
    /** True for UVC webcams (they expose a video-class interface). */
    fun isVideo(device: UsbDevice): Boolean =
        (0 until device.interfaceCount).any { device.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_VIDEO }

    /** The first connected USB camera, ignoring [exclude] (a device that is just being unplugged). */
    fun findVideoDevice(context: Context, exclude: UsbDevice? = null): UsbDevice? {
        val manager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return null
        return manager.deviceList.values.firstOrNull { isVideo(it) && it.deviceId != exclude?.deviceId }
    }

    fun displayName(device: UsbDevice): String =
        device.productName?.takeIf { it.isNotBlank() } ?: "USB camera"

    /** Changes when the camera is unplugged and plugged in again. */
    fun key(device: UsbDevice): String = "${device.vendorId}:${device.productId}:${device.deviceId}"
}

/** One resolution the webcam offers. [type] is the UVC frame type (7 = MJPEG, 5 = uncompressed). */
data class FrameMode(val type: Int, val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height
}

object UsbSizeChoice {
    private const val MAX_PIXELS = 1920L * 1080
    private val MJPEG_TYPES = setOf(6, 7)

    /**
     * Picks the sharpest mode up to 1080p, preferring MJPEG (compressed frames carry high resolutions over USB 2).
     * A camera that only offers bigger modes gets its smallest one.
     */
    fun pick(modes: List<FrameMode>): FrameMode? {
        val valid = modes.filter { it.width > 0 && it.height > 0 }
        if (valid.isEmpty()) return null
        val usable = valid.filter { it.pixels <= MAX_PIXELS }
        if (usable.isEmpty()) return valid.minBy { it.pixels }
        val mjpeg = usable.filter { it.type in MJPEG_TYPES }
        return (mjpeg.ifEmpty { usable }).maxBy { it.pixels }
    }
}
