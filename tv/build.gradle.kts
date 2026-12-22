import com.android.build.gradle.internal.dsl.BaseAppModuleExtension
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.sentry.android.gradle)
}

// 版本号从 CI tag 注入（build.yml: v1.0.1 → APP_VERSION_NAME=1.0.1 / APP_VERSION_CODE=10001）。
// 只认 x.y[.z...] 的纯数字版本，非法值一律忽略，避免 tag 里的杂字符进了 Android 版本字段。
// 本地直编（没设环境变量）回退到开发版 1.0.0；之前硬编码导致装了 v1.0.1 仍报 1.0.0，
// 应用永远检测到"有新版本"，更新死循环。
val appVersionName = System.getenv("APP_VERSION_NAME")
    ?.takeIf { Regex("""^\d+(\.\d+)+$""").matches(it) }
    ?: "1.0.0"
val appVersionCode = System.getenv("APP_VERSION_CODE")?.toIntOrNull()
    ?: appVersionName.split(".").fold(0) { acc, part -> acc * 100 + part.toInt() }

android {
    @Suppress("UNCHECKED_CAST")
    apply(extra["appConfig"] as BaseAppModuleExtension.() -> Unit)

    namespace = "top.yogiczy.mytv.tv"
    compileSdk = libs.versions.compileSdk.get().toInt()
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.mytvnode.app"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = appVersionCode
        versionName = appVersionName
        vectorDrawables {
            useSupportLibrary = true
        }

        buildConfigField("String", "SENTRY_DSN", "\"${getProperty("sentry.dsn") ?: ""}\"")
        // X5 内核直链：构建时 -Px5.coreUrl=... 或 CI secret 注入；空则退回腾讯 TBS 下发
        buildConfigField("String", "X5_CORE_URL", "\"${getProperty("x5.coreUrl") ?: ""}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // 没有发布 keystore（例如公开 CI）时用 debug 签名，避免 PackageApplication
            // 因 storeFile 不存在直接失败；产物可安装，但不是正式签名。
            signingConfig = signingConfigs.getByName(
                if (rootProject.extra["hasReleaseKeystore"] as Boolean) "release" else "debug",
            )

            // 和 splits 的 include 保持一致：第三方 AAR 自带 x86/armeabi 的 so，
            // 不挡掉的话 universal 包会白背 35MB
            ndk {
                abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a"))
            }
        }
    }

    sourceSets {
        getByName("main") {
            jniLibs.srcDirs("jniLibs")
        }
        // 发布包内置 X5 内核（third_party/x5core/x5core.apk）：全新设备开箱即用，
        // 不依赖腾讯服务端给盒子下发。debug 包不内置，省一次 42MB 装机传输。
        getByName("release") {
            assets.srcDir("$rootDir/third_party/x5core")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    flavorDimensions += listOf("version")
    productFlavors {
        create("original") {
            dimension = "version"
        }

        create("disguised") {
            dimension = "version"
            applicationId = "com.chinablue.tv"
        }
    }

    // 32/64 位分包：内嵌 Node 运行时单 ABI 就近 50MB，全量包 145MB。
    // 同时产出 universal 包（拿来直接装、不用判断设备架构），
    // 以及 arm64-v8a / armeabi-v7a 两个分包（体积砍掉一半以上）。
    splits {
        abi {
            isEnable = true
            isUniversalApk = true
            reset()
            include("armeabi-v7a", "arm64-v8a")
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation.base)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.kotlinx.serialization)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.androidx.material.icons.extended)

    // 播放器
    val mediaSettingsFile = file("../../media/core_settings.gradle")
    if (mediaSettingsFile.exists()) {
        implementation(project(":media3:lib-exoplayer"))
        implementation(project(":media3:lib-exoplayer-hls"))
        implementation(project(":media3:lib-exoplayer-rtsp"))
        implementation(project(":media3:lib-exoplayer-dash"))
        implementation(project(":media3:lib-ui"))
    } else {
        implementation(libs.androidx.media3.exoplayer)
        implementation(libs.androidx.media3.exoplayer.hls)
        implementation(libs.androidx.media3.exoplayer.rtsp)
        implementation(libs.androidx.media3.exoplayer.dash)
        implementation(libs.androidx.media3.ui)
    }

    implementation("com.github.CarGuo.GSYVideoPlayer:gsyvideoplayer-java:v10.0.0")
    implementation("com.github.CarGuo.GSYVideoPlayer:gsyvideoplayer-ex_so:v10.0.0")

    // 二维码
    implementation(libs.qrose)

    implementation(libs.coil.compose)
    implementation(libs.coil.svg)

    implementation(libs.okhttp)
    implementation(libs.androidasync)

    implementation(libs.tinypinyin)

    implementation(project(":core:data"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:util"))
    implementation(project(":allinone"))
    // 内嵌 Node.js 聚合服务
    implementation(project(":node-service"))
    // implementation(project(":tbsx5"))

    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar", "*.jar"))))

    // 进程内替换系统 WebView 内核（免安装、免 root、不动系统分区）。
    // 本机 WebViewUpdateService 白名单只有 com.android.webview 一个包，走固件替换代价太大，
    // 这个库靠 Hook WebViewUpdateService / PackageManager 的 Binder 绕过去。
    implementation("io.github.jonanorman.android.webviewup:core:0.1.0")
    implementation("io.github.jonanorman.android.webviewup:download-source:0.1.0")

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
}

sentry {
    org.set("yogiczy")
    projectName.set("mytv-android")
    authToken.set(getProperty("sentry.auth_token") ?: System.getenv("SENTRY_AUTH_TOKEN"))
    ignoredBuildTypes.set(setOf("debug"))
    autoUploadProguardMapping = false
}

fun getProperty(key: String): String? {
    val propertiesFile = rootProject.file("local.properties")
    if (propertiesFile.exists()) {
        val properties = Properties()
        properties.load(FileInputStream(propertiesFile))

        return properties.getProperty(key)
    }

    return null
}
