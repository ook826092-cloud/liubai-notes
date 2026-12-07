# 留白 UI 设计规范

版本 v1.0 · 2026-12-07
适用：`com.liubai.notes` 0.1.x
依据：Apple Human Interface Guidelines（2025-12 版，含 Liquid Glass）、mochi-compose 0.3.0 官方中文文档与源码、iOS 26 备忘录实机界面。

---

## 0. 这份文档管什么

只管「长什么样、为什么这么长」。三件事分开写：

| 文档 | 管什么 |
|---|---|
| 本文 | 颜色、字体、间距、圆角、图标、材质、组件外观与状态、动效、触感、无障碍、文案 |
| `留白-界面规格.md` | 每一屏从上到下的元素、位置、数值、空态与交互 |
| `留白-组件与实现对照.md` | 每个视觉决定落到哪个 mochi 组件、哪个参数，0.3.0 里有没有 |

产品功能、数据表、搜索方案在 `留白-开发文档.md`。两边冲突时以本文为准（本文是视觉的最终裁决），但功能范围以开发文档为准。

三条铁律不变：三屏结构、不发明视觉、丢数据是死刑。本文所有规定都是这三条在视觉上的展开。

---

## 1. 设计原则

### 1.1 苹果的八条，我们只用得上四条

HIG《Design principles》（2026-06 重新收录）给了八条：Purpose（有意义）、Agency（让人按自己的方式做）、Responsibility（为人的利益行事）、Familiarity（建立在已知之上）、Flexibility（适配不同情境）、Simplicity（清晰直接）、Craft（在乎每个细节）、Delight（有人味）。

留白是个记笔记的工具，不是展示品。落到具体取舍上，只保留这四条作为最高优先级：

1. **Simplicity 清晰直接**：界面上每个元素都要能说出它为什么存在。说不出就删。这一条否决一切装饰。
2. **Familiarity 建立在已知之上**：用户已经在用苹果备忘录。形状、行高、标题折叠、左滑删除，全部照 iOS 系统列表的既有认知做，不做"我们觉得更好看"的改造。
3. **Craft 在乎细节**：行高差 2dp、圆角不连续、分隔线起点不齐，肉眼都能看出来。宁可少做一个页面，不做一个糙页面。
4. **Agency 让人按自己的方式做**：不弹无谓的确认，不锁流程。删错了能恢复，比反复问"确定吗"更体面。

Delight 不作为目标——记笔记的工具，让人忘记界面的存在才是成功。Responsibility 体现在数据上（不丢、不联网、不上传），不在视觉上。

### 1.2 三条不可违背的视觉纪律

- **不发明视觉**：所有颜色、字号、圆角、行高都来自本文 Token 或 mochi 组件默认值。页面里出现写死的 `Color(0xFF...)`、`fontSize = 19.sp`、`RoundedCornerShape(10.dp)`，一律算错。
- **不叠材料**：卡片就是卡片，玻璃只给浮在内容上的东西。卡片里套卡片、卡片上盖玻璃、正文堆阴影，都是错的。
- **一个页面只有一个视觉重点**：大标题、或者一处主操作。其余靠层级和留白分层，不靠加粗和上色。

---

## 2. 设计 Token

Token 是唯一可以写进代码的数值来源。任何页面需要新数值，先加到本节，再写代码。

### 2.1 字体

系统字体（SF Pro / 中文走系统黑体），不引入第三方字体。字号只允许取下面 7 个角色，对应 mochi `MochiTheme.textStyles`：

| 角色 | 字号 / 行高 | 字重 | 用途 | mochi 取值 |
|---|---|---|---|---|
| 大标题 | 34 / 41 | Bold | 页面顶部展开态标题 | `textStyles.largeTitle` |
| 导航标题 | 17 / 22 | Semibold | 折叠后的顶栏标题、对话框标题、分组小标题 | `textStyles.navTitle` |
| 编辑页标题 | 22 / 28 | Bold | 编辑页正文里的标题输入 | `textStyles.titleLarge.prominent()` |
| 正文 | 17 / 22 | Regular | 列表行标题、行尾值、按钮文字 | `textStyles.body` |
| 副标题 | 15 / 20 | Regular | 笔记摘要、行内次要说明 | `textStyles.subhead` |
| 说明 | 13 / 18 | Regular | 分组页脚、字数、状态胶囊 | `textStyles.footnote` |
| 极小 | 12 / 16 | Regular | 顶栏副标题（本项目 0.1 不用） | `textStyles.caption1` |

