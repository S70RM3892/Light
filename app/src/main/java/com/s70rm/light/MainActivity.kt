package com.s70rm.light

import android.app.Activity
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.widget.ToggleButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var ir: IrController
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private val buttonViews = mutableMapOf<LightButton, Button>()
    private lateinit var status: TextView
    private lateinit var sleepStatus: TextView
    private lateinit var wakeStatus: TextView
    private lateinit var wakeTime: Button
    private lateinit var brandNote: TextView
    private lateinit var lastSend: TextView

    private val rampChoices = intArrayOf(15, 20, 30, 45, 60)

    private val ticker = object : Runnable {
        override fun run() {
            renderSleep()
            main.postDelayed(this, 15_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)
        ir = IrController(this)

        status = findViewById(R.id.status)
        sleepStatus = findViewById(R.id.sleepStatus)
        wakeStatus = findViewById(R.id.wakeStatus)
        wakeTime = findViewById(R.id.wakeTime)
        brandNote = findViewById(R.id.brandNote)
        lastSend = findViewById(R.id.lastSend)
        findViewById<Button>(R.id.scanChannel).setOnClickListener { scanChannels() }

        setupBrand()
        setupRemote()
        setupScenes()
        setupSleep()
        setupWake()

        findViewById<Button>(R.id.openCustom).setOnClickListener {
            startActivity(Intent(this, CustomCodesActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshAll()
        main.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        main.removeCallbacks(ticker)
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdown()
    }

    private fun refreshAll() {
        status.text = buildString {
            append(
                if (ir.hasEmitter) "赤外線送信機: あり（対応周波数 ${ir.carrierInfo()}）"
                else "⚠ このスマホには赤外線送信機がない（送信できない）"
            )
            if (!Scheduler.canExact(this@MainActivity)) append("\n⚠ 正確なアラームが許可されていない（タイマーが数分ずれる可能性）")
        }
        refreshButtons()
        renderSleep()
        renderWake()
    }

    // ---------------- 機種 ----------------

    private fun setupBrand() {
        val spinner = findViewById<Spinner>(R.id.brand)
        val names = Brands.all.map { it.name }
        spinner.adapter = darkAdapter(names)
        spinner.setSelection(Brands.all.indexOfFirst { it.id == prefs.brandId }.coerceAtLeast(0))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                prefs.brandId = Brands.all[pos].id
                refreshButtons()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val group = findViewById<RadioGroup>(R.id.channel)
        group.check(
            when (prefs.channel) { 2 -> R.id.ch2; 3 -> R.id.ch3; else -> R.id.ch1 }
        )
        group.setOnCheckedChangeListener { _, id ->
            prefs.channel = when (id) { R.id.ch2 -> 2; R.id.ch3 -> 3; else -> 1 }
            refreshButtons()
        }
    }

    private fun refreshButtons() {
        val brand = Brands.byId(prefs.brandId)
        val chGroup = findViewById<RadioGroup>(R.id.channel)
        val channels = brand?.channels ?: 1
        for (i in 0 until chGroup.childCount) {
            chGroup.getChildAt(i).visibility = if (i < channels) View.VISIBLE else View.GONE
        }
        if (prefs.channel > channels) {
            prefs.channel = 1
            chGroup.check(R.id.ch1)
        }
        brandNote.text = brand?.note ?: ""
        for ((b, v) in buttonViews) {
            val ok = ir.supports(b)
            v.isEnabled = ok
            v.alpha = if (ok) 1f else 0.35f
        }
    }

    // ---------------- リモコン ----------------

    private fun setupRemote() {
        val map = mapOf(
            LightButton.ON to R.id.btnOn,
            LightButton.OFF to R.id.btnOff,
            LightButton.NIGHT to R.id.btnNight,
            LightButton.BRIGHTER to R.id.btnBright,
            LightButton.DIMMER to R.id.btnDim,
            LightButton.WARMER to R.id.btnWarm,
            LightButton.COOLER to R.id.btnCool,
        )
        for ((b, id) in map) {
            val v = findViewById<Button>(id)
            buttonViews[b] = v
            v.setOnClickListener { send(b.label) { ir.send(b) } }
            if (b == LightButton.BRIGHTER || b == LightButton.DIMMER ||
                b == LightButton.WARMER || b == LightButton.COOLER
            ) {
                // 長押しで端まで一気に
                v.setOnLongClickListener {
                    send(b.label) { ir.send(b, IrController.FULL_SWING) }
                    toast("「${b.label}」を最大まで")
                    true
                }
            }
        }
    }

    private fun setupScenes() {
        val full = IrController.FULL_SWING
        findViewById<Button>(R.id.sceneStudy).setOnClickListener {
            send("勉強シーン") { ir.sendSequence(*ir.fullBrightSteps(), LightButton.COOLER to full) }
        }
        findViewById<Button>(R.id.sceneEvening).setOnClickListener {
            send("就寝前シーン") {
                ir.sendSequence(
                    *ir.fullBrightSteps(),
                    LightButton.WARMER to full,
                    LightButton.DIMMER to full / 2,
                )
            }
        }
    }

    private fun send(label: String, action: () -> String?) {
        io.execute {
            val err = action()
            main.post {
                val t = SimpleDateFormat("HH:mm:ss", Locale.JAPAN).format(Date())
                lastSend.text = if (err == null) "$t 「$label」を送信した（CH${prefs.channel}）" else "$t ⚠ $err"
                if (err != null) toast(err)
            }
        }
    }

    /**
     * 点灯中に押す。CH1→CH2→CH3 の順に4秒おきに「消灯」を送る。
     * 消えた瞬間に表示されているチャンネルが正解。
     */
    private fun scanChannels() {
        val brand = Brands.byId(prefs.brandId)
        if (brand == null || brand.code(LightButton.OFF, 1) == null) {
            toast("この機種はプリセットの消灯コードがないので探索できない")
            return
        }
        val chGroup = findViewById<RadioGroup>(R.id.channel)
        toast("照明を点けた状態で、スマホ上端を照明に向けたまま待て")
        io.execute {
            Thread.sleep(2500)
            for (ch in 1..brand.channels) {
                val err = ir.sendPreset(LightButton.OFF, ch)
                main.post {
                    lastSend.text = if (err == null) "探索中: CH$ch に消灯を送信 → 消えたら CH$ch が正解" else "⚠ $err"
                    if (err == null) toast("CH$ch に消灯を送信") else toast(err)
                }
                if (err != null) return@execute
                Thread.sleep(4000)
            }
            main.post {
                lastSend.text = "探索終了。消えたときのチャンネルを上で選べ。どれでも消えなければ距離・向き・送信機を疑え"
                chGroup.requestFocus()
            }
        }
    }

    // ---------------- おやすみタイマー ----------------

    private fun setupSleep() {
        mapOf(R.id.sleep15 to 15, R.id.sleep30 to 30, R.id.sleep60 to 60).forEach { (id, min) ->
            findViewById<Button>(id).setOnClickListener {
                Scheduler.startSleepTimer(this, min)
                renderSleep()
            }
        }
        findViewById<Button>(R.id.sleepCancel).setOnClickListener {
            Scheduler.cancelSleepTimer(this)
            renderSleep()
        }
    }

    private fun renderSleep() {
        val at = prefs.sleepAtMillis
        val remain = at - System.currentTimeMillis()
        sleepStatus.text = if (at == 0L || remain <= 0) {
            "タイマーなし"
        } else {
            val m = (remain + 59_999) / 60_000
            "${fmtTime(at)} に消灯（あと約${m}分）"
        }
    }

    // ---------------- 光目覚まし ----------------

    private fun setupWake() {
        val sw = findViewById<Switch>(R.id.wakeSwitch)
        sw.isChecked = prefs.wakeEnabled
        sw.setOnCheckedChangeListener { _, checked ->
            if (checked && !Scheduler.canExact(this)) askExactAlarm()
            prefs.wakeEnabled = checked
            Scheduler.rescheduleWake(this)
            renderWake()
        }

        wakeTime.setOnClickListener {
            TimePickerDialog(this, { _, h, m ->
                prefs.wakeHour = h
                prefs.wakeMinute = m
                Scheduler.rescheduleWake(this)
                renderWake()
            }, prefs.wakeHour, prefs.wakeMinute, true).show()
        }

        val ramp = findViewById<Spinner>(R.id.wakeRamp)
        ramp.adapter = darkAdapter(rampChoices.map { "${it}分前から" })
        ramp.setSelection(rampChoices.indexOf(prefs.wakeRampMinutes).coerceAtLeast(0))
        ramp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (prefs.wakeRampMinutes != rampChoices[pos]) {
                    prefs.wakeRampMinutes = rampChoices[pos]
                    Scheduler.rescheduleWake(this@MainActivity)
                    renderWake()
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val days = findViewById<LinearLayout>(R.id.wakeDays)
        val labels = arrayOf("日", "月", "火", "水", "木", "金", "土")
        labels.forEachIndexed { i, label ->
            val t = ToggleButton(this).apply {
                textOn = label
                textOff = label
                isChecked = prefs.wakeDays and (1 shl i) != 0
                textSize = 13f
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnCheckedChangeListener { _, on ->
                    prefs.wakeDays = if (on) prefs.wakeDays or (1 shl i) else prefs.wakeDays and (1 shl i).inv()
                    Scheduler.rescheduleWake(this@MainActivity)
                    renderWake()
                }
            }
            days.addView(t)
        }
    }

    private fun renderWake() {
        wakeTime.text = String.format(Locale.JAPAN, "%02d:%02d", prefs.wakeHour, prefs.wakeMinute)
        wakeStatus.text = if (!prefs.wakeEnabled) {
            "オフ"
        } else {
            val next = Scheduler.nextWakeMillis(prefs)
            if (next == null) "曜日が1つも選ばれていない"
            else "次回: ${SimpleDateFormat("M/d(E) HH:mm", Locale.JAPAN).format(Date(next))}" +
                "（${prefs.wakeRampMinutes}分前から点灯開始）"
        }
    }

    private fun askExactAlarm() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            toast("正確なアラームを許可して")
            startActivity(
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))
            )
        }
    }

    // ---------------- util ----------------

    private fun darkAdapter(items: List<String>) =
        object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    setTextColor(Color.WHITE); textSize = 16f
                }
            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getDropDownView(position, convertView, parent) as TextView).apply {
                    setTextColor(Color.WHITE); setPadding(32, 28, 32, 28)
                }
        }.also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

    private fun fmtTime(ms: Long) = SimpleDateFormat("HH:mm", Locale.JAPAN).format(Date(ms))

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
