# 留白 CI 流程方案

版本 v1.0 · 2026-12-07

这份文档定死「代码从提交到能被信任」这条路上，每一步由谁负责、跑什么命令、什么情况算失败。

---

## 0. 一句话原则

**检查不过就红，不做只报告不拦的摆设。**

流水线绿了不代表没问题，只代表这次没踩到已知的坑。红了一定有问题。

---

## 1. 现状：三条流水线

| 流水线 | 文件 | 触发 | 干什么 |
| --- | --- | --- | --- |
| 检查 | `.github/workflows/check.yml` | 每次 push 到任意分支 | 编译、单元测试、静态检查 |
| 代码扫描 | `.github/workflows/codeql.yml` | push main、PR、每周一凌晨 | CodeQL 语义分析 |
| 发布 | `.github/workflows/release.yml` | 推 `v*` tag，或手动触发 | 打包、签名、发 Release |

**三者互不干扰。** 检查流水线永远不打包，发布流水线永远不跑检查——各自只干一件事，谁红了就是谁的问题。

---

## 2. 分层设计

按「越靠前越快」排。能在三十秒内报错的，绝不拖到五分钟。

### 第一层：每次 push 必跑（目标 6 分钟内）

| 步骤 | 命令 | 失败意味着 |
| --- | --- | --- |
| 编 Kotlin | `gradle :app:compileReleaseKotlin` | 语法、类型、依赖解析有错 |
| 扫版本判断 | `grep Build.VERSION.SDK_INT` | 有人在写降级分支（最低 33，不需要） |
| 单元测试 | `gradle :app:testReleaseUnitTest` | 逻辑错了 |
| Detekt | `gradle :app:detekt` | Kotlin 代码质量不合规 |
| Android Lint | `gradle :app:lintRelease` | Android 平台用法有问题 |

### 第二层：跟第一层并行（Flutter 目录有内容时）

| 步骤 | 命令 | 失败意味着 |
| --- | --- | --- |
| 拉依赖 | `flutter pub get --enforce-lockfile` | 依赖锁文件对不上 |
| 静态检查 | `flutter analyze --fatal-infos` | Dart 代码有问题（info 级别也算） |
| 测试 | `flutter test` | Dart 逻辑错了 |

**Flutter 层为什么必须有**（依据《留白-开发文档》2.8 条）：项目要搬 Kelivo 的浏览器和 markstream 阅读页，一万多行 Dart 代码。这块不受 Kotlin 工具链管辖，Lint 和 Detekt 一个字都看不懂。没有这一层，Dart 那边等于完全裸奔。

Flutter 版本 **3.44.9 pin 死**，跟文档 3.1 一致。缓存打开，否则每次都要重下 SDK，白白多花两分钟。

**现在状态**：`flutter/` 目录已有 `pubspec.yaml` 和 `analysis_options.yaml`，但浏览器和 markstream 还没搬进来。CI 这一层按「目录存在且有测试就跑」接上，代码一进来自动开始检查，不用再改流水线。

### 第三层：每周一次（深夜）

| 步骤 | 什么时候 | 为什么放这儿 |
| --- | --- | --- |
| CodeQL 全量分析 | 每周一凌晨 | 一次几分钟，跟 push 抢时间不值 |
| 依赖漏洞扫描 | 每周一凌晨 | 新漏洞随时公布，跟代码改动无关 |

CodeQL 在 push 时也跑，但只跑增量；定时那次跑全量，兜住规则库更新带来的新问题。

---

## 3. 静态检查的分工

四样工具，各管一段，不许互相替代。

| 工具 | 管什么 | 看不懂什么 |
| --- | --- | --- |
| 编译器 | 语法、类型、符号解析 | 逻辑对不对 |
| Android Lint | 资源泄漏、权限、API 弃用、Compose 重组问题、缺翻译 | Kotlin 写法好坏 |
| Detekt | Kotlin 复杂度、坏味道、空 catch、`!!`、不可达代码、命名 | Android 平台规则 |
| ktlint | 缩进、空格、import 顺序、行尾空白 | 一切逻辑问题 |
| CodeQL | 数据流：空指针从哪来、资源在哪没关 | 代码风格 |