规则：

- **不许在页面里 `.copy(fontSize = ...)`**。需要更重就用 `.emphasized()` / `.prominent()`，那两只改字重不改字号。
- **只跟随系统大字号**，不做应用内字号开关。系统放大后行高自然增高，列表行最少 52dp 只是下限。
- **中文行高居中**：mochi 字阶已配置 `LineHeightStyle(Center)`，不要自己加 `padding` 去"调垂直居中"，会把图标和文字错开。
- 数字要等宽的地方（字数、日期时间）只加 `fontFeatureSettings = "tnum"`，不改字体。

### 2.2 颜色

颜色分两类：语义色（跟着深浅色自动变）和品牌色（只有一处用）。

**语义色（全部走 iOS 系统色，代码里取 `LocalIosPalette.current`，不写十六进制）**

| 用途 | iOS 语义 | 浅色 | 深色 | mochi 字段 |
|---|---|---|---|---|
| 页面底 | systemGroupedBackground | #F2F2F7 | #000000 | `palette.groupedBackground` |
| 卡片底 | secondarySystemGroupedBackground | #FFFFFF | #1C1C1E | `palette.secondaryGroupedBackground` |
| 主文字 | label | 黑 | 白 | `palette.label` |
| 次文字 | secondaryLabel | 黑 60% | 白 60% | `palette.secondaryLabel` |
| 三级文字 / 占位 | tertiaryLabel、placeholderText | 黑 30% | 白 30% | `palette.tertiaryLabel`、`palette.placeholderText` |
| 分隔线 | separator | 黑 约 20% | 白 约 20% | `palette.separator` |
| 强调（按钮、链接、光标） | tintColor | #007AFF | #0A84FF | `palette.tint` |
| 危险 | systemRed | #FF3B30 | #FF453A | `palette.red` |
| 输入框底槽 | tertiarySystemFill | 半透明灰 | 半透明灰 | `palette.fill` |

**品牌黄**

只用于两个地方：App 图标（`#FFD60A` 底），以及文件夹行的文件夹图标（`palette.yellow`）。**不做按钮底色、不做文字色、不做选中态**。黄色当文字对比度不够，违反无障碍；当按钮底色会抢走"完成"的主操作地位。

**强调色用蓝不用黄**，理由同上：iOS 系统里"可点的东西"默认是蓝的，用户已经形成了条件反射。品牌感放在图标上，交互感交给系统色。

**禁止**：

- 不用渐变（任何地方）。
- 不用半透明黑当文字色（用 `secondaryLabel`，它会随深浅色反转）。
- 不在同一屏出现两种以上的彩色。

### 2.3 间距与栅格

4 的倍数体系，但只允许下面这些值（避免 6、10、14、18 这种凑出来的数）：

| Token | 值 | 用途 |
|---|---|---|
| `Space1` | 4 dp | 标题与副标题之间、图标与文字之间 |
| `Space2` | 8 dp | 顶栏按钮之间、行尾多个元素之间、按钮之间 |
| `Space3` | 12 dp | 顶栏与正文之间、搜索栏与标题之间 |
| `Space4` | 16 dp | **页面左右边距**（唯一基准线）、卡片内左右边距 |
| `Space5` | 20 dp | 段落之间 |
| `Space6` | 28 dp | 分组与分组之间 |
| `Space7` | 32 dp | 空态上方留白 |
| `Space8` | 44 dp | 空态图标与标题之间 |

