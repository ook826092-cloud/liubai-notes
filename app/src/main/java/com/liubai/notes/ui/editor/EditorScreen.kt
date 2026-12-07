package com.liubai.notes.ui.editor

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liubai.notes.DEFAULT_FOLDER_ID
import com.liubai.notes.Graph
import com.liubai.notes.LiubaiApp
import com.liubai.notes.data.AttachmentEntity
import com.liubai.notes.data.AttachmentStore
import com.liubai.notes.data.Block
import com.liubai.notes.data.BlockCodec
import com.liubai.notes.data.BlockType
import com.liubai.notes.data.NoteEntity
import com.liubai.notes.data.Transfer
import com.liubai.notes.ui.formatDateLine
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupDropdownItem
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import java.util.UUID

private const val SNAPSHOT_DELAY_MS = 400L

/** 撤销栈最多留这么多步，再多也用不上。 */
private const val MAX_UNDO = 50

/** 连续打字算一步撤销：两次改动隔得比这还近，就不再往栈里压。 */
private const val UNDO_BURST_MS = 800L

/** 撤销要退回去的一版：标题 + 全部块。 */
private data class EditorSnapshot(
    val title: String,
    val blocks: List<Block>,
)

/**
 * 编辑页：顶栏左边返回；右边是撤销圆钮、「分享 / 更多」胶囊、「完成」黄圆白勾（iOS 26 备忘录同款）。
 * 正文是块列表——日期小字、标题 22 粗，然后一行一个块（正文 / 标题 / 小标题 / 项目符号 / 编号 / 核对清单）。
 * 键盘弹起时内容区整体收上去（imePadding），键盘上方是格式工具条，没有第二颗「完成」。
 */
