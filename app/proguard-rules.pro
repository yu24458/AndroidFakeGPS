# 虚拟定位 App 未启用混淆（release isMinifyEnabled=false），此文件仅保留规则骨架。
# 如未来开启混淆，需确保以下类不被裁剪：
-keep class com.shaoye.fakegps.MockLocationService { *; }
-keep class com.shaoye.fakegps.Prefs { *; }