- **页面左右边距永远 16dp**。顶栏按钮外沿、分组卡片外沿、分组小标题起点、搜索栏外沿，四条线必须对齐在同一条 16dp 基准线上。
- 编辑页例外：正文左右也 16dp（旧文档写的 20dp 作废，理由是它会和分组卡片的 16dp 基准线错开）。
- 不允许在同一屏混用 12 / 16 / 20 三套边距。

### 2.4 圆角与形状

用 mochi 的 G2 连续曲率圆角，不用 `RoundedCornerShape`。

| 元素 | 圆角 | 来源 |
|---|---|---|
| 分组卡片 | 26 dp | `MochiListDefaults.SectionCorner` |
| 弹窗卡片 | 38 dp | `MochiDialogDefaults`（按钮 48dp + 内缩 14dp） |
| 弹窗按钮、输入框（单行） | 胶囊 / 24 dp | 组件默认 |
| 图标块（如果需要） | 6.25 dp（边长 22.37%） | `MochiListDefaults.LeadingCorner` |
| 空态图标容器 | 胶囊 | 组件默认 |
| 正圆（头像类） | CircleShape | 允许 |

**同心**：卡片里再放圆角块时，内圆角 = 外圆角 − 内边距，且不小于 4dp。26dp 卡片里放 16dp 内缩的块，内圆角是 10dp，不是随手写 8 或 12。

### 2.5 阴影

只有浮层有阴影，页面和卡片都没有。

| 层级 | 用法 | mochi |
|---|---|---|
| 无 | 页面底、分组卡片、列表行 | 不画 |
| 浮起 | 弹窗、下拉菜单、底部面板 | `MochiTheme.shadows.floating`（组件内置） |
| 按住 | 左滑露出的胶囊被按住 | 组件内置 |

页面正文不自行添加 `shadow(elevation = ...)`，Material 的卡片阴影一律不要。

### 2.6 材质（Liquid Glass）

HIG《Materials》的硬规矩：**液态玻璃是"控制层"的材质，不能进内容层。** 内容层（页面底、卡片、列表行）永远是实色。

留白的采用范围：

| 位置 | 是否玻璃 | 说明 |
|---|---|---|
| 顶栏（大标题折叠后 / 紧凑顶栏） | 是 | 内容滚到栏下面时模糊 + 半透明底，`MochiIosTheme(blur = true)` 自带 |
| 顶栏上的圆形按钮、文字按钮 | 是 | 组件自动 |
| 弹窗 | 是（厚玻璃 Thick） | `MochiDialog` 自带 |
| 左滑露出的操作胶囊 | 否 | 纯色，靠颜色区分危险 |
| 分组卡片、列表行、输入框 | 否 | 实色 |
| 编辑页正文 | 否 | 透明（页面底色） |

两条开关：`MochiIosTheme(glass = true, blur = true)`。玻璃在 Android 13 以下自动退化为纯色，功能不受影响，不做版本分支。

**禁止**：给卡片加玻璃、给按钮手绘毛玻璃、把页面背景做成半透明。

### 2.7 图标

只用 `mochi-icons`（Ionicons 8.1.0，515 个），`MochiIonicon("name")`，默认 22dp、描边画法、跟随 `LocalContentColor`。

| 用途 | 图标名 | 画法 |
|---|---|---|
| 文件夹行 | `folder` | Filled，`palette.yellow` |
| 新建文件夹 | `add` | Outline |
| 新建备忘录 | `create-outline` | Outline |
| 最近删除 | `trash` | Outline，`palette.secondaryLabel` |
| 恢复 | `arrow-undo` | Outline |
| 空态（无备忘录） | `document-text-outline` | Outline，40dp，次要色 |
| 空态（无文件夹） | `folder-open-outline` | Outline，40dp，次要色 |
| 行的箭头 `›` | 由 `MochiListRow(chevron = true)` 画 | 不要自己放图标 |
| 返回 | 由 `MochiBackButton` 画 | 不要自己放图标 |

规则：

