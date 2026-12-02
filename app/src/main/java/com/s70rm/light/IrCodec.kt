package com.s70rm.light

/**
 * 赤外線信号の文字列表現 → ConsumerIrManager.transmit() 用の (搬送波周波数, ON/OFF時間列[µs]) へ変換する。
 *
 * 受け付ける書式（大文字小文字・余分な空白は無視）:
 *   NEC:aa cc            → aa ~aa cc ~cc （標準NEC、8bitアドレス）
 *   NEC:aa bb cc         → aa bb cc ~cc  （拡張NEC、16bitアドレス）
 *   NEC:aa bb cc dd      → 4バイトをそのまま送信
 *   AEHA:b1 b2 b3 ...    → 家製協(AEHA)フォーマット。バイトは送信順、各バイトLSBファースト
 *   0000 006D ....       → Pronto Hex（学習データなどからのコピペ用）
 *   RAW:38000:9000,4500,560,...  → 生のマーク/スペース列[µs]
 * 末尾に " x2" のように書くと、フレームをその回数だけ繰り返して送る。
 */
data class IrSignal(val carrierHz: Int, val pattern: IntArray) {
    val totalMicros: Long get() = pattern.fold(0L) { acc, v -> acc + v }
}

object IrCodec {

    // NEC: T = 562.5µs, リーダー 16T/8T, 0 = 1T/1T, 1 = 1T/3T, ストップ 1T, 周期 108ms
    private const val NEC_T = 562
    private const val NEC_FRAME_US = 108_000

    // AEHA: T ≒ 425µs (350–500µs), リーダー 8T/4T, 0 = 1T/1T, 1 = 1T/3T, ストップ 1T, トレーラー ≥ 8ms
    // （パナソニック純正リモコンはフレーム間を約75ms空けて2回送るので、それに合わせる）
    // 規格の代表値は425µsだが、パナソニック純正リモコンの実測は435〜450µs（Flipper-IRDB HK9494, mamezou HK9493）なので寄せる
    private const val AEHA_T = 440
    private const val AEHA_GAP_US = 75_000

    private const val CARRIER = 38_000

    fun parse(spec: String): IrSignal {
        var s = spec.trim()
        require(s.isNotEmpty()) { "空のコード" }

        var repeat = 1
        val rep = Regex("""\s+[xX](\d+)$""").find(s)
        if (rep != null) {
            repeat = rep.groupValues[1].toInt().coerceIn(1, 5)
            s = s.substring(0, rep.range.first).trim()
        }

        val upper = s.uppercase()
        val frame: IrSignal = when {
            upper.startsWith("NEC:") -> nec(hexBytes(s.substring(4)))
            upper.startsWith("AEHA:") -> aeha(hexBytes(s.substring(5)))
            upper.startsWith("RAW:") -> raw(s.substring(4))
            upper.startsWith("0000") -> pronto(s)
            else -> throw IllegalArgumentException("未対応の書式: $s")
        }
        if (repeat == 1) return frame
        val out = ArrayList<Int>(frame.pattern.size * repeat)
        repeat(repeat) { out.addAll(frame.pattern.asList()) }
        return IrSignal(frame.carrierHz, out.toIntArray())
    }

    fun isValid(spec: String): Boolean = runCatching { parse(spec) }.isSuccess

    private fun hexBytes(text: String): IntArray {
        val tokens = text.trim().split(Regex("""[\s,]+""")).filter { it.isNotEmpty() }
        require(tokens.isNotEmpty()) { "バイト列が空" }
        return tokens.map {
            val t = it.removePrefix("0x").removePrefix("0X")
            require(t.length in 1..2) { "1バイトずつ16進で書く: $it" }
            t.toInt(16)
        }.toIntArray()
    }

    fun nec(bytesIn: IntArray): IrSignal {
        val bytes = when (bytesIn.size) {
            2 -> intArrayOf(bytesIn[0], bytesIn[0].inv() and 0xFF, bytesIn[1], bytesIn[1].inv() and 0xFF)
            3 -> intArrayOf(bytesIn[0], bytesIn[1], bytesIn[2], bytesIn[2].inv() and 0xFF)
            4 -> bytesIn
            else -> throw IllegalArgumentException("NECは2〜4バイト")
        }
        val p = ArrayList<Int>(68)
        p += 16 * NEC_T; p += 8 * NEC_T
        for (b in bytes) for (i in 0 until 8) {
            p += NEC_T
            p += if ((b shr i) and 1 == 1) 3 * NEC_T else NEC_T
        }
        p += NEC_T
        val used = p.sum()
        p += (NEC_FRAME_US - used).coerceAtLeast(10_000)
        return IrSignal(CARRIER, p.toIntArray())
    }

    fun aeha(bytes: IntArray): IrSignal {
        require(bytes.size >= 3) { "AEHAは3バイト以上（カスタマーコード2 + データ）" }
        val p = ArrayList<Int>(4 + bytes.size * 16)
        p += 8 * AEHA_T; p += 4 * AEHA_T
        for (b in bytes) for (i in 0 until 8) {
            p += AEHA_T
            p += if ((b shr i) and 1 == 1) 3 * AEHA_T else AEHA_T
        }
        p += AEHA_T
        p += AEHA_GAP_US
        return IrSignal(CARRIER, p.toIntArray())
    }

    private fun raw(text: String): IrSignal {
        val parts = text.split(":", limit = 2)
        require(parts.size == 2) { "RAW:周波数:時間列" }
        val freq = parts[0].trim().toInt()
        val pattern = parts[1].split(Regex("""[\s,]+""")).filter { it.isNotEmpty() }
            .map { kotlin.math.abs(it.toInt()) }.toIntArray()
        require(pattern.size >= 2) { "時間列が短すぎる" }
        return IrSignal(freq, if (pattern.size % 2 == 1) pattern + 10_000 else pattern)
    }

    private fun pronto(text: String): IrSignal {
        val w = text.trim().split(Regex("""\s+""")).map { it.toInt(16) }
        require(w.size >= 4 && w[0] == 0) { "学習型(0000)のProntoのみ対応" }
        val freqCode = w[1]
        require(freqCode > 0)
        val freq = (1_000_000.0 / (freqCode * 0.241246)).toInt()
        val usPerCycle = 1_000_000.0 / freq
        val n1 = w[2] * 2
        val n2 = w[3] * 2
        val body = w.drop(4)
        require(body.size >= n1 + n2) { "Prontoの長さが不正" }
        // 1回目のシーケンスがあればそれを、なければリピート部を使う
        val seq = if (n1 > 0) body.subList(0, n1) else body.subList(0, n2)
        val pattern = seq.map { (it * usPerCycle).toInt().coerceAtLeast(1) }.toIntArray()
        return IrSignal(freq, pattern)
    }
}
