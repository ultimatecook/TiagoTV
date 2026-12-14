package com.tiagotv.androidtv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.Semaphore
import kotlin.math.sqrt

/**
 * Pictures no larger than the page draws them, on a device with little
 * memory (the ViewSonic M2e: 0.9 GB, Chromium 48 in the app's own
 * process). The WebView decodes every picture in full: a provider's 4K
 * backdrop or a 3000-pixel logo takes 25–35 MB, and the page loads four
 * at a time, which is enough for Android to close the app.
 *
 * A picture over its budget (budget()) is decoded smaller here and handed
 * on as JPEG, or PNG when it has transparency; one within it, or one this
 * cannot read, goes on untouched. One too big to read at all is refused:
 * the page shows the title instead (core/dom.ts, picture()).
 */
class PictureShrinker {
    /** What became of a picture: the bytes to hand on, and the sizes for the log. */
    class Outcome(
        val bytes: ByteArray?,
        val mime: String?,
        val fromWidth: Int,
        val fromHeight: Int,
        val width: Int,
        val height: Int,
    ) {
        val shrunk: Boolean get() = bytes != null && (width != fromWidth || height != fromHeight)
    }

    /** Decoding takes the app's own heap (128 MB on the M2e): two at a time at most. */
    private val turns = Semaphore(2)

    /** The picture in `body`, `mime` as the host said. Null bytes: refused. */
    fun shrink(body: InputStream, mime: String): Outcome {
        val bytes = readAtMost(body, MAX_BYTES) ?: return Outcome(null, null, 0, 0, 0, 0)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) {
            return Outcome(bytes, mime, 0, 0, 0, 0)
        }
        val target = targetSize(width, height) ?: return Outcome(bytes, mime, width, height, width, height)
        turns.acquireUninterruptibly()
        try {
            val picture = decode(bytes, sampleSize(width, height, target.first, target.second), target)
                ?: return Outcome(null, null, width, height, 0, 0)
            try {
                val transparent = picture.hasAlpha() && !mime.contains("jpeg") && !mime.contains("jpg")
                val out = ByteArrayOutputStream(64 * 1024)
                picture.compress(if (transparent) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                return Outcome(out.toByteArray(), if (transparent) "image/png" else "image/jpeg", width, height, picture.width, picture.height)
            } finally {
                picture.recycle()
            }
        } finally {
            turns.release()
        }
    }

    private fun decode(bytes: ByteArray, sample: Int, target: Pair<Int, Int>): Bitmap? = try {
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (decoded == null || (decoded.width <= target.first && decoded.height <= target.second)) {
            decoded
        } else {
            val scaled = Bitmap.createScaledBitmap(decoded, target.first, target.second, true)
            if (scaled !== decoded) {
                decoded.recycle()
            }
            scaled
        }
    } catch (error: OutOfMemoryError) {
        null
    }

    companion object {
        /**
         * A wide picture (a backdrop): 960x540. The hero draws it across the
         * screen a little soft; the landscape cards (400-470 wide) lose nothing.
         * On the M2e the decoder's reserved memory leaves the app so little
         * that the menu's decoded pictures alone got it closed.
         */
        const val WIDE_BUDGET = 960 * 540
        /** Any other (a poster, a logo): 320x480, for cards drawn 220-300 wide. */
        const val TALL_BUDGET = 320 * 480
        /** More than this is no picture the page should draw: refused unread. */
        const val MAX_BYTES = 12 * 1024 * 1024
        private const val JPEG_QUALITY = 85
        /** Pictures are shrunk on devices with less memory than this. */
        const val SMALL_DEVICE_BYTES = 1536L * 1024 * 1024

        fun wanted(deviceMemoryBytes: Long): Boolean = deviceMemoryBytes < SMALL_DEVICE_BYTES

        /** The most pixels a picture of this shape may keep. */
        fun budget(width: Int, height: Int): Int =
            if (width.toLong() * 5 > height.toLong() * 6) WIDE_BUDGET else TALL_BUDGET

        /** The size to shrink to, the shape kept; null when the picture is within its budget. */
        fun targetSize(width: Int, height: Int): Pair<Int, Int>? {
            val pixels = width.toLong() * height
            val budget = budget(width, height)
            if (pixels <= budget) {
                return null
            }
            val scale = sqrt(budget.toDouble() / pixels)
            return (width * scale).toInt().coerceAtLeast(1) to (height * scale).toInt().coerceAtLeast(1)
        }

        /** The largest power of two that decodes no smaller than the target. */
        fun sampleSize(width: Int, height: Int, targetWidth: Int, targetHeight: Int): Int {
            var sample = 1
            while (width / (sample * 2) >= targetWidth && height / (sample * 2) >= targetHeight) {
                sample *= 2
            }
            return sample
        }

        /** The whole stream, or null (and the stream closed) past `limit` bytes. */
        fun readAtMost(body: InputStream, limit: Int): ByteArray? {
            body.use { input ->
                val out = ByteArrayOutputStream(64 * 1024)
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) {
                        return out.toByteArray()
                    }
                    if (out.size() + read > limit) {
                        return null
                    }
                    out.write(buffer, 0, read)
                }
            }
        }
    }
}