- 图标尺寸只允许 22dp（行内）、40dp（空态）、组件内置尺寸。不写 18 / 20 / 24 / 28。
- 纯图标按钮必须给 `contentDescription`；图标旁边有文字时留 `null`，避免读屏重复。
- 不用 emoji、不用文字符号（`✓`、`✕`、`›`）当图标。
- 同一屏不混用 Outline 和 Filled。

### 2.8 动效 Token

不自己写弹簧参数，只用 mochi 的档位（`MochiMotionTokens`）：

| 场景 | 档位 | 参数 |
|---|---|---|
| 页面侧推 | `Page` | 0.42s / 阻尼 1.0 |
| 弹窗出现 | `Pop` | 0.36s / 0.78 |
| 左滑吸附、取消 | `Control` | 0.34s / 0.86 |
| 收起、落定、高度变化 | `Settle` | 0.28s / 1.0 |
| 淡入 / 淡出 | `Fade` / `FadeOut` | 150ms / 120ms |

---

## 3. 布局与适配

### 3.1 安全区

- `Activity.onCreate` 里 `super.onCreate` **之前**调 `mochiEnableEdgeToEdge()`。状态栏、导航栏全透明，系统对比度遮罩关闭。
- 顶栏骨架自带状态栏内边距，页面里**不许再加** `statusBarsPadding()` / `systemBarsPadding()`。重复加会多出一条空白。
- 底部安全区由骨架和 `MochiTabScaffoldDefaults.contentBottomPadding()` 处理，列表末尾不写 `Spacer(96.dp)`。

### 3.2 全局骨架

竖屏单栏，一屏一件事：

1. 文件夹页（根）
2. 笔记列表页
3. 编辑页
4. 最近删除页

### 3.3 大字号与屏幕尺寸

- 系统字号放大到 AX 级别时：列表行高按"正文行高 + 30dp"自然增高，不截断文字；顶栏标题先缩字号（最低 70%）再省略；分组卡片高度自动跟随。
- 0.1 只做竖屏。横屏和平板后续版本再说，但布局上不做"写死 360dp 宽"的事，全部用 `fillMaxWidth` + 内边距。

---

## 4. 组件规范

每个组件只允许用下面列出的形态。表里没有的形态 = 不许做。

### 4.1 顶栏

| 项 | 规定 |
|---|---|
| 形态 | 大标题骨架（可折叠）或紧凑骨架（固定居中标题） |
| 大标题页 | 有正文大标题、上滑折叠进顶栏、滚回顶部展开 |
| 紧凑页 | 只有居中标题，无正文大标题 |
| 高度 | 50dp（不含状态栏） |
| 左槽 | 根页空；子页 `MochiBackButton`（标准返回箭头，不写"返回"二字） |
| 右槽 | 最多 1 个操作。文件夹页 = `add`；笔记列表页 = `create-outline`；编辑页 = 文字按钮「完成」 |
| 按钮尺寸 | 44 × 44dp（圆形）或 44dp 高胶囊（文字） |
| 主操作位置 | 永远在右侧（HIG：primary action 放 trailing） |

### 4.2 分组列表（核心组件）

| 项 | 规定 |
|---|---|
| 容器 | `MochiListSection`（带小标题/页脚）或 `mochiListSection`（懒加载长列表） |
| 卡片圆角 | 26dp |
| 行高 | 最小 52dp；单行 52dp，双行（标题+摘要）约 66dp |
| 左右内边距 | 16dp |
| 分隔线 | 0.5dp，从文字起点画到卡片右边缘（组件自动） |
| 分组间距 | 28dp；小标题到卡片 10dp；卡片到页脚 8dp |
| 行内点击高亮 | 组件自带（按下 70ms 后整行灰底，松手淡出）。不许自己加 ripple |

**行的三种合法形态**：

1. **导航行**：`leading`（可选图标）+ 标题 + `chevron = true`。用于文件夹。
2. **双行内容行**：标题 + `subtitle`（摘要）+ `value`（时间）。用于笔记。
3. **操作行**：`MochiListButton`（纯文字，强调色或危险色）。用于"新建文件夹""清空最近删除"。

