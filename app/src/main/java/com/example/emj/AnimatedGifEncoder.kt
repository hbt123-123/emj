package com.example.emj

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * GIF 编码器：将多帧 Bitmap 编码为动画 GIF 文件。
 * 使用中位切分算法（Median Cut）色彩量化 + LZW 压缩。
 */
class AnimatedGifEncoder {

    private var width: Int = 0
    private var height: Int = 0
    private var delayMs: Int = 100
    private var repeat: Int = 0    // 0 = 无限循环
    private var out: OutputStream? = null
    private var started = false
    private var firstFrame = true

    // 全局调色板：首帧通过 Median Cut 构建，后续帧复用
    private var colorTab: ByteArray? = null      // 256 * 3 字节 (RGB)
    private var lookupTable: IntArray? = null     // 32768 项查找表 (5bit/通道)

    fun setDelay(ms: Int) { delayMs = ms }
    fun setRepeat(r: Int) { repeat = r }

    fun start(os: OutputStream): Boolean {
        out = os
        started = true
        try {
            os.write(byteArrayOf('G'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(),
                '8'.code.toByte(), '9'.code.toByte(), 'a'.code.toByte()))
        } catch (e: Exception) {
            started = false
        }
        return started
    }

    fun addFrame(bm: Bitmap): Boolean {
        if (!started) return false
        width = bm.width
        height = bm.height
        val indexed = quantize(bm)
        if (firstFrame) {
            writeLogicalScreenDesc()
            writeColorTable()    // GCT 必须紧跟 LSD
            writeNetscapeExt()
        }
        writeGraphicControlExt()
        writeImageDesc()
        writeLZW(indexed)
        firstFrame = false
        return true
    }

    fun finish(): Boolean {
        if (!started) return false
        try {
            out?.write(0x3B)
            out?.flush()
        } catch (e: Exception) {
            return false
        }
        started = false
        return true
    }

    // ===== 色彩量化 =====

    /**
     * 量化 Bitmap 为索引像素数据。
     * 首帧使用 Median Cut 构建 256 色调色板，后续帧通过查找表复用调色板。
     */
    private fun quantize(bm: Bitmap): ByteArray {
        val w = bm.width
        val h = bm.height
        val pixels = IntArray(w * h)
        bm.getPixels(pixels, 0, w, 0, 0, w, h)

        if (colorTab == null) {
            val quantizer = MedianCutQuantizer(pixels, 256)
            colorTab = quantizer.colorTab
            lookupTable = buildLookupTable(colorTab!!)
        }

        val tab = lookupTable!!
        val indexed = ByteArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            // 5bit/通道 → 查找表索引
            val idx = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
            indexed[i] = tab[idx].toByte()
        }
        return indexed
    }

    /** 构建 5bit/通道查找表（32768 项），加速像素到调色板索引的映射 */
    private fun buildLookupTable(tab: ByteArray): IntArray {
        val lookup = IntArray(32768)
        for (i in 0 until 32768) {
            val r = ((i shr 10) and 0x1F) shl 3
            val g = ((i shr 5) and 0x1F) shl 3
            val b = (i and 0x1F) shl 3
            lookup[i] = findClosest(tab, r, g, b)
        }
        return lookup
    }

    /** 在调色板中查找最接近的颜色索引 */
    private fun findClosest(tab: ByteArray, r: Int, g: Int, b: Int): Int {
        var minDist = Int.MAX_VALUE
        var minIdx = 0
        for (i in 0 until 256) {
            val dr = r - (tab[i * 3].toInt() and 0xFF)
            val dg = g - (tab[i * 3 + 1].toInt() and 0xFF)
            val db = b - (tab[i * 3 + 2].toInt() and 0xFF)
            val dist = dr * dr + dg * dg + db * db
            if (dist < minDist) {
                minDist = dist
                minIdx = i
            }
        }
        return minIdx
    }

    // ===== GIF 格式写入 =====

    private fun writeLogicalScreenDesc() {
        writeShort(width)
        writeShort(height)
        out?.write(0xF7) // GCT flag=1 | color resolution=7 | GCT size=7 (256色)
        out?.write(0)    // 背景色索引
        out?.write(0)    // 像素宽高比
    }

    private fun writeNetscapeExt() {
        out?.write(0x21)
        out?.write(0xFF)
        out?.write(11)
        writeStr("NETSCAPE2.0")
        out?.write(3)
        out?.write(1)
        writeShort(repeat)
        out?.write(0)
    }

    private fun writeGraphicControlExt() {
        out?.write(0x21)
        out?.write(0xF9)
        out?.write(4)
        out?.write(0)
        writeShort(delayMs / 10)
        out?.write(0)
        out?.write(0)
    }

    private fun writeImageDesc() {
        out?.write(0x2C)
        writeShort(0)
        writeShort(0)
        writeShort(width)
        writeShort(height)
        out?.write(0) // 无本地颜色表，使用 GCT
    }

    /** 写入全局颜色表（Median Cut 生成的 256 色） */
    private fun writeColorTable() {
        val tab = colorTab!!
        // 确保是 256 * 3 字节，不足则补黑色
        val table = ByteArray(256 * 3)
        System.arraycopy(tab, 0, table, 0, minOf(tab.size, table.size))
        out?.write(table)
    }

    private fun writeShort(v: Int) {
        out?.write(v and 0xFF)
        out?.write((v shr 8) and 0xFF)
    }

    private fun writeStr(s: String) {
        for (ch in s) out?.write(ch.code)
    }

    private fun writeLZW(indexed: ByteArray) {
        val compressed = LZWEncoder(indexed, 8).encode()
        out?.write(8) // LZW 最小代码大小

        var pos = 0
        while (pos < compressed.size) {
            val chunk = minOf(255, compressed.size - pos)
            out?.write(chunk)
            out?.write(compressed, pos, chunk)
            pos += chunk
        }
        out?.write(0) // 块终止符
    }
}

