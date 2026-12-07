package com.liubai.notes.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liubai.notes.DEFAULT_FOLDER_ID
import com.liubai.notes.Graph
import com.liubai.notes.data.NoteSort
import com.liubai.notes.data.Settings
import com.liubai.notes.data.Transfer
import com.liubai.notes.data.WebImport
import io.github.robinpcrd.cupertino.CupertinoSegmentedControl
import io.github.robinpcrd.cupertino.CupertinoSegmentedControlTab
import io.github.robinpcrd.cupertino.CupertinoSwitch
import io.github.robinpcrd.cupertino.ExperimentalCupertinoApi
import io.github.robinpcrd.cupertino.icons.CupertinoIcons
import io.github.robinpcrd.cupertino.icons.outlined.ArrowUpArrowDown
import io.github.robinpcrd.cupertino.icons.outlined.Clock
import io.github.robinpcrd.cupertino.icons.outlined.Eye
import io.github.robinpcrd.cupertino.icons.outlined.NoteText
import io.github.robinpcrd.cupertino.icons.outlined.RectanglePortraitAndArrowForward
import io.github.robinpcrd.cupertino.icons.outlined.SquareAndArrowUp
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.ArrowPreference
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 设置页按组件分工：骨架、顶栏、文字、弹窗用 mochi；
 * 分组小标题、卡片、偏好行用 miuix；开关、分段控件、SF 图标用 cupertino。
 * 颜色全部走 mochi 色板。导入导出任务走 Graph.appScope，不绑页面；
 * 结果用弹窗反馈。整行可点切换开关。
 */
