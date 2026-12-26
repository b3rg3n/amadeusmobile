package ru.bergen.amadeus

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream

data class Photo(val preview: Bitmap, internal val dataUrl: String)

// Decode at a bounded resolution, normalize orientation and discard camera metadata.
internal fun ContentResolver.readPhoto(uri: Uri): Photo {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    fun stream() = checkNotNull(openInputStream(uri))
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    stream().use { BitmapFactory.decodeStream(it, null, options) }
    require(options.outWidth > 0 && options.outHeight > 0)
    val longest = maxOf(options.outWidth, options.outHeight)
    while (longest / options.inSampleSize.coerceAtLeast(1) > 1920) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    options.inJustDecodeBounds = false
    val exif = runCatching { stream().use { ExifInterface(it) } }.getOrNull()
    val raw = checkNotNull(stream().use { BitmapFactory.decodeStream(it, null, options) })
    val matrix = Matrix().apply {
        if (exif?.isFlipped == true) postScale(-1f, 1f)
        postRotate((exif?.rotationDegrees ?: 0).toFloat())
    }
    val bitmap = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    val bytes = ByteArrayOutputStream()
    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, bytes))
    val scale = 240f / maxOf(bitmap.width, bitmap.height)
    val preview = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
        (bitmap.height * scale).toInt().coerceAtLeast(1), true)
    return Photo(preview, "data:image/jpeg;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP))
}
