package io.github.aleqsanbr.mywidgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.view.WindowManager
import java.nio.IntBuffer
import kotlin.math.roundToInt

/** A wallpaper-sized sample. Decode and filter once, off the main thread. */
object FrostedImage {
    private const val MAX_EDGE = 1400
    private const val RADIUS = 3

    fun prepare(context: Context, uri: Uri): Bitmap {
        val screen = requireNotNull(context.getSystemService(WindowManager::class.java))
            .maximumWindowMetrics.bounds
        val short = minOf(screen.width(), screen.height()).coerceAtLeast(1)
        val long = maxOf(screen.width(), screen.height()).coerceAtLeast(1)
        val scale = minOf(1.0 / 3, MAX_EDGE.toDouble() / long)
        val width = (short * scale).roundToInt().coerceAtLeast(1)
        val height = (long * scale).roundToInt().coerceAtLeast(1)
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            // ImageDecoder supplies the EXIF-oriented size. The crop is in scaled coordinates.
            val w = info.size.width
            val h = info.size.height
            val cover = maxOf(width.toDouble() / w, height.toDouble() / h)
            val factor = minOf(1.0, cover, MAX_EDGE.toDouble() / maxOf(w, h))
            val sw = (w * factor).roundToInt().coerceAtLeast(1)
            val sh = (h * factor).roundToInt().coerceAtLeast(1)
            decoder.setTargetSize(sw, sh)
            val cw = minOf(sw, (sh.toDouble() * width / height).roundToInt().coerceAtLeast(1))
            val ch = minOf(sh, (sw.toDouble() * height / width).roundToInt().coerceAtLeast(1))
            val x = (sw - cw) / 2
            val y = (sh - ch) / 2
            decoder.crop = Rect(x, y, x + cw, y + ch)
        }

        val area = Rect(0, 0, width, height)
        val work = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(work).drawBitmap(decoded, null, area, Paint(Paint.FILTER_BITMAP_FLAG))
        decoded.recycle()

        // Average raw premultiplied bytes, so transparent pixels never introduce dark fringes.
        val pixels = IntArray(width * height)
        val scratch = IntArray(pixels.size)
        val buffer = IntBuffer.wrap(pixels)
        work.copyPixelsToBuffer(buffer)
        box(pixels, scratch, width, height, 1, width)
        box(scratch, pixels, height, width, width, 1)
        buffer.rewind()
        work.copyPixelsFromBuffer(buffer)

        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.15f) })
        }
        Canvas(result).drawBitmap(work, null, area, paint)
        work.recycle()
        return result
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

    /** Intersect in screen pixels first. Round outwards to keep even one-pixel slivers. */
    fun crop(source: Bitmap, bounds: Rect, screen: Rect): Bitmap? {
        if (source.isRecycled || screen.width() <= 0 || screen.height() <= 0) return null
        val visible = Rect(bounds)
        if (!visible.intersect(screen) || visible.isEmpty) return null
        visible.offset(-screen.left, -screen.top)
        fun edge(distance: Int, extent: Int, samples: Int, upper: Boolean = false): Int {
            val bias = if (upper) extent - 1 else 0
            return ((distance.toLong() * samples + bias) / extent).toInt()
        }
        val left = edge(visible.left, screen.width(), source.width)
        val top = edge(visible.top, screen.height(), source.height)
        val right = edge(visible.right, screen.width(), source.width, true)
        val bottom = edge(visible.bottom, screen.height(), source.height, true)
        return Bitmap.createBitmap(source, left, top, right - left, bottom - top)
    }
}
