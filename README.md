# 留白

一个照着 iOS 备忘录做的 Android 记事本。打开就能写，关掉不用管，不会丢东西。

- 包名：`com.liubai.notes`
- 技术栈：Kotlin + Jetpack Compose + mochi + Room；整页模块用 Flutter（浏览器、Markdown 阅读）
- 最低系统：Android 8.0（API 26）
- 只出 arm64 包

## 文档

- [开发文档](docs/留白-开发文档.md) —— 视觉规格、交互规格、功能规格、数据模型、路线图

## 发版规则

1. push `main` 不构建。
2. 只有推 tag `v*` 才构建并发 Release。
3. 版本号每个 tag 递增，Release 标题等于 versionName。
4. 交付文件名用中文：`留白-0.1.0.apk`。

## 开源协议

**AGPL-3.0**，见 [LICENSE](LICENSE)。

简单说人话：你可以随便用、随便改，但改了要开源；把它架成服务给别人用，也得把源码放出来。

这么选的原因：项目里会移植一些同样用 AGPL-3.0 的开源项目的做法（网页查看器参考 Kelivo、裁剪页交互参考 rikkahub），协议对等才名正言顺；也顺手挡住那种扒下来改个名字就上架的行为。

现有依赖的协议都兼容：Apache-2.0、MIT、BSD-2/3、MPL 那批松协议，跟 AGPL 不冲突。
