package com.liubai.notes.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liubai.notes.Graph
import com.liubai.notes.data.FolderEntity
import com.liubai.notes.data.NoteEntity
import com.liubai.notes.ui.components.BottomToolbar
import io.github.robinpcrd.cupertino.icons.CupertinoIcons
import io.github.robinpcrd.cupertino.icons.outlined.Gear
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogTextField
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiToolbarScaffold
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.mochiReorderable
import ui.feice.mochi.list.rememberMochiReorderState
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import java.util.UUID

/**
 * 文件夹页：大标题「文件夹」+ 一张分组卡片，卡片里是文件夹行和最后一行「最近删除」，
 * 底部是搜索胶囊 + 新建钮。顶栏右槽放「新建文件夹」和「编辑」。
 *
 * 0.2 起这个搜索框是真搜：文件夹名和全库备忘录（标题 + 正文）一起找，
 * 中文可以打全拼或拼音首字母，搜到的备忘录直接点进去。
 */
@Composable
fun FoldersScreen(
    onOpenFolder: (FolderEntity) -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    onNewNote: () -> Unit,
) {
    val folders by Graph.folders.observeAll().collectAsStateWithLifecycle(emptyList())
    val counts by Graph.notes.observeCounts().collectAsStateWithLifecycle(emptyList())
    val countMap = remember(counts) { counts.associate { it.folderId to it.count } }
    val scope = rememberCoroutineScope()
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles

    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<FolderEntity?>(null) }
    var renaming by remember { mutableStateOf<FolderEntity?>(null) }
    var renameText by remember { mutableStateOf("") }

    val visible = if (query.isBlank()) folders else folders.filter { it.name.contains(query, true) }

    // 全库搜索：标题和正文进 FTS5 + simple 分词器（中文单字、拼音全拼、拼音首字母都能搜），停手 300 毫秒再查
    var visibleNotes by remember { mutableStateOf(emptyList<NoteEntity>()) }
    LaunchedEffect(query) {
        if (query.isBlank()) {
            visibleNotes = emptyList()
        } else {
            delay(300L)
            visibleNotes = Graph.noteFts.search(query, null).map { it.note }
        }
    }

    // 拖动排序：松手时把顺序写回库
    val currentFolders by rememberUpdatedState(folders)
    val reorder =
        rememberMochiReorderState { from, to ->
            val list = currentFolders.toMutableList()
            if (from !in list.indices || to !in list.indices) return@rememberMochiReorderState
            val moved = list.removeAt(from)
            list.add(to, moved)
            scope.launch {
                list.forEachIndexed { index, folder -> Graph.folders.upsert(folder.copy(sortOrder = index)) }
            }
        }

    MochiToolbarScaffold(
        toolbar = {
            BottomToolbar(
                query = query,
                onQueryChange = { query = it },
                searchPlaceholder = "搜索",
                onCreate = onNewNote,
                createDescription = "新建备忘录",
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        },
        background = MochiDefaults.groupedBackground(),
    ) {
        MochiCompactTitleScaffold(
            title = "",
            navigationIcon = {
                Text(
                    text = "文件夹",
                    style = styles.navTitle,
                    color = palette.label,
                    maxLines = 1,
                )
            },
            actions = {
                // 两个动作共用一颗胶囊：新建文件夹 + 编辑/完成
                MochiBarGroup {
                    MochiBarGroupItem(
                        onClick = {
                            newName = ""
                            showNewFolder = true
                        },
                    ) {
                        MochiIonicon(
                            name = "folder-open-outline",
                            size = 22.dp,
                            tint = palette.yellow,
                            contentDescription = "新建文件夹",
                        )
                    }
                    MochiBarGroupItem(onClick = { editing = !editing }) {
                        Text(
                            text = if (editing) "完成" else "编辑",
                            style = styles.subhead,
                            color = palette.yellow,
                            maxLines = 1,
                        )
                    }
                }
            },
            background = MochiDefaults.groupedBackground(),
        ) {
            if (folders.isEmpty() && query.isBlank()) {
                MochiEmptyState(
                    title = "还没有文件夹",
                    message = "新建一个文件夹，把备忘录分开存放。",
                    icon = {
                        MochiIonicon(
                            name = "folder-open-outline",
                            size = 40.dp,
                            tint = palette.tertiaryLabel,
                            contentDescription = null,
                        )
                    },
                    action = {
                        MochiButton(
                            onClick = {
                                newName = ""
                                showNewFolder = true
                            },
                            // 不传 colors 取的是 tint（系统蓝），和整套黄色动作色对不上
                            colors =
                                MochiButtonDefaults.colors(MochiButtonStyle.Filled).copy(
                                    container = palette.yellow,
                                    content = Color.Black,
                                ),
                        ) {
                            Text("新建文件夹")
                        }
                    },
                )
                Spacer(Modifier.height(56.dp))
            }

            if (query.isNotBlank() && visible.isEmpty() && visibleNotes.isEmpty()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    Text(
                        text = "没有找到文件夹或备忘录",
                        style = styles.footnote,
                        color = palette.secondaryLabel,
                    )
                }
            }

            if (visible.isNotEmpty() || query.isBlank()) {
                MochiListSection {
                    visible.forEachIndexed { index, folder ->
                        val count = countMap[folder.id] ?: 0
                        if (editing && query.isBlank()) {
                            FolderEditRow(
                                folder = folder,
                                count = count,
                                index = index,
                                reorderState = reorder,
                                canDelete = folder.id != "inbox",
                                onDelete = { pendingDelete = folder },
                                onRename = {
                                    renaming = folder
                                    renameText = folder.name
                                },
                            )
                        } else {
                            MochiListRow(
                                title = folder.name,
                                onClick = { onOpenFolder(folder) },
                                value = count.takeIf { it > 0 }?.toString(),
                                leading = {
                                    MochiIonicon(
                                        name = "folder",
                                        style = MochiIconStyle.Filled,
                                        size = 22.dp,
                                        tint = palette.yellow,
                                        contentDescription = null,
                                    )
                                },
                                leadingStyle = MochiListLeadingStyle.Symbol,
                                chevron = true,
                            )
                        }
                    }

                    // 最近删除、设置：只在没在搜的时候出现，搜的时候卡片里只留结果
                    if (query.isBlank()) {
                        MochiListRow(
                            title = "最近删除",
                            onClick = onOpenTrash,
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
                            chevron = true,
                        )

                        // 设置：图标换成 cupertino 的 SF Symbols，跟上面几行的 mochi 图标混着用
                        MochiListRow(
                            title = "设置",
                            onClick = onOpenSettings,
                            leading = {
                                Image(
                                    imageVector = CupertinoIcons.Outlined.Gear,
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(palette.yellow),
                                    modifier = Modifier.size(22.dp),
                                )
                            },
                            leadingStyle = MochiListLeadingStyle.Symbol,
                            chevron = true,
                        )
                    }
                }
                Spacer(Modifier.height(56.dp))
            }

            // 搜到的备忘录单独一张卡：标题 + 一行预览，点进去就是编辑页
            if (visibleNotes.isNotEmpty()) {
                MochiListSection {
                    visibleNotes.forEach { note ->
                        MochiListRow(
                            title = note.title.ifBlank { "新建备忘录" },
                            subtitle = note.preview.replace("\n", " ").take(60),
                            onClick = { onOpenNote(note.id) },
                            leading = {
                                MochiIonicon(
                                    name = "create-outline",
                                    size = 22.dp,
                                    tint = palette.yellow,
                                    contentDescription = null,
                                )
                            },
                            leadingStyle = MochiListLeadingStyle.Symbol,
                            chevron = true,
                        )
                    }
                }
                Spacer(Modifier.height(56.dp))
            }
        }
    }

    // 新建文件夹
    if (showNewFolder) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showNewFolder = false },
            title = "新建文件夹",
            actions =
                listOf(
                    MochiDialogAction(label = "取消", role = MochiDialogActionRole.Cancel, onClick = { showNewFolder = false }),
                    MochiDialogAction(
                        label = "存储",
                        role = MochiDialogActionRole.Primary,
                        enabled = newName.isNotBlank(),
                        onClick = {
                            val name = newName.trim()
                            if (name.isNotEmpty()) {
                                scope.launch {
                                    Graph.folders.upsert(
                                        FolderEntity(
                                            id = UUID.randomUUID().toString(),
                                            name = name,
                                            sortOrder = folders.size,
                                            createdAt = System.currentTimeMillis(),
                                        ),
                                    )
                                }
                            }
                            showNewFolder = false
                        },
                    ),
                ).toImmutableList(),
        ) {
            MochiDialogTextField(
                value = newName,
                onValueChange = { newName = it.take(40) },
                placeholder = "名称",
            )
        }
    }

    // 重命名
    renaming?.let { folder ->
        MochiDialog(
            visible = true,
            onDismissRequest = { renaming = null },
            title = "重新命名",
            actions =
                listOf(
                    MochiDialogAction(label = "取消", role = MochiDialogActionRole.Cancel, onClick = { renaming = null }),
                    MochiDialogAction(
                        label = "存储",
                        role = MochiDialogActionRole.Primary,
                        enabled = renameText.isNotBlank(),
                        onClick = {
                            val name = renameText.trim()
                            if (name.isNotEmpty()) {
                                scope.launch { Graph.folders.upsert(folder.copy(name = name)) }
                            }
                            renaming = null
                        },
                    ),
                ).toImmutableList(),
        ) {
            MochiDialogTextField(
                value = renameText,
                onValueChange = { renameText = it.take(40) },
                placeholder = "名称",
            )
        }
    }

    // 删除文件夹确认
    pendingDelete?.let { folder ->
        MochiDialog(
            visible = true,
            onDismissRequest = { pendingDelete = null },
            title = "删除这个文件夹？",
            message = "文件夹里的备忘录会移到最近删除。",
            actions =
                listOf(
                    MochiDialogAction(label = "取消", role = MochiDialogActionRole.Cancel, onClick = { pendingDelete = null }),
                    MochiDialogAction(
                        label = "删除",
                        role = MochiDialogActionRole.Destructive,
                        onClick = {
                            pendingDelete = null
                            scope.launch {
                                val now = System.currentTimeMillis()
                                Graph.notes.softDeleteByFolder(folder.id, now)
                                Graph.folders.delete(folder.id)
                            }
                        },
                    ),
                ).toImmutableList(),
        )
    }
}

