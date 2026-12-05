package com.shaoye.fakegps

/**
 * 经纬度校验器（纯函数，无 Android 依赖，可在纯 JVM 单元测试中运行）。
 *
 * 错误文案为中文常量，UI 层直接设置到对应的 TextInputLayout 上。
 */
object CoordinateValidator {

    /** 校验结果。 */
    sealed class Result {
        /** 校验通过，携带解析后的坐标。 */
        data class Success(val latitude: Double, val longitude: Double) : Result()

        /** 校验失败，纬度/经度各自的错误文案（为 null 表示该项无错误）。 */
        data class Failure(val latitudeError: String?, val longitudeError: String?) : Result()
    }

    // 错误文案与 res/values/strings.xml 中的内联报错保持一致语义
    private const val LAT_BLANK = "请输入纬度"
    private const val LAT_NOT_NUMBER = "纬度必须是数字"
    private const val LAT_OUT_OF_RANGE = "纬度超出范围（-90 ~ 90）"
    private const val LON_BLANK = "请输入经度"
    private const val LON_NOT_NUMBER = "经度必须是数字"
    private const val LON_OUT_OF_RANGE = "经度超出范围（-180 ~ 180）"

    /**
     * 校验纬度/经度输入文本。
     *
     * @param latitudeText 纬度原始文本（可为空串）
     * @param longitudeText 经度原始文本（可为空串）
     * @return [Result.Success] 或 [Result.Failure]（同时报告两轴错误，不崩溃）
     */
    fun validate(latitudeText: String, longitudeText: String): Result {
        val latError = validateLatitude(latitudeText)
        val lonError = validateLongitude(longitudeText)
        return if (latError == null && lonError == null) {
            Result.Success(latitudeText.trim().toDouble(), longitudeText.trim().toDouble())
        } else {
            Result.Failure(latError, lonError)
        }
    }

    /** 校验单个纬度文本，合法返回 null，否则返回错误文案。 */
    fun validateLatitude(raw: String): String? {
        if (raw.isBlank()) return LAT_BLANK
        val value = raw.trim().toDoubleOrNull() ?: return LAT_NOT_NUMBER
        return if (value in -90.0..90.0) null else LAT_OUT_OF_RANGE
    }

    /** 校验单个经度文本，合法返回 null，否则返回错误文案。 */
    fun validateLongitude(raw: String): String? {
        if (raw.isBlank()) return LON_BLANK
        val value = raw.trim().toDoubleOrNull() ?: return LON_NOT_NUMBER
        return if (value in -180.0..180.0) null else LON_OUT_OF_RANGE
    }
}
