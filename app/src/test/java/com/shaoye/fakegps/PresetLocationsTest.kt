package com.shaoye.fakegps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 快捷位置数据完整性纯 JVM 单元测试。
 * 关键断言：浪潮大厦坐标精确等于 40.043488 / 116.280991。
 */
class PresetLocationsTest {

    @Test
    fun `list contains at least six presets`() {
        assertTrue("快捷位置至少 6 项，实际 ${PresetLocations.ALL.size}", PresetLocations.ALL.size >= 6)
    }

    @Test
    fun `first preset is Langchao Tower with exact coordinates`() {
        val first = PresetLocations.ALL.first()
        assertEquals("浪潮大厦", first.name)
        assertEquals("北京市海淀区西北旺东路10号院东区20号", first.address)
        assertEquals(40.043488, first.latitude, 0.0)
        assertEquals(116.280991, first.longitude, 0.0)
    }

    @Test
    fun `all presets have valid coordinates and names`() {
        PresetLocations.ALL.forEach { preset ->
            assertTrue("纬度越界: ${preset.name}", preset.latitude in -90.0..90.0)
            assertTrue("经度越界: ${preset.name}", preset.longitude in -180.0..180.0)
            assertTrue("名称为空: ${preset.name}", preset.name.isNotBlank())
            assertTrue("地址为空: ${preset.name}", preset.address.isNotBlank())
            assertTrue("名称不得包含序列化分隔符'|': ${preset.name}", !preset.name.contains('|'))
        }
    }

    @Test
    fun `all presets are unique by coordinates`() {
        val distinct = PresetLocations.ALL.distinctBy { it.latitude to it.longitude }
        assertEquals(PresetLocations.ALL.size, distinct.size)
    }

    @Test
    fun `default target is the first preset`() {
        assertEquals(PresetLocations.ALL.first(), PresetLocations.DEFAULT)
    }
}
