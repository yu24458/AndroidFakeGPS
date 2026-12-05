package com.shaoye.fakegps

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * 虚拟定位前台服务。
 *
 * 职责：
 * - 以 location 类型前台服务常驻，持续每 1 秒推送一次模拟坐标（否则系统会恢复真实定位）；
 * - 常驻通知显示「模拟中 · 目标坐标 · 点击停止」，点击回到主界面，带「停止」action；
 * - START_STICKY + onStartCommand 重放注入：服务被系统杀死重启后自动恢复上次目标。
 */
class MockLocationService : Service() {

    companion object {
        /** 通知渠道 ID */
        private const val CHANNEL_ID = "mock_location_channel"
        /** 前台通知 ID */
        private const val NOTIFICATION_ID = 1001
        /** 通知「停止」按钮 action */
        const val ACTION_STOP = "com.shaoye.fakegps.action.STOP"
        /** 启动服务时传入目标坐标的 extras key */
        const val EXTRA_LATITUDE = "extra_latitude"
        const val EXTRA_LONGITUDE = "extra_longitude"
        const val EXTRA_NAME = "extra_name"

        /** 模拟坐标推送间隔：1 秒 */
        private const val PUSH_INTERVAL_MS = 1000L

        /** 服务是否正在运行（供 UI 如实反映状态；onCreate/onDestroy 中维护） */
        @Volatile
        var isRunning: Boolean = false
            private set
    }

    /** 模拟位置注入器 */
    private lateinit var mockLocationManager: MockLocationManager

    /** 1 秒推送一次的主线程 Handler */
    private val pushHandler = Handler(Looper.getMainLooper())

    /** 当前目标（服务重启重放注入时从 Prefs 恢复） */
    private var currentTarget: TargetPoint? = null

    /** 周期推送任务：每次都用当前时间重建 Location，保证时间戳新鲜 */
    private val pushRunnable = object : Runnable {
        override fun run() {
            val target = currentTarget ?: return
            try {
                mockLocationManager.pushLocation(target.latitude, target.longitude)
            } finally {
                pushHandler.postDelayed(this, PUSH_INTERVAL_MS)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        mockLocationManager = MockLocationManager(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 通知「停止」action：直接结束服务
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        // 目标来源优先级：intent extras（Activity 启动）> Prefs（被杀重启后重放）
        val target = readTargetFromIntent(intent) ?: Prefs.getTarget(this) ?: PresetLocations.DEFAULT
        currentTarget = target

        // 先以 location 类型进入前台（API 34 必须显式声明类型），再开始注入
        startAsForeground(target)

        // 首次注入 + 启动周期推送
        mockLocationManager.startMocking(target.latitude, target.longitude)
        pushHandler.removeCallbacks(pushRunnable)
        pushHandler.post(pushRunnable)

        isRunning = true
        // START_STICKY：被杀后系统重建服务，onStartCommand 携带 null intent，走 Prefs 重放注入
        return START_STICKY
    }

    override fun onDestroy() {
        // 停止周期推送并清理 test provider（removeTestProvider 内部已捕获 IAE）
        pushHandler.removeCallbacks(pushRunnable)
        if (this::mockLocationManager.isInitialized) {
            mockLocationManager.stopMocking()
        }
        isRunning = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** 从 intent extras 读取目标并保存到 Prefs；非启动场景返回 null。 */
    private fun readTargetFromIntent(intent: Intent?): TargetPoint? {
        if (intent == null || !intent.hasExtra(EXTRA_LATITUDE) || !intent.hasExtra(EXTRA_LONGITUDE)) {
            return null
        }
        val lat = intent.getDoubleExtra(EXTRA_LATITUDE, Double.NaN)
        val lon = intent.getDoubleExtra(EXTRA_LONGITUDE, Double.NaN)
        if (lat.isNaN() || lon.isNaN()) return null
        val name = intent.getStringExtra(EXTRA_NAME).orEmpty().ifBlank { "自定义坐标" }
        val target = TargetPoint(latitude = lat, longitude = lon, name = name)
        Prefs.saveTarget(this, target)
        return target
    }

    /** 进入前台。API 34+ 必须声明 FOREGROUND_SERVICE_TYPE_LOCATION。 */
    private fun startAsForeground(target: TargetPoint) {
        val notification: Notification = buildNotification(target)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            }
        )
    }

    /** 构建常驻通知：点击回主界面，带「停止」action。 */
    private fun buildNotification(target: TargetPoint): Notification {
        // 通知点击 → 回到主界面
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // 「停止」action → 以 ACTION_STOP 启动本服务
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, MockLocationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val contentText = getString(
            R.string.notif_content_format,
            target.name,
            target.latitude,
            target.longitude
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notif_title_running))
            .setContentText(contentText)
            .setContentIntent(contentIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** 创建通知渠道（Android 8.0+ 必需）。 */
    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
}
