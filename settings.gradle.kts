pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
    }
}

rootProject.name = "MyTV-IPTV"

include(":core:data")
include(":core:util")
include(":core:designsystem")
include(":tv")
// 手机版暂停：当前无需求，暂不参与构建/发布（代码保留）。需要时取消注释即可恢复。
// include(":mobile")
include(":ijkplayer-java")
include(":allinone")

val mediaSettingsFile = file("../media/core_settings.gradle")
if (mediaSettingsFile.exists()) {
    (gradle as ExtensionAware).extra["androidxMediaModulePrefix"] = "media3:"
    apply(from = mediaSettingsFile)
}

// 内嵌 Node.js 聚合服务（nodejs-mobile 运行时 + akiralereal/iptv）
include(":node-service")