package com.shaoye.fakegps

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 主界面。
 *
 * 职责：
 * - 状态卡片如实反映「未开启 / 模拟中 / 服务被系统停止」三种状态（onResume 刷新，不虚报）；
 * - 大按钮开启/停止虚拟定位（防重复点击）；
 * - 快捷位置列表（浪潮大厦第一项）点选即填入目标；
 * - 手动经纬度输入 + 内联校验报错；
 * - 前置检查链：定位权限 → 通知权限(API 33+) → 模拟位置应用检测，任一不过给可操作提示；
 * - 可选的地址搜索（Geocoder，无需 key，失败降级不阻塞核心功能）。
 */
class MainActivity : AppCompatActivity() {

    private companion object {
        /** 定位权限请求码 */
        private const val REQUEST_CODE_LOCATION = 1001
        /** 通知权限请求码 */
        private const val REQUEST_CODE_NOTIFICATIONS = 1002
    }

    // 视图引用
    private lateinit var tvStatusTitle: TextView
    private lateinit var tvStatusDetail: TextView
    private lateinit var btnToggle: MaterialButton
    private lateinit var tilLatitude: TextInputLayout
    private lateinit var tilLongitude: TextInputLayout
    private lateinit var etLatitude: TextInputEditText
    private lateinit var etLongitude: TextInputEditText
    private lateinit var etAddress: TextInputEditText
    private lateinit var btnSearch: MaterialButton
    private lateinit var llPresets: LinearLayout
    private lateinit var tvVirtualSpaceStatus: TextView
    private lateinit var btnVirtualSpace: MaterialButton

    /** 当前选中的目标名称（快捷位置/地址搜索填充时记录） */
    private var selectedName: String = ""

    /** 防重复点击标志 */
    private var busy = false

