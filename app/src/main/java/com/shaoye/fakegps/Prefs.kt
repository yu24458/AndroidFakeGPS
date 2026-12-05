package com.shaoye.fakegps

import android.content.Context

/**
 * SharedPreferences 封装：保存/读取上次目标（lat|lon|name）。
 *
 * 序列化逻辑在 [TargetPoint] 中（纯 JVM 可测），本类只负责存储访问。
 */
object Prefs {

    private const val PREFS_FILE = "fake_gps_prefs"
    private const val KEY_LAST_TARGET = "last_target"

    /** 保存上次目标点位（覆盖写）。 */
    fun saveTarget(context: Context, target: TargetPoint) {
        context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_TARGET, target.toPrefsString())
            .apply()
    }

    /** 读取上次目标点位；无记录或数据损坏时返回 null。 */
    fun getTarget(context: Context): TargetPoint? {
        val raw = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .getString(KEY_LAST_TARGET, null) ?: return null
        return TargetPoint.fromPrefsString(raw)
    }

    /** 清除保存的目标（停止模拟时调用，避免冷启动误报）。 */
    fun clearTarget(context: Context) {
        context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_LAST_TARGET)
            .apply()
    }
}
