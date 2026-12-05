package com.shaoye.fakegps

import android.app.AppOpsManager
import android.content.Context
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Process
import android.os.SystemClock

/**
 * 模拟位置注入核心逻辑。
 *
 * 前置条件：用户已在「开发者选项 → 选择模拟位置信息应用」中选中本 App。
 * 通过 [isMockLocationEnabled] 检测；未就绪时注入会失败。
 */
class MockLocationManager(private val context: Context) {

    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    /** 标记两个 test provider 是否已注册，避免重复 addTestProvider 抛异常。 */
    private var providersRegistered = false

    /**
     * 检测本 App 是否已被选为「模拟位置信息应用」。
     *
     * 使用 AppOpsManager 的 OPSTR_MOCK_LOCATION：
     * - API 29+：unsafeCheckOpNoThrow（checkOpNoThrow 在 Q 之后已废弃）
     * - API 23~28：checkOpNoThrow
     */
    fun isMockLocationEnabled(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        return try {
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_MOCK_LOCATION,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_MOCK_LOCATION,
                    Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (e: Exception) {
            // 系统服务异常时按"未就绪"处理，让 UI 引导用户完成设置
            false
        }
    }

    /**
     * 开始模拟：注册 GPS + NETWORK 两个 test provider 并立即注入一次坐标。
     *
     * NETWORK_PROVIDER 一并覆盖，减少真实网络定位混杂进结果。
     */
    fun startMocking(latitude: Double, longitude: Double) {
        ensureTestProviders()
        pushLocation(latitude, longitude)
    }

    /**
     * 注入一次模拟坐标到 GPS 与 NETWORK 两个 provider。
     * - IllegalArgumentException：provider 未注册（如进程被回收后重建）→ 重新注册后重试一次；
     * - SecurityException：未被选为模拟位置应用 → 静默忽略（上层前置检查负责引导用户）。
     */
    fun pushLocation(latitude: Double, longitude: Double) {
        try {
            try {
                pushOnce(latitude, longitude)
            } catch (e: IllegalArgumentException) {
                // provider 未注册，重新注册并重试一次
                ensureTestProviders()
                pushOnce(latitude, longitude)
            }
        } catch (e: SecurityException) {
            // 未被选为模拟位置应用时注入被系统拒绝，忽略（不崩溃）
        }
    }

    /** 单次推送 GPS + NETWORK 两个 provider。 */
    private fun pushOnce(latitude: Double, longitude: Double) {
        locationManager.setTestProviderLocation(
            LocationManager.GPS_PROVIDER, buildLocation(latitude, longitude)
        )
        locationManager.setTestProviderLocation(
            LocationManager.NETWORK_PROVIDER, buildLocation(latitude, longitude)
        )
    }

    /**
     * 停止模拟：移除全部 test provider。
     * provider 未注册时 removeTestProvider 会抛 IllegalArgumentException，必须捕获。
     */
    fun stopMocking() {
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { provider ->
            try {
                locationManager.removeTestProvider(provider)
            } catch (e: IllegalArgumentException) {
                // provider 未注册，忽略即可（目标状态一致）
            }
        }
        providersRegistered = false
    }

    /** 注册 GPS 与 NETWORK 两个 test provider（已注册则跳过）。 */
    private fun ensureTestProviders() {
        if (providersRegistered) return
        // GPS：不需要网络/卫星基站，支持海拔、速度、方位
        try {
            locationManager.addTestProvider(
                LocationManager.GPS_PROVIDER,
                false, false, false, false, true, true, true,
                Criteria.ACCURACY_FINE,
                Criteria.POWER_LOW
            )
        } catch (e: IllegalArgumentException) {
            // 已注册过（如服务重启），忽略
        }
        // NETWORK：模拟网络定位（requiresNetwork = true）
        try {
            locationManager.addTestProvider(
                LocationManager.NETWORK_PROVIDER,
                true, false, true, false, false, false, false,
                Criteria.ACCURACY_COARSE,
                Criteria.POWER_LOW
            )
        } catch (e: IllegalArgumentException) {
            // 已注册过，忽略
        }
        // setTestProviderLocation 前需 setTestProviderEnabled 保证 provider 可用
        try {
            locationManager.setTestProviderEnabled(LocationManager.GPS_PROVIDER, true)
            locationManager.setTestProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        } catch (e: SecurityException) {
            // 未被选为模拟位置应用，由上层检测逻辑引导用户处理
        }
        providersRegistered = true
    }

    /**
     * 构造一个模拟 Location：time 用当前时间、accuracy 取小值（3 米），
     * 使目标 App 认为定位新鲜且精准。
     */
    private fun buildLocation(latitude: Double, longitude: Double): Location {
        return Location(LocationManager.GPS_PROVIDER).apply {
            this.latitude = latitude
            this.longitude = longitude
            accuracy = 3.0f
            altitude = 50.0
            bearing = 0f
            speed = 0f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
    }
}
