package com.my.interview.camera

import android.content.Context
import android.util.Log
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.LifecycleOwner
import com.my.interview.data.photo.PhotoProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

private const val TAG = "PhoneCamera"

/**
 * The phone's back camera at 1x. The preview and the captured photo share one view port,
 * so the photo is exactly what the preview strip shows (including pinch zoom).
 */
class PhoneCamera(private val context: Context) : CameraSource {
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null

    val isReady: Boolean get() = camera != null && imageCapture != null

    fun bind(owner: LifecycleOwner, previewView: PreviewView) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val cameraProvider = future.get()
            provider = cameraProvider
            previewView.doOnLayout {
                val viewPort = previewView.viewPort
                if (viewPort == null) {
                    Log.w(TAG, "No view port yet; camera not bound")
                    return@doOnLayout
                }
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .build()
                val group = UseCaseGroup.Builder()
                    .setViewPort(viewPort)
                    .addUseCase(preview)
                    .addUseCase(capture)
                    .build()
                cameraProvider.unbindAll()
                val bound = cameraProvider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, group)
                // Pin to 1x so a multi-lens phone does not open the 0.5x ultra-wide.
                val zoom = bound.cameraInfo.zoomState.value
                bound.cameraControl.setZoomRatio(1f.coerceIn(zoom?.minZoomRatio ?: 1f, zoom?.maxZoomRatio ?: 1f))
                camera = bound
                imageCapture = capture
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun unbind() {
        provider?.unbindAll()
        camera = null
        imageCapture = null
    }

    /** Multiplies the current zoom by [factor] (a pinch gesture), within what the lens allows. */
    override fun zoomBy(factor: Float) {
        val cam = camera ?: return
        val state = cam.cameraInfo.zoomState.value ?: return
        cam.cameraControl.setZoomRatio((state.zoomRatio * factor).coerceIn(state.minZoomRatio, state.maxZoomRatio))
    }

    /** Takes a photo of the visible area and returns it resized (longest side <= [maxSidePx]) as JPEG bytes at [quality] percent. */
    override suspend fun capture(maxSidePx: Int, quality: Int): ByteArray? {
        val capture = imageCapture ?: return null
        val file = withContext(Dispatchers.IO) { File.createTempFile("capture", ".jpg", context.cacheDir) }
        try {
            val saved = suspendCancellableCoroutine { cont ->
                capture.takePicture(
                    ImageCapture.OutputFileOptions.Builder(file).build(),
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(output: ImageCapture.OutputFileResults) = cont.resume(true)
                        override fun onError(exception: ImageCaptureException) {
                            Log.e(TAG, "Capture failed", exception)
                            cont.resume(false)
                        }
                    },
                )
            }
            if (!saved) return null
            return withContext(Dispatchers.Default) { PhotoProcessor.process(file, maxSidePx, quality) }
        } finally {
            file.delete()
        }
    }
}
