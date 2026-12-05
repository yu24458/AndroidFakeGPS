package com.shaoye.fakegps

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.entity.pm.InstallResult
import top.niunaijun.blackbox.fake.frameworks.BLocationManager
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 虚拟空间管理页（BlackBox 容器）。
 *
 * 职责：
 * - 展示容器内已安装应用（图标 + 名称 + 包名 + 位置配置摘要），支持「启动 / 定位 / 移除」；
 * - 展示手机上可添加的用户应用（已过滤系统应用、宿主自身、容器内已有应用），支持「添加」；
 * - 所有引擎调用（安装/启动/卸载/列表）均在后台线程执行并 try/catch，
 *   失败给可读中文提示，绝不崩溃；
 * - 引擎不可用时整页降级为错误提示。
 */
class VirtualSpaceManagerActivity : AppCompatActivity() {

    // 视图引用
    private lateinit var tvEngineDetail: TextView
    private lateinit var tvContainerEmpty: TextView
    private lateinit var llContainerApps: LinearLayout
    private lateinit var tvPhoneEmpty: TextView
    private lateinit var llPhoneApps: LinearLayout

    /** 引擎后台执行器（onDestroy 中关闭） */
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()

    /** 结果回主线程 */
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 容器应用信息（渲染行用） */
    private data class ContainerAppInfo(
        val packageName: String,
        val label: String,
        val icon: Drawable?,
        val locationSummary: String
    )

    /** 手机应用信息（渲染行用） */
    private data class PhoneAppInfo(
        val packageName: String,
        val label: String,
        val icon: Drawable?
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_virtual_space)
        bindViews()

        if (!FakeGpsApplication.isEngineReady()) {
            // 引擎初始化失败：整页降级，给出可读原因
            tvEngineDetail.text = getString(
                R.string.vs_engine_error,
                FakeGpsApplication.engineErrorMessage() ?: getString(R.string.vs_unknown_error)
            )
            tvContainerEmpty.visibility = android.view.View.GONE
            tvPhoneEmpty.visibility = android.view.View.GONE
            return
        }
        tvEngineDetail.text = getString(R.string.vs_engine_ready)
        loadLists()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    /** 绑定全部视图引用。 */
    private fun bindViews() {
        tvEngineDetail = findViewById(R.id.tvEngineDetail)
        tvContainerEmpty = findViewById(R.id.tvContainerEmpty)
        llContainerApps = findViewById(R.id.llContainerApps)
        tvPhoneEmpty = findViewById(R.id.tvPhoneEmpty)
        llPhoneApps = findViewById(R.id.llPhoneApps)
    }

    /** dp → px（列表项间距用）。 */
    private fun Int.dpToPx(): Int = (this * resources.displayMetrics.density).toInt()

    // ---------- 数据加载 ----------

    /**
     * 后台加载容器内应用 + 手机可添加应用，完成后回主线程渲染。
     * 引擎/系统调用全部 try/catch，失败置空列表并提示。
     */
    private fun loadLists() {
        tvContainerEmpty.text = getString(R.string.vs_loading)
        tvPhoneEmpty.text = getString(R.string.vs_loading)
        tvContainerEmpty.visibility = android.view.View.VISIBLE
        tvPhoneEmpty.visibility = android.view.View.VISIBLE

        executor.execute {
            var containerError: String? = null
            var containerApps: List<ContainerAppInfo> = emptyList()
            var phoneError: String? = null
            var phoneApps: List<PhoneAppInfo> = emptyList()

            try {
                val pm = BlackBoxCore.getPackageManager()
                containerApps = BlackBoxCore.get()
                    .getInstalledApplications(0, ContainerSpace.DEFAULT_USER_ID)
                    .map { info ->
                        ContainerAppInfo(
                            packageName = info.packageName,
                            label = info.loadLabel(pm).toString(),
                            icon = info.loadIcon(pm),
                            locationSummary = queryLocationSummary(info.packageName)
                        )
                    }
                    .sortedBy { it.label.lowercase() }
            } catch (t: Throwable) {
                containerError = t.message ?: t.javaClass.name
            }

            try {
                val pm = packageManager
                val containerPkgs = containerApps.map { it.packageName }.toSet()
                val entries = pm.getInstalledPackages(0).map { packageInfo: PackageInfo ->
                    AppListFilter.AppEntry(
                        packageName = packageInfo.packageName,
                        label = packageInfo.applicationInfo.loadLabel(pm).toString(),
                        isSystem = (packageInfo.applicationInfo.flags and
                            ApplicationInfo.FLAG_SYSTEM) != 0
                    )
                }
                phoneApps = AppListFilter
                    .filterInstallable(entries, packageName, containerPkgs)
                    .map { entry ->
                        PhoneAppInfo(
                            packageName = entry.packageName,
                            label = entry.label,
                            icon = try {
                                pm.getApplicationIcon(entry.packageName)
                            } catch (e: PackageManager.NameNotFoundException) {
                                null
                            }
                        )
                    }
            } catch (t: Throwable) {
                phoneError = t.message ?: t.javaClass.name
            }

            val containers = containerApps
            val phones = phoneApps
            val cError = containerError
            val pError = phoneError
            mainHandler.post { renderLists(containers, phones, cError, pError) }
        }
    }

