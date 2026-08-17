package com.example.emj

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface

/**
 * 表情包生成器：在图片上叠加文字（经典表情包风格），
 * 生成多帧动画，用于 GIF 编码。
 */
object MemeGenerator {

    /** 最大输出尺寸（宽度或高度） */
    private const val MAX_SIZE = 480

    /** 3帧动画：文字缩放脉动 */
    private val SCALES = floatArrayOf(1.0f, 1.08f, 1.0f)

    /**
     * 生成表情包动画帧
     * @param src 原始图片
     * @param topText 顶部文字
     * @param bottomText 底部文字
     * @return 动画帧列表（3帧：文字缩放脉动效果）
     */
    fun generateFrames(src: Bitmap, topText: String, bottomText: String): List<Bitmap> {
        // 缩放图片到合适尺寸
        val scaled = scaleBitmap(src)
        val w = scaled.width
        val h = scaled.height

        // Paint 只创建一次，跨帧复用
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            style = Paint.Style.STROKE
        }

        val baseTextSize = w / 8f
        val frames = ArrayList<Bitmap>(SCALES.size)

        for (scale in SCALES) {
            val textSize = baseTextSize * scale
            fillPaint.textSize = textSize
            strokePaint.textSize = textSize
            strokePaint.strokeWidth = textSize / 12f

            val frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(frame)
            canvas.drawBitmap(scaled, 0f, 0f, null)

            if (topText.isNotEmpty()) {
                drawMemeText(canvas, topText, w, h, TextPosition.TOP, textSize, fillPaint, strokePaint)
            }
            if (bottomText.isNotEmpty()) {
                drawMemeText(canvas, bottomText, w, h, TextPosition.BOTTOM, textSize, fillPaint, strokePaint)
            }
            frames.add(frame)
        }

        if (scaled !== src) {
            scaled.recycle()
        }
        return frames
    }

    /** 缩放 Bitmap，使最长边不超过 MAX_SIZE */
    private fun scaleBitmap(bm: Bitmap): Bitmap {
        val w = bm.width
        val h = bm.height
        val maxDim = maxOf(w, h)
        if (maxDim <= MAX_SIZE) return bm
        val ratio = MAX_SIZE.toFloat() / maxDim
        val newW = (w * ratio).toInt()
        val newH = (h * ratio).toInt()
        return Bitmap.createScaledBitmap(bm, newW, newH, true)
    }

    private enum class TextPosition { TOP, BOTTOM }

    /**
     * 绘制经典表情包文字（白色填充 + 黑色描边）
     */
    private fun drawMemeText(
        canvas: Canvas,
        text: String,
        canvasW: Int,
        canvasH: Int,
        position: TextPosition,
        textSize: Float,
        fillPaint: Paint,
        strokePaint: Paint
    ) {
        // 自动换行
        val lines = wrapText(text, fillPaint, canvasW - 20f)
        val lineHeight = textSize * 1.1f
        val totalHeight = lineHeight * lines.size

        val startY = when (position) {
            TextPosition.TOP -> textSize + 10f
            TextPosition.BOTTOM -> canvasH - totalHeight + textSize - 10f
        }

        val x = canvasW / 2f
        for ((i, line) in lines.withIndex()) {
            val y = startY + i * lineHeight
            // 先描边后填充
            canvas.drawText(line, x, y, strokePaint)
            canvas.drawText(line, x, y, fillPaint)
        }
    }

    /**
     * 按字符测量换行，支持中文、英文及 emoji（码点遍历，避免切断代理对）。
     * 使用 CharSequence 测量，避免逐字符构造临时 String。
     */
    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val result = mutableListOf<String>()
        val currentLine = StringBuilder()

        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val charCount = Character.charCount(cp)
            currentLine.appendCodePoint(cp)
            if (currentLine.length > 1 && paint.measureText(currentLine, 0, currentLine.length) > maxWidth) {
                // 超出宽度，把最后一个字符移到新行
                currentLine.setLength(currentLine.length - charCount)
                result.add(currentLine.toString())
                currentLine.setLength(0)
                currentLine.appendCodePoint(cp)
            }
            i += charCount
        }
        if (currentLine.isNotEmpty()) {
            result.add(currentLine.toString())
        }
        return if (result.isEmpty()) listOf(text) else result
    }
}