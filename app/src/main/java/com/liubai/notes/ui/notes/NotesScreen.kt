package com.liubai.notes.ui.notes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liubai.notes.DEFAULT_FOLDER_ID
import com.liubai.notes.Graph
import com.liubai.notes.data.FolderEntity
import com.liubai.notes.data.NoteEntity
import com.liubai.notes.data.NoteSort
import com.liubai.notes.data.Settings
import com.liubai.notes.ui.components.BottomToolbar
import com.liubai.notes.ui.formatDeletedAt
import com.liubai.notes.ui.formatNoteCount
import com.liubai.notes.ui.formatStamp
import com.liubai.notes.ui.isToday
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BreadcrumbBar
import top.yukonga.miuix.kmp.basic.BreadcrumbBarDefaults
import top.yukonga.miuix.kmp.basic.BreadcrumbItem
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButtonDefaults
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
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 文件夹里的备忘录列表；folderId 为 null 时是全库搜索页。
 * 子文件夹一张卡片排在笔记上面，有上级时出 miuix 面包屑，点段回溯。
 * 分组：已置顶 / 今天 / 更早；按标题排序时不按日期分组。
 * 多选模式顶栏换成取消 / 全选 / 移动 / 删除，批量动作走 Graph.appScope，
 * 不绑页面生命周期；选择时底部只留搜索，不出新建钮。
 * 搜索停手 300 毫秒再查，查询一变清旧结果并用序号丢弃迟到返回。
 */
