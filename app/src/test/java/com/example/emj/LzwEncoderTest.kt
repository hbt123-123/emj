package com.example.emj

import org.junit.Assert.assertArrayEquals
import org.junit.Test

/**
 * LZW 编码器回归测试。
 *
 * 覆盖 GIF LZW 码宽切换的经典 off-by-one：当字典码字数达到 512 时，
 * 编码器必须在 (1 shl codeSize) + 1 处切换（而非 (1 shl codeSize)），
 * 否则解码端会读到超出字典范围的码字，导致 GIF 花屏/空白。
 *
 * 期望输出由经 PIL 验证的参考实现生成，并覆盖 9bit -> 10bit 切换点。
 */
class LzwEncoderTest {

    @Test
    fun encodesKnownVectorCrossingWidthBoundary() {
        // 400 字节输入，字典增长跨过 512 码字边界（含 9bit -> 10bit 切换）
        val data = ByteArray(400) { ((it * 7 + it / 13) and 0xFF).toByte() }

        val compressed = LZWEncoder(data, 8).encode()

        val expected = hexToBytes(
            "00011c705081c308153170fc30d2840a97316ae2e0f963a811a54da252c1c2f5cb58336adbc4a58377cf5f0106143688" +
            "4801e3868f224ca668098306ce1d3f85184dd2140ad52b5bbd88319ba62d1cba77f6fa115820210308142f6cf420b244" +
            "4a163067dcd4e1436891a44ca04eb9aac56b98b268d8c09d73578fdf000511307c30d182068f214aa260f962a60d9d3d" +
            "821241c2f4c9542b5abb84258376cd5b3976f4f6094800e18287122c66e8088204ca152f65d8ccd11308d1234b9d48b1" +
            "9aa52b18b267d6ba915b272f1f00040f2c7420b142460e20479c54e142668d9c3c800e39aac46994aa58b8801d73568d" +
            "db3875f1f0fd33d0808241840a1952d922260d9c89152f668475cb57316620459234c960828610285abe8c3913cd1b3b" +
            "7d10a2134f3e0145cc32d26403ce51492dd5140827b850030f54598595567c0ca2482498843556596761f38d39edd0e3" +
            "165c72d145c30e422401c55e7dfd1518249778520a2b8829c69863eccca34f0008547659669b21f184155d90211a69a6" +
            "a146ca2ab2e402cc6bb1cd569b400101"
        )

        assertArrayEquals(expected, compressed)
    }

    private fun hexToBytes(hex: String): ByteArray {
        return ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}