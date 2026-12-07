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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liubai.notes.Graph
import com.liubai.notes.data.NoteEntity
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
 * 底部是搜索胶囊 + 黄色新建钮，跟文件夹页同一套。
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

    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val visible =
        if (query.isBlank()) {
            notes
        } else {
            notes.filter {
                it.title.contains(query, true) || it.preview.contains(query, true)
            }
        }
    val today = visible.filter { isToday(it.updatedAt) }
    val earlier = visible.filterNot { isToday(it.updatedAt) }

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
                                message = "点右下角的黄钮，写第一条。",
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

            if (today.isNotEmpty()) {
                item { NoteGroupHeader("今天") }
                itemsIndexed(today, key = { _, note -> note.id }) { index, note ->
                    NoteRow(
                        note = note,
                        showSeparator = index != today.lastIndex,
                        onClick = { onOpenNote(note.id) },
                        onCopy = {
                            val cm =
                                context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                    as android.content.ClipboardManager
                            cm.setPrimaryClip(
                                android.content.ClipData.newPlainText(
                                    "备忘录",
                                    buildString {
                                        if (note.title.isNotBlank()) appendLine(note.title)
                                        append(note.bodyPlain)
                                    },
                                ),
                            )
                        },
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
                        showSeparator = index != earlier.lastIndex,
                        onClick = { onOpenNote(note.id) },
                        onCopy = {
                            val cm =
                                context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                    as android.content.ClipboardManager
                            cm.setPrimaryClip(
                                android.content.ClipData.newPlainText(
                                    "备忘录",
                                    buildString {
                                        if (note.title.isNotBlank()) appendLine(note.title)
                                        append(note.bodyPlain)
                                    },
                                ),
                            )
                        },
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
 * 一条备忘录：第一行标题 17 半粗，第二行「时间 + 预览」15 次要色。
 * 组的最后一条不画分隔线，线从左边 16 起，和文字对齐。
 */
@Composable
private fun NoteRow(
    note: NoteEntity,
    showSeparator: Boolean,
    onClick: () -> Unit,
    onCopy: () -> Unit,
    onPin: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    val menuItems =
        remember {
            listOf(
                MochiItem("拷贝", icon = { tint ->
                    MochiIonicon("copy-outline", size = 20.dp, tint = tint, contentDescription = null)
                }),
                MochiItem("收藏", icon = { tint ->
                    MochiIonicon("heart-outline", size = 20.dp, tint = tint, contentDescription = null)
                }),
                MochiItem("删除", destructive = true, icon = { tint ->
                    MochiIonicon("trash-outline", size = 20.dp, tint = tint, contentDescription = null)
                }),
            )
        }

    MochiContextMenu(
        items = menuItems,
        onItemClick = { index ->
            when (index) {
                0 -> onCopy()
                1 -> onPin()
                2 -> onDelete()
            }
        },
        shape = RoundedCornerShape(16.dp),
        cornerRadius = 16.dp,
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
            Text(
                text = note.title.ifBlank { "新建备忘录" },
                style = styles.body.copy(fontWeight = FontWeight.SemiBold),
                color = palette.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(modifier = Modifier.padding(top = 2.dp)) {
                Text(
                    text = formatStamp(note.updatedAt),
                    style = styles.subhead,
                    color = palette.secondaryLabel,
                    maxLines = 1,
                )
                if (note.preview.isNotBlank()) {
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
                        footer = "删除的备忘录会在这里保留 30 天。",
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
