package io.github.aleqsanbr.mywidgets

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class FrostedImageTest {
    @Test
    fun uniformSamplesStayUniformEvenAtTheDisplayEdge() {
        for ((w, h) in listOf(1 to 1, 1 to 8, 24 to 3, 340 to 144)) {
            val original = IntArray(w * h) { 0x7f184163 }
            val pixels = original.copyOf()
            FrostedImage.blurPixels(pixels, w, h)
            assertArrayEquals(original, pixels)
        }
    }

    @Test
    fun aWhitePointSpreadsOverExactlySevenBySevenPixelsWithoutChangingAlpha() {
        val pixels = IntArray(13 * 11) { 0xff000000.toInt() }
        pixels[5 * 13 + 6] = 0xffffffff.toInt()
        FrostedImage.blurPixels(pixels, 13, 11)
        for (y in 0 until 11) for (x in 0 until 13) {
            val expected = if (x in 3..9 && y in 2..8) 0xff050505 else 0xff000000
            assertEquals(expected.toInt(), pixels[y * 13 + x])
        }
    }
}
