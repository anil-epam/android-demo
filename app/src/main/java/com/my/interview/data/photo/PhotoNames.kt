package com.my.interview.data.photo

import android.content.Context
import android.net.Uri
import android.provider.MediaStore

/** Looks up the file name of a photo that was saved through MediaStore. */
class PhotoNames(private val context: Context) {
    fun displayName(photoPath: String?): String? {
        if (photoPath.isNullOrBlank()) return null
        return try {
            context.contentResolver.query(
                Uri.parse(photoPath),
                arrayOf(MediaStore.Images.Media.DISPLAY_NAME),
                null, null, null,
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        } catch (e: Exception) {
            null
        }
    }
}