    /** 查询容器内应用的当前位置摘要（引擎侧为准，缓存兜底）。 */
    private fun queryLocationSummary(pkg: String): String {
        return try {
            val locationManager = BLocationManager.get()
            val pattern = locationManager.getPattern(ContainerSpace.DEFAULT_USER_ID, pkg)
            val location = locationManager.getLocation(ContainerSpace.DEFAULT_USER_ID, pkg)
            if (pattern == BLocationManager.OWN_MODE && location != null) {
                getString(R.string.vs_enabled_location, location.latitude, location.longitude)
            } else {
                ContainerLocationRecord.SUMMARY_NOT_SET
            }
        } catch (t: Throwable) {
            // 引擎查询失败时以本地缓存兜底，仅影响展示不影响功能
            VirtualSpacePrefs.getLocation(this, pkg)?.toSummary()
                ?: ContainerLocationRecord.SUMMARY_NOT_SET
        }
    }

    // ---------- 渲染 ----------

    /** 渲染两个列表区块。 */
    private fun renderLists(
        containerApps: List<ContainerAppInfo>,
        phoneApps: List<PhoneAppInfo>,
        containerError: String?,
        phoneError: String?
    ) {
        renderContainerApps(containerApps, containerError)
        renderPhoneApps(phoneApps, phoneError)
    }

    /** 渲染容器内应用列表（空态/错误态给可读文案）。 */
    @SuppressLint("SetTextI18n")
    private fun renderContainerApps(apps: List<ContainerAppInfo>, error: String?) {
        llContainerApps.removeAllViews()
        if (error != null) {
            tvContainerEmpty.text = getString(R.string.vs_toast_engine_error, error)
            tvContainerEmpty.visibility = android.view.View.VISIBLE
            return
        }
        if (apps.isEmpty()) {
            tvContainerEmpty.text = getString(R.string.vs_container_empty)
            tvContainerEmpty.visibility = android.view.View.VISIBLE
            return
        }
        tvContainerEmpty.visibility = android.view.View.GONE
        apps.forEach { app -> llContainerApps.addView(buildContainerRow(app)) }
    }

    /** 渲染手机可添加应用列表（空态/错误态给可读文案）。 */
    @SuppressLint("SetTextI18n")
    private fun renderPhoneApps(apps: List<PhoneAppInfo>, error: String?) {
        llPhoneApps.removeAllViews()
        if (error != null) {
            tvPhoneEmpty.text = getString(R.string.vs_toast_engine_error, error)
            tvPhoneEmpty.visibility = android.view.View.VISIBLE
            return
        }
        if (apps.isEmpty()) {
            tvPhoneEmpty.text = getString(R.string.vs_phone_empty)
            tvPhoneEmpty.visibility = android.view.View.VISIBLE
            return
        }
        tvPhoneEmpty.visibility = android.view.View.GONE
        apps.forEach { app -> llPhoneApps.addView(buildPhoneRow(app)) }
    }

