import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// 可选：给同学用的「共享授权会话」。
// 默认关闭，保证 Release / 日常构建使用每个人自己的会话。
// 只有显式设置 whq.useShared=true（或环境变量 WHQ_USE_SHARED=true）时，
// 才会把 local.properties 里的 whq.sharedCookie 写入 APK。
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val useSharedWhq = localProperties.getProperty("whq.useShared", "false").toBoolean() ||
    System.getenv("WHQ_USE_SHARED")?.toBoolean() == true
val whqSharedCookie = if (useSharedWhq) {
    localProperties.getProperty("whq.sharedCookie")
        ?: System.getenv("WHQ_SHARED_COOKIE")
        ?: ""
} else {
    ""
}
val whqSharedCookieEscaped = whqSharedCookie
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

// 可选：release 签名。存在 keystore.properties 时自动启用。
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.mju.campus"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mju.campus"
        minSdk = 26
        targetSdk = 35
        versionCode = 32
        versionName = "0.17.4"
        vectorDrawables { useSupportLibrary = true }
        buildConfigField("String", "WHQ_SHARED_COOKIE", "\"$whqSharedCookieEscaped\"")
    }

    signingConfigs {
        if (keystoreProperties.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.navigation:navigation-compose:2.8.4")

    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // 教务同步网络层
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // 校园地图（WebView 内核）
    implementation("androidx.webkit:webkit:1.11.0")

    // 扫一扫：只做二维码解码，相机用系统 Camera2，不引 CameraX
    implementation("com.google.zxing:core:3.5.3")

    // 小组件：用系统 RemoteViews，不再依赖 Glance。
    // Glance 1.1.1 做不了 Chronometer（倒计时）、previewLayout（真实预览）、
    // 精细圆角背景这三样，所以整个组件改成了 AppWidgetProvider + XML。
    // 详见 widget/NextClassWidget.kt 的类注释。

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
