# 留白

一个照着 iOS 备忘录做的 Android 记事本。打开就能写，关掉不用管，不会丢东西。

- 包名：`com.liubai.notes`
- 技术栈：Kotlin + Jetpack Compose + mochi + Room
- 最低系统：Android 8.0（API 26）
- 只出 arm64 包

## 文档

- [开发文档](docs/留白-开发文档.md) —— 视觉规格、交互规格、功能规格、数据模型、路线图

## 发版规则

1. push `main` 不构建。
2. 只有推 tag `v*` 才构建并发 Release。
3. 版本号每个 tag 递增，Release 标题等于 versionName。
4. 交付文件名用中文：`留白-0.1.0.apk`。
