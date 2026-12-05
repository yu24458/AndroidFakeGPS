package com.shaoye.fakegps

/**
 * 目标点位（纯数据类，不含 Android 依赖，可在纯 JVM 单元测试中使用）。
 *
 * 序列化格式："lat|lon|name"，使用 '|' 分隔并限制 name 不含 '|'，保证可逆。
 */
data class TargetPoint(
    val latitude: Double,
    val longitude: Double,
    val name: String,
    /** 详细地址（仅快捷位置展示用，不参与序列化） */
    val address: String = ""
) {
    /** 序列化为偏好存储字符串。 */
    fun toPrefsString(): String = "$latitude|$longitude|$name"

    companion object {
        private const val SEPARATOR = "|"
        private const val FIELD_COUNT = 3

        /**
         * 从偏好存储字符串反序列化；格式非法时返回 null（绝不抛异常）。
         */
        fun fromPrefsString(raw: String?): TargetPoint? {
            if (raw.isNullOrBlank()) return null
            val parts = raw.split(SEPARATOR, limit = FIELD_COUNT)
            if (parts.size != FIELD_COUNT) return null
            val lat = parts[0].toDoubleOrNull() ?: return null
            val lon = parts[1].toDoubleOrNull() ?: return null
            val name = parts[2]
            if (name.isBlank()) return null
            if (!isInLatRange(lat) || !isInLonRange(lon)) return null
            return TargetPoint(lat, lon, name)
        }

        private fun isInLatRange(lat: Double): Boolean = lat in -90.0..90.0
        private fun isInLonRange(lon: Double): Boolean = lon in -180.0..180.0
    }
}
