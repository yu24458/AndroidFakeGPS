package com.shaoye.fakegps

import android.content.Context

/**
 * 虚拟空间的 SharedPreferences 封装。
 *
 * 存储内容：
 * - 容器内每个 App 的虚拟位置 UI 缓存（键 "vs_loc_<pkg>"，值为 [ContainerLocationRecord] 序列化）。
 *   注意：引擎侧配置（BLocationManager）是唯一事实来源，本缓存仅用于列表页快速渲染。
 *
 * 序列化逻辑在 [ContainerLocationRecord] 中（纯 JVM 可测），本类只负责存储访问。
 */
object VirtualSpacePrefs {

    private const val PREFS_FILE = "virtual_space_prefs"
    private const val KEY_PREFIX = "vs_loc_"

    /** 保存容器内应用的位置配置缓存（覆盖写）。 */
    fun saveLocation(context: Context, record: ContainerLocationRecord) {
        context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PREFIX + record.packageName, record.toPrefsString())
            .apply()
    }

    /** 读取容器内应用的位置配置缓存；无记录或数据损坏时返回 null。 */
    fun getLocation(context: Context, packageName: String): ContainerLocationRecord? {
        val raw = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .getString(KEY_PREFIX + packageName, null) ?: return null
        return ContainerLocationRecord.fromPrefsString(raw)
    }

    /** 清除容器内应用的位置配置缓存（恢复真实定位时调用）。 */
    fun clearLocation(context: Context, packageName: String) {
        context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_PREFIX + packageName)
            .apply()
    }
}
