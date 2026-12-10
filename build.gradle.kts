import com.android.build.gradle.internal.api.BaseVariantOutputImpl
import com.android.build.gradle.internal.dsl.BaseAppModuleExtension
import com.android.build.gradle.tasks.PackageAndroidArtifact
import java.io.FileInputStream
import java.util.Properties

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

val keystorePropertiesFile = rootProject.file("key.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

allprojects {
    // CI 里没有发布 keystore 时，release 构建退到 debug 签名，产物仍可安装；
    // 只有本地/构建机带 keystore 或 Actions 注入 SIGNING_KEYSTORE_BASE64 时才用正式签名。
    val configuredKeystore = rootProject.file(
        System.getenv("KEYSTORE") ?: keystoreProperties.getProperty("storeFile") ?: "keystore.jks"
    )
    val localKeystore = rootProject.file("keystore.jks")
    // CI 里 restore step 验过 keystore 证书后会传 -PreleaseSigning=true。
    // 不能只靠文件存在判定或环境变量：Gradle daemon 会缓存启动时的环境，
    // 后写入的 FORCE_RELEASE_SIGNING 在配置阶段可能读不到，明明密钥已恢复却静默走 debug 签名。
    // 命令行 -P 属性一定进得了配置阶段，优先级最高。
    val hasReleaseKeystore = findProperty("releaseSigning") == "true" ||
        System.getenv("FORCE_RELEASE_SIGNING") == "true" ||
        configuredKeystore.exists() || localKeystore.exists()
    val releaseKeystore = if (configuredKeystore.exists()) configuredKeystore else localKeystore

    val appConfig: BaseAppModuleExtension.() -> Unit = {
        signingConfigs {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                    ?: keystoreProperties.getProperty("storePassword")
                keyAlias = System.getenv("KEY_ALIAS") ?: keystoreProperties.getProperty("keyAlias")
                keyPassword =
                    System.getenv("KEY_PASSWORD") ?: keystoreProperties.getProperty("keyPassword")
            }
        }

        applicationVariants.all {
            outputs.all {
                val ver = defaultConfig.versionName
                val minSdk = defaultConfig.minSdk
                val abi = filters.find { it.filterType == "ABI" }?.identifier ?: "all"
                val flavor = productFlavors.joinToString("-") { it.name }

                (this as BaseVariantOutputImpl).outputFileName =
                    "mytv-android-${project.name}-$ver-${abi}-sdk$minSdk-${flavor}.apk"
            }
        }
    }

    extra["appConfig"] = appConfig
    extra["hasReleaseKeystore"] = hasReleaseKeystore

    tasks.withType<PackageAndroidArtifact>().configureEach {
        doLast {
            val outputDir = outputDirectory.get().asFile
            val targetDir = file("$outputDir/../../release")

            if (!targetDir.exists()) targetDir.mkdirs()

            outputDir.listFiles { file -> file.extension == "apk" }?.forEach { apkFile ->
                apkFile.copyTo(file("${targetDir}/${apkFile.name}"), overwrite = true)
            }
        }
    }
}