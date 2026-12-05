package com.shaoye.fakegps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Prefs 目标序列化往返（TargetPoint.toPrefsString / fromPrefsString）纯 JVM 单元测试。
 * Prefs 本体只做 SharedPreferences 读写（依赖 Context），序列化逻辑抽在 TargetPoint 中保证可测。
 */
class TargetPointSerializationTest {

    @Test
    fun `roundtrip preserves all fields`() {
        val original = TargetPoint(40.043488, 116.280991, "浪潮大厦")
        val restored = TargetPoint.fromPrefsString(original.toPrefsString())
        assertEquals(original, restored)
    }

    @Test
    fun `roundtrip preserves negative coordinates`() {
        val original = TargetPoint(-33.868820, -151.209290, "悉尼歌剧院")
        assertEquals(original, TargetPoint.fromPrefsString(original.toPrefsString()))
    }

    @Test
    fun `roundtrip preserves default preset`() {
        val original = PresetLocations.DEFAULT
        // address 仅用于列表展示、不参与序列化（见 TargetPoint 注释），故比对时置空
        assertEquals(original.copy(address = ""), TargetPoint.fromPrefsString(original.toPrefsString()))
    }

    @Test
    fun `format is lat_pipe_lon_pipe_name`() {
        val text = TargetPoint(1.5, 2.5, "测试点").toPrefsString()
        assertEquals("1.5|2.5|测试点", text)
    }

    @Test
    fun `null or blank input returns null`() {
        assertNull(TargetPoint.fromPrefsString(null))
        assertNull(TargetPoint.fromPrefsString(""))
        assertNull(TargetPoint.fromPrefsString("   "))
    }

    @Test
    fun `malformed input returns null without crashing`() {
        // 缺字段
        assertNull(TargetPoint.fromPrefsString("40.043488|116.280991"))
        // 字段过多（name 含 '|' 会被 limit=3 切分后归入 name，仍可解析）
        // 纬度非数字
        assertNull(TargetPoint.fromPrefsString("abc|116.280991|浪潮大厦"))
        // 经度非数字
        assertNull(TargetPoint.fromPrefsString("40.043488|abc|浪潮大厦"))
        // 坐标越界
        assertNull(TargetPoint.fromPrefsString("120|116.280991|浪潮大厦"))
        assertNull(TargetPoint.fromPrefsString("40.043488|200|浪潮大厦"))
        // 名称为空
        assertNull(TargetPoint.fromPrefsString("40.043488|116.280991|"))
    }

    @Test
    fun `name containing pipe is preserved by limited split`() {
        val raw = "40.043488|116.280991|含|分隔符的点"
        val restored = TargetPoint.fromPrefsString(raw)
        assertTrue(restored != null)
        assertEquals("含|分隔符的点", restored!!.name)
    }
}
