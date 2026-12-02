package com.s70rm.light

import com.s70rm.light.LightButton.BRIGHTER
import com.s70rm.light.LightButton.COOLER
import com.s70rm.light.LightButton.DIMMER
import com.s70rm.light.LightButton.NIGHT
import com.s70rm.light.LightButton.OFF
import com.s70rm.light.LightButton.ON
import com.s70rm.light.LightButton.WARMER

class Brand(
    val id: String,
    val name: String,
    val channels: Int,
    val note: String,
    /** 「全灯」に当たるボタンが入/切のトグルか（トグルなら点灯中に送ると消える） */
    val onIsToggle: Boolean = false,
    private val table: (LightButton, Int) -> String?,
) {
    fun code(b: LightButton, ch: Int): String? = table(b, ch)
}

/**
 * プリセット。各コードは公開されている実機キャプチャ／測定記事から取ったもの。
 * バイトは送信順（各バイト LSB ファースト）。出典は各ブランドのコメント参照。
 */
object Brands {

    // ---- パナソニック (AEHA, カスタマーコード 0x2C52) ----
    // 出典:
    //  - Flipper-IRDB Panasonic_HK9494_LED.ir（生波形を自前デコードして一致を確認。1押しで2フレーム, 間隔約75ms）
    //    https://github.com/Lucaslhm/Flipper-IRDB/blob/main/LED_Lighting/Panasonic/Panasonic_HK9494_LED.ir
    //  - mamezou-tech HK9493 CH1〜3 測定表
    //    https://github.com/mamezou-tech/mamezou-tech-site/blob/main/src/posts/blogs/2025/0328_ir-remote-control-with-attiny13a_epi2.md
    //  - MoonlightPink/Arduino-IrDA-control-datas Panasonic_CeilLight.h（調色コード）
    // コマンド = 0x20 + 8×ch + キー（2:明 3:暗 4:全灯 6:常夜灯 7:消灯）, 最終バイト = 3バイト目 XOR 4バイト目
    private fun panasonic(b: LightButton, ch: Int): String? {
        val key = when (b) {
            ON -> 4; OFF -> 7; NIGHT -> 6; BRIGHTER -> 2; DIMMER -> 3
            WARMER, COOLER -> {
                // 暖かい色: 91/95/99, 白い色: 90/94/98（チャンネルごとに +4）
                val cmd = (if (b == WARMER) 0x91 else 0x90) + 4 * (ch - 1)
                return aeha5(0x39, cmd)
            }
        }
        return aeha5(0x09, 0x20 + 8 * ch + key)
    }

    private fun aeha5(sys: Int, cmd: Int) =
        "AEHA:2C 52 %02X %02X %02X x2".format(sys, cmd, sys xor cmd)

    // ---- NEC / ホタルクス (NEC, カスタマーコード 82 6D, RE0201系) ----
    // 出典: SmartIR codes/light/1020.json(CH1), 1021.json(CH2) の生波形を自前デコード
    //   https://github.com/smartHomeHub/SmartIR/blob/master/codes/light/1020.json
    // CH2 は CH1 のコマンドの最上位ビットを0にしたもの。
    // 調色(A8/A7)は単一ブログ由来で未検証。
    private fun nec(b: LightButton, ch: Int): String? {
        val cmd1 = when (b) {
            ON -> 0xBD; OFF -> 0xBE; NIGHT -> 0xBC; BRIGHTER -> 0xBA; DIMMER -> 0xBB
            WARMER -> if (ch == 1) 0xA8 else return null
            COOLER -> if (ch == 1) 0xA7 else return null
        }
        val cmd = if (ch == 2) cmd1 and 0x7F else cmd1
        return "NEC:82 6D %02X".format(cmd)
    }

    // ---- タキズミ (NEC, カスタマーコード 84 52) ----
    // 出典: SmartIR codes/light/1060.json の生波形を自前デコード（1押しで2〜3フレーム）
    //   https://github.com/smartHomeHub/SmartIR/blob/master/codes/light/1060.json
    private fun takizumi(b: LightButton, @Suppress("UNUSED_PARAMETER") ch: Int): String {
        val cmd = when (b) {
            ON -> 0x32 // 入/切（トグル）
            OFF -> 0x7C
            NIGHT -> 0x58
            BRIGHTER -> 0x50
            DIMMER -> 0x74
            COOLER -> 0x44
            WARMER -> 0x60
        }
        return "NEC:84 52 %02X x2".format(cmd)
    }

    val all: List<Brand> = listOf(
        Brand(
            "panasonic", "パナソニック（HK9xxx系リモコン）", 3,
            "実機キャプチャで検証済みのコード。照明本体側のチャンネル設定と合わせること。",
            table = ::panasonic,
        ),
        Brand(
            "nec", "NEC / ホタルクス（RE0201系）", 2,
            "点灯・消灯・明暗・常夜灯は実機キャプチャで検証済み。調色はCH1のみ・未検証。",
            table = ::nec,
        ),
        Brand(
            "iris", "アイリスオーヤマ（LEDHCL-R2系）", 1,
            "独自フォーマット。LEDHCL-R2の実機波形をそのまま再生する。CL/CEAシリーズ等は形式が違う可能性が高い。",
            table = { b, _ -> IrisRaw.codes[b] },
        ),
        Brand(
            "takizumi", "タキズミ", 1,
            "実機キャプチャで検証済み。全灯ボタンは入/切トグル。",
            onIsToggle = true,
            table = ::takizumi,
        ),
        Brand(
            "toshiba", "東芝（NLER001-LC・点灯/消灯のみ）", 1,
            "未検証。出典が1件しかなく、点灯・消灯以外は見つかっていない。足りないボタンは手動設定で。",
            table = { b, _ ->
                when (b) {
                    ON -> "NEC:E7 0C A2"
                    OFF -> "NEC:E7 0C 8B"
                    else -> null
                }
            },
        ),
        Brand(
            "hitachi", "日立（LEC-AH系・消灯/保安灯のみ）", 1,
            "未検証。消灯と保安灯（常夜灯）のみ。足りないボタンは手動設定で。",
            table = { b, _ ->
                when (b) {
                    OFF -> "AEHA:01 10 30 50 AF 00 FF 03 FC C2 3D"
                    NIGHT -> "AEHA:01 10 30 50 AF 00 FF 09 F6 C2 3D"
                    else -> null
                }
            },
        ),
        Brand(
            "custom", "その他（手動設定）", 1,
            "下の「リモコンコードを手動設定する」で各ボタンのコードを入力する。",
            table = { _, _ -> null },
        ),
    )

    fun byId(id: String): Brand? = all.firstOrNull { it.id == id }
}
