package com.s70rm.light

import android.content.Context
import android.hardware.ConsumerIrManager

/** 選択中のメーカー/チャンネル/カスタム設定に従って赤外線を送る。 */
class IrController(context: Context) {
    private val ctx = context.applicationContext
    private val ir = ctx.getSystemService(Context.CONSUMER_IR_SERVICE) as ConsumerIrManager?
    private val prefs = Prefs(ctx)

    val hasEmitter: Boolean get() = ir?.hasIrEmitter() == true

    /** 端末が対応している搬送波周波数（診断用） */
    fun carrierInfo(): String = runCatching {
        ir?.carrierFrequencies?.joinToString(", ") { "${it.minFrequency / 1000}〜${it.maxFrequency / 1000}kHz" }
    }.getOrNull()?.ifEmpty { null } ?: "不明"

    /** プリセットの指定チャンネルのコードを直接送る（チャンネル探索用。手動設定は無視） */
    fun sendPreset(b: LightButton, ch: Int): String? {
        val spec = Brands.byId(prefs.brandId)?.code(b, ch) ?: return "この機種のCH$ch「${b.label}」はない"
        return transmit(spec, b.label)
    }

    /** 今の設定でそのボタンに割り当たっているコード（なければ null） */
    fun codeFor(b: LightButton): String? {
        val custom = prefs.customCode(b)
        if (custom.isNotEmpty()) return custom
        return Brands.byId(prefs.brandId)?.code(b, prefs.channel)
    }

    fun supports(b: LightButton): Boolean = codeFor(b) != null

    /** 全灯ボタンが入/切トグルの機種か（手動でONを上書きしていれば通常ボタン扱い） */
    val onIsToggle: Boolean
        get() = prefs.customCode(LightButton.ON).isEmpty() && Brands.byId(prefs.brandId)?.onIsToggle == true

    /** 点灯中に「最大の明るさ」にする（トグル機種ではONを送らず明るく×最大） */
    fun fullBrightSteps(): Array<Pair<LightButton, Int>> =
        if (onIsToggle) arrayOf(LightButton.BRIGHTER to FULL_SWING) else arrayOf(LightButton.ON to 1)

    /**
     * 送信（ブロッキング。UIスレッドからは呼ばない）。
     * @return エラーメッセージ。成功なら null
     */
    fun send(b: LightButton, times: Int = 1): String? {
        val manager = ir ?: return "このスマホには赤外線送信機がない"
        if (!manager.hasIrEmitter()) return "このスマホには赤外線送信機がない"
        val spec = codeFor(b) ?: return "「${b.label}」のコードが未設定"
        return transmit(spec, b.label, times)
    }

    private fun transmit(spec: String, label: String, times: Int = 1): String? {
        val manager = ir ?: return "このスマホには赤外線送信機がない"
        val signal = try {
            IrCodec.parse(spec)
        } catch (e: Exception) {
            return "コードが読めない（$label）: ${e.message}"
        }
        return try {
            repeat(times) { i ->
                manager.transmit(signal.carrierHz, signal.pattern)
                if (i < times - 1) Thread.sleep(GAP_MS)
            }
            null
        } catch (e: Exception) {
            "送信失敗: ${e.message}"
        }
    }

    /** 複数ボタンを順に送る。未対応ボタンは飛ばす。 */
    fun sendSequence(vararg steps: Pair<LightButton, Int>): String? {
        var err: String? = null
        for ((b, n) in steps) {
            if (!supports(b)) continue
            send(b, n)?.let { err = it }
            Thread.sleep(GAP_MS)
        }
        return err
    }

    companion object {
        /** 連続送信の間隔。短すぎると照明側が取りこぼす */
        const val GAP_MS = 300L
        /** 一般的なシーリングの明るさ・色の段数（端まで確実に振り切るための回数） */
        const val FULL_SWING = 10
    }
}
