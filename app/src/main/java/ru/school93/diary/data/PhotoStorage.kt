package ru.school93.diary.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

object PhotoStorage {
    private const val DIR_NAME = "homework_photos"
    private const val MAX_DIM = 1600

    private fun photosDir(context: Context): File =
        File(context.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    fun createCameraDestination(context: Context): Pair<File, Uri> {
        val file = File(photosDir(context), "cam_${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return file to uri
    }

    fun copyFromUri(context: Context, sourceUri: Uri): String? {
        val destFile = File(photosDir(context), "hw_${UUID.randomUUID()}.jpg")
        return try {
            val bitmap = context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
            if (bitmap != null) {
                val scaled = scaleDownIfNeeded(bitmap)
                FileOutputStream(destFile).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
                }
                if (scaled !== bitmap) scaled.recycle()
                bitmap.recycle()
            } else {
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(destFile).use { output -> input.copyTo(output) }
                } ?: return null
            }
            destFile.absolutePath
        } catch (_: Exception) {
            destFile.delete()
            null
        }
    }

    fun deleteFiles(paths: Iterable<String>) {
        paths.forEach { path ->
            runCatching { File(path).delete() }
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val maxSide = maxOf(w, h)
        if (maxSide <= MAX_DIM) return bitmap
        val ratio = MAX_DIM.toFloat() / maxSide
        return Bitmap.createScaledBitmap(
            bitmap,
            (w * ratio).toInt().coerceAtLeast(1),
            (h * ratio).toInt().coerceAtLeast(1),
            true
        )
    }
}