@OptIn(ExperimentalCupertinoApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    val context = LocalContext.current

    val sort by Settings.noteSort.collectAsStateWithLifecycle()
    val showPreview by Settings.showPreview.collectAsStateWithLifecycle()
    val keepTrash by Settings.keepTrash30Days.collectAsStateWithLifecycle()

    val version =
        remember(context) {
            runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull().orEmpty()
        }

    var showUrlDialog by remember { mutableStateOf(false) }
    var urlInput by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    fun runTransfer(block: suspend () -> String) {
        if (busy) return
        busy = true
        Graph.appScope.launch {
            val message =
                runCatching { block() }
                    .getOrElse { "没成功，请再试一次" }
            withContext(Dispatchers.Main) {
                busy = false
                feedback = message
            }
        }
    }

    val importLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                runTransfer {
                    Transfer.importText(context, Graph.repo, uri, DEFAULT_FOLDER_ID).message
                }
            }
        }

    val zipImportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                runTransfer {
                    Transfer.importZip(context, Graph.repo, uri, DEFAULT_FOLDER_ID).message
                }
            }
        }

    val exportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            if (uri != null) {
                runTransfer {
                    Transfer.exportZip(context, Graph.repo, uri).message
                }
            }
        }

    if (showUrlDialog) {
        MochiDialog(
            visible = true,
            onDismissRequest = { if (!busy) showUrlDialog = false },
            title = "从网址导入",
            actions =
                listOf(
                    MochiDialogAction(
                        label = "取消",
                        role = MochiDialogActionRole.Cancel,
                        enabled = !busy,
                        onClick = { showUrlDialog = false },
                    ),
                    MochiDialogAction(
                        label = if (busy) "抓取中…" else "导入",
                        role = MochiDialogActionRole.Primary,
                        enabled = urlInput.isNotBlank() && !busy,
                        onClick = {
                            val url = urlInput.trim()
                            runTransfer {
                                val result = WebImport.importUrl(context, Graph.repo, url, DEFAULT_FOLDER_ID)
                                withContext(Dispatchers.Main) {
                                    showUrlDialog = false
                                    urlInput = ""
                                }
                                result.message
                            }
                        },
                    ),
                ).toImmutableList(),
        ) {
            MochiDialogTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                placeholder = "https://…",
            )
        }
    }

    feedback?.let { message ->
        MochiDialog(
            visible = true,
            onDismissRequest = { feedback = null },
            title = "导入导出",
            message = message,
            actions =
                listOf(
                    MochiDialogAction(
                        label = "好",
                        role = MochiDialogActionRole.Primary,
                        onClick = { feedback = null },
                    ),
                ).toImmutableList(),
        )
    }

    MochiCompactTitleScaffold(
        title = "设置",
        navigationIcon = {
            MochiBarIconButton(onClick = onBack) {
                MochiIonicon(
                    name = "chevron-back",
                    size = 22.dp,
                    tint = palette.yellow,
                    contentDescription = "返回",
                )
            }
        },
        background = MochiDefaults.groupedBackground(),
    ) {
        SmallTitle(
            text = "备忘录",
            textColor = palette.secondaryLabel,
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        )

        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            colors =
                CardDefaults.defaultColors(
                    color = MochiDefaults.groupedContainer(),
                    contentColor = palette.label,
                ),
            onClick = null,
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SfSymbol(CupertinoIcons.Outlined.ArrowUpArrowDown, palette.yellow)
                    Spacer(Modifier.width(12.dp))
                    Text(text = "排序方式", style = styles.body, color = palette.label)
                }
                Spacer(Modifier.height(10.dp))
                CupertinoSegmentedControl(
                    selectedTabIndex = sort.ordinal,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    NoteSort.entries.forEach { option ->
                        CupertinoSegmentedControlTab(
                            onClick = { Settings.setNoteSort(option) },
                            isSelected = option == sort,
                        ) {
                            Text(text = option.label, style = styles.subhead, color = palette.label)
                        }
                    }
                }
            }

            SettingsDivider()

            ArrowPreference(
                title = "显示预览",
                summary = "列表里显示正文的第一行",
                titleColor = BasicComponentDefaults.titleColor(color = palette.label),
                summaryColor = BasicComponentDefaults.summaryColor(color = palette.secondaryLabel),
                startAction = { SfSymbol(CupertinoIcons.Outlined.Eye, palette.yellow) },
                endActions = {
                    CupertinoSwitch(
                        checked = showPreview,
                        onCheckedChange = { Settings.setShowPreview(it) },
                    )
                },
                onClick = { Settings.setShowPreview(!showPreview) },
            )

            SettingsDivider()

            ArrowPreference(
                title = "最近删除保留 30 天",
                summary = if (keepTrash) "超过 30 天的备忘录会自动清掉" else "已关闭，删掉的备忘录会一直留着",
                titleColor = BasicComponentDefaults.titleColor(color = palette.label),
                summaryColor = BasicComponentDefaults.summaryColor(color = palette.secondaryLabel),
                startAction = { SfSymbol(CupertinoIcons.Outlined.Clock, palette.yellow) },
                endActions = {
                    CupertinoSwitch(
                        checked = keepTrash,
                        onCheckedChange = { setKeepTrash(it) },
                    )
                },
                onClick = { setKeepTrash(!keepTrash) },
            )
        }

        SmallTitle(
            text = "导入导出",
            textColor = palette.secondaryLabel,
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        )

        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            colors =
                CardDefaults.defaultColors(
                    color = MochiDefaults.groupedContainer(),
                    contentColor = palette.label,
                ),
            onClick = null,
        ) {
            ArrowPreference(
                title = "导入 Markdown",
                summary = if (busy) "处理中…" else "把 .md 或 .txt 文件变成一篇备忘录，放进默认文件夹",
                titleColor = BasicComponentDefaults.titleColor(color = palette.label),
                summaryColor = BasicComponentDefaults.summaryColor(color = palette.secondaryLabel),
                startAction = { SfSymbol(CupertinoIcons.Outlined.RectanglePortraitAndArrowForward, palette.yellow) },
                onClick = { if (!busy) importLauncher.launch(arrayOf("*/*")) },
            )

            SettingsDivider()

            ArrowPreference(
                title = "从网址导入",
                summary = "贴一个网页地址，正文拆成标题和段落落成一篇",
                titleColor = BasicComponentDefaults.titleColor(color = palette.label),
                summaryColor = BasicComponentDefaults.summaryColor(color = palette.secondaryLabel),
                startAction = { MochiIonicon("globe-outline", size = 20.dp, tint = palette.yellow, contentDescription = null) },
                onClick = { if (!busy) showUrlDialog = true },
            )

            SettingsDivider()

            ArrowPreference(
                title = "导入 zip",
                summary = "一个包里的每篇 md / txt 各变成一篇备忘录",
                titleColor = BasicComponentDefaults.titleColor(color = palette.label),
                summaryColor = BasicComponentDefaults.summaryColor(color = palette.secondaryLabel),
                startAction = { SfSymbol(CupertinoIcons.Outlined.RectanglePortraitAndArrowForward, palette.yellow) },
                onClick = { if (!busy) zipImportLauncher.launch(arrayOf("*/*")) },
            )

            SettingsDivider()

            ArrowPreference(
                title = "导出全部",
                summary = "把没删的备忘录打成 zip，附件一起带走",
                titleColor = BasicComponentDefaults.titleColor(color = palette.label),
                summaryColor = BasicComponentDefaults.summaryColor(color = palette.secondaryLabel),
                startAction = { SfSymbol(CupertinoIcons.Outlined.SquareAndArrowUp, palette.yellow) },
                onClick = { if (!busy) exportLauncher.launch("留白-导出.zip") },
            )
        }

        SmallTitle(
            text = "关于",
            textColor = palette.secondaryLabel,
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        )

        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            colors =
                CardDefaults.defaultColors(
                    color = MochiDefaults.groupedContainer(),
                    contentColor = palette.label,
                ),
            onClick = null,
        ) {
            ArrowPreference(
                title = "留白",
                summary = if (version.isBlank()) "" else "版本 $version",
                titleColor = BasicComponentDefaults.titleColor(color = palette.label),
                summaryColor = BasicComponentDefaults.summaryColor(color = palette.secondaryLabel),
                startAction = { SfSymbol(CupertinoIcons.Outlined.NoteText, palette.yellow) },
            )
        }

        Text(
            text = "备忘录保存在本机；从网址导入时会访问你填写的网址。",
            style = styles.footnote,
            color = palette.secondaryLabel,
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp),
        )

        Spacer(Modifier.height(56.dp))
    }
}

/** 打开保留 30 天的瞬间就清掉已过期的，不等下次进入最近删除。 */
private fun setKeepTrash(enabled: Boolean) {
    Settings.setKeepTrash30Days(enabled)
    if (enabled) {
        val cutoff = System.currentTimeMillis() - Settings.TRASH_RETENTION_MILLIS
        Graph.appScope.launch { Graph.repo.purgeTrash(cutoff) }
    }
}

/** SF Symbols 图标：cupertino 给矢量，mochi 没有吃 ImageVector 的图标组件，用 foundation 的 Image 画。 */
@Composable
private fun SfSymbol(
    image: ImageVector,
    tint: Color,
) {
    Image(
        imageVector = image,
        contentDescription = null,
        colorFilter = ColorFilter.tint(tint),
        modifier = Modifier.size(22.dp),
    )
}

/** 卡片里行与行之间的细线，从左边 16 起。 */
@Composable
private fun SettingsDivider() {
    val palette = LocalIosPalette.current
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp)
                .height(0.5.dp)
                .background(palette.separator),
    )
}