    /** Geocoder 后台执行器（避免阻塞主线程；onDestroy 中关闭） */
    private val geocoderExecutor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()
        renderPresetList()
        restoreLastTarget()
        btnToggle.setOnClickListener { onToggleClicked() }
        btnSearch.setOnClickListener { onSearchClicked() }
        btnVirtualSpace.setOnClickListener { onVirtualSpaceClicked() }
    }

    override fun onResume() {
        super.onResume()
        // 冷启动/回到前台时如实刷新状态（Service.isRunning 是唯一事实来源）
        refreshStatus()
        refreshVirtualSpaceStatus()
    }

    override fun onDestroy() {
        geocoderExecutor.shutdownNow()
        super.onDestroy()
    }

    /** 绑定全部视图引用。 */
    private fun bindViews() {
        tvStatusTitle = findViewById(R.id.tvStatusTitle)
        tvStatusDetail = findViewById(R.id.tvStatusDetail)
        btnToggle = findViewById(R.id.btnToggle)
        tilLatitude = findViewById(R.id.tilLatitude)
        tilLongitude = findViewById(R.id.tilLongitude)
        etLatitude = findViewById(R.id.etLatitude)
        etLongitude = findViewById(R.id.etLongitude)
        etAddress = findViewById(R.id.etAddress)
        btnSearch = findViewById(R.id.btnSearch)
        llPresets = findViewById(R.id.llPresets)
        tvVirtualSpaceStatus = findViewById(R.id.tvVirtualSpaceStatus)
        btnVirtualSpace = findViewById(R.id.btnVirtualSpace)
    }

    /** 动态渲染快捷位置列表（第一项为浪潮大厦）。 */
    @SuppressLint("SetTextI18n")
    private fun renderPresetList() {
        llPresets.removeAllViews()
        PresetLocations.ALL.forEach { preset ->
            val button = MaterialButton(this).apply {
                text = "${preset.name} · ${preset.address}\n${preset.latitude}, ${preset.longitude}"
                maxLines = 2
                isAllCaps = false
                gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
                setOnClickListener { onPresetClicked(preset) }
            }
            llPresets.addView(
                button,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 8.dpToPx() }
            )
        }
    }

    /** dp → px（列表项间距用）。 */
    private fun Int.dpToPx(): Int = (this * resources.displayMetrics.density).toInt()

    /** 点击快捷位置：填入输入框并记录名称，再点开启按钮生效。 */
    private fun onPresetClicked(preset: TargetPoint) {
        etLatitude.setText(preset.latitude.toString())
        etLongitude.setText(preset.longitude.toString())
        selectedName = preset.name
        tilLatitude.error = null
        tilLongitude.error = null
        Toast.makeText(
            this,
            getString(R.string.toast_preset_applied, preset.name),
            Toast.LENGTH_SHORT
        ).show()
    }

    /** 冷启动恢复上次目标：填入输入框，状态由 refreshStatus 统一处理。 */
    private fun restoreLastTarget() {
        val target = Prefs.getTarget(this) ?: return
        etLatitude.setText(target.latitude.toString())
        etLongitude.setText(target.longitude.toString())
        selectedName = target.name
    }

    /** 主按钮点击：运行中则停止，否则执行前置检查链后开启。 */
    private fun onToggleClicked() {
        if (busy) return
        if (MockLocationService.isRunning) {
            stopMocking()
            return
        }
        setBusy(true)
        // 检查链 a：定位权限
        if (!hasFineLocationPermission()) {
            setBusy(false)
            requestFineLocation()
            return
        }
        // 检查链 c：通知权限（API 33+，前台服务通知需要；缺失只提示不阻塞开启）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission()) {
            setBusy(false)
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_CODE_NOTIFICATIONS
            )
            return
        }
        // 检查链 b：是否已被选为模拟位置应用（放在权限检查之后，避免引导弹窗打断权限流程）
        val manager = MockLocationManager(this)
        if (!manager.isMockLocationEnabled()) {
            setBusy(false)
            showMockGuideDialog()
            return
        }
        // 坐标校验（内联报错，不崩溃）
        val result = CoordinateValidator.validate(
            etLatitude.text?.toString().orEmpty(),
            etLongitude.text?.toString().orEmpty()
        )
        when (result) {
            is CoordinateValidator.Result.Failure -> {
                tilLatitude.error = result.latitudeError
                tilLongitude.error = result.longitudeError
                setBusy(false)
            }
            is CoordinateValidator.Result.Success -> {
                startMocking(result.latitude, result.longitude)
            }
        }
    }

    /** 保存目标并启动前台服务。 */
    private fun startMocking(latitude: Double, longitude: Double) {
        val target = TargetPoint(
            latitude = latitude,
            longitude = longitude,
            name = selectedName.ifBlank { "自定义坐标" }
        )
        Prefs.saveTarget(this, target)
        val intent = Intent(this, MockLocationService::class.java)
            .putExtra(MockLocationService.EXTRA_LATITUDE, target.latitude)
            .putExtra(MockLocationService.EXTRA_LONGITUDE, target.longitude)
            .putExtra(MockLocationService.EXTRA_NAME, target.name)
        // API 26+ 启动前台服务必须 startForegroundService
        ContextCompat.startForegroundService(this, intent)
        refreshStatus()
        Toast.makeText(this, R.string.toast_mock_started, Toast.LENGTH_SHORT).show()
        setBusy(false)
    }

    /** 停止模拟：结束前台服务，服务 onDestroy 中完成 removeTestProvider 清理。 */
    private fun stopMocking() {
        setBusy(true)
        stopService(Intent(this, MockLocationService::class.java))
        Prefs.clearTarget(this)
        refreshStatus()
        Toast.makeText(this, R.string.toast_mock_stopped, Toast.LENGTH_SHORT).show()
        setBusy(false)
    }

    /** 设置防重复点击状态（操作中按钮禁用）。 */
    private fun setBusy(value: Boolean) {
        busy = value
        btnToggle.isEnabled = !value
    }

    // ---------- 虚拟空间（容器隔离定位）入口 ----------

    /** 进入虚拟空间管理页；引擎不可用时给可读提示（不崩溃）。 */
    private fun onVirtualSpaceClicked() {
        if (!FakeGpsApplication.isEngineReady()) {
            Toast.makeText(this, R.string.vs_engine_error_toast, Toast.LENGTH_LONG).show()
            return
        }
        startActivity(Intent(this, VirtualSpaceManagerActivity::class.java))
    }

    /** 如实刷新虚拟空间入口说明（引擎就绪/失败原因）。 */
    private fun refreshVirtualSpaceStatus() {
        tvVirtualSpaceStatus.text = if (FakeGpsApplication.isEngineReady()) {
            getString(R.string.vs_engine_ready)
        } else {
            getString(
                R.string.vs_engine_error,
                FakeGpsApplication.engineErrorMessage() ?: getString(R.string.vs_unknown_error)
            )
        }
    }

    /**
     * 刷新状态卡片（onResume 与状态变化后调用）：
     * - 模拟中（绿色）：显示目标名称与坐标；
     * - 未开启（灰色/橙色）：区分「未就绪」与「服务可能被系统停止」两种提示。
     */
    private fun refreshStatus() {
        if (MockLocationService.isRunning) {
            val target = Prefs.getTarget(this)
            tvStatusTitle.text = getString(R.string.status_title_running)
            tvStatusTitle.setTextColor(ContextCompat.getColor(this, R.color.status_green))
            // Prefs 序列化不含 address，只展示名称 + 坐标
            tvStatusDetail.text = target?.let {
                "${it.name}\n${it.latitude}, ${it.longitude}"
            } ?: getString(R.string.status_detail_off_ready)
            btnToggle.text = getString(R.string.btn_stop)
        } else {
            val lastTarget = Prefs.getTarget(this)
            val mockReady = MockLocationManager(this).isMockLocationEnabled()
            tvStatusTitle.text = getString(R.string.status_title_off)
            if (lastTarget != null && mockReady) {
                // 上次开启过且条件具备 → 服务被系统停止的提示
                tvStatusTitle.setTextColor(ContextCompat.getColor(this, R.color.status_orange))
                tvStatusDetail.text = getString(R.string.status_detail_service_dead)
            } else if (mockReady) {
                tvStatusTitle.setTextColor(ContextCompat.getColor(this, R.color.status_gray))
                tvStatusDetail.text = getString(R.string.status_detail_off_ready)
            } else {
                tvStatusTitle.setTextColor(ContextCompat.getColor(this, R.color.status_gray))
                tvStatusDetail.text = getString(R.string.status_detail_off_not_ready)
            }
            btnToggle.text = getString(R.string.btn_start)
        }
    }

    // ---------- 权限与前置检查 ----------

    private fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasNotificationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestFineLocation() {
        ActivityCompat.requestPermissions(
            this,
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ),
            REQUEST_CODE_LOCATION
        )
    }

    /**
     * 模拟位置应用引导弹窗：分步说明 + 跳转开发者选项。
     */
    private fun showMockGuideDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.mock_guide_title)
            .setMessage(R.string.mock_guide_steps)
            .setPositiveButton(R.string.mock_guide_open_dev_settings) { _, _ ->
                try {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                    )
                } catch (e: Exception) {
                    // 个别 ROM 无此页面，降级到系统设置首页
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    /** 永久拒绝后的「去应用设置」弹窗。 */
    private fun showAppSettingsDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.permission_location_denied_title)
            .setMessage(R.string.permission_location_denied_message)
            .setPositiveButton(R.string.permission_location_denied_open_settings) { _, _ ->
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null)
                )
                startActivity(intent)
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQUEST_CODE_LOCATION -> {
                if (grantResults.isNotEmpty() &&
                    grantResults[0] == PackageManager.PERMISSION_GRANTED
                ) {
                    // 授权成功，刷新状态（用户需再次点击开启）
                    refreshStatus()
                } else if (permissions.isNotEmpty() &&
                    !ActivityCompat.shouldShowRequestPermissionRationale(this, permissions[0])
                ) {
                    // 永久拒绝 → 引导去应用设置
                    showAppSettingsDialog()
                } else {
                    Toast.makeText(this, R.string.permission_location_needed, Toast.LENGTH_SHORT).show()
                }
            }
            REQUEST_CODE_NOTIFICATIONS -> {
                // 通知权限缺失不阻塞开启，只提示
                if (grantResults.isNotEmpty() && grantResults[0] != PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this, R.string.permission_notification_hint, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // ---------- 可选：按地址搜索（Geocoder） ----------

    /**
     * Geocoder 地址搜索：后台线程执行，结果填入经纬度输入框。
     * 任何失败（无网/不支持/未找到）仅提示，不影响核心的手动输入与快捷位置功能。
     */
    private fun onSearchClicked() {
        val query = etAddress.text?.toString()?.trim().orEmpty()
        if (query.isEmpty()) {
            Toast.makeText(this, R.string.toast_address_empty, Toast.LENGTH_SHORT).show()
            return
        }
        if (!Geocoder.isPresent()) {
            Toast.makeText(this, R.string.toast_geocoder_unsupported, Toast.LENGTH_LONG).show()
            return
        }
        btnSearch.isEnabled = false
        Toast.makeText(this, R.string.toast_searching, Toast.LENGTH_SHORT).show()
        geocoderExecutor.execute {
            var found: GeocoderHit? = null
            var errorMessage: String? = null
            try {
                // 按中文 locale 搜索，取第一条有坐标的结果
                val results = Geocoder(this, Locale.CHINA).getFromLocationName(query, 5)
                found = results?.firstOrNull { it.hasLatitude() && it.hasLongitude() }
                    ?.let { GeocoderHit(it.latitude, it.longitude, it.getAddressLine(0).orEmpty()) }
                if (found == null) errorMessage = getString(R.string.toast_geocoder_not_found)
            } catch (e: Exception) {
                errorMessage = getString(R.string.toast_geocoder_failed, e.message ?: "未知错误")
            }
            val hit = found
            val error = errorMessage
            runOnUiThread {
                btnSearch.isEnabled = true
                if (hit != null) {
                    etLatitude.setText(hit.latitude.toString())
                    etLongitude.setText(hit.longitude.toString())
                    selectedName = hit.name.ifBlank { query }
                    tilLatitude.error = null
                    tilLongitude.error = null
                } else if (error != null) {
                    Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** Geocoder 搜索结果（避免直接持有 android.location.Address 跨线程引用）。 */
    private data class GeocoderHit(val latitude: Double, val longitude: Double, val name: String)
}