**禁止**：一屏里每行各套一张卡片；行外加卡片内边距；自己拼 `Row` + `Divider` 假装列表。

### 4.3 按钮

| 类型 | 用法 | 样式 |
|---|---|---|
| 顶栏文字按钮 | 「完成」 | `MochiBarButton`（主操作，文字胶囊） |
| 顶栏图标按钮 | 新建 | `MochiBarIconButton`（44dp 圆） |
| 弹窗按钮 | 取消 / 新建 / 删除 | `MochiDialogAction` 的 Cancel / Primary / Destructive |
| 行内小操作 | 「恢复」 | `MochiButton(style = Tonal)`，高 32dp 以内不自己写 |
| 空态按钮 | 「新建备忘录」 | `MochiButton(style = Filled)` |

- 按钮文案必须是"动词 + 宾语"：「新建文件夹」「新建备忘录」「删除」「恢复」。不许「确定」「提交」「OK」。
- 同屏只允许一个 Filled（主操作）按钮，其余用 Tonal / Text。
- 禁用态只降透明度（0.4），不改颜色，不能只变灰还能点。

### 4.4 输入框

| 场景 | 组件 | 说明 |
|---|---|---|
| 弹窗里输入名称 | `MochiDialogTextField` | 自动聚焦、单行、占位「名称」 |
| 编辑页标题 | `MochiTextField`（单行） | 字号用 `titleLarge.prominent()`，无清除按钮 |
| 编辑页正文 | 文本视图（`BasicTextField`） | HIG：长文本用 text view 不用 text field；样式取 `textStyles.body`，光标取 `tint`，无边框无底色 |
| 搜索 | 后续版本 | 0.1 不做 |

规则：输入框必须有占位文字；单行输入框右侧有清除按钮（组件自带）；键盘类型按内容选（名称用默认文本，正文用多行）。

**为什么正文不用 `MochiTextField`**：它的默认形态是带底槽的胶囊/圆角矩形，适合"填一小段信息"。整页写作是 text view 的场景，苹果备忘录本身也是无边框文本。把它塞进一个灰色圆角框里，是安卓味最重的一种错。

### 4.5 弹窗

| 场景 | 形态 |
|---|---|
| 新建文件夹 | `MochiDialog` + `MochiDialogTextField` + 取消/新建 |
| 清空最近删除（后续） | `MochiDialog` + 取消/删除（Destructive） |
| 删除单条笔记 | **不弹**。左滑删除是明确意图且可恢复，HIG 明确说常见可撤销的破坏操作不需要 alert |

- 标题说事实：「新建文件夹」，不写「提示」「确认操作」。
- 正文只在能补充关键信息时写，一句话。
- 按钮顺序：取消永远在左（或竖排最下），主操作在右。
- 点卡片外部不关闭（和 iOS 警告框一致），返回键可以关闭。
- 需要警示图标时才放，不放常态图标。

### 4.6 左滑操作

- 只做右侧一项：`删除`，`removesRow = true`，红色胶囊。
- 滑过 60% 宽松手直接执行；执行时整行滑出并收起高度，下方行顶上。
- 不做「标记」「置顶」这类第二动作（0.1 没有这些功能，不做假按钮）。
- 删除后进「最近删除」，保留 30 天，可恢复 —— 这是"不弹确认框"的前提。

### 4.7 空态

`MochiEmptyState`：40dp 图标 + 一句标题 + 一句说明 + 一个主操作按钮。

| 页面 | 标题 | 说明 | 按钮 |
|---|---|---|---|
| 文件夹页 | 还没有文件夹 | 新建一个文件夹，把备忘录分开存放。 | 新建文件夹 |
| 笔记列表 | 还没有备忘录 | 点右上角，写第一条。 | 新建备忘录 |
| 最近删除 | 最近删除是空的 | 删除的备忘录会在这里保留 30 天。 | 无 |

空态不放插画、不放渐变、不放 emoji。

### 4.8 加载与错误

