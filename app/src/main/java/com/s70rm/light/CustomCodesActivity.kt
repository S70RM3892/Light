package com.s70rm.light

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * プリセットにない機種用。ボタンごとにコードを書くとプリセットより優先される。
 * IRDB / Flipper-IRDB / 学習リモコンの Pronto Hex などを貼り付けて使う。
 */
class CustomCodesActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        val ir = IrController(this)
        val dp = resources.displayMetrics.density

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt())
        }
        root.addView(TextView(this).apply {
            setTextColor(Color.LTGRAY)
            textSize = 13f
            text = """
                空欄 = 選択中の機種のプリセットを使う。書いたボタンはこちらが優先。
                書式:
                  NEC:アドレス コマンド          例) NEC:6D 07
                  NEC:アドレス下位 上位 コマンド   例) NEC:41 B6 09
                  AEHA:バイト列(送信順)          例) AEHA:2C 52 09 2C 25
                  Pronto Hex(0000 006D ...)
                  RAW:38000:9000,4500,560,...
                末尾に x2 と書くと2回送る。
            """.trimIndent()
        })

        for (b in LightButton.values()) {
            root.addView(TextView(this).apply {
                text = b.label
                setTextColor(Color.parseColor("#FFB74D"))
                textSize = 15f
                setPadding(0, (14 * dp).toInt(), 0, (4 * dp).toInt())
            })
            val preset = Brands.byId(prefs.brandId)?.code(b, prefs.channel)
            val edit = EditText(this).apply {
                setText(prefs.customCode(b))
                hint = preset ?: "（プリセットなし）"
                setHintTextColor(Color.GRAY)
                setTextColor(Color.WHITE)
                textSize = 14f
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            root.addView(edit)
            val row = LinearLayout(this)
            val save = Button(this).apply {
                text = "保存"
                setOnClickListener {
                    val v = edit.text.toString().trim()
                    if (v.isNotEmpty() && !IrCodec.isValid(v)) {
                        val msg = runCatching { IrCodec.parse(v) }.exceptionOrNull()?.message
                        toast("書式エラー: $msg")
                    } else {
                        prefs.setCustomCode(b, v)
                        toast(if (v.isEmpty()) "プリセットに戻した" else "保存した")
                    }
                }
            }
            val test = Button(this).apply {
                text = "送信テスト"
                setOnClickListener {
                    val v = edit.text.toString().trim()
                    if (v.isNotEmpty()) prefs.setCustomCode(b, v)
                    io.execute {
                        val err = ir.send(b)
                        runOnUiThread { toast(err ?: "送信した") }
                    }
                }
            }
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            row.addView(save, lp)
            row.addView(test, LinearLayout.LayoutParams(lp))
            root.addView(row)
        }

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdown()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
