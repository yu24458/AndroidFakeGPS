package com.shaoye.fakegps

import android.app.Application
import android.content.Context
import android.util.Log
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.configuration.ClientConfiguration

/**
 * 宿主 Application：完成 BlackBox 虚拟引擎初始化。
 *
 * - attachBaseContext 中调用 [BlackBoxCore.doAttachBaseContext]（引擎要求最早的初始化时机，
 *   宿主进程与容器 stub 进程都会执行本方法，引擎内部自行区分进程类型）；
 * - onCreate 中调用 [BlackBoxCore.doCreate]（启动引擎服务进程连接）；
 * - 全程 try/catch：初始化失败不崩溃，置 [engineReady] = false 并记录错误信息，
 *   UI 层（虚拟空间入口/管理页）据此展示可读中文提示。
 */
class FakeGpsApplication : Application() {

    companion object {
        private const val TAG = "FakeGpsApplication"

        /** attachBaseContext 是否成功 */
        @Volatile
        private var attached: Boolean = false

        /** doCreate 是否成功 */
        @Volatile
        private var created: Boolean = false

        /** 初始化失败原因（成功时为 null） */
        @Volatile
        private var initError: String? = null

        /** 引擎是否可用：宿主 UI 层据此决定虚拟空间入口是否可用。 */
        @JvmStatic
        fun isEngineReady(): Boolean = attached && created && initError == null

        /** 引擎初始化失败原因（成功时返回 null）。 */
        @JvmStatic
        fun engineErrorMessage(): String? = initError
    }

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        if (base == null) return
        try {
            BlackBoxCore.get().doAttachBaseContext(base, object : ClientConfiguration() {
                override fun getHostPackageName(): String = base.packageName
            })
            attached = true
        } catch (t: Throwable) {
            Log.e(TAG, "BlackBox 引擎初始化失败（attachBaseContext）", t)
            initError = t.message ?: t.javaClass.name
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (!attached) {
            // attach 阶段已失败，跳过 doCreate，避免二次异常
            return
        }
        try {
            BlackBoxCore.get().doCreate()
            created = true
        } catch (t: Throwable) {
            Log.e(TAG, "BlackBox 引擎初始化失败（doCreate）", t)
            initError = t.message ?: t.javaClass.name
        }
    }
}
