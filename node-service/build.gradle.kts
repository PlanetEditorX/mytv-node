plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

/**
 * 内嵌 Node.js 运行时（nodejs-mobile 18.20.4，MIT）+ akiralereal/iptv 聚合服务（GPL-3.0）。
 *
 * 依赖目录由 scripts/fetch-deps.sh 准备：
 *   third_party/nodejs-mobile/bin/<abi>/libnode.so      预编译 Node 运行时
 *   third_party/nodejs-mobile/include/node/…            Node 头文件
 *   third_party/iptv-project/                           akiralereal/iptv 源码
 */
val nodeRuntimeDir = rootProject.layout.projectDirectory.dir("third_party/nodejs-mobile")
val iptvProjectDir = rootProject.layout.projectDirectory.dir("third_party/iptv-project")
val nodeAssetsDir = layout.buildDirectory.dir("generated/nodeAssets")

/**
 * APK 内依赖树对应的上游版本（third_party/UPSTREAM.json 的 version）。
 *
 * 导入引擎时界面上要显示「建议导入这个版本」，因为依赖是按它铺的；
 * 用户导入更新的源码可能缺依赖，导入会被拒绝。
 */
val engineCompatVersion: String = runCatching {
    val json = rootProject.file("third_party/UPSTREAM.json").readText()
    Regex("\"version\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.get(1).orEmpty()
}.getOrDefault("")

/**
 * 把聚合引擎的依赖树（node_modules）打成 assets/node-deps.zip。
 *
 * APK 只带依赖，不带任何服务端业务源码：源码由用户在「聚合服务状态」里导入
 * （zip 或仓库地址）。这样包里没有内容源，也没有可执行的服务端代码。
 */
val packNodeDeps by tasks.registering(Zip::class) {
    description = "打包 node_modules 依赖到 assets/node-deps.zip"
    val src = iptvProjectDir.dir("node_modules").asFile
    onlyIf { src.isDirectory }
    from(iptvProjectDir.asFile) {
        include("node_modules/**")
        exclude("**/node_modules/.cache/**", "**/*.map")
    }
    archiveFileName.set("node-deps.zip")
    destinationDirectory.set(nodeAssetsDir)
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true

    // 清掉旧版打包留下的 nodejs-project.zip，避免升级后 APK 里还残留内置源码
    doFirst {
        nodeAssetsDir.get().asFile.listFiles()?.forEach { it.deleteRecursively() }
    }
}

android {
    namespace = "com.mytvnode.node"
    compileSdk = libs.versions.compileSdk.get().toInt()
    ndkVersion = "27.2.12479018"

    defaultConfig {
        minSdk = 23

        // 依赖树对应的上游版本，UI 用来提示「建议导入同版本源码」
        buildConfigField("String", "ENGINE_COMPAT_VERSION", "\"$engineCompatVersion\"")

        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DNODE_LIB_DIR=${nodeRuntimeDir.dir("bin").asFile.absolutePath}",
                    "-DNODE_INCLUDE_DIR=${nodeRuntimeDir.dir("include").asFile.absolutePath}",
                )
                cppFlags += "-std=c++17"
            }
        }

        ndk {
            // nodejs-mobile 只提供这两个 ABI 的预编译库；x86_64 供模拟器调试用可按需打开
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    sourceSets["main"].jniLibs.srcDir(nodeRuntimeDir.dir("bin"))
    sourceSets["main"].assets.srcDir(nodeAssetsDir)

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        // libnode.so 有 60MB+，压缩进 APK 更省下载体积，安装时由系统解压
        jniLibs.useLegacyPackaging = true
    }
}

tasks.named("preBuild") {
    dependsOn(packNodeDeps)
}

dependencies {
    implementation(libs.androidx.core.ktx)
}