**Detekt 用 2.0.0。** 官方写明这套版本就是对着 Kotlin 2.4.10 / Gradle 9.9.3 / AGP 9.5.3 编的，跟我们的矩阵完全一致。1.23.8 跑在 Kotlin 2.4 上是硬撑。

**ktlint 用命令行跑，不加 Gradle 插件。** 原因是插件会往构建脚本里塞东西，而格式检查和构建本来就该分开。命令行版本换版本只要改一个 URL。

---

## 4. 存量与增量：不许一刀切

历史问题一次性修不完，也不能因为修不完就永远不设门禁。

**做法：**

1. 第一次全量跑，把结果存成基线文件（Detekt 的 `baseline.xml`、ktlint 的 `.editorconfig` 例外清单）。
2. 基线里的问题**冻结**，不再新增。
3. 新代码触发同类问题，**直接红**。
4. 每次顺手改掉几条基线里的，基线只会越来越小。

**为什么不能「全部当错误」**：一上来就红几百条，人会直接忽略整个检查，最后连新问题一起忽略。也不能「全部只警告」，那等于没装。

---

## 5. OCR 的位置：放本地，不进 CI

Open Code Review（`alibaba/open-code-review`）分两半：

**纯机器的一半**——选哪些文件要审、排除构建产物、按文件类型匹配规则、生成 diff。这些不碰模型，`ocr delegate preview` 和 `ocr delegate rule` 两个命令就够，**零密钥**。

**要模型的一半**——真正读代码判断「这行有没有毛病」。

**结论：不放进 CI。** 因为 CI 里没有能当宿主的东西，让它自己调模型就要长期养一个 key，一次评审几毛钱，日积月累不值。

**放进本地流程**，改完代码、提交之前：

```bash
ocr delegate preview --format json     # 这次改了哪些文件，哪些不该审
ocr delegate rule --format json <文件> # 每个文件该守哪些规则
```

拿到清单和规则，由我逐条对着看，看完再提交。全程零成本。

**已知限制**：它要求 git ≥ 2.41，这台云主机是 2.34.1，会打警告但两个命令都能跑。GitHub 的机器上是 2.4x，没问题。

---

## 6. 门禁规则

| 检查 | 现在 | 目标 |
| --- | --- | --- |
| 编译 | 拦 | 拦 |
| 单元测试 | 拦 | 拦 |
| Detekt | 拦（`maxIssues: 0`） | 拦 |
| Android Lint | 只拦 error | error + warning 都拦（建完基线后） |
| ktlint | 未接 | 拦（建完基线后） |
| CodeQL | 只报告 | 稳定后设严重级别门槛 |
| Flutter analyze | 未接 | 拦（`--fatal-infos`） |

**「拦」的意思**：这一步失败，整条流水线红，代码不算通过。

---

## 7. 报告与产物

每次跑完，三份报告留档三十天：

| 报告 | 路径 |
| --- | --- |
| 单元测试 | `app/build/reports/tests/` + `app/build/test-results/` |
| Detekt | `app/build/reports/detekt/` |
| Lint | `app/build/reports/lint-results-*.html` |

CodeQL 的结果不进 artifact，直接进仓库的 **Security → Code scanning**，一条一条列，带文件、行号、完整调用链。

**APK 不进检查流水线。** 要包就走发布线，那边才管签名和 Release。

---

## 8. 不做什么

- **不在云主机装 Android SDK。** 本地编不了就是编不了，编译一律交给 CI。
- **不因为「怕红」关规则。** 规则有问题就调阈值，不整条关掉。
- **不追求规则数量。** 四样工具加起来几百条规则够用了，再加第五第六套只会多几百条误报。
- **不在 push 时跑插桩测试。** 模拟器启动就要一两分钟，等 Flutter 模块搬完、真有 UI 要测了，放夜间。
- **不用 AI 评审替代规则检查。** AI 抓不到格式和结构问题，规则工具也读不懂意图，两边不重叠。

---

## 9. 验收标准

一条代码改动，要满足下面全部才算「可以进 main」：

1. 编得过。
2. 单元测试全绿，新增逻辑有对应测试。
3. Detekt 零问题。
4. Lint 零 error（建完基线后零新增 warning）。
5. ktlint 零格式问题（建完基线后）。
6. CodeQL 没有高危项。
7. 有 Flutter 改动时，`flutter analyze` 零问题、`flutter test` 全绿。

七条，缺一条就是红。