- 0.1 数据全在本机，列表读取是毫秒级。**不做骨架屏、不做转圈**，避免闪一下。
- 如果将来有耗时操作：只在那一行动作上转圈（`loading = true`），不做全屏 loading。
- 错误提示用 `MochiDialog` 或行内 `supportingText`，不用 Toast 堆在屏幕上。

---

## 5. 平台差异：为什么不用 Material

留白是 Android 应用，但视觉按 iOS 做。这不是"崇洋"，是产品决定：用户要的就是苹果备忘录那种克制感。

| 维度 | Material 3（不用） | 留白采用（iOS/HIG） |
|---|---|---|
| 页面底 | surface 带色调 | 分组灰底 #F2F2F7 |
| 列表 | 通栏 + 分隔线 | 26dp 圆角卡片分组 |
| 主色 | primary 大面积使用 | 主色只给可点元素（蓝），品牌色只在图标（黄） |
| 按钮 | 圆角填充块，带 ripple | 胶囊 / 文字按钮，按压缩放高光 |
| 阴影 | elevation 到处有 | 只有浮层有 |
| 顶栏 | TopAppBar 固定 | 大标题可折叠 + 玻璃滚动边缘 |
| 图标 | Material Icons | Ionicons（mochi-icons） |
| 弹窗 | AlertDialog 方角 + 分割线 | 38dp 连续圆角 + 胶囊按钮 + 厚玻璃 |

实现上只有一个开关：整个应用根部用 `MochiIosTheme`，不再出现 `MaterialTheme`。`material3` 依赖只保留给底层 Compose（如果某些 API 需要），业务代码里不许 import `androidx.compose.material3.*`。

---

## 6. 动效

HIG《Motion》三条：有意义才动、要短要准、别让人等。

实际规定：

| 动作 | 表现 |
|---|---|
| 页面进入 / 返回 | 侧推（右进右出），跟手返回手势可用 |
| 大标题折叠 | 滚动联动模糊交接，不用计时器 |
| 弹窗 | 从 1.12 倍缩到 1.0，背景压暗；关闭缩到 0.94 |
| 左滑 | 跟手 1:1，松手按位置和速度吸附 |
| 删除 | 滑出 + 高度收起，完成后才移除数据 |
| 文字变化（如字数） | 模糊替换，不硬切 |
| 列表增删 | 其余行让位用临界阻尼弹簧 |

**禁止**：

- 进场动画（逐块上浮淡入）、呼吸灯、扫光、数字从 0 滚到目标值。
- 加载时的无限旋转装饰。
- 系统关闭动画（`ANIMATOR_DURATION_SCALE = 0`）时仍然播放弹性效果 —— mochi 会自动降级，不要绕过。

---

## 7. 触感

HIG：少而准，只在状态真的变了、或越过"松手就会执行"的阈值时震。

留白只在这几处触发：

| 时机 | 类型 |
|---|---|
| 左滑越过 60% 阈值 | 轻震（impact light） |
| 删除执行 | 轻震 |
| 新建文件夹成功 | 成功（notification success） |
| 恢复成功 | 成功 |

普通点击、滚动、开关切换都不震。

---

## 8. 无障碍

| 项 | 要求 |
|---|---|
| 点击热区 | 不小于 44 × 44dp。图标按钮用组件默认 44dp，不缩 |
| 对比度 | 文字对比度 ≥ 4.5:1。所以黄色不做文字 |
| 动态字体 | 全量跟随系统，行高自然增高，不裁切 |
| 读屏 | 纯图标按钮有 `contentDescription`；图标+文字时图标留空；列表行读"标题、摘要、时间" |
| 减弱动画 | 跟随系统；`LocalMochiReduceMotion` 打开后所有过渡直接到位 |
| 焦点顺序 | 从上到下、从左到右，与视觉顺序一致 |

---

## 9. 文案

依据 HIG 的 Alert / Text field / Toolbar 三节，加上 mochi 的文案纪律。

**必须遵守**：

