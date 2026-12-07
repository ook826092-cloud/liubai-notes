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
        // rikkahub fork 的 requery sqlite-android 只发在 JitPack：带 FTS5，搜索要用
        maven("https://jitpack.io")
    }
}

rootProject.name = "Liubai"
include(":app")
// Flutter 整页模块（浏览器、Markdown 阅读）：add-to-app，CI 先跑 flutter pub get 生成 .android 工程
evaluate(new File(settingsDir, "flutter/.android/include_flutter.groovy"))
