package com.shaoye.fakegps

import android.annotation.SuppressLint
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import top.niunaijun.blackbox.entity.location.BLocation
import top.niunaijun.blackbox.fake.frameworks.BLocationManager

/**
 * 容器内单个应用的虚拟位置配置页。
 *
 * 职责：
 * - 展示该应用当前的位置配置（引擎侧为准）；
 * - 快捷位置列表（复用 [PresetLocations]，首项浪潮大厦）点选填入；
 * - 手动经纬度输入 + 内联校验（复用 [CoordinateValidator]）；
 * - 保存 → 引擎 OWN_MODE + setLocation（对该 App 单独生效）；
 * - 清除 → 引擎 CLOSE_MODE（恢复真实定位）；
 * - 引擎调用全部 try/catch，失败给可读中文提示，不崩溃。
 */
class ContainerLocationActivity : AppCompatActivity() {

    companion object {
        /** 目标应用包名 extra */
        const val EXTRA_PACKAGE = "extra_package"
        /** 目标应用显示名 extra */
        const val EXTRA_LABEL = "extra_label"
    }

    // 视图引用
    private lateinit var tvCurrent: TextView
    private lateinit var llPresets: LinearLayout
    private lateinit var tilLatitude: TextInputLayout
    private lateinit var tilLongitude: TextInputLayout
    private lateinit var etLatitude: TextInputEditText
    private lateinit var etLongitude: TextInputEditText
    private lateinit var btnSave: MaterialButton
    private lateinit var btnClear: MaterialButton

    /** 目标应用包名（非法时页面直接 finish） */
    private var targetPackage: String = ""

    /** 目标应用显示名（标题/摘要展示用） */
    private var targetLabel: String = ""

    /** 当前选中的位置名称（快捷位置填充时记录） */
    private var selectedName: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_container_location)

        targetPackage = intent?.getStringExtra(EXTRA_PACKAGE).orEmpty()
        targetLabel = intent?.getStringExtra(EXTRA_LABEL).orEmpty()
        if (targetPackage.isBlank() || !FakeGpsApplication.isEngineReady()) {
            // 无目标包名或引擎不可用：给提示后直接退出，不崩溃
            Toast.makeText(this, R.string.vs_engine_error_toast, Toast.LENGTH_LONG).show()
            finish()
            return
        }

        title = getString(R.string.vs_location_title, targetLabel.ifBlank { targetPackage })
        bindViews()
        renderPresetList()
        loadCurrentConfig()
        btnSave.setOnClickListener { onSaveClicked() }
        btnClear.setOnClickListener { onClearClicked() }
    }

    /** 绑定全部视图引用。 */
    private fun bindViews() {
        tvCurrent = findViewById(R.id.tvCurrent)
        llPresets = findViewById(R.id.llPresets)
        tilLatitude = findViewById(R.id.tilLatitude)
        tilLongitude = findViewById(R.id.tilLongitude)
        etLatitude = findViewById(R.id.etLatitude)
        etLongitude = findViewById(R.id.etLongitude)
        btnSave = findViewById(R.id.btnSave)
        btnClear = findViewById(R.id.btnClear)
    }

    /** dp → px（列表项间距用）。 */
    private fun Int.dpToPx(): Int = (this * resources.displayMetrics.density).toInt()

    /** 动态渲染快捷位置列表（与主页一致，首项浪潮大厦）。 */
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

    /** 点击快捷位置：填入输入框并记录名称。 */
    private fun onPresetClicked(preset: TargetPoint) {
        etLatitude.setText(preset.latitude.toString())
        etLongitude.setText(preset.longitude.toString())
        selectedName = preset.name
        tilLatitude.error = null
        tilLongitude.error = null
    }

    /** 从引擎读取当前配置并刷新摘要与输入框。 */
    private fun loadCurrentConfig() {
        val (pattern, location) = try {
            val locationManager = BLocationManager.get()
            Pair(
                locationManager.getPattern(ContainerSpace.DEFAULT_USER_ID, targetPackage),
                locationManager.getLocation(ContainerSpace.DEFAULT_USER_ID, targetPackage)
            )
        } catch (t: Throwable) {
            showEngineError(t)
            Pair(BLocationManager.CLOSE_MODE, null)
        }
        if (pattern == BLocationManager.OWN_MODE && location != null) {
            tvCurrent.text = getString(
                R.string.vs_location_current,
                location.latitude,
                location.longitude
            )
            etLatitude.setText(location.latitude.toString())
            etLongitude.setText(location.longitude.toString())
            selectedName = VirtualSpacePrefs.getLocation(this, targetPackage)?.name.orEmpty()
        } else {
            tvCurrent.text = getString(R.string.vs_location_current_off)
            selectedName = ""
        }
    }

    /** 保存：校验坐标 → 引擎 OWN_MODE + setLocation → 更新缓存与摘要。 */
    private fun onSaveClicked() {
        val result = CoordinateValidator.validate(
            etLatitude.text?.toString().orEmpty(),
            etLongitude.text?.toString().orEmpty()
        )
        when (result) {
            is CoordinateValidator.Result.Failure -> {
                tilLatitude.error = result.latitudeError
                tilLongitude.error = result.longitudeError
            }
            is CoordinateValidator.Result.Success -> {
                setBusy(true)
                val name = selectedName.ifBlank { getString(R.string.vs_location_name_default) }
                val record = ContainerLocationRecord(
                    packageName = targetPackage,
                    enabled = true,
                    latitude = result.latitude,
                    longitude = result.longitude,
                    name = name
                )
                try {
                    val locationManager = BLocationManager.get()
                    locationManager.setPattern(
                        ContainerSpace.DEFAULT_USER_ID,
                        targetPackage,
                        BLocationManager.OWN_MODE
                    )
                    locationManager.setLocation(
                        ContainerSpace.DEFAULT_USER_ID,
                        targetPackage,
                        BLocation(result.latitude, result.longitude)
                    )
                    VirtualSpacePrefs.saveLocation(this, record)
                    tvCurrent.text = getString(
                        R.string.vs_location_current,
                        result.latitude,
                        result.longitude
                    )
                    tilLatitude.error = null
                    tilLongitude.error = null
                    Toast.makeText(this, R.string.vs_toast_location_saved, Toast.LENGTH_SHORT).show()
                } catch (t: Throwable) {
                    showEngineError(t)
                }
                setBusy(false)
            }
        }
    }

    /** 清除：引擎 CLOSE_MODE（恢复真实定位）→ 清缓存与摘要。 */
    private fun onClearClicked() {
        setBusy(true)
        try {
            BLocationManager.get().setPattern(
                ContainerSpace.DEFAULT_USER_ID,
                targetPackage,
                BLocationManager.CLOSE_MODE
            )
            VirtualSpacePrefs.clearLocation(this, targetPackage)
            tvCurrent.text = getString(R.string.vs_location_current_off)
            Toast.makeText(this, R.string.vs_toast_location_cleared, Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
            showEngineError(t)
        }
        setBusy(false)
    }

    /** 设置防重复点击状态（操作中按钮禁用）。 */
    private fun setBusy(value: Boolean) {
        btnSave.isEnabled = !value
        btnClear.isEnabled = !value
    }

    /** 引擎异常统一提示（可读中文，不崩溃）。 */
    private fun showEngineError(t: Throwable) {
        Toast.makeText(
            this,
            getString(
                R.string.vs_toast_engine_error,
                t.message ?: t.javaClass.name
            ),
            Toast.LENGTH_LONG
        ).show()
    }
}