1. 按钮写结果，不写态度：「新建文件夹」「删除」「恢复」，不写「确定」「好的」「提交」。
2. 不用「OK」除非纯告知。
3. 标题不用「提示」「警告」「操作确认」这类空话，直接说发生什么。
4. 不用中点「·」拼异质信息（「3 条笔记 · 今天」是错的，数量和日期各回各的位置）。
5. 不用口号式副标题、不用「沉浸式 / 极致 / 丝滑 / 优雅 / 智能 / 一站式」这类词。
6. 不解释界面本身（「点击下方按钮即可开始」删掉）。
7. 中文用全角标点，引号统一「」。
8. 术语全应用统一：备忘录、文件夹、最近删除、新建、删除、恢复。不许混用"笔记 / 记录 / 文档"。

完整的每句文案见 `留白-文案表.md`。

---

## 10. 资源

| 资源 | 规定 |
|---|---|
| 图标 | 只用 `mochi-icons`；不打包自绘 SVG；不引 Material Icons |
| App 图标 | 已定稿：黄底白纸，`mipmap-*` + 自适应图标 |
| 字体 | 系统字体，不打包字体文件 |
| 图片 | 0.1 无插图。空态用图标，不用插画 |
| 倍图 | 图标是矢量，不需要多倍图 |

---

## 11. 设计走查清单

改完一个页面，逐条对：

- [ ] 页面左右边距 16dp，顶栏按钮、卡片、小标题、搜索栏四条线对齐
- [ ] 没有写死的颜色、字号、圆角；全部来自 Token 或组件默认
- [ ] 没有 `MaterialTheme`、`androidx.compose.material3.*` 的 import
- [ ] 没有自绘图标、没有 emoji、没有文字符号当图标
- [ ] 分组卡片 26dp 圆角，行高 ≥ 52dp，分隔线从文字起点开始
- [ ] 正文卡片没有玻璃、没有阴影、没有卡片套卡片
- [ ] 顶栏只有一个主操作，且在右侧；返回是标准箭头
- [ ] 空态是 `MochiEmptyState`，三句话（标题/说明/按钮）
- [ ] 破坏性操作要么可恢复（最近删除），要么弹 `MochiDialog` 带 Destructive + Cancel
- [ ] 深浅色都看过，没有出现"深色下看不见"的硬编码颜色
- [ ] 系统字号放到最大，文字没被裁、行没错位
- [ ] 点击热区 ≥ 44dp
- [ ] 文案过了一遍第 9 节，没有「·」、没有口号、没有「确定」

---

## 12. 设计与代码映射

| Token / 规范 | 代码位置 |
|---|---|
| 主题（颜色/字阶/材质） | `MochiIosTheme(isDark, glass = true, blur = true)` |
| 语义色 | `LocalIosPalette.current` |
| 字阶 | `MochiTheme.textStyles.*` |
| 页面边距 16dp | `MochiListDefaults.RowPadding` |
| 卡片圆角 26dp | `MochiListDefaults.SectionCorner` |
| 分组间距 28 / 10 / 8 | `SectionSpacing` / `HeaderGap` / `FooterGap` |
| 图标 22dp | `MochiIoniconDefaults.Size` |
| 动效档位 | `MochiMotionTokens.*` |
| 顶栏 | `MochiLargeTitleScaffold` / `MochiCompactTitleScaffold` |
| 列表 | `MochiListSection` / `MochiListRow` / `mochiListSection` |
| 弹窗 | `MochiDialog` / `MochiDialogTextField` |
| 空态 | `MochiEmptyState` |
| 左滑 | `MochiSwipeRow` / `MochiSwipeAction` |

对应关系与 0.3.0 的参数细节见 `留白-组件与实现对照.md`。

---

## 13. 变更记录

| 日期 | 版本 | 改了什么 |
|---|---|---|
| 2026-12-07 | v1.0 | 首版。依据 HIG 2025-12、mochi 0.3.0 文档与源码、iOS 26 备忘录界面。废弃旧文档里"编辑页 20dp 边距"的写法，统一 16dp。 |
