package com.shaoye.fakegps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 坐标校验器纯 JVM 单元测试：边界、越界、非数字、空白。
 */
class CoordinateValidatorTest {

    // ---------- 合法输入 ----------

    @Test
    fun `valid coordinates succeed and parse to doubles`() {
        val result = CoordinateValidator.validate("40.043488", "116.280991")
        assertTrue(result is CoordinateValidator.Result.Success)
        val success = result as CoordinateValidator.Result.Success
        assertEquals(40.043488, success.latitude, 0.0)
        assertEquals(116.280991, success.longitude, 0.0)
    }

    @Test
    fun `boundary values are accepted`() {
        // 纬度边界 -90 / 90，经度边界 -180 / 180
        assertTrue(CoordinateValidator.validateLatitude("-90") == null)
        assertTrue(CoordinateValidator.validateLatitude("90") == null)
        assertTrue(CoordinateValidator.validateLongitude("-180") == null)
        assertTrue(CoordinateValidator.validateLongitude("180") == null)
    }

    @Test
    fun `negative decimal coordinates are accepted`() {
        val result = CoordinateValidator.validate("-33.8688", "-151.2093")
        assertTrue(result is CoordinateValidator.Result.Success)
        assertEquals(-33.8688, (result as CoordinateValidator.Result.Success).latitude, 0.0)
    }

    @Test
    fun `surrounding whitespace is trimmed`() {
        assertTrue(CoordinateValidator.validate("  40.0  ", "116.0") is CoordinateValidator.Result.Success)
    }

    // ---------- 越界输入 ----------

    @Test
    fun `latitude out of range fails`() {
        assertFalse(CoordinateValidator.validateLatitude("90.000001") == null)
        assertFalse(CoordinateValidator.validateLatitude("-90.000001") == null)
        val result = CoordinateValidator.validate("120", "116")
        assertTrue(result is CoordinateValidator.Result.Failure)
        assertNotNull((result as CoordinateValidator.Result.Failure).latitudeError)
        assertNull(result.longitudeError)
    }

    @Test
    fun `longitude out of range fails`() {
        assertFalse(CoordinateValidator.validateLongitude("180.000001") == null)
        assertFalse(CoordinateValidator.validateLongitude("-180.5") == null)
        val result = CoordinateValidator.validate("40", "200")
        assertTrue(result is CoordinateValidator.Result.Failure)
        assertNull((result as CoordinateValidator.Result.Failure).latitudeError)
        assertNotNull(result.longitudeError)
    }

    // ---------- 非法输入 ----------

    @Test
    fun `non-numeric input fails without crashing`() {
        val result = CoordinateValidator.validate("abc", "def")
        assertTrue(result is CoordinateValidator.Result.Failure)
        assertNotNull((result as CoordinateValidator.Result.Failure).latitudeError)
        assertNotNull(result.longitudeError)
    }

    @Test
    fun `blank input fails with specific message`() {
        val result = CoordinateValidator.validate("", "  ")
        assertTrue(result is CoordinateValidator.Result.Failure)
        assertEquals("请输入纬度", (result as CoordinateValidator.Result.Failure).latitudeError)
        assertEquals("请输入经度", result.longitudeError)
    }

    @Test
    fun `latitude error message is specific for not-a-number`() {
        assertEquals(
            "纬度必须是数字",
            CoordinateValidator.validateLatitude("1.2.3")
        )
    }

    @Test
    fun `longitude error message is specific for out-of-range`() {
        assertEquals(
            "经度超出范围（-180 ~ 180）",
            CoordinateValidator.validateLongitude("999")
        )
    }
}
