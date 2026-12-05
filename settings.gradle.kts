// 模块管理与仓库配置。
// 说明：为兼容 BlackBox 虚拟引擎（2022 年项目，使用 AGP 7.x DSL），整个工程降级到
// AGP 7.4.2 / Gradle 7.6.4 / Kotlin 1.7.10；Bcore 与 android-mirror 模块源码原样移植，
// 不做任何修改（保留 Apache-2.0 原始许可与作者署名）。
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // PREFER_PROJECT：Bcore/android-mirror 的 build.gradle 内自带 repositories 块
    //（含 mavenLocal/jcenter 等）。PREFER_SETTINGS 会在 configure 阶段直接报错
    // "repository 'MavenRepo' was added by build file"；改为项目仓库优先、
    // settings 仓库兜底（无自带仓库的模块走本块：google/mavenCentral/jitpack）。
    repositoriesMode.set(RepositoriesMode.PREFER_PROJECT)
    repositories {
        google()
        mavenCentral()
        // BlackBox 依赖 BlackReflection（com.github.CodingGay.BlackReflection），发布在 jitpack
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "AndroidFakeGPS"

include(":app")
// ---- BlackBox 虚拟引擎模块（源码原样移植自 blackboxing/BlackBox @ a0a3307）----
include(":Bcore")
include(":Bcore:black-fake")
include(":Bcore:black-hook")
include(":Bcore:pine-core")
include(":Bcore:pine-xposed")
include(":Bcore:pine-xposed-res")
include(":android-mirror")