/**
 * 编辑模式下的文件夹行：行首红圆减号、行尾拖动把手。
 * 这一行不走 MochiListRow，所以底线自己画一条，和卡片的其他行对齐。
 */
@Composable
private fun FolderEditRow(
    folder: FolderEntity,
    count: Int,
    index: Int,
    reorderState: ui.feice.mochi.list.MochiReorderState,
    canDelete: Boolean,
    onDelete: () -> Unit,
    onRename: () -> Unit,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = MochiListDefaults.RowMinHeight)
                .mochiReorderable(
                    state = reorderState,
                    key = folder.id,
                    index = index,
                    liftedColor = MochiDefaults.groupedContainer(),
                ).padding(horizontal = MochiListDefaults.RowPadding)
                .drawBehind {
                    val stroke = 0.5.dp.toPx()
                    drawLine(
                        color = palette.separator,
                        start = Offset(0f, size.height - stroke / 2f),
                        end = Offset(size.width, size.height - stroke / 2f),
                        strokeWidth = stroke,
                    )
                },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (canDelete) palette.red else palette.red.copy(alpha = 0.35f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = canDelete,
                        onClick = onDelete,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            MochiIonicon(
                name = "remove",
                size = 14.dp,
                tint = Color.White,
                contentDescription = if (canDelete) "删除文件夹" else null,
            )
        }
        Spacer(Modifier.width(12.dp))
        MochiIonicon(
            name = "folder",
            style = MochiIconStyle.Filled,
            size = 22.dp,
            tint = palette.yellow,
            contentDescription = null,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = folder.name,
            style = styles.body,
            color = palette.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .weight(1f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onRename,
                    ),
        )
        if (count > 0) {
            Text(
                text = count.toString(),
                style = styles.body,
                color = palette.secondaryLabel,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(10.dp))
        MochiIonicon(
            name = "reorder-three",
            size = 20.dp,
            tint = palette.tertiaryLabel,
            contentDescription = "拖动排序",
        )
    }
}
