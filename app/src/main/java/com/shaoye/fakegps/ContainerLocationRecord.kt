package com.shaoye.fakegps

/**
 * 容器内单个应用的虚拟位置配置（纯数据类，无 Android 依赖，可在单元测试中使用）。
 *
 * 序列化格式："pkg|enabled|lat|lon|name"，使用 '|' 分隔并限制 name 不含未转义的 '|'，
 * 解析采用 limit=5 的受限切分，保证 name 中出现 '|' 时仍可逆。
 * 该序列化用于 SharedPreferences 的 UI 展示缓存；引擎侧（BLocationManagerService）
 * 的按 App 配置是唯一事实来源，缓存只用于无需 IPC 的快速渲染。
 */
data class ContainerLocationRecord(
    /** 容器内应用包名 */
    val packageName: String,
    /** 是否启用虚拟定位（引擎 pattern 为 OWN_MODE 视为启用） */
    val enabled: Boolean,
    val latitude: Double,
    val longitude: Double,
    /** 位置名称（快捷位置名/自定义坐标），用于 UI 摘要展示 */
    val name: String
) {

    /** 序列化为偏好存储字符串。 */
    fun toPrefsString(): String =
        "$packageName|$enabled|$latitude|$longitude|$name"

    /**
     * UI 摘要文案：启用时显示「名称 · 坐标」，未启用显示「未设置」。
     */
    fun toSummary(): String {
        return if (enabled) {
            "$name · $latitude, $longitude"
        } else {
            SUMMARY_NOT_SET
        }
    }

    companion object {
        private const val SEPARATOR = "|"
        private const val FIELD_COUNT = 5

        const val SUMMARY_NOT_SET = "未设置（使用真实定位）"

        /**
         * 从偏好存储字符串反序列化；格式非法时返回 null（绝不抛异常）。
         */
        fun fromPrefsString(raw: String?): ContainerLocationRecord? {
            if (raw.isNullOrBlank()) return null
            val parts = raw.split(SEPARATOR, limit = FIELD_COUNT)
            if (parts.size != FIELD_COUNT) return null
            val pkg = parts[0]
            if (pkg.isBlank()) return null
            val enabled = when (parts[1]) {
                "true" -> true
                "false" -> false
                else -> return null
            }
            val lat = parts[2].toDoubleOrNull() ?: return null
            val lon = parts[3].toDoubleOrNull() ?: return null
            if (lat < -90.0 || lat > 90.0) return null
            if (lon < -180.0 || lon > 180.0) return null
            val name = parts[4]
            if (name.isBlank()) return null
            return ContainerLocationRecord(pkg, enabled, lat, lon, name)
        }
    }
}