// ===== 中位切分色彩量化器 =====

/**
 * 中位切分算法（Median Cut）：将真彩色图像量化为指定数量的颜色。
 * 1. 构建 5bit/通道直方图（32768 桶）
 * 2. 对非空桶执行中位切分，直到获得 maxColors 个色盒
 * 3. 每个色盒的代表性颜色为加权平均色
 */
private class MedianCutQuantizer(pixels: IntArray, maxColors: Int) {
    val colorTab: ByteArray

    init {
        colorTab = buildPalette(pixels, maxColors)
    }

    private fun buildPalette(pixels: IntArray, maxColors: Int): ByteArray {
        // 5bit/通道直方图：32768 桶，每桶记录像素数和 RGB 累加值
        val binCount = IntArray(32768)
        val binR = IntArray(32768)
        val binG = IntArray(32768)
        val binB = IntArray(32768)

        for (pixel in pixels) {
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            val idx = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
            binCount[idx]++
            binR[idx] += r
            binG[idx] += g
            binB[idx] += b
        }

        // 收集非空桶为色盒条目
        val entries = ArrayList<Entry>()
        for (i in 0 until 32768) {
            if (binCount[i] > 0) {
                entries.add(Entry(binR[i] / binCount[i], binG[i] / binCount[i], binB[i] / binCount[i], binCount[i]))
            }
        }

        // 如果没有有效颜色，生成默认灰度调色板
        if (entries.isEmpty()) {
            val grayTab = ByteArray(256 * 3)
            for (i in 0 until 256) {
                val gray = (i * 255 / 255).toByte()
                grayTab[i * 3] = gray
                grayTab[i * 3 + 1] = gray
                grayTab[i * 3 + 2] = gray
            }
            return grayTab
        }

        // 中位切分
        val palette = medianCut(entries, maxColors)

        // 构建调色板字节表
        val tab = ByteArray(256 * 3)
        for (i in palette.indices) {
            tab[i * 3] = palette[i].r.toByte()
            tab[i * 3 + 1] = palette[i].g.toByte()
            tab[i * 3 + 2] = palette[i].b.toByte()
        }
        return tab
    }

