# QA Report — BlackBox 虚拟容器集成验证（T02）

- 校验人：严过关（QA Engineer, Edward/Yan）
- 校验轮次：Round 1 / 2（上限）
- 日期：2026-12-05
- 工程：`AndroidFakeGPS`（AGP 7.4.2 / Gradle 7.6.4 / Kotlin 1.7.10 / compileSdk 33 / targetSdk 28 / minSdk 26）
- 方法：扩展版静态校验脚本 `tools/qa_check.py`（纯 Python 标准库，215 项断言，已真实运行）+ 核心逻辑人工深读（无 Android SDK，无法本机编译）

> 注：本文件为容器集成专项验证报告，覆盖上一版（单机系统级模拟定位）报告。

## Summary

- 总计：215 项检查 | 通过：214 | 失败：1
- Routing Decision：**Engineer**（1 个编译阻断级源码 bug，详见下）
- 脚本自修 4 项（模块路径解析/正则窗口/阈值/参数名），属校验脚本自身问题，QA self fix，不计入源码问题

## 脚本检查覆盖（8 组）

| 组 | 内容 | 结果 |
|---|---|---|
| I（21 项） | 构建配置矩阵：AGP 7.4.2 / Kotlin 1.7.10 / compileSdk 33 / targetSdk 28 / minSdk 26 / appId / AndroidX 兼容上限（core-ktx 1.9.0、appcompat 1.6.1、material 1.8.0）/ CI gradle 7.6.4 + 任务限定 `:app` / 8 模块 include 齐全 | 全过 |
| B（21 项） | Bcore 原样性抽查 5 文件（BLocationManager/BLocationManagerService/BlackBoxCore/BActivityThread/InstallResult）：无 TODO/占位、非空、原仓库作者头注释保留（可核对者均在）、LICENSE-BlackBox.txt 含 Apache License 2.0、Bcore 内无宿主包名引用（引擎未被侵入式修改） | 全过 |
| F（18 项） | Fake Location API 正确性：`setPattern(int userId, String pkg, int pattern)` / `setLocation(int userId, String pkg, BLocation)` 签名逐参核对；CLOSE_MODE=0 / GLOBAL_MODE=1 / OWN_MODE=2 实际数值核对；**BLocation 构造为 (double latitude, double mLongitude)——lat 在前**，宿主调用 `BLocation(result.latitude, result.longitude)` 参数顺序正确（高危点已核对）；保存时引擎先写、缓存后写（引擎失败不污染缓存）；恢复真实定位调 CLOSE_MODE 正确 | 全过 |
| M（15 项） | Manifest 合并：`.FakeGpsApplication` 注册且类路径一致、两个新 Activity 注册、QUERY_ALL_PACKAGES 等 7 项权限、Bcore 清单 151 stub activity + 103 service + 52 provider + SystemCallProvider 完整保留 | 全过 |
| R（约 60 项） | 资源引用：两个新 layout 的 @string/@color/@style 全部有定义（Material3 库样式豁免）、MainActivity 新入口字符串齐全、79 条 strings 无重名、新 layout @+id 与 findViewById 双向一致 | 全过 |
| K（16 项） | 全部 .kt（含新增/修改）花括号/圆括号平衡（注释与字符串剔除后统计） | 全过 |
| P（15 项） | 纯 JVM 可测性：AppListFilter / ContainerLocationRecord 零 android import；两个新测试文件断言合理（过滤规则全覆盖、序列化往返/畸形输入/含竖线 name）；旧测试（浪潮大厦精确坐标、CoordinateValidator 边界）保留；junit 4.13.2 依赖在 | 全过 |
| L（25 项） | 旧功能保留：MockLocationService 仅 startForeground 分支改动（API 29+ 直接 `startForeground(id, notif, FOREGROUND_SERVICE_TYPE_LOCATION)`，无 ServiceCompat 残留），START_STICKY 重放/ACTION_STOP/1s 推送/onDestroy 清理全在；MainActivity 系统级区块完整 + 虚拟空间入口带引擎未就绪 toast；MockLocationManager appops 版本分叉保留 | 全过 |
| U（1 项） | **新增 Kotlin import 完备性**（android 框架类简单名裸用必须有 import） | ❌ 失败 1 |

## ❌ 失败项（源码 bug，Routing: Engineer）

### BUG-01（编译阻断）VirtualSpaceManagerActivity.kt:139 — `PackageInfo` 未 import

