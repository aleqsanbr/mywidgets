package io.github.aleqsanbr.mywidgets

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import java.nio.IntBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Sample just the widget and the pixels needed for its blur kernel, never the entire full-size image. */
object FrostedImage {
    private const val RADIUS = 3

    fun render(file: ParcelFileDescriptor, screen: Rect, area: Rect): Bitmap? {
        val decoder = BitmapRegionDecoder.newInstance(file) ?: return null
        try {
            // The system supplies its applied crop. Map the portrait display into this bitmap.
            val scale = minOf(decoder.width.toDouble() / screen.width(), decoder.height.toDouble() / screen.height())
            if (scale <= 0.0) return null
            val offsetX = (decoder.width - screen.width() * scale) / 2
            val offsetY = (decoder.height - screen.height() * scale) / 2
            val step = maxOf(3.0, maxOf(screen.width(), screen.height()) / 1400.0)
            val w = (area.width() / step).roundToInt().coerceAtLeast(1)
            val h = (area.height() / step).roundToInt().coerceAtLeast(1)
            val dx = area.width() * scale / w
            val dy = area.height() * scale / h
            val left = offsetX + area.left * scale
            val top = offsetY + area.top * scale
            val region = Rect(
                floor(left - RADIUS * dx).toInt().coerceAtLeast(0),
                floor(top - RADIUS * dy).toInt().coerceAtLeast(0),
                ceil(left + (w + RADIUS) * dx).toInt().coerceAtMost(decoder.width),
                ceil(top + (h + RADIUS) * dy).toInt().coerceAtMost(decoder.height),
            )
            if (region.isEmpty) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = Integer.highestOneBit(minOf(dx, dy).toInt().coerceAtLeast(1))
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
            }
            val decoded = decoder.decodeRegion(region, options) ?: return null
            val work = Bitmap.createBitmap((region.width() / dx).roundToInt().coerceAtLeast(w),
                (region.height() / dy).roundToInt().coerceAtLeast(h), Bitmap.Config.ARGB_8888)
            Canvas(work).drawBitmap(decoded, null, Rect(0, 0, work.width, work.height), Paint(Paint.FILTER_BITMAP_FLAG))
            decoded.recycle()
            val x = ((left - region.left) / dx).roundToInt().coerceIn(0, work.width - w)
            val y = ((top - region.top) / dy).roundToInt().coerceIn(0, work.height - h)
            return filter(work, Rect(x, y, x + w, y + h))
        } finally {
            decoder.recycle()
        }
    }

    private fun filter(work: Bitmap, crop: Rect): Bitmap {
        val width = work.width
        val height = work.height
        // Average raw premultiplied bytes, so transparent pixels never introduce dark fringes.
        val pixels = IntArray(width * height)
        val buffer = IntBuffer.wrap(pixels)
        work.copyPixelsToBuffer(buffer)
        blurPixels(pixels, width, height)
        buffer.rewind()
        work.copyPixelsFromBuffer(buffer)

        val result = Bitmap.createBitmap(crop.width(), crop.height(), Bitmap.Config.ARGB_8888)
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.15f) })
        }
        Canvas(result).drawBitmap(work, crop, Rect(0, 0, result.width, result.height), paint)
        work.recycle()
        return result
    }

    internal fun blurPixels(pixels: IntArray, width: Int, height: Int) {
        val scratch = IntArray(pixels.size)
        box(pixels, scratch, width, height, 1, width)
        box(scratch, pixels, height, width, width, 1)
    }

    /** Sliding seven-pixel mean, clamping the window at each edge. */
    private fun box(src: IntArray, dst: IntArray, length: Int, lines: Int, stride: Int, pitch: Int) {
        val size = RADIUS * 2 + 1
        for (line in 0 until lines) {
            val base = line * pitch
            var a = 0
            var b = 0
            var c = 0
            var d = 0
            for (p in -RADIUS until length + RADIUS) {
                val enter = src[base + p.coerceIn(0, length - 1) * stride]
                a += enter ushr 24
                b += (enter ushr 16) and 255
                c += (enter ushr 8) and 255
                d += enter and 255
                if (p < RADIUS) continue
                val i = p - RADIUS
                dst[base + i * stride] = (((a + RADIUS) / size) shl 24) or
                    (((b + RADIUS) / size) shl 16) or (((c + RADIUS) / size) shl 8) or
                    ((d + RADIUS) / size)
                val leave = src[base + (i - RADIUS).coerceAtLeast(0) * stride]
                a -= leave ushr 24
                b -= (leave ushr 16) and 255
                c -= (leave ushr 8) and 255
                d -= leave and 255
            }
        }
    }
}
