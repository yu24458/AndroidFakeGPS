package com.shaoye.fakegps

import java.util.Locale

/**
 * 手机已安装应用列表的过滤逻辑（纯 JVM，无 Android 依赖，可在单元测试中运行）。
 *
 * 「添加应用到容器」列表的规则：
 * - 排除系统应用（isSystem = true）；
 * - 排除宿主自身（selfPackage）——不能把宿主装进自己的容器；
 * - 排除已在容器内的应用（excludePackages）——重复添加去重；
 * - 按包名去重（同一包名只保留一条，保留首个，即系统 PackageManager 的最新记录）；
 * - 按显示名排序（无大小写区分；名称相同再按包名排序，保证列表稳定）。
 */
object AppListFilter {

    /** 应用条目（纯数据，替代 android.content.pm.ApplicationInfo 以保持纯 JVM 可测）。 */
    data class AppEntry(
        val packageName: String,
        val label: String,
        val isSystem: Boolean
    )

    /**
     * 过滤出可添加到容器的应用列表。
     *
     * @param entries 系统 PackageManager 返回的原始条目（允许含重复项）
     * @param selfPackage 宿主自身包名
     * @param excludePackages 需要排除的包名集合（容器内已存在的应用）
     */
    fun filterInstallable(
        entries: List<AppEntry>,
        selfPackage: String,
        excludePackages: Set<String>
    ): List<AppEntry> {
        val seen = HashSet<String>()
        val result = ArrayList<AppEntry>()
        for (entry in entries) {
            if (entry.isSystem) continue
            if (entry.packageName == selfPackage) continue
            if (entry.packageName in excludePackages) continue
            if (!seen.add(entry.packageName)) continue
            result.add(entry)
        }
        return result.sortedWith(
            compareBy({ it.label.lowercase(Locale.ROOT) }, { it.packageName })
        )
    }
}