    /** 构建容器内应用行：图标 + 名称/包名/位置摘要 + 启动/定位/移除按钮。 */
    private fun buildContainerRow(app: ContainerAppInfo): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 8.dpToPx(), 0, 8.dpToPx())
        }

        // 上半部分：图标 + 文本
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(buildIconView(app.icon))
        top.addView(
            buildTextColumn(
                title = app.label,
                detail = "${app.packageName}\n${app.locationSummary}"
            )
        )
        row.addView(
            top,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        // 下半部分：按钮行
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        buttons.addView(buildSmallButton(getString(R.string.vs_btn_launch)) { onLaunchClicked(app) })
        buttons.addView(buildSmallButton(getString(R.string.vs_btn_location)) { onLocationClicked(app) })
        buttons.addView(buildSmallButton(getString(R.string.vs_btn_remove)) { onRemoveClicked(app) })
        row.addView(
            buttons,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 4.dpToPx() }
        )
        return row
    }

    /** 构建手机应用行：图标 + 名称/包名 + 「添加」按钮。 */
    private fun buildPhoneRow(app: PhoneAppInfo): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 8.dpToPx(), 0, 8.dpToPx())
        }
        row.addView(buildIconView(app.icon))
        row.addView(buildTextColumn(title = app.label, detail = app.packageName))
        row.addView(
            buildSmallButton(getString(R.string.vs_btn_add)) { onAddClicked(app) },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = 8.dpToPx() }
        )
        return row
    }

    /** 构建应用图标视图（44dp，图标缺失时留空不崩溃）。 */
    private fun buildIconView(icon: Drawable?): ImageView {
        val size = 44.dpToPx()
        return ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginEnd = 12.dpToPx()
            }
            setImageDrawable(icon)
            contentDescription = getString(R.string.vs_app_icon_desc)
        }
    }

    /** 构建两行文本列（标题 + 详情）。 */
    private fun buildTextColumn(title: String, detail: String): LinearLayout {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(
            TextView(this).apply {
                text = title
                textSize = 16f
                setTextColor(
                    androidx.core.content.ContextCompat.getColor(context, android.R.color.primary_text_light)
                )
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        column.addView(
            TextView(this).apply {
                text = detail
                textSize = 12f
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        return column
    }

    /** 构建小型操作按钮。 */
    private fun buildSmallButton(text: String, onClick: () -> Unit): MaterialButton {
        return MaterialButton(this).apply {
            this.text = text
            isAllCaps = false
            setOnClickListener { onClick() }
        }
    }

    // ---------- 操作（全部后台执行，失败给可读提示） ----------

    /** 添加应用到容器：installPackageAsUser，成功后刷新列表。 */
    private fun onAddClicked(app: PhoneAppInfo) {
        executor.execute {
            val result: InstallResult = try {
                BlackBoxCore.get().installPackageAsUser(app.packageName, ContainerSpace.DEFAULT_USER_ID)
            } catch (t: Throwable) {
                InstallResult().installError(t.message ?: t.javaClass.name)
            }
            mainHandler.post {
                if (result.success) {
                    Toast.makeText(
                        this,
                        getString(R.string.vs_toast_install_success, app.label),
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        this,
                        getString(
                            R.string.vs_toast_install_failed,
                            result.msg ?: getString(R.string.vs_unknown_error)
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                }
                loadLists()
            }
        }
    }

    /** 启动容器内应用：launchApk，失败给可读提示。 */
    private fun onLaunchClicked(app: ContainerAppInfo) {
        executor.execute {
            val ok: Boolean = try {
                BlackBoxCore.get().launchApk(app.packageName, ContainerSpace.DEFAULT_USER_ID)
            } catch (t: Throwable) {
                false
            }
            mainHandler.post {
                if (!ok) {
                    Toast.makeText(
                        this,
                        getString(
                            R.string.vs_toast_launch_failed,
                            app.label
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    /** 移除容器内应用：确认弹窗 + uninstallPackageAsUser，成功后刷新列表。 */
    private fun onRemoveClicked(app: ContainerAppInfo) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.vs_dialog_remove_title)
            .setMessage(getString(R.string.vs_dialog_remove_message, app.label))
            .setPositiveButton(R.string.vs_btn_remove) { _, _ ->
                executor.execute {
                    try {
                        BlackBoxCore.get().uninstallPackageAsUser(
                            app.packageName,
                            ContainerSpace.DEFAULT_USER_ID
                        )
                    } catch (_: Throwable) {
                        // 引擎异常按移除失败处理
                        mainHandler.post {
                            Toast.makeText(
                                this,
                                getString(
                                    R.string.vs_toast_remove_failed,
                                    app.label
                                ),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        return@execute
                    }
                    VirtualSpacePrefs.clearLocation(this, app.packageName)
                    mainHandler.post {
                        Toast.makeText(
                            this,
                            getString(R.string.vs_toast_remove_success, app.label),
                            Toast.LENGTH_SHORT
                        ).show()
                        loadLists()
                    }
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    /** 打开该应用的虚拟位置配置页。 */
    private fun onLocationClicked(app: ContainerAppInfo) {
        val intent = Intent(this, ContainerLocationActivity::class.java)
            .putExtra(ContainerLocationActivity.EXTRA_PACKAGE, app.packageName)
            .putExtra(ContainerLocationActivity.EXTRA_LABEL, app.label)
        startActivity(intent)
    }

    override fun onResume() {
        super.onResume()
        // 从位置配置页返回时刷新摘要；引擎未就绪时跳过（onCreate 已降级）
        if (FakeGpsApplication.isEngineReady()) {
            loadLists()
        }
    }
}
