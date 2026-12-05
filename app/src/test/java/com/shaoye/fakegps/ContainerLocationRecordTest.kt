package com.shaoye.fakegps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 容器内应用位置配置（ContainerLocationRecord）序列化往返的纯 JVM 单元测试。
 * VirtualSpacePrefs 本体只做 SharedPreferences 读写（依赖 Context），
 * 序列化逻辑抽在 ContainerLocationRecord 中保证可测。
 */
class ContainerLocationRecordTest {

    @Test
    fun `roundtrip preserves all fields`() {
        val original = ContainerLocationRecord(
            "com.example.app", true, 40.043488, 116.280991, "浪潮大厦"
        )
        val restored = ContainerLocationRecord.fromPrefsString(original.toPrefsString())
        assertEquals(original, restored)
    }

    @Test
    fun `roundtrip preserves disabled record`() {
        val original = ContainerLocationRecord(
            "com.example.app", false, -33.868820, -151.209290, "悉尼歌剧院"
        )
        assertEquals(original, ContainerLocationRecord.fromPrefsString(original.toPrefsString()))
    }

    @Test
    fun `format is pkg_pipe_enabled_pipe_lat_pipe_lon_pipe_name`() {
        val text = ContainerLocationRecord(
            "com.example.app", true, 1.5, 2.5, "测试点"
        ).toPrefsString()
        assertEquals("com.example.app|true|1.5|2.5|测试点", text)
    }

    @Test
    fun `null or blank input returns null`() {
        assertNull(ContainerLocationRecord.fromPrefsString(null))
        assertNull(ContainerLocationRecord.fromPrefsString(""))
        assertNull(ContainerLocationRecord.fromPrefsString("   "))
    }

    @Test
    fun `malformed input returns null without crashing`() {
        // 缺字段
        assertNull(ContainerLocationRecord.fromPrefsString("com.example.app|true|40.0"))
        // 包名为空
        assertNull(ContainerLocationRecord.fromPrefsString("|true|40.0|116.0|浪潮大厦"))
        // enabled 非法
        assertNull(ContainerLocationRecord.fromPrefsString("com.example.app|yes|40.0|116.0|浪潮大厦"))
        // 纬度非数字
        assertNull(ContainerLocationRecord.fromPrefsString("com.example.app|true|abc|116.0|浪潮大厦"))
        // 经度非数字
        assertNull(ContainerLocationRecord.fromPrefsString("com.example.app|true|40.0|abc|浪潮大厦"))
        // 纬度越界
        assertNull(ContainerLocationRecord.fromPrefsString("com.example.app|true|95.0|116.0|浪潮大厦"))
        // 经度越界
        assertNull(ContainerLocationRecord.fromPrefsString("com.example.app|true|40.0|200.0|浪潮大厦"))
        // 位置名称为空
        assertNull(ContainerLocationRecord.fromPrefsString("com.example.app|true|40.0|116.0|"))
    }

    @Test
    fun `name containing pipe is preserved by limited split`() {
        val raw = "com.example.app|true|40.043488|116.280991|含|分隔符的点"
        val restored = ContainerLocationRecord.fromPrefsString(raw)
        assertEquals("含|分隔符的点", restored?.name)
    }

    @Test
    fun `summary shows coordinates when enabled`() {
        val record = ContainerLocationRecord(
            "com.example.app", true, 40.043488, 116.280991, "浪潮大厦"
        )
        assertEquals("浪潮大厦 · 40.043488, 116.280991", record.toSummary())
    }

    @Test
    fun `summary shows not set when disabled`() {
        val record = ContainerLocationRecord(
            "com.example.app", false, 40.043488, 116.280991, "浪潮大厦"
        )
        assertEquals(ContainerLocationRecord.SUMMARY_NOT_SET, record.toSummary())
    }
}