@Composable
fun NotesScreen(
    folderId: String?,
    title: String,
    onBack: () -> Unit,
    onOpenNote: (String) -> Unit,
    onOpenFolder: (FolderEntity) -> Unit,
    onOpenAncestor: (FolderEntity?) -> Unit,
) {
    val currentFolderId = folderId
    val notesFlow: Flow<List<NoteEntity>> =
        remember(currentFolderId) {
            if (currentFolderId == null) {
                Graph.repo.notes.observeAllActive()
            } else {
                Graph.repo.notes.observeActive(currentFolderId)
            }
        }
    val notes by notesFlow.collectAsStateWithLifecycle(emptyList())
    val folders by Graph.repo.folders
        .observeAll()
        .collectAsStateWithLifecycle(emptyList())
    val counts by Graph.repo.notes
        .observeCounts()
        .collectAsStateWithLifecycle(emptyList())
    val countMap = remember(counts) { counts.associate { it.folderId to it.count } }
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    val sort by Settings.noteSort.collectAsStateWithLifecycle()
    val showPreview by Settings.showPreview.collectAsStateWithLifecycle()

    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf(emptyList<NoteEntity>()) }
    var searching by remember { mutableStateOf(false) }
    var searchSeq by remember { mutableIntStateOf(0) }

    fun onQueryChange(value: String) {
        query = value
        searchSeq++
        hits = emptyList()
        searching = value.isNotBlank()
    }

    LaunchedEffect(query, folderId) {
        if (query.isBlank()) {
            hits = emptyList()
            searching = false
        } else {
            val seq = searchSeq
            delay(300L)
            val result = Graph.repo.search(query, folderId)
            if (seq == searchSeq) {
                hits = result
                searching = false
            }
        }
    }

    val children =
        remember(folders, folderId) {
            if (folderId == null) emptyList() else folders.filter { it.parentId == folderId }
        }
    val chain =
        remember(folders, folderId) {
            if (folderId == null) {
                emptyList()
            } else {
                val out = mutableListOf<FolderEntity>()
                var current = folders.firstOrNull { it.id == folderId }
                var guard = 0
                while (current != null && guard < 16) {
                    out.add(0, current)
                    val parentId = current.parentId
                    current = if (parentId == null) null else folders.firstOrNull { it.id == parentId }
                    guard++
                }
                out
            }
        }
    val breadcrumbItems =
        remember(chain) {
            listOf(BreadcrumbItem(path = "", text = "文件夹")) +
                chain.map { BreadcrumbItem(path = it.id, text = it.name) }
        }

    var showNewChild by remember { mutableStateOf(false) }
    var newChildName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<FolderEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<FolderEntity?>(null) }

    var selecting by remember(folderId) { mutableStateOf(false) }
    var selectedIds by remember(folderId) { mutableStateOf(emptySet<String>()) }
    var showMoveSelected by remember { mutableStateOf(false) }
    var showDeleteSelected by remember { mutableStateOf(false) }

    val folderMenuItems =
        remember {
            listOf(
                MochiItem("重新命名", icon = { tint ->
                    MochiIonicon("create-outline", size = 20.dp, tint = tint, contentDescription = null)
                }),
                MochiItem("删除", destructive = true, icon = { tint ->
                    MochiIonicon("trash-outline", size = 20.dp, tint = tint, contentDescription = null)
                }),
            )
        }

    val ordered =
        remember(notes, sort) {
            when (sort) {
                NoteSort.UPDATED -> notes.sortedByDescending { it.updatedAt }
                NoteSort.CREATED -> notes.sortedByDescending { it.createdAt }
                NoteSort.TITLE -> notes.sortedBy { it.title.lowercase() }
            }
        }

    val visible = if (query.isBlank()) ordered else hits
    val selected = remember(selectedIds, notes) { selectedIds intersect notes.map { it.id }.toSet() }
    val allVisibleSelected = visible.isNotEmpty() && visible.all { it.id in selected }

    BackHandler(enabled = selecting) {
        selecting = false
        selectedIds = emptySet()
    }

    val (pinnedNotes, rest) = visible.partition { it.pinned }

    fun stampOf(note: NoteEntity): Long = if (sort == NoteSort.CREATED) note.createdAt else note.updatedAt
    val grouped = sort != NoteSort.TITLE
    val today = if (grouped) rest.filter { isToday(stampOf(it)) } else emptyList()
    val earlier = if (grouped) rest.filterNot { isToday(stampOf(it)) } else emptyList()

    fun toggleSelect(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    MochiToolbarScaffold(
        toolbar = {
            BottomToolbar(
                query = query,
                onQueryChange = ::onQueryChange,
                searchPlaceholder = "搜索",
                onCreate = { onOpenNote("") },
                createDescription = "新建备忘录",
                modifier = Modifier.align(Alignment.BottomCenter),
                showCreate = !selecting,
            )
        },
        background = MochiDefaults.groupedBackground(),
    ) {
        MochiLazyCompactTitleScaffold(
            title = title,
            subtitle =
                when {
                    selecting -> "已选择 ${selected.size} 个"
                    notes.isNotEmpty() -> formatNoteCount(notes.size)
                    else -> null
                },
            contentSpacing = 0.dp,
            navigationIcon = {
                if (selecting) {
                    MochiBarButton(
                        text = "取消",
                        onClick = {
                            selecting = false
                            selectedIds = emptySet()
                        },
                        colors = MochiButtonDefaults.barColors().copy(content = palette.yellow),
                    )
                } else {
                    MochiBarIconButton(onClick = onBack) {
                        MochiIonicon(
                            name = "chevron-back",
                            size = 22.dp,
                            tint = palette.yellow,
                            contentDescription = "返回",
                        )
                    }
                }
            },
            actions = {
                if (selecting) {
                    MochiBarGroup {
                        MochiBarGroupItem(
                            onClick = {
                                selectedIds =
                                    if (allVisibleSelected) {
                                        selectedIds - visible.map { it.id }.toSet()
                                    } else {
                                        selectedIds + visible.map { it.id }
                                    }
                            },
                        ) {
                            Text(
                                text =
                                    when {
                                        allVisibleSelected && query.isNotBlank() -> "取消全选当前结果"
                                        allVisibleSelected -> "取消全选"
                                        query.isNotBlank() -> "全选当前结果"
                                        else -> "全选"
                                    },
                                style = styles.subhead,
                                color = palette.yellow,
                                maxLines = 1,
                            )
                        }
                        MochiBarGroupItem(
                            onClick = { if (selected.isNotEmpty()) showMoveSelected = true },
                        ) {
                            Text(
                                text = "移动",
                                style = styles.subhead,
                                color = if (selected.isEmpty()) palette.tertiaryLabel else palette.yellow,
                                maxLines = 1,
                            )
                        }
                        MochiBarGroupItem(
                            onClick = { if (selected.isNotEmpty()) showDeleteSelected = true },
                        ) {
                            Text(
                                text = "删除",
                                style = styles.subhead,
                                color = if (selected.isEmpty()) palette.tertiaryLabel else palette.red,
                                maxLines = 1,
                            )
                        }
                    }
                } else if (visible.isNotEmpty() || folderId != null) {
                    MochiBarGroup {
                        if (folderId != null) {
                            MochiBarGroupItem(
                                onClick = {
                                    newChildName = ""
                                    showNewChild = true
                                },
                            ) {
                                MochiIonicon(
                                    name = "folder-open-outline",
                                    size = 22.dp,
                                    tint = palette.yellow,
                                    contentDescription = "新建子文件夹",
                                )
                            }
                        }
                        if (visible.isNotEmpty()) {
                            MochiBarGroupItem(onClick = { selecting = true }) {
                                Text(
                                    text = "编辑",
                                    style = styles.subhead,
                                    color = palette.yellow,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            },
            background = MochiDefaults.groupedBackground(),
        ) {
            if (chain.size > 1 && !selecting) {
                item {
                    BreadcrumbBar(
                        items = breadcrumbItems,
                        onItemClick = { index ->
                            if (index == 0) {
                                onOpenAncestor(null)
                            } else {
                                chain.getOrNull(index - 1)?.let { onOpenAncestor(it) }
                            }
                        },
                        colors =
                            BreadcrumbBarDefaults.breadcrumbBarColors(
                                color = palette.secondaryLabel,
                                highlightColor = palette.label,
                                disabledColor = palette.tertiaryLabel,
                                separatorColor = palette.tertiaryLabel,
                                backgroundColor = palette.separator.copy(alpha = 0.35f),
                                highlightBackgroundColor = palette.yellow.copy(alpha = 0.18f),
                                disabledBackgroundColor = palette.separator,
                            ),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    )
                }
            }

            if (children.isNotEmpty() && query.isBlank() && !selecting) {
                item {
                    MochiListSection {
                        children.forEach { child ->
                            MochiContextMenu(
                                items = folderMenuItems,
                                onItemClick = { index ->
                                    when (index) {
                                        0 -> {
                                            renaming = child
                                            renameText = child.name
                                        }

                                        1 -> {
                                            if (child.id != DEFAULT_FOLDER_ID) pendingDelete = child
                                        }
                                    }
                                },
                            ) {
                                MochiListRow(
                                    title = child.name,
                                    onClick = { onOpenFolder(child) },
                                    value = countMap[child.id]?.takeIf { it > 0 }?.toString(),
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
                    }
                    Spacer(Modifier.height(MochiListDefaults.SectionSpacing))
                }
            }

            if (visible.isEmpty() && (query.isNotBlank() || children.isEmpty())) {
                item {
                    Box(Modifier.fillMaxWidth().padding(top = 24.dp)) {
                        if (query.isNotBlank()) {
                            if (!searching) {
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

            noteGroup(
                header = "已置顶",
                groupNotes = pinnedNotes,
                stampOf = ::stampOf,
                showPreview = showPreview,
                selecting = selecting,
                selected = selected,
                onOpenNote = onOpenNote,
                onToggleSelect = ::toggleSelect,
                onPin = { note -> Graph.appScope.launch { Graph.repo.setPinned(note.id, !note.pinned) } },
                onDelete = { note -> Graph.appScope.launch { Graph.repo.deleteNotes(listOf(note.id)) } },
            )
            if (!grouped) {
                noteGroup(
                    header = null,
                    groupNotes = rest,
                    stampOf = ::stampOf,
                    showPreview = showPreview,
                    selecting = selecting,
                    selected = selected,
                    onOpenNote = onOpenNote,
                    onToggleSelect = ::toggleSelect,
                    onPin = { note -> Graph.appScope.launch { Graph.repo.setPinned(note.id, !note.pinned) } },
                    onDelete = { note -> Graph.appScope.launch { Graph.repo.deleteNotes(listOf(note.id)) } },
                )
            }
            noteGroup(
                header = "今天",
                groupNotes = today,
                stampOf = ::stampOf,
                showPreview = showPreview,
                selecting = selecting,
                selected = selected,
                onOpenNote = onOpenNote,
                onToggleSelect = ::toggleSelect,
                onPin = { note -> Graph.appScope.launch { Graph.repo.setPinned(note.id, !note.pinned) } },
                onDelete = { note -> Graph.appScope.launch { Graph.repo.deleteNotes(listOf(note.id)) } },
            )
            noteGroup(
                header = "更早",
                groupNotes = earlier,
                stampOf = ::stampOf,
                showPreview = showPreview,
                selecting = selecting,
                selected = selected,
                onOpenNote = onOpenNote,
                onToggleSelect = ::toggleSelect,
                onPin = { note -> Graph.appScope.launch { Graph.repo.setPinned(note.id, !note.pinned) } },
                onDelete = { note -> Graph.appScope.launch { Graph.repo.deleteNotes(listOf(note.id)) } },
            )

            item { Spacer(Modifier.height(56.dp)) }
        }
    }

    if (showNewChild && folderId != null) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showNewChild = false },
            title = "新建子文件夹",
            actions =
                listOf(
                    MochiDialogAction(label = "取消", role = MochiDialogActionRole.Cancel, onClick = { showNewChild = false }),
                    MochiDialogAction(
                        label = "存储",
                        role = MochiDialogActionRole.Primary,
                        enabled = newChildName.isNotBlank(),
                        onClick = {
                            val name = newChildName.trim()
                            showNewChild = false
                            if (name.isNotEmpty()) {
                                Graph.appScope.launch { Graph.repo.createFolder(name, folderId) }
                            }
                        },
                    ),
                ).toImmutableList(),
        ) {
            MochiDialogTextField(
                value = newChildName,
                onValueChange = { newChildName = it.take(40) },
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
                            Graph.appScope.launch { Graph.repo.deleteFolderCascade(folder.id) }
                        },
                    ),
                ).toImmutableList(),
        )
    }

    if (showMoveSelected) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showMoveSelected = false },
            title = "移动到",
            actions =
                listOf(
                    MochiDialogAction(
                        label = "取消",
                        role = MochiDialogActionRole.Cancel,
                        onClick = { showMoveSelected = false },
                    ),
                ).toImmutableList(),
        ) {
            Column(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                MochiListSection {
                    folders.forEach { folder ->
                        MochiListRow(
                            title = folder.name,
                            onClick = {
                                showMoveSelected = false
                                val ids = selected.toList()
                                selecting = false
                                selectedIds = emptySet()
                                Graph.appScope.launch { Graph.repo.moveNotes(ids, folder.id) }
                            },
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
                            trailing = {
                                if (folder.id == folderId) {
                                    MochiIonicon(
                                        name = "checkmark",
                                        size = 18.dp,
                                        tint = palette.yellow,
                                        contentDescription = "当前文件夹",
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showDeleteSelected) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showDeleteSelected = false },
            title = "删除 ${selected.size} 个备忘录？",
            message = "选中的备忘录会移到最近删除。",
            actions =
                listOf(
                    MochiDialogAction(
                        label = "取消",
                        role = MochiDialogActionRole.Cancel,
                        onClick = { showDeleteSelected = false },
                    ),
                    MochiDialogAction(
                        label = "删除",
                        role = MochiDialogActionRole.Destructive,
                        onClick = {
                            showDeleteSelected = false
                            val ids = selected.toList()
                            selecting = false
                            selectedIds = emptySet()
                            Graph.appScope.launch { Graph.repo.deleteNotes(ids) }
                        },
                    ),
                ).toImmutableList(),
        )
    }
}

private fun LazyListScope.noteGroup(
    header: String?,
    groupNotes: List<NoteEntity>,
    stampOf: (NoteEntity) -> Long,
    showPreview: Boolean,
    selecting: Boolean,
    selected: Set<String>,
    onOpenNote: (String) -> Unit,
    onToggleSelect: (String) -> Unit,
    onPin: (NoteEntity) -> Unit,
    onDelete: (NoteEntity) -> Unit,
) {
    if (groupNotes.isEmpty()) return
    if (header != null) {
        item { NoteGroupHeader(header) }
    }
    itemsIndexed(groupNotes, key = { _, note -> note.id }) { index, note ->
        NoteRow(
            note = note,
            stamp = stampOf(note),
            showPreview = showPreview,
            showSeparator = index != groupNotes.lastIndex,
            selecting = selecting,
            selected = note.id in selected,
            onClick = { if (selecting) onToggleSelect(note.id) else onOpenNote(note.id) },
            onPin = { onPin(note) },
            onDelete = { onDelete(note) },
        )
    }
}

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
 * 一条备忘录：标题一行，时间加预览一行。长按出置顶 / 删除；
 * 选择模式下行首出圆圈，点行是勾选，长按菜单让位。
 */
@Composable
private fun NoteRow(
    note: NoteEntity,
    stamp: Long,
    showPreview: Boolean,
    showSeparator: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onPin: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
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

    val rowContent: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {
                        if (selecting) this.selected = selected
                    }.clickable(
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
            if (selecting) {
                SelectionCircle(selected = selected)
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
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

    if (selecting) {
        rowContent()
    } else {
        MochiContextMenu(
            items = menuItems,
            onItemClick = { index ->
                when (index) {
                    0 -> onPin()
                    1 -> onDelete()
                }
            },
        ) {
            rowContent()
        }
    }
}

/** 选择模式的行首圆圈：没勾是灰圈，勾上是黄底深勾。 */
@Composable
private fun SelectionCircle(selected: Boolean) {
    val palette = LocalIosPalette.current
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (selected) palette.yellow else Color.Transparent)
                .border(
                    width = 1.5.dp,
                    color = if (selected) palette.yellow else palette.tertiaryLabel,
                    shape = CircleShape,
                ),
    ) {
        if (selected) {
            MochiIonicon(
                name = "checkmark",
                size = 14.dp,
                tint = Color.Black,
                contentDescription = null,
            )
        }
    }
}

/**
 * 最近删除：行尾恢复，长按永久删除，顶栏清空。
 * 进入时若开着保留 30 天，过期清理走 Graph.appScope。
 */
@Composable
fun TrashScreen(onBack: () -> Unit) {
    val notes by Graph.repo.notes
        .observeTrash()
        .collectAsStateWithLifecycle(emptyList())
    var showClearAll by remember { mutableStateOf(false) }
    var pendingPurge by remember { mutableStateOf<NoteEntity?>(null) }
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    val keepTrash by Settings.keepTrash30Days.collectAsStateWithLifecycle()

    LaunchedEffect(keepTrash) {
        if (keepTrash) {
            val cutoff = System.currentTimeMillis() - Settings.TRASH_RETENTION_MILLIS
            Graph.appScope.launch { Graph.repo.purgeTrash(cutoff) }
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
                                "删除的备忘录会在这里保留 30 天，超过后自动永久删除。长按一条可以立即永久删除。"
                            } else {
                                "已关闭自动清理，删掉的备忘录会一直留在这里。长按一条可以永久删除。"
                            },
                    ) {
                        notes.forEach { note ->
                            TrashRow(
                                note = note,
                                onRestore = { Graph.appScope.launch { Graph.repo.restoreNote(note.id) } },
                                onPurge = { pendingPurge = note },
                            )
                        }
                    }
                    Spacer(Modifier.height(MochiListDefaults.SectionSpacing))
                }
            }
        }
    }

    pendingPurge?.let { note ->
        MochiDialog(
            visible = true,
            onDismissRequest = { pendingPurge = null },
            title = "永久删除这条备忘录？",
            message = "删除后不能恢复。",
            actions =
                listOf(
                    MochiDialogAction(label = "取消", role = MochiDialogActionRole.Cancel, onClick = { pendingPurge = null }),
                    MochiDialogAction(
                        label = "永久删除",
                        role = MochiDialogActionRole.Destructive,
                        onClick = {
                            pendingPurge = null
                            Graph.appScope.launch { Graph.repo.purgeNote(note.id) }
                        },
                    ),
                ).toImmutableList(),
        )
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
                            Graph.appScope.launch { Graph.repo.purgeTrash(Long.MAX_VALUE) }
                        },
                    ),
                ).toImmutableList(),
        )
    }
}

@Composable
private fun TrashRow(
    note: NoteEntity,
    onRestore: () -> Unit,
    onPurge: () -> Unit,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    val menuItems =
        remember {
            listOf(
                MochiItem("恢复", icon = { tint ->
                    MochiIonicon("arrow-undo-outline", size = 20.dp, tint = tint, contentDescription = null)
                }),
                MochiItem("永久删除", destructive = true, icon = { tint ->
                    MochiIonicon("trash-outline", size = 20.dp, tint = tint, contentDescription = null)
                }),
            )
        }
    MochiContextMenu(
        items = menuItems,
        onItemClick = { index ->
            when (index) {
                0 -> onRestore()
                1 -> onPurge()
            }
        },
    ) {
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
                                onClick = onRestore,
                            ).semantics { contentDescription = "恢复 ${note.title.ifBlank { "无标题" }}" }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            },
        )
    }
}
