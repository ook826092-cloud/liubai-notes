package com.liubai.notes.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liubai.notes.DEFAULT_FOLDER_ID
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
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogTextField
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
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 文件夹页：大标题 + 一张分组卡片（顶层文件夹、最近删除、设置），底部搜索 + 新建。
 * 搜索同时找文件夹名和全库备忘录（FTS），停手 300 毫秒再查；
 * 查询一变就清掉旧结果，并用序号丢弃迟到的返回，旧结果不残留。
 * 编辑模式里重命名、删除、上移下移排序；默认文件夹不可删。
 */
@Composable
fun FoldersScreen(
    onOpenFolder: (FolderEntity) -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    onNewNote: () -> Unit,
) {
    val folders by Graph.repo.folders
        .observeAll()
        .collectAsStateWithLifecycle(emptyList())
    val counts by Graph.repo.notes
        .observeCounts()
        .collectAsStateWithLifecycle(emptyList())
    val countMap = remember(counts) { counts.associate { it.folderId to it.count } }
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles

    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<FolderEntity?>(null) }
    var renaming by remember { mutableStateOf<FolderEntity?>(null) }
    var renameText by remember { mutableStateOf("") }

    var hits by remember { mutableStateOf(emptyList<NoteEntity>()) }
    var searching by remember { mutableStateOf(false) }
    var searchSeq by remember { mutableIntStateOf(0) }

    fun onQueryChange(value: String) {
        query = value
        searchSeq++
        hits = emptyList()
        searching = value.isNotBlank()
    }

    LaunchedEffect(query) {
        if (query.isBlank()) {
            hits = emptyList()
            searching = false
        } else {
            val seq = searchSeq
            delay(300L)
            val result = Graph.repo.search(query, null)
            if (seq == searchSeq) {
                hits = result
                searching = false
            }
        }
    }

    val topLevel = remember(folders) { folders.filter { it.parentId == null } }
    val visibleFolders =
        if (query.isBlank()) topLevel else folders.filter { it.name.contains(query.trim(), ignoreCase = true) }

    // 编辑模式里按返回先退出模式，不直接退页。
    BackHandler(enabled = editing) { editing = false }

    fun moveFolder(
        index: Int,
        delta: Int,
    ) {
        val target = index + delta
        if (index !in topLevel.indices || target !in topLevel.indices) return
        val ordered = topLevel.toMutableList()
        val moved = ordered.removeAt(index)
        ordered.add(target, moved)
        val ids = ordered.map { it.id }
        Graph.appScope.launch { Graph.repo.reorderFolders(ids) }
    }

    MochiToolbarScaffold(
        toolbar = {
            BottomToolbar(
                query = query,
                onQueryChange = ::onQueryChange,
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
            navigationIcon = {},
            actions = {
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
            Text(
                text = "文件夹",
                style = styles.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = palette.label,
                maxLines = 1,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )

            if (topLevel.isEmpty() && query.isBlank()) {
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

            if (query.isNotBlank() && !searching && visibleFolders.isEmpty() && hits.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "没有找到文件夹或备忘录",
                        style = styles.footnote,
                        color = palette.secondaryLabel,
                    )
                }
            }

            if (visibleFolders.isNotEmpty() || query.isBlank()) {
                MochiListSection {
                    visibleFolders.forEachIndexed { index, folder ->
                        val count = countMap[folder.id] ?: 0
                        if (editing && query.isBlank()) {
                            FolderEditRow(
                                folder = folder,
                                count = count,
                                canDelete = folder.id != DEFAULT_FOLDER_ID,
                                canMoveUp = index > 0,
                                canMoveDown = index < visibleFolders.lastIndex,
                                onDelete = { pendingDelete = folder },
                                onRename = {
                                    renaming = folder
                                    renameText = folder.name
                                },
                                onMoveUp = { moveFolder(index, -1) },
                                onMoveDown = { moveFolder(index, 1) },
                            )
                        } else {
                            FolderRow(
                                folder = folder,
                                count = count,
                                onClick = { onOpenFolder(folder) },
                                onRename = {
                                    renaming = folder
                                    renameText = folder.name
                                },
                                onDelete = { pendingDelete = folder },
                            )
                        }
                    }

                    if (query.isBlank() && !editing) {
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

            if (hits.isNotEmpty()) {
                MochiListSection {
                    hits.forEach { note ->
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
                            showNewFolder = false
                            if (name.isNotEmpty()) {
                                Graph.appScope.launch { Graph.repo.createFolder(name, null) }
                            }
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
                            renaming = null
                            if (name.isNotEmpty()) {
                                Graph.appScope.launch { Graph.repo.renameFolder(folder.id, name) }
                            }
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

    pendingDelete?.let { folder ->
        MochiDialog(
            visible = true,
            onDismissRequest = { pendingDelete = null },
            title = "删除这个文件夹？",
            message = "这个文件夹和它的子文件夹会被删除，里面的备忘录会移到最近删除。",
            actions =
                listOf(
                    MochiDialogAction(label = "取消", role = MochiDialogActionRole.Cancel, onClick = { pendingDelete = null }),
                    MochiDialogAction(
                        label = "删除",
                        role = MochiDialogActionRole.Destructive,
                        onClick = {
                            pendingDelete = null
                            if (folder.id != DEFAULT_FOLDER_ID) {
                                Graph.appScope.launch { Graph.repo.deleteFolderCascade(folder.id) }
                            }
                        },
                    ),
                ).toImmutableList(),
        )
    }
}

/** 普通文件夹行：点进文件夹，长按出重命名 / 删除（默认文件夹只有重命名）。 */
@Composable
private fun FolderRow(
    folder: FolderEntity,
    count: Int,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalIosPalette.current
    val menuItems =
        remember(folder.id) {
            buildList {
                add(
                    MochiItem("重新命名", icon = { tint ->
                        MochiIonicon("create-outline", size = 20.dp, tint = tint, contentDescription = null)
                    }),
                )
                if (folder.id != DEFAULT_FOLDER_ID) {
                    add(
                        MochiItem("删除", destructive = true, icon = { tint ->
                            MochiIonicon("trash-outline", size = 20.dp, tint = tint, contentDescription = null)
                        }),
                    )
                }
            }
        }
    MochiContextMenu(
        items = menuItems,
        onItemClick = { index ->
            when (index) {
                0 -> onRename()
                1 -> onDelete()
            }
        },
    ) {
        MochiListRow(
            title = folder.name,
            onClick = onClick,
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

/**
 * 编辑模式下的文件夹行：行首红圆减号删除，点名称重命名，行尾上移 / 下移排序。
 * 不走 MochiListRow，底线自己画一条和卡片其他行对齐。
 */
@Composable
private fun FolderEditRow(
    folder: FolderEntity,
    count: Int,
    canDelete: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = MochiListDefaults.RowMinHeight)
                .padding(horizontal = MochiListDefaults.RowPadding)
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
                    ).semantics { contentDescription = if (canDelete) "删除文件夹 ${folder.name}" else "默认文件夹不可删除" },
            contentAlignment = Alignment.Center,
        ) {
            MochiIonicon(
                name = "remove",
                size = 14.dp,
                tint = Color.White,
                contentDescription = null,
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
                    ).semantics { contentDescription = "重新命名 ${folder.name}" }
                    .padding(vertical = 8.dp),
        )
        if (count > 0) {
            Text(
                text = count.toString(),
                style = styles.body,
                color = palette.secondaryLabel,
                maxLines = 1,
            )
            Spacer(Modifier.width(8.dp))
        }
        MoveTextButton(text = "上移", enabled = canMoveUp, onClick = onMoveUp)
        MoveTextButton(text = "下移", enabled = canMoveDown, onClick = onMoveDown)
    }
}

@Composable
private fun MoveTextButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    Text(
        text = text,
        style = styles.subhead,
        color = if (enabled) palette.yellow else palette.tertiaryLabel,
        maxLines = 1,
        modifier =
            Modifier
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = enabled,
                    onClick = onClick,
                ).padding(horizontal = 8.dp, vertical = 8.dp),
    )
}
