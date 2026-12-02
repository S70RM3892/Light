package com.s70rm.light

import android.content.Context
import android.content.SharedPreferences

class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("light", Context.MODE_PRIVATE)

    var brandId: String
        get() = sp.getString("brand", Brands.all.first().id)!!
        set(v) = sp.edit().putString("brand", v).apply()

    var channel: Int
        get() = sp.getInt("channel", 1)
        set(v) = sp.edit().putInt("channel", v).apply()

    fun customCode(b: LightButton): String = sp.getString("custom_${b.name}", "")!!
    fun setCustomCode(b: LightButton, v: String) =
        sp.edit().putString("custom_${b.name}", v.trim()).apply()

    // --- 起床（光目覚まし） ---
    var wakeEnabled: Boolean
        get() = sp.getBoolean("wake_enabled", false)
        set(v) = sp.edit().putBoolean("wake_enabled", v).apply()
    var wakeHour: Int
        get() = sp.getInt("wake_hour", 6)
        set(v) = sp.edit().putInt("wake_hour", v).apply()
    var wakeMinute: Int
        get() = sp.getInt("wake_minute", 30)
        set(v) = sp.edit().putInt("wake_minute", v).apply()
    /** 日曜=bit0 … 土曜=bit6 */
    var wakeDays: Int
        get() = sp.getInt("wake_days", 0b1111111)
        set(v) = sp.edit().putInt("wake_days", v).apply()
    /** 何分かけて明るくするか */
    var wakeRampMinutes: Int
        get() = sp.getInt("wake_ramp", 30)
        set(v) = sp.edit().putInt("wake_ramp", v).apply()

    // --- おやすみタイマー ---
    var sleepAtMillis: Long
        get() = sp.getLong("sleep_at", 0L)
        set(v) = sp.edit().putLong("sleep_at", v).apply()
}
