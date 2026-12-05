package com.shaoye.fakegps

/**
 * 虚拟空间（BlackBox 容器）共享常量。
 */
object ContainerSpace {

    /**
     * 容器内默认用户 ID（BlackBox 的 doCreate 默认创建 userId = 0 的用户）。
     * 安装/启动/位置配置均针对该用户操作。
     */
    const val DEFAULT_USER_ID = 0
}
