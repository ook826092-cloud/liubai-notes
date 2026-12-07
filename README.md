# 留白

安卓上的备忘录，照 iPhone 苹果备忘录的样子和用法做。本地存储，不联网同步；网址导入和网页图片会联网。

## 这一版：0.3.0

2026-12-07 全部推倒重写，不保留旧版数据兼容。文档是规格，代码照文档写。

- 文件夹（二级嵌套）、笔记列表（分组、置顶、多选批量移动/删除）、最近删除（恢复、真删、30 天清理）
- 块编辑：标题/小标题/副标题/正文/等宽、项目符号/编号/核对清单、字符级粗斜下删、撤销、页内查找
- 附件：图片和任意文件块，外链图片
- 搜索：FTS5 + simple 分词，中文、拼音全拼、拼音首字母
- 导入：Markdown、文本、zip（带 manifest 的导出包可完整恢复附件）、网址
- 导出：全库 zip（可恢复）、单条 Markdown
- Flutter 整页：浏览器、Markdown 阅读
- 深链：`liubai://new`、`liubai://search`、`liubai://trash`

0.4 以后（电子书、扫描、涂鸦、录音、HTML 块、小应用）不在这一版，见《留白-开发文档》路线图。

## 技术

- minSdk 33（Android 13），targetSdk 37，仅 arm64-v8a
- Kotlin + Compose，mochi 主视觉，cupertino 补 iOS 控件与图标，miuix 出设置页与面包屑
- Flutter add-to-app 做浏览器与 Markdown 阅读两个整页
- Room + 自带 SQLite（FTS5）+ simple 分词器

## 构建

先在 `flutter/` 里跑 `flutter pub get` 生成 Android 工程，再用 Gradle 编 `:app`。CI 见 `.github/workflows/check.yml`。

## 许可

AGPL-3.0，见 LICENSE。第三方组件见 docs/THIRD_PARTY_LICENSES.md。