@Composable
fun EditorScreen(
    noteId: String?,
    folderId: String?,
    onBack: () -> Unit,
) {
    val id =
        remember(noteId) {
            noteId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        }
    val freshNote = noteId.isNullOrBlank()

    val focus = LocalFocusManager.current
    // 新建的笔记进来就能打字，不用先点一下标题
    val titleFocus = remember { FocusRequester() }
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    val context = LocalContext.current
    val density = LocalDensity.current

    // 保存走应用级作用域：返回时页面已经离开组合树，页面自己的 scope 会被取消，写到一半就没了
    val appScope = (context.applicationContext as LiubaiApp).scope

    var title by remember(id) { mutableStateOf("") }
    var blocks by remember(id) { mutableStateOf(listOf(Block())) }
    var createdAt by remember(id) { mutableStateOf(System.currentTimeMillis()) }
    // 归属文件夹以库里的为准：从搜索页、深链进来时外面传的可能是空的，
    // 拿它当归属会把一条笔记悄悄搬回「我的备忘录」。
    var targetFolder by remember(id) { mutableStateOf(folderId ?: DEFAULT_FOLDER_ID) }
    // 置顶和锁定是列表那边管的，编辑页只是原样带回去：
    // 不带上就会在保存时把一条已置顶的笔记悄悄改回未置顶。
    var pinned by remember(id) { mutableStateOf(false) }
    var locked by remember(id) { mutableStateOf(false) }
    var loaded by remember(id) { mutableStateOf(false) }
    // 只有真编辑过才写库：否则打开旧笔记什么都没改，也会把「修改时间」刷成现在
    var dirty by remember(id) { mutableStateOf(false) }
    // 删掉之后不能再被 save() 救回来：离开页面时 onDispose 还会再存一次
    var deleted by remember(id) { mutableStateOf(false) }
    val history = remember(id) { mutableStateListOf<EditorSnapshot>() }
    var lastPushAt by remember(id) { mutableStateOf(0L) }
    var moreExpanded by remember(id) { mutableStateOf(false) }
    var showDelete by remember(id) { mutableStateOf(false) }
    var showMove by remember(id) { mutableStateOf(false) }
    // 格式工具条作用在有焦点的那一块上；没有焦点就落到最后一块
    var focusedBlockId by remember(id) { mutableStateOf<String?>(null) }
    var focusRequestId by remember(id) { mutableStateOf<String?>(null) }
    // 这篇笔记的附件：id → 行。插入和删除时跟着改，不用每次重查库
    var attachments by remember(id) { mutableStateOf(emptyMap<String, AttachmentEntity>()) }

    // onDispose 是最晚的一次机会，那时读普通变量拿到的是旧快照，所以统一走 updatedState
    val snapTitle = rememberUpdatedState(title)
    val snapBlocks = rememberUpdatedState(blocks)
    val snapCreatedAt = rememberUpdatedState(createdAt)
    val snapFolder = rememberUpdatedState(targetFolder)
    val snapPinned = rememberUpdatedState(pinned)
    val snapLocked = rememberUpdatedState(locked)
    val snapDirty = rememberUpdatedState(dirty)
    val snapLoaded = rememberUpdatedState(loaded)
    val snapDeleted = rememberUpdatedState(deleted)

    fun save() {
        // 已经删了，再存就是把它救回来
        if (snapDeleted.value) return
        // 没读到库里的内容就存，会把原来那条覆盖成空
        if (!snapLoaded.value) return
        // 一个字没动就不写，免得白刷修改时间
        if (!snapDirty.value) return
        val t = snapTitle.value
        val current = snapBlocks.value
        val plain = BlockCodec.plainText(current)
        val c = snapCreatedAt.value
        // 新建的空白笔记不落库，免得列表里多一条空壳
        if (freshNote && t.isBlank() && plain.isBlank()) return
        val now = System.currentTimeMillis()
        val json = BlockCodec.encode(current)
        appScope.launch {
            val note =
                NoteEntity(
                    id = id,
                    folderId = snapFolder.value,
                    title = t,
                    bodyPlain = plain,
                    contentJson = json,
                    preview = plain.replace("\n", " ").trim().take(60),
                    createdAt = c,
                    updatedAt = now,
                    pinned = snapPinned.value,
                    locked = snapLocked.value,
                )
            Graph.notes.upsert(note)
            Graph.noteFts.indexNote(note)
        }
    }

    // 系统返回手势、上滑杀进程，都走这里，不经过顶栏按钮
    DisposableEffect(id) {
        onDispose { save() }
    }

    /** 改动前把上一版压栈。打字按一串算一步，换块类型、拆分、删除这种结构改动每次都压。 */
    fun pushHistory(structural: Boolean) {
        val now = System.currentTimeMillis()
        if (!structural && now - lastPushAt < UNDO_BURST_MS) return
        history.add(EditorSnapshot(title, blocks))
        if (history.size > MAX_UNDO) history.removeAt(0)
        lastPushAt = now
    }

    fun undo() {
        val last = history.removeLastOrNull() ?: return
        title = last.title
        blocks = last.blocks
        dirty = true
        lastPushAt = 0L
    }

    fun updateText(
        blockId: String,
        text: String,
    ) {
        pushHistory(false)
        blocks = blocks.map { if (it.id == blockId) it.copy(text = text) else it }
        dirty = true
    }

    /** 回车或粘贴多行：把这一块拆成几块，光标落到拆出来的第一块。 */
    fun splitBlock(
        blockId: String,
        text: String,
    ) {
        val index = blocks.indexOfFirst { it.id == blockId }
        if (index < 0) return
        pushHistory(true)
        val current = blocks[index]
        val parts = text.split('\n')
        // 标题后面回车给正文；列表和核对清单后面回车接着同一种
        val nextType =
            when (current.type) {
                BlockType.HEADING, BlockType.SUBHEADING -> BlockType.BODY
                else -> current.type
            }
        val tail =
            parts.drop(1).map { part ->
                Block(type = nextType, text = part, indent = current.indent)
            }
        val updated = blocks.toMutableList()
        updated[index] = current.copy(text = parts.first())
        updated.addAll(index + 1, tail)
        blocks = updated
        dirty = true
        focusRequestId = tail.firstOrNull()?.id
    }

    /** 光标在块开头按退格：先退缩进，再去标记，最后并到上一块。 */
    fun backspaceAtStart(blockId: String) {
        val index = blocks.indexOfFirst { it.id == blockId }
        if (index < 0) return
        val current = blocks[index]
        val nothingToDo = current.indent == 0 && current.type == BlockType.BODY && index == 0
        if (nothingToDo) return
        pushHistory(true)
        if (current.indent > 0) {
            blocks = blocks.map { if (it.id == blockId) it.copy(indent = it.indent - 1) else it }
        } else if (current.type != BlockType.BODY) {
            blocks = blocks.map { if (it.id == blockId) it.copy(type = BlockType.BODY, checked = false) else it }
        } else {
            val previous = blocks[index - 1]
            val merged = previous.copy(text = previous.text + current.text)
            val updated = blocks.toMutableList()
            updated[index - 1] = merged
            updated.removeAt(index)
            blocks = updated
            focusRequestId = merged.id
        }
        dirty = true
    }

    /** 再点一次同一种类型就变回正文，和 iOS 一样是个开关。 */
    fun setBlockType(
        blockId: String,
        type: BlockType,
    ) {
        pushHistory(true)
        blocks =
            blocks.map {
                if (it.id != blockId) {
                    it
                } else if (it.type == type) {
                    it.copy(type = BlockType.BODY, checked = false)
                } else {
                    it.copy(type = type, checked = false)
                }
            }
        dirty = true
    }

    fun changeIndent(
        blockId: String,
        delta: Int,
    ) {
        pushHistory(true)
        blocks =
            blocks.map {
                if (it.id == blockId) it.copy(indent = (it.indent + delta).coerceIn(0, Block.MAX_INDENT)) else it
            }
        dirty = true
    }

    fun toggleChecked(blockId: String) {
        pushHistory(true)
        blocks = blocks.map { if (it.id == blockId) it.copy(checked = !it.checked) else it }
        dirty = true
    }

    /** 插入一个附件：文件落盘 → 写 attachments 表 → 在光标所在块后面插一个附件块。 */
    fun addAttachment(
        uri: Uri,
        kind: String,
    ) {
        val key = AttachmentStore.copyIn(context, uri)
        if (key == null) {
            Toast.makeText(context, "这个文件读不了", Toast.LENGTH_SHORT).show()
            return
        }
        val meta = AttachmentStore.meta(context, uri)
        val name = meta?.first ?: "附件"
        val entity =
            AttachmentEntity(
                id = UUID.randomUUID().toString(),
                noteId = id,
                kind = kind,
                name = name,
                size = meta?.second ?: 0L,
                refType = AttachmentStore.REF_LOCAL,
                refValue = key,
                mime = AttachmentStore.mimeOf(context, uri),
                createdAt = System.currentTimeMillis(),
            )
        appScope.launch { Graph.attachments.upsert(entity) }
        attachments = attachments + (entity.id to entity)
        pushHistory(true)
        val block =
            Block(
                type = if (kind == "image") BlockType.IMAGE else BlockType.FILE,
                text = name,
                attachmentId = entity.id,
            )
        val anchor = blocks.indexOfFirst { it.id == focusedBlockId }
        val updated = blocks.toMutableList()
        if (anchor >= 0) updated.add(anchor + 1, block) else updated.add(block)
        // 附件块后面得留一块能打字的，不然插完图就没地方写字了
        if (updated.last().id == block.id) updated.add(Block())
        blocks = updated
        dirty = true
    }

    /**
     * 删附件块：块、库里的行、磁盘上的文件一起清。
     * 不进撤销栈——撤销回来的块已经没有文件了，给一个「附件已丢失」的空块更让人糊涂。
     */
    fun removeAttachment(blockId: String) {
        val block = blocks.firstOrNull { it.id == blockId } ?: return
        val updated = blocks.filterNot { it.id == blockId }
        blocks = if (updated.isEmpty()) listOf(Block()) else updated
        dirty = true
        block.attachmentId?.let { attachmentId ->
            val entity = attachments[attachmentId]
            attachments = attachments - attachmentId
            appScope.launch {
                Graph.attachments.delete(attachmentId)
                entity?.let { AttachmentStore.delete(context, it.refValue) }
            }
        }
        Toast.makeText(context, "附件已删除", Toast.LENGTH_SHORT).show()
    }

    val exportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
            if (uri != null) {
                // 用内存里这一刻的内容导，不依赖库里的旧版本
                val note =
                    NoteEntity(
                        id = id,
                        folderId = snapFolder.value,
                        title = snapTitle.value,
                        bodyPlain = BlockCodec.plainText(snapBlocks.value),
                        contentJson = BlockCodec.encode(snapBlocks.value),
                        preview = "",
                        createdAt = snapCreatedAt.value,
                        updatedAt = System.currentTimeMillis(),
                        pinned = snapPinned.value,
                        locked = snapLocked.value,
                    )
                val ok = Transfer.writeText(context, uri, Transfer.exportMarkdown(note))
                Toast.makeText(context, if (ok) "导出好了" else "导出失败", Toast.LENGTH_SHORT).show()
            }
        }

    val photoLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let { addAttachment(it, "image") }
        }

    val fileLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { addAttachment(it, "file") }
        }

    fun share() {
        val plain = BlockCodec.plainText(blocks)
        val text = listOf(title, plain).filter { it.isNotBlank() }.joinToString("\n\n").trim()
        if (text.isBlank()) return
        val send =
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
        context.startActivity(Intent.createChooser(send, "分享"))
    }

    // 「更多」菜单：置顶、移动、删除，跟列表页长按菜单同一套词
    val moreItems =
        remember(pinned) {
            listOf(
                MochiItem(
                    if (pinned) "取消置顶" else "置顶",
                    icon = { tint -> MochiIonicon("pin", size = 20.dp, tint = tint, contentDescription = null) },
                ),
                MochiItem(
                    "移动到…",
                    icon = { tint ->
                        MochiIonicon("folder-open-outline", size = 20.dp, tint = tint, contentDescription = null)
                    },
                ),
                MochiItem(
                    "导出为 Markdown",
                    icon = { tint ->
                        MochiIonicon("download-outline", size = 20.dp, tint = tint, contentDescription = null)
                    },
                ),
                MochiItem(
                    "插入照片",
                    icon = { tint ->
                        MochiIonicon("image-outline", size = 20.dp, tint = tint, contentDescription = null)
                    },
                ),
                MochiItem(
                    "插入文件",
                    icon = { tint ->
                        MochiIonicon("document-outline", size = 20.dp, tint = tint, contentDescription = null)
                    },
                ),
                MochiItem("删除", destructive = true, icon = { tint ->
                    MochiIonicon("trash-outline", size = 20.dp, tint = tint, contentDescription = null)
                }),
            ).toImmutableList()
        }

    // 新建：读完（虽然新建没东西可读）就把光标放标题上，键盘直接起来
    LaunchedEffect(loaded, freshNote) {
        if (loaded && freshNote) {
            try {
                titleFocus.requestFocus()
            } catch (_: IllegalStateException) {
                // 还没上树就请求会抛，忽略
            }
        }
    }

    LaunchedEffect(id) {
        if (!loaded) {
            if (!freshNote) {
                Graph.notes.byId(id)?.let { note ->
                    title = note.title
                    // 0.1 的老笔记没有 contentJson，按纯文本拆成正文块
                    val decoded = BlockCodec.decode(note.contentJson) ?: BlockCodec.fromPlainText(note.bodyPlain)
                    blocks = decoded.ifEmpty { listOf(Block()) }
                    createdAt = note.createdAt
                    pinned = note.pinned
                    locked = note.locked
                    targetFolder = note.folderId ?: DEFAULT_FOLDER_ID
                    attachments = Graph.attachments.byNote(id).associateBy { it.id }
                }
            }
            loaded = true
        }
    }

    // 草稿快照：停手 400ms 落一次，固定不给开关
    LaunchedEffect(title, blocks, loaded, dirty) {
        if (!loaded || !dirty) return@LaunchedEffect
        delay(SNAPSHOT_DELAY_MS)
        save()
    }

    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val targetBlockId = blocks.firstOrNull { it.id == focusedBlockId }?.id ?: blocks.lastOrNull()?.id
    val currentType = blocks.firstOrNull { it.id == targetBlockId }?.type ?: BlockType.BODY

    // imePadding：键盘弹起时内容区从下面收上去，光标不会被键盘盖住。
    // 开了边到边之后窗口不会自己缩，不加这一句正文最后几行就藏在键盘后面。
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MochiDefaults.groupedBackground())
                .imePadding(),
    ) {
        MochiCompactTitleScaffold(
            title = "",
            modifier = Modifier.weight(1f),
            navigationIcon = {
                MochiBarIconButton(
                    onClick = {
                        focus.clearFocus()
                        save()
                        onBack()
                    },
                ) {
                    MochiIonicon(
                        name = "chevron-back",
                        size = 22.dp,
                        tint = palette.yellow,
                        contentDescription = "返回",
                    )
                }
            },
            actions = {
                // 撤销：独立圆钮，iOS 26 编辑页右上第一颗；没有可撤的步就置灰
                MochiBarIconButton(
                    onClick = { undo() },
                    enabled = history.isNotEmpty(),
                ) {
                    MochiIonicon(
                        name = "arrow-undo-outline",
                        size = 20.dp,
                        tint = palette.yellow,
                        contentDescription = "撤销",
                    )
                }

                // 分享 + 更多 共用一颗胶囊
                MochiBarGroup {
                    MochiBarGroupItem(onClick = { share() }) {
                        MochiIonicon(
                            name = "share-outline",
                            size = 20.dp,
                            tint = palette.yellow,
                            contentDescription = "分享",
                        )
                    }
                    MochiBarGroupDropdownItem(
                        expanded = moreExpanded,
                        onExpandedChange = { moreExpanded = it },
                        items = moreItems,
                        onItemClick = { index ->
                            moreExpanded = false
                            when (index) {
                                0 -> {
                                    pinned = !pinned
                                    dirty = true
                                }

                                1 -> {
                                    showMove = true
                                }

                                2 -> {
                                    exportLauncher.launch(
                                        Transfer.safeFileName(snapTitle.value.ifBlank { "无标题" }) + ".md",
                                    )
                                }

                                3 -> {
                                    photoLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                }

                                4 -> {
                                    fileLauncher.launch(arrayOf("*/*"))
                                }

                                5 -> {
                                    showDelete = true
                                }
                            }
                        },
                    ) {
                        MochiIonicon(
                            name = "ellipsis-horizontal",
                            size = 20.dp,
                            tint = palette.yellow,
                            contentDescription = "更多",
                        )
                    }
                }

                DoneButton(
                    onClick = {
                        focus.clearFocus()
                        save()
                        onBack()
                    },
                )
            },
            background = MochiDefaults.groupedBackground(),
            contentSpacing = 8.dp,
        ) {
            Text(
                text = formatDateLine(createdAt),
                style = styles.footnote,
                color = palette.tertiaryLabel,
                modifier = Modifier.padding(top = 4.dp),
            )

            BasicTextField(
                value = title,
                onValueChange = {
                    if (it != title) pushHistory(false)
                    title = it
                    dirty = true
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .focusRequester(titleFocus)
                        .onPreviewKeyEvent { event ->
                            // 标题里回车不换行，直接跳到正文第一块
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                                focusRequestId = blocks.firstOrNull()?.id
                                true
                            } else {
                                false
                            }
                        },
                textStyle =
                    styles.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = palette.label,
                    ),
                cursorBrush = SolidColor(palette.yellow),
                decorationBox = { inner ->
                    Box {
                        if (title.isEmpty()) {
                            Text(
                                text = "标题",
                                style = styles.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = palette.placeholderText,
                            )
                        }
                        inner()
                    }
                },
            )

            blocks.forEachIndexed { index, block ->
                key(block.id) {
                    if (block.type == BlockType.IMAGE || block.type == BlockType.FILE) {
                        val attachment = block.attachmentId?.let { attachments[it] }
                        AttachmentRow(
                            block = block,
                            attachment = attachment,
                            onOpen = { attachment?.let { openAttachment(context, it) } },
                            onRemove = { removeAttachment(block.id) },
                        )
                    } else {
                        BlockRow(
                            block = block,
                            number = BlockCodec.numberAt(blocks, index),
                            placeholder = if (index == 0 && block.type == BlockType.BODY) "开始写…" else null,
                            focusRequest = focusRequestId == block.id,
                            onFocusHandled = { focusRequestId = null },
                            onFocused = { focusedBlockId = block.id },
                            onTextChange = { text -> updateText(block.id, text) },
                            onSplit = { text -> splitBlock(block.id, text) },
                            onBackspaceAtStart = { backspaceAtStart(block.id) },
                            onToggleChecked = { toggleChecked(block.id) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(60.dp))
        }

        if (imeVisible) {
            FormatToolbar(
                currentType = currentType,
                onType = { type -> targetBlockId?.let { setBlockType(it, type) } },
                onIndent = { delta -> targetBlockId?.let { changeIndent(it, delta) } },
            )
        }
    }

    // 移动到别的文件夹：只改归属，保存时跟着一起写库
    if (showMove) {
        MoveFolderDialog(
            currentFolderId = targetFolder,
            onDismiss = { showMove = false },
            onPick = { picked ->
                showMove = false
                if (picked != targetFolder) {
                    targetFolder = picked
                    dirty = true
                }
            },
        )
    }

    // 删除要二次确认：iOS 备忘录删之前也会问一句
    if (showDelete) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showDelete = false },
            title = "删除这条备忘录？",
            message = "删掉的备忘录会移到最近删除。",
            actions =
                listOf(
                    MochiDialogAction(label = "取消", role = MochiDialogActionRole.Cancel, onClick = { showDelete = false }),
                    MochiDialogAction(
                        label = "删除",
                        role = MochiDialogActionRole.Destructive,
                        onClick = {
                            showDelete = false
                            // 先立旗：离开页面时 onDispose 还会 save()，不拦住就白删了
                            deleted = true
                            appScope.launch { Graph.notes.softDelete(id, System.currentTimeMillis()) }
                            onBack()
                        },
                    ),
                ).toImmutableList(),
        )
    }
}

