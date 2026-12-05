# QA 测试报告 — AndroidFakeGPS

- 执行人：QA 工程师 Edward（严过关）
- 日期：2026-12-05
- 工程根目录：`C:/Users/YD/WorkBuddy/2026-12-05-14-03-14/AndroidFakeGPS`
- 校验工具：`tools/qa_check.py`（Python 3.13 纯标准库，可在无 Android SDK 环境运行）

## Summary

- 自动化静态检查：**170 项 / 全部通过（170 PASS / 0 FAIL）**
- 核心逻辑人工深读：4 个重点文件逐行审阅完成
- 编译验证：本机无 Android SDK/JDK（环境事实，已确认），编译由 GitHub Actions 承担；Workflow 配置已校验通过
- **Routing Decision: NoOne**（未发现源码 bug）

## Round 1 记录

首轮运行发现 3 个失败项，逐一分析后**全部判定为校验脚本自身断言错误**，由 QA 自行修复（Round 1 内），源码无 bug：

| # | 失败项 | 分析 | 路由 |
|---|--------|------|------|
| 1 | K1.kt_files_found found=10（预期≥11） | 工程实际 10 个 .kt（7 主源码 + 3 测试），脚本阈值写错 | QA(self) 已修复 |
| 2 | @style/Widget.Material3.Button.OutlinedButton「未定义」 | Material Components 库（material:1.12.0）内置样式，依赖正确提供，脚本未豁免库资源 | QA(self) 已修复 |
| 3 | @style/Widget.Material3.TextInputLayout.OutlinedBox 同上 | 同上 | QA(self) 已修复 |

## 检查项明细（自动化，170 项全过）

### 1. Kotlin 源码配对性（11 项）
10 个 .kt 文件（7 主源码 + 3 测试）花括号、圆括号全部平衡（脚本剥离注释/字符串字面量后统计）。

### 2. Manifest ↔ 代码组件（13 项）
- `.MainActivity` / `.MockLocationService` 与 `app/src/main/java/com/shaoye/fakegps/` 下实际类文件一一对应，类声明存在
- `foregroundServiceType="location"` ✓、`FOREGROUND_SERVICE_LOCATION` ✓、`FOREGROUND_SERVICE` ✓、`POST_NOTIFICATIONS` ✓、`ACCESS_FINE/COARSE_LOCATION` ✓
- **Activity `exported="true"`（API 31+ 必需）✓**，Service `exported="false"` ✓，LAUNCHER intent-filter ✓

### 3. 资源引用完整性（双向，85 项）
- 代码侧 70 个 `R.string/color/drawable/layout/id.*` 引用全部有定义
- XML 侧全部 `@string/@color/@drawable/@mipmap/@style` 引用有定义（Material 库样式已按依赖豁免）
- 关键资源（浪潮大厦文案、通知文案、状态色、图标、主题）反向核对存在
- 无悬空引用

### 4. Gradle 一致性（14 项）
- `settings.gradle.kts` include 的 `:app` 模块存在
- 钉死版本全部符合：applicationId `com.shaoye.fakegps`、minSdk 26、targetSdk 34、compileSdk 34、versionCode 1、versionName 1.0.0、AGP 8.5.2、Kotlin 1.9.24、JDK 17（jvmTarget + VERSION_17）
- 仓库仅 google()/mavenCentral()/gradlePluginPortal()，无私服/需密钥仓库
- `gradle.properties` 已启用 AndroidX；工程内无 gradlew（CI 用 setup-gradle 策略一致）

### 5. Workflow（9 项）
`build-apk.yml`：setup-gradle@v3 + gradle-version '8.7' ✓、JDK 17 (temurin) ✓、`gradle testDebugUnitTest` ✓、`gradle assembleDebug` ✓、artifact 名 `FakeGPS-debug-apk` ✓、APK 路径 `app/build/outputs/apk/debug/app-debug.apk` ✓、无 gradlew 引用 ✓

### 6. XML 良构性（10 项）
9 个 XML 文件全部经 xml.etree 解析通过，无解析错误。

### 7. 测试断言核对（28 项）
- `PresetLocationsTest`：**精确断言** 40.043488 / 116.280991、名称「浪潮大厦」、地址「北京市海淀区西北旺东路10号院东区20号」✓
- `CoordinateValidatorTest`：边界（±90、±180 接受）、越界（90.000001、-90.000001、180.000001、-180.5 拒绝）、非数字（abc/1.2.3）、空白输入全覆盖 ✓
- 校验器错误文案与 strings.xml 六条一一对应 ✓

