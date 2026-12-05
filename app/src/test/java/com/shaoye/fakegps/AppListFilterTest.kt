package com.shaoye.fakegps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AppListFilter（可添加到容器的应用列表过滤）纯 JVM 单元测试。
 */
class AppListFilterTest {

    private fun entry(pkg: String, label: String = pkg, system: Boolean = false) =
        AppListFilter.AppEntry(pkg, label, system)

    @Test
    fun `excludes system apps`() {
        val result = AppListFilter.filterInstallable(
            listOf(entry("com.user.a"), entry("com.android.systemui", system = true)),
            selfPackage = "com.shaoye.fakegps",
            excludePackages = emptySet()
        )
        assertEquals(listOf("com.user.a"), result.map { it.packageName })
    }

    @Test
    fun `excludes self package`() {
        val result = AppListFilter.filterInstallable(
            listOf(entry("com.shaoye.fakegps"), entry("com.user.a")),
            selfPackage = "com.shaoye.fakegps",
            excludePackages = emptySet()
        )
        assertEquals(listOf("com.user.a"), result.map { it.packageName })
    }

    @Test
    fun `excludes packages already installed in container`() {
        val result = AppListFilter.filterInstallable(
            listOf(entry("com.user.a"), entry("com.user.b")),
            selfPackage = "com.shaoye.fakegps",
            excludePackages = setOf("com.user.a")
        )
        assertEquals(listOf("com.user.b"), result.map { it.packageName })
    }

    @Test
    fun `deduplicates by package name keeping first`() {
        val result = AppListFilter.filterInstallable(
            listOf(entry("com.user.a", "第一次"), entry("com.user.a", "第二次"), entry("com.user.b")),
            selfPackage = "com.shaoye.fakegps",
            excludePackages = emptySet()
        )
        assertEquals(2, result.size)
        assertEquals("第一次", result.first { it.packageName == "com.user.a" }.label)
    }

    @Test
    fun `sorts by label case-insensitive then package name`() {
        val result = AppListFilter.filterInstallable(
            listOf(
                entry("com.z", "banana"),
                entry("com.a", "Apple"),
                entry("com.m", "apple"),
                entry("com.b", "中文")
            ),
            selfPackage = "com.shaoye.fakegps",
            excludePackages = emptySet()
        )
        assertEquals(
            listOf("com.a", "com.m", "com.z", "com.b"),
            result.map { it.packageName }
        )
    }

    @Test
    fun `empty input returns empty list`() {
        val result = AppListFilter.filterInstallable(
            emptyList(),
            selfPackage = "com.shaoye.fakegps",
            excludePackages = setOf("anything")
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun `all excluded returns empty list`() {
        val result = AppListFilter.filterInstallable(
            listOf(entry("com.user.a")),
            selfPackage = "com.shaoye.fakegps",
            excludePackages = setOf("com.user.a")
        )
        assertTrue(result.isEmpty())
    }
}
