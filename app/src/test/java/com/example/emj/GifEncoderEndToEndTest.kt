package com.example.emj

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

/**
 * 端到端验证：用真实 MemeGenerator + AnimatedGifEncoder 生成 GIF，
 * 再用 Android 自己的 BitmapFactory（Skia 解码器）解码并检查像素，
 * 确保设备端看到的不是空白/花屏。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GifEncoderEndToEndTest {

    @Test
    fun generatedGifDecodesToMatchingPixels() {
        val w = 48
        val h = 36
        val src = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val r = (x * 255) / (w - 1)
                val g = (y * 255) / (h - 1)
                val b = 255 - r
                src.setPixel(x, y, Color.rgb(r, g, b))
            }
        }

        val frames = MemeGenerator.generateFrames(src, "TOP", "BOTTOM")
        assertTrue(frames.isNotEmpty())

        val outFile = File(System.getProperty("java.io.tmpdir"), "emj_e2e.gif")
        FileOutputStream(outFile).use { fos ->
            val encoder = AnimatedGifEncoder()
            encoder.setDelay(300)
            encoder.setRepeat(0)
            assertTrue(encoder.start(fos))
            for (frame in frames) {
                assertTrue(encoder.addFrame(frame))
                frame.recycle()
            }
            assertTrue(encoder.finish())
        }

        val decoded = BitmapFactory.decodeFile(outFile.absolutePath)
        assertNotNull("decodeFile returned null", decoded)
        assertEquals(w, decoded.width)
        assertEquals(h, decoded.height)

        // 中间条带不含文字，采样校验渐变颜色
        var maxErr = 0
        var checked = 0
        val colors = HashSet<Int>()
        for (y in h / 4 until 3 * h / 4) {
            for (x in 0 until w) {
                val expected = Color.rgb((x * 255) / (w - 1), (y * 255) / (h - 1), 255 - (x * 255) / (w - 1))
                val actual = decoded.getPixel(x, y)
                colors.add(actual and 0xFFFFFF)
                maxErr = maxOf(
                    maxErr,
                    Math.abs(Color.red(expected) - Color.red(actual)),
                    Math.abs(Color.green(expected) - Color.green(actual)),
                    Math.abs(Color.blue(expected) - Color.blue(actual))
                )
                checked++
            }
        }
        assertTrue("blank-ish: only ${colors.size} unique colors", colors.size > 30)
        assertTrue("max channel error $maxErr over $checked pixels exceeds tolerance", maxErr <= 60)
    }
}