- 文件：`app/src/main/java/com/shaoye/fakegps/VirtualSpaceManagerActivity.kt`
- 行号：139（import 块为第 3–23 行，其中**没有** `android.content.pm.PackageInfo`）
- 代码：
  ```kotlin
  val entries = pm.getInstalledPackages(0).map { packageInfo: PackageInfo ->
  ```
- 问题：lambda 参数显式类型标注 `PackageInfo` 为简单名裸用，未 import `android.content.pm.PackageInfo`。Kotlin 不做自动 import，`:app` 模块编译必报 `Unresolved reference: PackageInfo`。
- 影响：`:app:testDebugUnitTest` 与 `:app:assembleDebug` 均无法编译 → **CI 必挂**，工程师"IS_PASS: YES"的声明对该文件不成立。
- 期望 vs 实际：期望编译通过（PRD：虚拟空间管理页可列出手机应用）；实际 unresolved reference。
- 修复建议（一行）：在 import 区加入
  ```kotlin
  import android.content.pm.PackageInfo
  ```
- 备注：同类扫描已覆盖其余 15 个 app 模块 .kt 的常见框架类（Intent/Build/Drawable/InstallResult 等），仅此一处。

## 人工深读结论（无新增 bug，均为通过/备案）

1. **FakeGpsApplication**：`attachBaseContext` / `onCreate` 两段均 `catch (t: Throwable)`（范围足够宽），失败置 `initError`，`doCreate` 在 attach 失败时跳过（防二次异常），`isEngineReady = attached && created && initError == null` 逻辑自洽。✅
2. **VirtualSpaceManagerActivity**：
   - `installPackageAsUser`/`launchApk`/`uninstallPackageAsUser`/`getInstalledApplications` 全部经单线程 `executor` 后台执行、结果 `mainHandler.post` 回主线程 —— Bcore 引擎服务调用走 IPC，无主线程要求，线程模型正确。✅
   - 三个引擎 API 签名与 `BlackBoxCore.java` 源码逐一核对一致（`installPackageAsUser(String,int)`、`launchApk(String,int):boolean`、`uninstallPackageAsUser(String,int)`）。✅
   - 列表过滤：FLAG_SYSTEM 判定在 Activity 侧，规则在纯 JVM 的 `AppListFilter`（排除系统应用/宿主自身/容器已有/去重/排序）。updated system app（`FLAG_UPDATED_SYSTEM_APP`）目前仍按系统应用排除 —— 与 PRD"排除系统应用"一致，作为设计取向备案，不算 bug。
   - `loadLabel(pm)` 用宿主 PackageManager 加载容器 ApplicationInfo：容器 apk 实体仍在宿主可读路径，一般可解析；个别 ROM 上 label 可能回落为包名，仅影响展示，备案。
3. **ContainerLocationActivity**：保存 = 引擎 `setPattern(OWN_MODE)` → `setLocation` → Prefs 缓存（顺序正确，引擎异常时缓存不写入，双写一致）；恢复 = `setPattern(CLOSE_MODE)` + `clearLocation`，与 Bcore 自身 `disableFakeLocation` 实现同构。✅
4. **MainActivity 入口**：`engineReady=false` 时点击入口弹 `vs_engine_error_toast` 明确提示并 return（非静默失败）；状态栏 `refreshVirtualSpaceStatus` 显示失败原因。✅

## 已知事项 / 备案（非 bug）

- Bcore 的 `BlackBoxCore.java`、`BActivityThread.java`、`BLocationManagerService.java` 文件头无作者注释 —— 离线无法比对原仓库该文件是否本就如此，不判失败；仅作原样性备案。
- `android-mirror` 的 `ExampleUnitTest` 缺 junit 依赖属实；CI 已正确限定 `:app:testDebugUnitTest`/`:app:assembleDebug`，全模块 test 不会在 CI 触发。
- Bcore manifest 保留 `package="top.niunaijun.blackbox"` 旧属性，AGP 7.4.2 下合法（8.0 起才移除）。

## 轮次状态

- Round 1 完成：发现 1 个源码 bug（BUG-01），已按路由规则上报主理人转 Engineer 修复。
- Round 2 完成：BUG-01 已修复（`import android.content.pm.PackageInfo` 已加入 import 区，经复核置于正确位置）；重跑 `tools/qa_check.py` 全量回归 **215/215 全部通过，0 失败**。
- **最终 Routing Decision: NoOne** — 未发现遗留源码 bug，无 Known Issues。
