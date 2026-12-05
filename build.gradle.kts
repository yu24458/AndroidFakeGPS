// 根级构建脚本。
//
// 关键决策：为兼容 BlackBox 虚拟引擎的旧构建体系（其模块 build.gradle 使用
// compileSdkVersion / lintOptions / packagingOptions / aidlPackageWhiteList 等 AGP 7.x DSL，
// 且依赖 annotationProcessor），整体降级到 AGP 7.4.2 + Kotlin 1.7.10，
// 使 Bcore/android-mirror 的构建脚本可以原样保留（迁移成本最小的方案）。
//
// 下方 ext 属性与 BlackBox 原仓库 build.gradle 的 ext 块保持一致（Bcore 子模块通过
// rootProject.ext.* 引用这些值），仅 targetSdkVersion 调整为 28（BlackBox 官方建议
// 宿主 targetSdk ≤ 28 以获得最佳兼容性；compileSdk 保持 33 保证新权限常量可编译）。
plugins {
    id("com.android.application") version "7.4.2" apply false
    id("org.jetbrains.kotlin.android") version "1.7.10" apply false
}

// ---- 以下属性供 Bcore / android-mirror 模块的 Groovy 构建脚本通过 rootProject.ext.* 引用 ----
extra["minSdkVersion"] = 21
extra["compileSdkVersion"] = 30
extra["buildToolsVersion"] = "30.0.3"
extra["targetSdkVersion"] = 28
extra["abiFilters"] = "armeabi-v7a,arm64-v8a"
extra["ndkVersion"] = "23.1.7779620"
extra["cmakeVersion"] = "3.18.1"
extra["versionName"] = "1.0"
extra["versionCode"] = 1
extra["useASAN"] = false
extra["xVersion"] = "1.1.0"
extra["blackReflection"] = "1.1.2"
extra["kotlin_version"] = "1.7.10"
extra["ktx_version"] = "1.8.0"
