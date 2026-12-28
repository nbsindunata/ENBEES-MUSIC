package com.example.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * One custom-photo slot for the whole-app theme wallpaper and one for the
 * player background. The picked photo is copied into internal storage
 * (downscaled, EXIF rotation applied) so it survives the source gallery
 * item being moved or deleted and needs no storage permission afterwards.
 * The preferences only keep a version stamp: 0 means no photo, any other
 * value is the copy time and doubles as the decode cache key.
 */
enum class CustomWallpaperSlot(val fileName: String) {
    THEME("theme_wallpaper.jpg"),
    PLAYER("player_wallpaper.jpg")
}

object CustomWallpaperStore {

    private const val MAX_DIMENSION_PX = 1440
    private const val JPEG_QUALITY = 85

    fun fileFor(context: Context, slot: CustomWallpaperSlot): File =
        File(File(context.filesDir, "custom_wallpaper"), slot.fileName)

    /**
     * Copies [uri] into the slot. Returns the new version stamp, or null
     * when the image cannot be decoded (the previous photo stays intact).
     */
    fun copyFromUri(context: Context, uri: Uri, slot: CustomWallpaperSlot): Long? {
        val bitmap = decodeDownscaled(context, uri) ?: return null
        val target = fileFor(context, slot)
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, slot.fileName + ".tmp")
        val written = runCatching {
            FileOutputStream(temp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            }
        }.isSuccess
        if (!written || !temp.renameTo(target)) {
            temp.delete()
            return null
        }
        return System.currentTimeMillis()
    }

    fun delete(context: Context, slot: CustomWallpaperSlot) {
        runCatching { fileFor(context, slot).delete() }
    }

    private fun decodeDownscaled(context: Context, uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_DIMENSION_PX) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null
        val rotated = applyExifRotation(context, uri, decoded)
        val longest = max(rotated.width, rotated.height)
        if (longest <= MAX_DIMENSION_PX) return rotated
        val scale = MAX_DIMENSION_PX.toFloat() / longest
        return Bitmap.createScaledBitmap(
            rotated,
            (rotated.width * scale).toInt().coerceAtLeast(1),
            (rotated.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun applyExifRotation(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }
}

/**
 * Decodes the slot photo off the main thread. [version] 0 (or a missing
 * file) yields null, so callers fall back to the normal theme backdrop.
 */
@Composable
fun rememberCustomWallpaperBitmap(
    slot: CustomWallpaperSlot,
    version: Long
): ImageBitmap? {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, slot, version) {
        value = if (version == 0L) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val file = CustomWallpaperStore.fileFor(context, slot)
                    if (!file.isFile) null
                    else BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    return bitmap
}
