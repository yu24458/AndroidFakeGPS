plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.shaoye.fakegps"
    // AGP 7.4.2 官方支持的最高 compileSdk 为 33；FOREGROUND_SERVICE_LOCATION 等
    // 新常量仅出现在 Manifest 层级字符串，compileSdk 33 足够
    compileSdk = 33

    defaultConfig {
        applicationId = "com.shaoye.fakegps"
        minSdk = 26
        // BlackBox 虚拟引擎官方建议宿主 targetSdk ≤ 28 以获得最佳兼容性
        // （Android 12+ 的 PendingIntent 可变性/导出组件等限制会影响引擎内部 stub 组件）
        targetSdk = 28
        versionCode = 2
        versionName = "2.0.0"
    }

    buildTypes {
        release {
            // 使用 debug 签名，保证 CI 产出的 release/apk 均可直接安装
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        // 引擎模块自带大量旧式代码，宿主模块不额外阻塞 lint
        abortOnError = false
    }
}

dependencies {
    // AndroidX 版本随 Kotlin 1.7.10 降级（1.13.x/1.7.0 的元数据版本高于 1.7 编译器可读范围）
    implementation("androidx.core:core-ktx:1.9.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.8.0")

    // BlackBox 虚拟引擎（源码原样移植，见 Bcore/ 与 android-mirror/ 模块及 LICENSE-BlackBox.txt）
    implementation(project(":Bcore"))

    testImplementation("junit:junit:4.13.2")
}
