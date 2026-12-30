package com.my.interview.data.photo

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.provider.MediaStore
import com.my.interview.domain.PhotoNaming
import com.my.interview.domain.PhotoSink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saves photos to `Pictures/exam/<prompt name>/` (or its `failed` subfolder) through MediaStore. */
class PhotoStore(private val context: Context) : PhotoSink {

    override suspend fun save(jpeg: ByteArray, promptName: String, failed: Boolean): String? =
        withContext(Dispatchers.IO) {
            val folder = "Pictures/exam/${PhotoNaming.folderName(promptName)}" + if (failed) "/failed" else ""
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "IMG_$stamp.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, folder)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
            try {
                resolver.openOutputStream(uri)?.use { it.write(jpeg) } ?: error("no output stream")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                uri.toString()
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                null
            }
        }
}

/** Turns the camera's JPEG file into the photo that is sent and saved: upright, longest side at most [maxSide], JPEG at [quality] percent. */
object PhotoProcessor {
    fun process(file: File, maxSide: Int, quality: Int, zoom: Float = 1f): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        // When zoomed in only the centre is kept, so decode enough pixels for that part to still reach maxSide.
        val needed = (maxSide * maxOf(1f, zoom)).toInt()
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= needed) sample *= 2

        val decoded = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Couldn't read the captured photo")
        val rotation = when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val crop = PhotoNaming.centerCrop(decoded.width, decoded.height, zoom)
        val (w, h) = PhotoNaming.scaledSize(crop.width, crop.height, maxSide)
        val matrix = Matrix().apply {
            postScale(w.toFloat() / crop.width, h.toFloat() / crop.height)
            if (rotation != 0f) postRotate(rotation)
        }
        val result = Bitmap.createBitmap(decoded, crop.left, crop.top, crop.width, crop.height, matrix, true)
        return ByteArrayOutputStream().use { out ->
            result.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (result !== decoded) decoded.recycle()
            result.recycle()
            out.toByteArray()
        }
    }
}
