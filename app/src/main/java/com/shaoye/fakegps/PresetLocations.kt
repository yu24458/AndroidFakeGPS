package com.shaoye.fakegps

/**
 * 内置快捷位置列表。
 *
 * 第一项必须为浪潮大厦：北京市海淀区西北旺东路10号院东区20号
 * 精确坐标 40.043488, 116.280991（单元测试有精确断言）。
 */
object PresetLocations {

    val ALL: List<TargetPoint> = listOf(
        TargetPoint(
            latitude = 40.043488,
            longitude = 116.280991,
            name = "浪潮大厦",
            address = "北京市海淀区西北旺东路10号院东区20号"
        ),
        TargetPoint(
            latitude = 39.908823,
            longitude = 116.397470,
            name = "天安门",
            address = "北京市东城区东长安街"
        ),
        TargetPoint(
            latitude = 31.233568,
            longitude = 121.490317,
            name = "上海外滩",
            address = "上海市黄浦区中山东一路"
        ),
        TargetPoint(
            latitude = 23.106644,
            longitude = 113.324463,
            name = "广州塔",
            address = "广东省广州市海珠区阅江西路"
        ),
        TargetPoint(
            latitude = 22.547000,
            longitude = 114.059570,
            name = "深圳市民中心",
            address = "广东省深圳市福田区福中三路"
        ),
        TargetPoint(
            latitude = 30.259000,
            longitude = 120.156000,
            name = "杭州西湖·断桥",
            address = "浙江省杭州市西湖区北山街"
        ),
        TargetPoint(
            latitude = 30.659462,
            longitude = 104.081080,
            name = "成都春熙路",
            address = "四川省成都市锦江区"
        )
    )

    /** 默认目标（开启服务且无历史记录时使用）。 */
    val DEFAULT: TargetPoint = ALL[0]
}
