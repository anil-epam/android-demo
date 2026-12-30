package com.my.interview.camera

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.usb.UsbDevice
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.TextureView
import com.herohan.uvcapp.CameraException
import com.herohan.uvcapp.CameraHelper
import com.herohan.uvcapp.ICameraHelper
import com.herohan.uvcapp.IImageCapture
import com.my.interview.data.photo.PhotoProcessor
import com.serenegiant.widget.AspectRatioTextureView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

private const val TAG = "UsbCamera"
private const val START_TIMEOUT_MS = 15_000L
private const val MAX_ZOOM = 4f

/**
 * A UVC webcam on the OTG port. The phone does not report such a camera as a normal camera, so
 * the UVC library talks to the USB device directly. Zoom is digital: the preview is scaled, and the
 * photo is cut to the same centre area, so the photo is what the strip shows.
 */
class UsbCamera(
    private val context: Context,
    private val listener: Listener,
) : CameraSource {

    interface Listener {
        fun onOpened(deviceName: String)
        fun onFailed(message: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private var helper: ICameraHelper? = null
    private var view: AspectRatioTextureView? = null
    private var texture: SurfaceTexture? = null
    private var textureAdded = false
    private var cameraOpen = false
    private var device: UsbDevice? = null
    private var finished = false
    private var zoom = 1f

    private val startWatchdog = Runnable { if (!cameraOpen) fail("The USB camera did not start") }

    fun attach(textureView: AspectRatioTextureView) {
        view = textureView
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                texture = surface
                addSurfaceIfReady()
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                if (textureAdded) helper?.removeSurface(surface)
                textureAdded = false
                texture = null
                return true
            }

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
        }
        textureView.surfaceTexture?.let { texture = it }
    }

    fun start() {
        finished = false
        cameraOpen = false
        textureAdded = false
        device = null
        val h = CameraHelper()
        helper = h
        h.setStateCallback(callback)
        // A camera that was already plugged in is reported by onAttach; this covers the case where it is not.
        main.post { h.deviceList.firstOrNull { UsbDevices.isVideo(it) }?.let { selectIfFree(it) } }
    }

    fun stop() {
        main.removeCallbacks(startWatchdog)
        helper?.let { h ->
            try {
                h.release()
            } catch (e: Exception) {
                Log.w(TAG, "release failed", e)
            }
        }
        helper = null
        cameraOpen = false
        textureAdded = false
        view?.surfaceTextureListener = null
        view = null
        texture = null
    }

    private fun selectIfFree(candidate: UsbDevice) {
        if (device != null || finished) return
        device = candidate
        Log.d(TAG, "selecting ${candidate.productName} (permission is requested if needed)")
        helper?.selectDevice(candidate)
    }

    private fun addSurfaceIfReady() {
        val h = helper ?: return
        val surface = texture ?: return
        if (cameraOpen && !textureAdded) {
            h.addSurface(surface, false)
            textureAdded = true
        }
    }

    private fun fail(message: String) {
        if (finished) return
        finished = true
        main.removeCallbacks(startWatchdog)
        Log.w(TAG, message)
        listener.onFailed(message)
    }

    private val callback = object : ICameraHelper.StateCallback {
        override fun onAttach(attached: UsbDevice) {
            if (UsbDevices.isVideo(attached)) selectIfFree(attached)
        }

        override fun onDeviceOpen(opened: UsbDevice, isFirstOpen: Boolean) {
            val h = helper ?: return
            main.postDelayed(startWatchdog, START_TIMEOUT_MS)
            val sizes = h.supportedSizeList.orEmpty()
            Log.d(TAG, "camera offers: " + sizes.joinToString { "${it.width}x${it.height}/type${it.type}" })
            val choice = UsbSizeChoice.pick(sizes.map { FrameMode(it.type, it.width, it.height) })
            val size = choice?.let { c -> sizes.firstOrNull { it.type == c.type && it.width == c.width && it.height == c.height } }
            if (size != null) h.openCamera(size) else h.openCamera()
        }

        override fun onCameraOpen(opened: UsbDevice) {
            val h = helper ?: return
            main.removeCallbacks(startWatchdog)
            h.startPreview()
            h.previewSize?.let { size ->
                Log.d(TAG, "preview ${size.width}x${size.height}")
                view?.setAspectRatio(size.width, size.height)
            }
            cameraOpen = true
            applyZoom()
            addSurfaceIfReady()
            listener.onOpened(UsbDevices.displayName(opened))
        }

        override fun onCameraClose(closed: UsbDevice) {
            if (textureAdded) texture?.let { helper?.removeSurface(it) }
            textureAdded = false
            cameraOpen = false
        }

        override fun onDeviceClose(closed: UsbDevice) = Unit

        override fun onDetach(detached: UsbDevice) {
            if (detached.deviceId == device?.deviceId) fail("The USB camera was unplugged")
        }

        override fun onCancel(cancelled: UsbDevice) {
            fail("USB camera permission was refused")
        }

        override fun onError(failedDevice: UsbDevice, e: CameraException) {
            fail("USB camera error: ${e.message}")
        }
    }

    override fun zoomBy(factor: Float) {
        zoom = (zoom * factor).coerceIn(1f, MAX_ZOOM)
        applyZoom()
    }

    private fun applyZoom() {
        view?.let { it.scaleX = zoom; it.scaleY = zoom }
    }

    override suspend fun capture(maxSidePx: Int, quality: Int): ByteArray? {
        val h = helper ?: return null
        if (!cameraOpen) return null
        val file = withContext(Dispatchers.IO) { File.createTempFile("usbcapture", ".jpg", context.cacheDir) }
        val visibleZoom = zoom
        try {
            val saved = suspendCancellableCoroutine { cont ->
                h.takePicture(
                    IImageCapture.OutputFileOptions.Builder(file).build(),
                    object : IImageCapture.OnImageCaptureCallback {
                        override fun onImageSaved(results: IImageCapture.OutputFileResults) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onError(code: Int, message: String, cause: Throwable?) {
                            Log.e(TAG, "capture failed ($code): $message", cause)
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                )
            }
            if (!saved || file.length() == 0L) return null
            return withContext(Dispatchers.Default) { PhotoProcessor.process(file, maxSidePx, quality, visibleZoom) }
        } finally {
            file.delete()
        }
    }
}
