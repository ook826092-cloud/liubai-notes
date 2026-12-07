<img src="assets/icon.png" width="88" align="right" alt="留白">

# 留白

Android 上的一本备忘录。打开就写，关掉不用管，不会丢东西。

对着 iOS 备忘录的观感和手感做，不发明新交互。包名 `com.liubai.notes`，Android 8.0 起，只发 arm64。

## 三条铁律

1. **丢数据是死刑。** 没有「保存」按钮：输入 400ms 落库，切后台、锁屏、被杀前各补一次；数据库永不做破坏性迁移。
2. **不发明样式。** 颜色、字号、行高、圆角全按开发文档的表来，代码里不许出现来路不明的新色值。
3. **三条尺子量所有功能。** 打开快、写字不卡、找得到。破一条，功能不上。

## 现在到哪了

0.1 骨架，能装能写，离「能用」还有距离：

- [x] 三屏：文件夹 / 备忘录 / 编辑器
- [x] 400ms 自动保存，返回前强制落盘
- [x] Room 数据层、软删除与最近删除恢复
- [x] 桌面快捷方式：新建 / 搜索 / 最近删除
- [ ] 清单、图片、搜索
- [ ] 备份导出

## 技术栈

| 层 | 选型 |
| --- | --- |
| 语言 / UI | Kotlin 2.4.21 + Jetpack Compose（BOM 2026.12.00）+ mochi-compose |
| 数据 | Room 2.8.1；SQLite 用 requery fork；搜索 FTS5 + simple 分词 |
| 构建 | AGP 9.5.3 / Gradle 9.9.3，compileSdk 37.1 / targetSdk 36 / minSdk 26 |
| 后续 | 0.2 起 Markdown 阅读用 markstream；0.7 起网页块用 Flutter |

选型理由、视觉规格、交互细节、数据表、路线图，全在 [开发文档](docs/留白-开发文档.md)。

## 构建

**不在本地编译，只在 GitHub Actions 上构建。** 推 `v*` 标签才打包发 Release。

```bash
git tag v0.1.0
git push origin v0.1.0
```

产物：`Liubai-0.1.0.apk`，release 签名。

> GitHub 上传 Release 资产时会把文件名里的中文剥掉（`留白-x.apk` 会变成 `-x.apk`），所以仓库里用 ASCII 名，发给人的时候再叫 `留白-x.y.z.apk`。
签名走仓库 Secrets：`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`。

## 目录

```
app/src/main/java/com/liubai/notes/
  ui/home       文件夹
  ui/notes      列表 / 最近删除
  ui/editor     编辑器
  data          Room 实体、DAO、数据库
  ui/theme      颜色、字号、主题
docs/           开发文档
```

## 协议

**AGPL-3.0**，见 [LICENSE](LICENSE)。

可以随便用、随便改，改了要开源；架成服务给别人用，也得把源码放出来。选它是因为要移植同样用 AGPL 的项目做法（网页查看器参考 Kelivo、裁剪交互参考 rikkahub），协议对等才名正言顺。

## 参考

- [mochi-compose](https://github.com/Feice11/mochi-compose)：iOS 风格的 Compose 组件
- [simple](https://github.com/wangfenjin/simple)：SQLite FTS5 中文分词
- [requery/sqlite-android](https://github.com/requery/sqlite-android)：自带新版 SQLite 的 Android 封装