/**
 * 选目标文件夹：一张分组卡片列出所有文件夹，当前所在的打一颗勾。
 * 没有「新建文件夹」入口——那个动作在文件夹页，新建的文件夹下一轮自然就在列表里。
 */
@Composable
private fun MoveFolderDialog(
    currentFolderId: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val folders by Graph.folders.observeAll().collectAsStateWithLifecycle(emptyList())
    val palette = LocalIosPalette.current

    MochiDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = "移动到",
        actions =
            listOf(
                MochiDialogAction(label = "取消", role = MochiDialogActionRole.Cancel, onClick = onDismiss),
            ).toImmutableList(),
    ) {
        Column(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
            MochiListSection {
                folders.forEach { folder ->
                    MochiListRow(
                        title = folder.name,
                        onClick = { onPick(folder.id) },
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
                            if (folder.id == currentFolderId) {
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

/**
 * 顶栏右上角的「完成」：44 的黄色实心圆，白勾（iOS 26 备忘录这颗是黄底白勾）。
 * 手感全部来自 [MochiIconButton]——按下放大、光心跟手、松手阻尼回弹，
 * 不是自己贴一块底色再挂个 clickable。
 */
@Composable
private fun DoneButton(onClick: () -> Unit) {
    val palette = LocalIosPalette.current
    val colors =
        remember(palette) {
            MochiButtonColors(
                container = palette.yellow,
                content = Color.White,
                outline = Color.Transparent,
                pressedContainer = Color.Transparent,
                glow = Color.White.copy(alpha = 0.35f),
                disabledContainer = palette.yellow.copy(alpha = 0.4f),
                disabledContent = Color.White.copy(alpha = 0.3f),
            )
        }

    MochiIconButton(
        onClick = onClick,
        style = MochiButtonStyle.Filled,
        colors = colors,
        size = 44.dp,
    ) {
        MochiIonicon(
            name = "checkmark",
            size = 18.dp,
            tint = Color.White,
            contentDescription = "完成",
        )
    }
}