    /** 中位切分核心算法 */
    private fun medianCut(entries: MutableList<Entry>, maxColors: Int): List<Entry> {
        if (entries.isEmpty()) return entries

        val boxes = mutableListOf(entries.toMutableList())

        while (boxes.size < maxColors) {
            // 找到范围最大的色盒
            var bestIdx = -1
            var bestRange = 0
            var bestChannel = 0

            for (i in boxes.indices) {
                val box = boxes[i]
                if (box.size < 2) continue
                var minR = 255; var maxR = 0
                var minG = 255; var maxG = 0
                var minB = 255; var maxB = 0
                for (e in box) {
                    if (e.r < minR) minR = e.r; if (e.r > maxR) maxR = e.r
                    if (e.g < minG) minG = e.g; if (e.g > maxG) maxG = e.g
                    if (e.b < minB) minB = e.b; if (e.b > maxB) maxB = e.b
                }
                val rangeR = maxR - minR
                val rangeG = maxG - minG
                val rangeB = maxB - minB
                val maxRange = maxOf(rangeR, rangeG, rangeB)
                if (maxRange > bestRange) {
                    bestRange = maxRange
                    bestIdx = i
                    bestChannel = if (maxRange == rangeR) 0 else if (maxRange == rangeG) 1 else 2
                }
            }

            if (bestIdx == -1) break // 所有色盒都无法再分割

            // 按最大范围通道排序并从中位分割
            val box = boxes.removeAt(bestIdx)
            box.sortBy { when (bestChannel) { 0 -> it.r; 1 -> it.g; else -> it.b } }
            val mid = box.size / 2
            boxes.add(box.subList(0, mid).toMutableList())
            boxes.add(box.subList(mid, box.size).toMutableList())
        }

        // 计算每个色盒的加权平均色
        return boxes.map { box ->
            var totalR = 0; var totalG = 0; var totalB = 0; var totalCount = 0
            for (e in box) {
                totalR += e.r * e.count
                totalG += e.g * e.count
                totalB += e.b * e.count
                totalCount += e.count
            }
            val n = totalCount.coerceAtLeast(1)
            Entry(totalR / n, totalG / n, totalB / n, n)
        }
    }

    // 色盒条目
    private data class Entry(val r: Int, val g: Int, val b: Int, val count: Int)
}

// ===== LZW 编码器 =====

/**
 * GIF LZW 编码器。
 * 使用扁平 IntArray 字典（key = prefix<<8 | suffix，value = 码字），
 * 相比 HashMap<Long, Int> 显著降低编码耗时与 GC 压力。
 *
 * 码宽切换时机：当 nextCode == (1 shl codeSize) + 1 时切换。
 * 注意这是 GIF LZW 的经典 off-by-one：比朴素实现（== 1 shl codeSize）晚一个码字切换，
 * 否则解码器（按字典同步递增）会提前读到超出字典范围的码字导致花屏/空白。
 */
internal class LZWEncoder(private val data: ByteArray, private val minCodeSize: Int) {

    private companion object {
        /** 字典容量上限（GIF 规范：最大 4096 项，含清除码/结束码） */
        const val MAX_DICT_ENTRIES = 4096
        const val EMPTY = -1
    }

    fun encode(): ByteArray {
        val clearCode = 1 shl minCodeSize   // 256
        val eomCode = clearCode + 1         // 257
        var codeSize = minCodeSize + 1      // 9
        var nextCode = eomCode + 1          // 258

        // 直接索引字典：key = (prefix shl 8) | suffix < 2^20
        val dict = IntArray(1 shl 20) { EMPTY }
        val usedKeys = IntArray(MAX_DICT_ENTRIES)
        var usedCount = 0

        val output = ByteArrayOutputStream()
        val bitWriter = BitWriter(output)

        bitWriter.writeBits(clearCode, codeSize)

        var prefix: Int = data[0].toInt() and 0xFF
        for (i in 1 until data.size) {
            val suffix = data[i].toInt() and 0xFF
            val key = (prefix shl 8) or suffix
            val existing = dict[key]
            if (existing != EMPTY) {
                prefix = existing
            } else {
                bitWriter.writeBits(prefix, codeSize)
                if (nextCode < MAX_DICT_ENTRIES) {
                    dict[key] = nextCode
                    usedKeys[usedCount++] = key
                    nextCode++
                    if (nextCode == (1 shl codeSize) + 1 && codeSize < 12) {
                        codeSize++
                    }
                } else {
                    bitWriter.writeBits(clearCode, codeSize)
                    for (j in 0 until usedCount) {
                        dict[usedKeys[j]] = EMPTY
                    }
                    usedCount = 0
                    codeSize = minCodeSize + 1
                    nextCode = eomCode + 1
                }
                prefix = suffix
            }
        }
        bitWriter.writeBits(prefix, codeSize)
        bitWriter.writeBits(eomCode, codeSize)
        bitWriter.flush()
        return output.toByteArray()
    }
}

private class BitWriter(private val out: ByteArrayOutputStream) {
    private var buffer = 0
    private var bitsInBuffer = 0

    fun writeBits(value: Int, numBits: Int) {
        buffer = buffer or ((value and ((1 shl numBits) - 1)) shl bitsInBuffer)
        bitsInBuffer += numBits
        while (bitsInBuffer >= 8) {
            out.write(buffer and 0xFF)
            buffer = buffer shr 8
            bitsInBuffer -= 8
        }
    }

    fun flush() {
        if (bitsInBuffer > 0) {
            out.write(buffer and 0xFF)
            buffer = 0
            bitsInBuffer = 0
        }
    }
}