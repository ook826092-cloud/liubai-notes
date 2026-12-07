package com.liubai.notes.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liubai.notes.Graph
import com.liubai.notes.data.NoteEntity
import com.liubai.notes.data.NoteSort
import com.liubai.notes.data.Settings
import com.liubai.notes.ui.components.BottomToolbar
import com.liubai.notes.ui.formatDeletedAt
import com.liubai.notes.ui.formatNoteCount
import com.liubai.notes.ui.formatStamp
import com.liubai.notes.ui.isToday
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiToolbarScaffold
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 文件夹里的备忘录列表（iOS 备忘录同款布局）：
 * 顶部小标题居中显示文件夹名，左上返回，列表是扁平的、按「今天 / 更早」分组，
 * 组里行与行之间画一条从文字左边起的细线，组最后一行不画。
 * 底部是搜索胶囊 + 新建钮，跟文件夹页同一套。
 */
@Composable
fun NotesScreen(
    folderId: String?,
    title: String,
    onBack: () -> Unit,
    onOpenNote: (String) -> Unit,
) {
    val notes by Graph.notes.observeActive(folderId).collectAsStateWithLifecycle(emptyList())
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    val sort by Settings.noteSort.collectAsStateWithLifecycle()
    val showPreview by Settings.showPreview.collectAsStateWithLifecycle()

    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    // 库里的顺序固定是「置顶在前 + 修改时间倒序」，另外两种排序在内存里排
    val ordered =
        remember(notes, sort) {
            when (sort) {
                NoteSort.UPDATED -> notes
                NoteSort.CREATED -> notes.sortedByDescending { it.createdAt }
                NoteSort.TITLE -> notes.sortedBy { it.title.lowercase() }
            }
        }

    val visible =
        if (query.isBlank()) {
            ordered
        } else {
            ordered.filter {
                it.title.contains(query, true) || it.preview.contains(query, true)
            }
        }
    // 置顶的单独一组放最上面（iOS 备忘录的「已置顶」），剩下的再按今天 / 更早分。
    // partition 一趟分完，不写两遍 filter。
    val (pinnedNotes, rest) = visible.partition { it.pinned }

    // 按创建时间排就按创建时间分组；按标题排的时候不分组，iOS 也是一整张平铺列表
    fun stampOf(note: NoteEntity): Long = if (sort == NoteSort.CREATED) note.createdAt else note.updatedAt

    val grouped = sort != NoteSort.TITLE
    val today = if (grouped) rest.filter { isToday(stampOf(it)) } else emptyList()
    val earlier = if (grouped) rest.filterNot { isToday(stampOf(it)) } else emptyList()

    MochiToolbarScaffold(
        toolbar = {
            BottomToolbar(
                query = query,
                onQueryChange = { query = it },
                searchPlaceholder = "搜索",
                onCreate = { onOpenNote("") },
                createDescription = "新建备忘录",
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        },
        background = MochiDefaults.groupedBackground(),
    ) {
        MochiLazyCompactTitleScaffold(
            title = title,
            subtitle = if (notes.isNotEmpty()) formatNoteCount(notes.size) else null,
            contentSpacing = 0.dp,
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
            if (visible.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(top = 24.dp)) {
                        if (query.isNotBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = "没有找到备忘录",
                                    style = styles.footnote,
                                    color = palette.secondaryLabel,
                                )
                            }
                        } else {
                            MochiEmptyState(
                                title = "还没有备忘录",
                                message = "点右下角的按钮，写第一条。",
                                icon = {
                                    MochiIonicon(
                                        name = "create",
                                        style = MochiIconStyle.Outline,
                                        size = 40.dp,
                                        tint = palette.tertiaryLabel,
                                        contentDescription = null,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            if (pinnedNotes.isNotEmpty()) {
                item { NoteGroupHeader("已置顶") }
                itemsIndexed(pinnedNotes, key = { _, note -> note.id }) { index, note ->
                    NoteRow(
                        note = note,
                        stamp = stampOf(note),
                        showPreview = showPreview,
                        showSeparator = index != pinnedNotes.lastIndex,
                        onClick = { onOpenNote(note.id) },
                        onPin = {
                            scope.launch {
                                Graph.notes.upsert(note.copy(pinned = !note.pinned))
                            }
                        },
                        onDelete = {
                            scope.launch { Graph.notes.softDelete(note.id, System.currentTimeMillis()) }
                        },
                    )
                }
            }

            // 按标题排：不分组，一整张平铺列表
            if (!grouped && rest.isNotEmpty()) {
                itemsIndexed(rest, key = { _, note -> note.id }) { index, note ->
                    NoteRow(
                        note = note,
                        stamp = stampOf(note),
                        showPreview = showPreview,
                        showSeparator = index != rest.lastIndex,
                        onClick = { onOpenNote(note.id) },
                        onPin = {
                            scope.launch {
                                Graph.notes.upsert(note.copy(pinned = !note.pinned))
                            }
                        },
                        onDelete = {
                            scope.launch { Graph.notes.softDelete(note.id, System.currentTimeMillis()) }
                        },
                    )
                }
            }

            if (today.isNotEmpty()) {
                item { NoteGroupHeader("今天") }
                itemsIndexed(today, key = { _, note -> note.id }) { index, note ->
                    NoteRow(
                        note = note,
                        stamp = stampOf(note),
                        showPreview = showPreview,
                        showSeparator = index != today.lastIndex,
                        onClick = { onOpenNote(note.id) },
                        onPin = {
                            scope.launch {
                                Graph.notes.upsert(note.copy(pinned = !note.pinned))
                            }
                        },
                        onDelete = {
                            scope.launch { Graph.notes.softDelete(note.id, System.currentTimeMillis()) }
                        },
                    )
                }
            }

            if (earlier.isNotEmpty()) {
                item { NoteGroupHeader("更早") }
                itemsIndexed(earlier, key = { _, note -> note.id }) { index, note ->
                    NoteRow(
                        note = note,
                        stamp = stampOf(note),
                        showPreview = showPreview,
                        showSeparator = index != earlier.lastIndex,
                        onClick = { onOpenNote(note.id) },
                        onPin = {
                            scope.launch {
                                Graph.notes.upsert(note.copy(pinned = !note.pinned))
                            }
                        },
                        onDelete = {
                            scope.launch { Graph.notes.softDelete(note.id, System.currentTimeMillis()) }
                        },
                    )
                }
            }

            item { Spacer(Modifier.height(56.dp)) }
        }
    }
}

/** 分组小标题：灰色 13 半粗，和 iOS 备忘录的「今天」「更早」一样。 */
@Composable
private fun NoteGroupHeader(text: String) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    Text(
        text = text,
        style = styles.footnote.copy(fontWeight = FontWeight.SemiBold),
        color = palette.secondaryLabel,
        modifier = Modifier.padding(top = 18.dp, bottom = 6.dp),
    )
}

/**
 * 一条备忘录：第一行标题 17 半粗（置顶的标题前带一枚图钉），第二行「时间 + 预览」15 次要色。
 * 组的最后一条不画分隔线，线从左边 16 起，和文字对齐。
 * 长按出菜单：置顶 / 取消置顶、删除。
 */
@Composable
private fun NoteRow(
    note: NoteEntity,
    stamp: Long,
    showPreview: Boolean,
    showSeparator: Boolean,
    onClick: () -> Unit,
    onPin: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    // 菜单只有两项：置顶 / 删除。拷贝在正文里长按选字就能做，不单独占一项。
    val menuItems =
        remember(note.pinned) {
            listOf(
                MochiItem(
                    if (note.pinned) "取消置顶" else "置顶",
                    icon = { tint ->
                        MochiIonicon("pin", size = 20.dp, tint = tint, contentDescription = null)
                    },
                ),
                MochiItem("删除", destructive = true, icon = { tint ->
                    MochiIonicon("trash-outline", size = 20.dp, tint = tint, contentDescription = null)
                }),
            )
        }

    // 形状和圆角都用组件默认（超椭圆 + 28），不自己压成 16 的小方角。
    MochiContextMenu(
        items = menuItems,
        onItemClick = { index ->
            when (index) {
                0 -> onPin()
                1 -> onDelete()
            }
        },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    ).drawBehind {
                        if (!showSeparator) return@drawBehind
                        val stroke = 0.5.dp.toPx()
                        drawLine(
                            color = palette.separator,
                            start = Offset(0f, size.height - stroke / 2f),
                            end = Offset(size.width, size.height - stroke / 2f),
                            strokeWidth = stroke,
                        )
                    }.padding(vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (note.pinned) {
                    MochiIonicon(
                        name = "pin",
                        size = 15.dp,
                        tint = palette.secondaryLabel,
                        contentDescription = "已置顶",
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = note.title.ifBlank { "新建备忘录" },
                    style = styles.body.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(modifier = Modifier.padding(top = 2.dp)) {
                Text(
                    text = formatStamp(stamp),
                    style = styles.subhead,
                    color = palette.secondaryLabel,
                    maxLines = 1,
                )
                if (showPreview && note.preview.isNotBlank()) {
                    Text(
                        text = "  " + note.preview.replace("\n", " "),
                        style = styles.subhead,
                        color = palette.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/**
 * 最近删除：小标题「最近删除」，一张分组卡片列出每条，行尾一个「恢复」。
 * 卡片底下用小字说明保留期限，和 iOS 备忘录一致。
 */
@Composable
fun TrashScreen(onBack: () -> Unit) {
    val notes by Graph.notes.observeTrash().collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var showClearAll by remember { mutableStateOf(false) }
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    val keepTrash by Settings.keepTrash30Days.collectAsStateWithLifecycle()

    // 开着「保留 30 天」就顺手把过期的清掉，不然底下那句话只是句空话
    LaunchedEffect(keepTrash) {
        if (keepTrash) {
            Graph.notes.purgeExpired(System.currentTimeMillis() - Settings.TRASH_RETENTION_MILLIS)
        }
    }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MochiDefaults.groupedBackground()),
    ) {
        MochiLazyCompactTitleScaffold(
            title = "最近删除",
            modifier = Modifier.weight(1f),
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
            actions = {
                if (notes.isNotEmpty()) {
                    MochiBarButton(
                        text = "清空",
                        onClick = { showClearAll = true },
                        // 破坏性动作用红字，不跟品牌黄混
                        colors = MochiButtonDefaults.barColors().copy(content = palette.red),
                    )
                }
            },
            background = MochiDefaults.groupedBackground(),
        ) {
            if (notes.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(top = 24.dp)) {
                        MochiEmptyState(
                            title = "没有已删除的备忘录",
                            message = "删掉的备忘录会先放在这里。",
                            icon = {
                                MochiIonicon(
                                    name = "trash",
                                    style = MochiIconStyle.Outline,
                                    size = 40.dp,
                                    tint = palette.tertiaryLabel,
                                    contentDescription = null,
                                )
                            },
                        )
                    }
                }
            } else {
                item {
                    MochiListSection(
                        footer =
                            if (keepTrash) {
                                "删除的备忘录会在这里保留 30 天。"
                            } else {
                                "已关闭自动清理，删掉的备忘录会一直留在这里。"
                            },
                    ) {
                        notes.forEach { note ->
                            MochiListRow(
                                title = note.title.ifBlank { "无标题" },
                                subtitle = formatDeletedAt(note.deletedAt ?: note.updatedAt),
                                leading = {
                                    MochiIonicon(
                                        name = "trash",
                                        style = MochiIconStyle.Filled,
                                        size = 22.dp,
                                        tint = palette.yellow,
                                        contentDescription = null,
                                    )
                                },
                                leadingStyle = MochiListLeadingStyle.Symbol,
                                trailing = {
                                    Text(
                                        text = "恢复",
                                        style = styles.body,
                                        color = palette.yellow,
                                        maxLines = 1,
                                        modifier =
                                            Modifier
                                                .clip(CircleShape)
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                ) {
                                                    scope.launch {
                                                        Graph.notes.restore(note.id, System.currentTimeMillis())
                                                    }
                                                }.padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(MochiListDefaults.SectionSpacing))
                }
            }
        }
    }

    if (showClearAll) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showClearAll = false },
            title = "清空最近删除？",
            message = "这里所有备忘录会被永久删除，不能恢复。",
            actions =
                listOf(
                    MochiDialogAction(label = "取消", role = MochiDialogActionRole.Cancel, onClick = { showClearAll = false }),
                    MochiDialogAction(
                        label = "删除",
                        role = MochiDialogActionRole.Destructive,
                        onClick = {
                            showClearAll = false
                            scope.launch { Graph.notes.purgeExpired(Long.MAX_VALUE) }
                        },
                    ),
                ).toImmutableList(),
        )
    }
}
