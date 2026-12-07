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
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        // rikkahub fork 的 requery sqlite-android 只发在 JitPack：带 FTS5，搜索要用
        maven("https://jitpack.io")
        // Flutter engine 构件（io.flutter:*）
        maven("https://storage.googleapis.com/download.flutter.io")
    }
}

rootProject.name = "Liubai"
include(":app")
// Flutter 整页模块（浏览器、Markdown 阅读）：add-to-app，CI 先跑 flutter pub get 生成 .android 工程
apply(from = File(settingsDir, "flutter/.android/include_flutter.groovy"))
