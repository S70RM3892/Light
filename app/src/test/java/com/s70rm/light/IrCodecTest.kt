package com.s70rm.light

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IrCodecTest {

    /** 送信波形をスペース長で 0/1 に戻し、LSBファーストでバイト列にする（受信機と同じ考え方） */
    private fun decodeFirstFrame(p: IntArray): List<Int> {
        val bits = ArrayList<Int>()
        var i = 2
        while (i + 1 < p.size && p[i + 1] < 6000) {
            bits += if (p[i + 1] > 2 * p[i]) 1 else 0
            i += 2
        }
        return bits.chunked(8).filter { it.size == 8 }
            .map { b -> b.withIndex().sumOf { (k, v) -> v shl k } }
    }

    private fun hex(vararg b: Int) = b.toList()

    @Test fun panasonicMatchesCapture() {
        // Flipper-IRDB Panasonic_HK9494_LED.ir の「Max」を自前デコードした値
        val s = IrCodec.parse(Brands.byId("panasonic")!!.code(LightButton.ON, 1)!!)
        assertEquals(hex(0x2C, 0x52, 0x09, 0x2C, 0x25), decodeFirstFrame(s.pattern))
        assertEquals(38_000, s.carrierHz)
        // 2回送信 → リーダーが2つ
        assertEquals(2, s.pattern.withIndex().count { (i, v) -> i % 2 == 0 && v > 3000 })
    }

    @Test fun panasonicChannelsAndColor() {
        val b = Brands.byId("panasonic")!!
        assertEquals("AEHA:2C 52 09 3F 36 x2", b.code(LightButton.OFF, 3))
        assertEquals("AEHA:2C 52 39 95 AC x2", b.code(LightButton.WARMER, 2))
        assertEquals("AEHA:2C 52 39 98 A1 x2", b.code(LightButton.COOLER, 3))
    }

    @Test fun necMatchesCapture() {
        val b = Brands.byId("nec")!!
        assertEquals(hex(0x82, 0x6D, 0xBE, 0x41), decodeFirstFrame(IrCodec.parse(b.code(LightButton.OFF, 1)!!).pattern))
        assertEquals(hex(0x82, 0x6D, 0x3A, 0xC5), decodeFirstFrame(IrCodec.parse(b.code(LightButton.BRIGHTER, 2)!!).pattern))
    }

    @Test fun necTiming() {
        val p = IrCodec.parse("NEC:82 6D BE").pattern
        assertEquals(9000, p[0], 50)
        assertEquals(4500, p[1], 50)
        assertEquals(68, p.size) // リーダー2 + 32bit×2 + ストップ + ギャップ
        assertEquals(108_000L, p.fold(0L) { a, v -> a + v })
    }

    @Test fun prontoParses() {
        // NEC 82 6D BE 41 相当の Pronto 先頭部（周波数 0x006D ≒ 38kHz）
        val s = IrCodec.parse("0000 006D 0002 0000 0157 00AC 0015 0015 0015 0E6C")
        assertEquals(37_900, s.carrierHz, 300)
        assertEquals(4, s.pattern.size)
    }

    @Test fun everyPresetIsValidAndUnderTwoSeconds() {
        for (brand in Brands.all) for (ch in 1..brand.channels) for (btn in LightButton.values()) {
            val code = brand.code(btn, ch) ?: continue
            val s = IrCodec.parse(code)
            assertTrue("${brand.id} $btn ch$ch too long", s.totalMicros < 2_000_000)
            assertTrue("${brand.id} $btn ch$ch even", s.pattern.size % 2 == 0)
            assertTrue("${brand.id} $btn ch$ch positive", s.pattern.all { it > 0 })
        }
    }

    private fun assertEquals(expected: Int, actual: Int, tol: Int) =
        assertTrue("expected $expected±$tol but $actual", kotlin.math.abs(expected - actual) <= tol)
}
