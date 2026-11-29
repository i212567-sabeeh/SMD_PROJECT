package com.leaguex.app.data.images

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Photos from the camera or gallery, made small enough to upload quickly on a phone connection. */
object Pictures {

    /**
     * [source] as a JPEG no larger than [max] pixels on its long side, the same shape, and the right way up (the
     * camera's EXIF rotation is applied). A smaller picture keeps its size.
     */
    fun shrink(source: ByteArray, max: Int = 1024, quality: Int = 85): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(source, 0, source.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        require(width > 0 && height > 0) { "That file isn't a picture" }

        val long = max(width, height)
        var sample = 1
        while (long / (sample * 2) >= max) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(source, 0, source.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("That picture can't be read")
        val scaled = if (long > max) {
            Bitmap.createScaledBitmap(decoded, (width.toLong() * max / long.toDouble()).roundToInt(), (height.toLong() * max / long.toDouble()).roundToInt(), true)
        } else {
            decoded
        }
        val upright = rotate(scaled, rotationOf(source))
        return ByteArrayOutputStream().use { out ->
            upright.compress(Bitmap.CompressFormat.JPEG, quality, out)
            out.toByteArray()
        }
    }

    private fun rotationOf(source: ByteArray): Int = runCatching {
        when (ExifInterface(ByteArrayInputStream(source)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)

    private fun rotate(bitmap: Bitmap, degrees: Int): Bitmap =
        if (degrees == 0) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
}