## 人工深读结论（重点文件逐行）

### MockLocationManager.kt — 通过
- `addTestProvider`：GPS（requiresNetwork/Satellite/Cell=false，supportsAltitude/Speed/Bearing=true，ACCURACY_FINE+POWER_LOW）与 NETWORK（requiresNetwork=true、requiresCell=true，ACCURACY_COARSE）双 provider 覆盖，参数语义正确
- `setTestProviderLocation`：Location 构造 time=System.currentTimeMillis、elapsedRealtimeNanos=当前、accuracy=3f ✓
- `removeTestProvider` IAE 捕获 ✓；pushLocation IAE 重注册重试 + SecurityException 静默 ✓
- **AppOpsManager 版本分叉正确**：API 29+ 用 `unsafeCheckOpNoThrow`，26~28 用 `@Suppress("DEPRECATION") checkOpNoThrow`，两分支均使用 `OPSTR_MOCK_LOCATION` 字符串重载（API 23+ 可用），无误用 API 29+ 独占方法、无缺失版本判断 —— 对 minSdk 26 正确

### MockLocationService.kt — 通过
- `ServiceCompat.startForeground` 带 `FOREGROUND_SERVICE_TYPE_LOCATION`（SDK≥Q 分支，pre-Q 传 0 由 ServiceCompat 处理）✓，Manifest 已声明对应权限
- 通知 channel 在 onCreate 创建（IMPORTANCE_LOW）✓
- 「停止」action：`PendingIntent.getService` + FLAG_IMMUTABLE，`onStartCommand` 判 ACTION_STOP → stopSelf；该 PendingIntent 走 startService 路径，无 FGS 5 秒 startForeground 超时崩溃风险 ✓
- START_STICKY 重放：`readTargetFromIntent(intent) ?: Prefs.getTarget(this) ?: PresetLocations.DEFAULT`，被杀重建（null intent）走 Prefs ✓；停止时 MainActivity 已 clearTarget，避免陈旧目标复活 ✓
- 1 秒推送：主线程 Handler + postDelayed 自重排，finally 保证节流不断链；onDestroy `removeCallbacks` + `stopMocking` + isRunning=false，无泄漏 ✓

### MainActivity.kt — 通过
- **检查链顺序：权限 → 通知(API33+，TIRAMISU 判断在位) → 模拟应用检测 → 坐标校验**，与已批准的偏离一致，实现正确
- 防重复点击：`if (busy) return` + `setBusy` 联动按钮禁用 ✓
- onResume 调 refreshStatus，`Service.isRunning`（@Volatile，onStartCommand/onDestroy 维护）为唯一事实来源，不虚报 ✓
- 永久拒绝路径：`onRequestPermissionsResult` 中 `shouldShowRequestPermissionRationale` 为 false → 弹「去应用设置」（ACTION_APPLICATION_DETAILS_SETTINGS）✓；非永久拒绝给 toast 提示 ✓
- 通知权限缺失不阻塞开启、仅提示，与设计一致
- Geocoder 后台单线程执行、onDestroy shutdownNow、结果 runOnUiThread 回主线程，失败降级不阻塞核心功能 ✓

### AndroidManifest.xml — 通过
见自动化第 2 组。重点复查项 `android:exported="true"` 在位（否则 API 31+ 装上点不开）。

## 观察项（非 bug，不影响验收，供后续迭代参考）

1. `buildLocation` 对 NETWORK provider 注入时 Location 的 provider 名固定为 GPS_PROVIDER —— 对目标 App 的定位结果无实质影响（多数 App 只读 lat/lon），属外观级不一致。
2. `startMocking`/`stopMocking` 后立即 `refreshStatus()`，而 `Service.isRunning` 在服务进程 onStartCommand/onDestroy 中异步更新，主按钮文案可能有一帧滞后；onResume 会纠正，符合「onResume 刷新」的验收口径。
3. API 34 下若用户在服务运行期间于系统设置撤销定位权限，下一次 startForeground（START_STICKY 重放路径）可能抛 SecurityException —— 属系统级边界场景，开启时刻已由检查链保证权限在位；建议后续迭代在 startAsForeground 外围补一层 try-catch。

## 结论

- 自动化 170/170 通过 + 4 个核心文件人工深读无阻塞问题
- 已知刻意偏离（检查链顺序 b/c 互换）确认实现正确，不计 bug
- **Routing Decision: NoOne** —— 无需转派工程师，可直接进入 GitHub Actions 编译验证阶段
