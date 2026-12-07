package com.liubai.notes.ui.editor

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liubai.notes.DEFAULT_FOLDER_ID
import com.liubai.notes.Graph
import com.liubai.notes.data.AttachmentEntity
import com.liubai.notes.data.AttachmentStore
import com.liubai.notes.data.Block
import com.liubai.notes.data.BlockCodec
import com.liubai.notes.data.BlockType
import com.liubai.notes.data.NoteEntity
import com.liubai.notes.data.Transfer
import com.liubai.notes.flutter.FlutterPages
import com.liubai.notes.ui.formatDateLine
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import java.util.UUID

private const val SAVE_DEBOUNCE_MS = 400L
private const val MAX_UNDO = 50
private const val UNDO_BURST_MS = 800L
private const val MAX_ATTACHMENT_BYTES = 50L * 1024 * 1024

/**
 * 保存判定抽成纯函数供单测：没加载完不存（会拿空内容盖掉原文），
 * 已删除不存（存了就是复活），没改动不存（免得白刷修改时间），
 * 空白新笔记不落库（免得列表里多一条空壳）。
 */
object SavePolicy {
    fun shouldSave(
        loaded: Boolean,
        deleted: Boolean,
        dirty: Boolean,
        isNew: Boolean,
        titleBlank: Boolean,
        bodyBlank: Boolean,
    ): Boolean {
        if (!loaded || deleted || !dirty) return false
        if (isNew && titleBlank && bodyBlank) return false
        return true
    }
}

/** 撤销要退回去的一版：标题 + 全部块。 */
private data class EditorSnapshot(
    val title: String,
    val blocks: List<Block>,
)

/** 页内查找的一处命中：blockIndex 为 -1 指标题，其余指块下标。 */
private data class FindHit(
    val blockIndex: Int,
    val start: Int,
    val end: Int,
)

/**
 * 编辑页。noteId 为 null 或空是新建，落 [folderId]；已有笔记的归属以库里为准。
 *
 * 保存只有一条路：调用时一次性捕获完整 [NoteEntity] 快照，交给
 * [Graph.appScope] 里的 repo.saveNote 串行落库。停手 400ms 防抖存一次，
 * 切后台（ON_PAUSE）和离开页面（onDispose）各补一次。
 */
@Composable
fun EditorScreen(
    noteId: String?,
    folderId: String,
    onBack: () -> Unit,
) {
    val isNew = noteId.isNullOrBlank()
    val id = remember(noteId) { noteId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString() }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var title by remember(id) { mutableStateOf("") }
    var blocks by remember(id) { mutableStateOf(listOf(Block())) }
    var createdAt by remember(id) { mutableStateOf(System.currentTimeMillis()) }
    var updatedAt by remember(id) { mutableStateOf(System.currentTimeMillis()) }
    var targetFolder by remember(id) { mutableStateOf(folderId.ifBlank { DEFAULT_FOLDER_ID }) }
    var pinned by remember(id) { mutableStateOf(false) }
    // 新建没东西可读，直接可编辑；已有笔记读完前 loaded 为假，输入区不渲染
    var loaded by remember(id) { mutableStateOf(isNew) }
    var gone by remember(id) { mutableStateOf(false) }
    var loadFailed by remember(id) { mutableStateOf(false) }
    var showSaveError by remember(id) { mutableStateOf(false) }
    var dirty by remember(id) { mutableStateOf(false) }
    var deleted by remember(id) { mutableStateOf(false) }
    // 新笔记一旦落过库就不再算「新」：之后清空也要把清空存下去
    var persisted by remember(id) { mutableStateOf(!isNew) }
    val history = remember(id) { mutableStateListOf<EditorSnapshot>() }
    var lastPushAt by remember(id) { mutableStateOf(0L) }
    var focusedBlockId by remember(id) { mutableStateOf<String?>(null) }
    var focusedSelection by remember(id) { mutableStateOf<IntRange?>(null) }
    var focusRequestId by remember(id) { mutableStateOf<String?>(null) }
    var focusCursor by remember(id) { mutableStateOf<Int?>(null) }
    var moreExpanded by remember(id) { mutableStateOf(false) }
    var showDelete by remember(id) { mutableStateOf(false) }
    var showMove by remember(id) { mutableStateOf(false) }
    var findOpen by remember(id) { mutableStateOf(false) }
    var findQuery by remember(id) { mutableStateOf("") }
    var findIndex by remember(id) { mutableStateOf(0) }
    var pendingExport by remember(id) { mutableStateOf<NoteEntity?>(null) }
    val titleFocus = remember { FocusRequester() }

    val attachments by remember(id) { Graph.repo.attachments.observeByNote(id) }
        .collectAsStateWithLifecycle(emptyList())
    val attachmentById = remember(attachments) { attachments.associateBy { it.id } }

    // 上面的状态都是 remember 委托，闭包捕获的是委托本身，
    // onDispose / ON_PAUSE 里读到的仍是最新值，不需要再套一层 updatedState。

    /**
     * 一次性捕获完整快照。判定不过返回 null；捕获成功即清 dirty，
     * 之后的新改动会重新置 dirty，不会被这次保存吞掉。
     * [touchState] 为假时不动 Compose 状态，供 onDispose 这种收尾时机用。
     */
    fun captureEntity(touchState: Boolean): NoteEntity? {
        val currentBlocks = blocks
        val bodyBlank = currentBlocks.all { it.text.isBlank() && it.attachmentId == null }
        val should =
            SavePolicy.shouldSave(
                loaded = loaded,
                deleted = deleted,
                dirty = dirty,
                isNew = !persisted,
                titleBlank = title.isBlank(),
                bodyBlank = bodyBlank,
            )
        if (!should) return null
        val now = System.currentTimeMillis()
        val entity =
            NoteEntity(
                id = id,
                folderId = targetFolder,
                title = title,
                bodyPlain = BlockCodec.plainText(currentBlocks),
                contentJson = BlockCodec.encode(currentBlocks),
                preview = BlockCodec.previewOf(currentBlocks),
                createdAt = createdAt,
                updatedAt = now,
                pinned = pinned,
                deletedAt = null,
            )
        if (touchState) {
            dirty = false
            persisted = true
            updatedAt = now
        }
        return entity
    }

    // 每次重组把待存快照捕获进普通持有者（不写状态、不触发重组），
    // onDispose 只用这份已捕获的快照，绝不在销毁时读活状态——
    // 深链压栈替换组合时活状态可能已经是新页的了。
    val pendingSnapshot =
        remember(id) {
            object {
                var entity: NoteEntity? = null
                var allowCreate: Boolean = false
            }
        }
    SideEffect {
        pendingSnapshot.allowCreate = !persisted
        pendingSnapshot.entity = captureEntity(touchState = false)
    }

    fun launchSave(
        entity: NoteEntity,
        allowCreate: Boolean,
    ) {
        Graph.appScope.launch {
            try {
                Graph.repo.saveNote(entity, allowCreate = allowCreate)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    // 没存上就把 dirty 还回去并提示，用户能重试，不静默丢改动
                    dirty = true
                    showSaveError = true
                    Toast.makeText(context, "没能保存", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun saveNow(touchState: Boolean = true) {
        val allowCreate = !persisted
        val entity = captureEntity(touchState) ?: return
        launchSave(entity, allowCreate)
    }

    // 离开页面是最后一次落盘机会；系统返回手势、深链压栈都走这里
    DisposableEffect(id) {
        onDispose { pendingSnapshot.entity?.let { launchSave(it, pendingSnapshot.allowCreate) } }
    }

    // 切后台立刻落盘，不等防抖：进程可能在后台被杀
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, id) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE) saveNow()
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 已有笔记：读完才放行编辑；查不到或已删除就提示并返回，绝不拿空内容复活它
    LaunchedEffect(id) {
        if (isNew) return@LaunchedEffect
        val note =
            try {
                Graph.repo.notes.byId(id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 读库失败不能崩、也不能停在「加载中…」：提示后返回，原文不动
                loadFailed = true
                return@LaunchedEffect
            }
        if (note == null || note.deletedAt != null) {
            gone = true
            return@LaunchedEffect
        }
        title = note.title
        val decoded = BlockCodec.decode(note.contentJson)
        blocks =
            when {
                !decoded.isNullOrEmpty() -> decoded
                note.bodyPlain.isNotEmpty() -> listOf(Block(text = note.bodyPlain))
                else -> listOf(Block())
            }
        createdAt = note.createdAt
        updatedAt = note.updatedAt
        pinned = note.pinned
        targetFolder = note.folderId.ifBlank { DEFAULT_FOLDER_ID }
        loaded = true
    }

    LaunchedEffect(gone) {
        if (gone) {
            Toast.makeText(context, "这条备忘录已不存在", Toast.LENGTH_SHORT).show()
            onBack()
        }
    }

    LaunchedEffect(loadFailed) {
        if (loadFailed) {
            Toast.makeText(context, "没能打开这条备忘录", Toast.LENGTH_SHORT).show()
            onBack()
        }
    }

    // 新建不自动聚焦、不弹键盘（界面规格 4.3），用户点哪写哪。

    // 防抖保存：停手 400ms 落一次
    LaunchedEffect(title, blocks, targetFolder, pinned, loaded, dirty) {
        if (!loaded || !dirty) return@LaunchedEffect
        delay(SAVE_DEBOUNCE_MS)
        saveNow()
    }

    /** 改动前把上一版压栈。打字按一串算一步，结构改动每次都压。 */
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
        val current = blocks.firstOrNull { it.id == blockId } ?: return
        if (current.text == text) return
        pushHistory(false)
        blocks =
            blocks.map {
                if (it.id == blockId) {
                    it.copy(text = text, spans = adjustSpans(it.text, text, it.spans))
                } else {
                    it
                }
            }
        dirty = true
    }

    /** 回车或粘贴多行：拆成几块，光标落到拆出来的第一块开头。 */
    fun splitBlock(
        blockId: String,
        text: String,
    ) {
        val index = blocks.indexOfFirst { it.id == blockId }
        if (index < 0) return
        val current = blocks[index]
        val parts = text.split('\n')
        // 空列表项上回车是退出列表，不是再加一个空项
        val listLike =
            current.type == BlockType.BULLET || current.type == BlockType.NUMBERED ||
                current.type == BlockType.CHECKLIST
        if (listLike && current.text.isBlank() && parts.all { it.isBlank() }) {
            pushHistory(true)
            blocks = blocks.map { if (it.id == blockId) it.copy(type = BlockType.BODY, checked = false) else it }
            dirty = true
            return
        }
        pushHistory(true)
        val nextType =
            when (current.type) {
                BlockType.HEADING, BlockType.SUBHEADING, BlockType.SUBTITLE -> BlockType.BODY
                else -> current.type
            }
        // span 按第一处换行切：前半留原块，其余部分先不带样式
        val (headSpans, tailSpans) = splitSpans(current.spans, parts.first().length)
        val tail =
            parts.drop(1).mapIndexed { partIndex, part ->
                Block(
                    type = nextType,
                    text = part,
                    indent = current.indent,
                    spans = if (partIndex == 0) tailSpans else emptyList(),
                )
            }
        val updated = blocks.toMutableList()
        updated[index] = current.copy(text = parts.first(), spans = headSpans)
        updated.addAll(index + 1, tail)
        blocks = updated
        dirty = true
        focusRequestId = tail.firstOrNull()?.id
        focusCursor = 0
    }

    /** 光标在块开头按退格：先退缩进，再去标记，最后并到上一块。 */
    fun backspaceAtStart(blockId: String) {
        val index = blocks.indexOfFirst { it.id == blockId }
        if (index < 0) return
        val current = blocks[index]
        when {
            current.indent > 0 -> {
                pushHistory(true)
                blocks = blocks.map { if (it.id == blockId) it.copy(indent = it.indent - 1) else it }
            }

            current.type != BlockType.BODY && current.type != BlockType.IMAGE && current.type != BlockType.FILE -> {
                pushHistory(true)
                blocks =
                    blocks.map {
                        if (it.id == blockId) it.copy(type = BlockType.BODY, checked = false) else it
                    }
            }

            index == 0 -> {
                return
            }

            blocks[index - 1].type == BlockType.IMAGE || blocks[index - 1].type == BlockType.FILE -> {
                // 上一块是附件并不过去：空块直接删掉，有字就停在这里
                if (current.text.isNotEmpty()) return
                pushHistory(true)
                blocks = blocks.filterNot { it.id == blockId }.ifEmpty { listOf(Block()) }
                focusRequestId = blocks.firstOrNull { it.type != BlockType.IMAGE && it.type != BlockType.FILE }?.id
                focusCursor = null
            }

            else -> {
                pushHistory(true)
                val previous = blocks[index - 1]
                val shiftedSpans =
                    current.spans.map {
                        it.copy(start = it.start + previous.text.length, end = it.end + previous.text.length)
                    }
                val merged =
                    previous.copy(text = previous.text + current.text, spans = previous.spans + shiftedSpans)
                val updated = blocks.toMutableList()
                updated[index - 1] = merged
                updated.removeAt(index)
                blocks = updated
                focusRequestId = merged.id
                focusCursor = previous.text.length
            }
        }
        dirty = true
    }

    /** 工具条只作用于焦点文字块；调用方已保证焦点合法，这里再挡一次附件块。 */
    fun focusedTextBlock(): Block? =
        blocks.firstOrNull {
            it.id == focusedBlockId && it.type != BlockType.IMAGE && it.type != BlockType.FILE
        }

    fun setBlockType(type: BlockType) {
        val target = focusedTextBlock() ?: return
        pushHistory(true)
        blocks =
            blocks.map {
                if (it.id != target.id) {
                    it
                } else if (it.type == type && type != BlockType.BODY) {
                    // 再点一次同一种列表样式就变回正文，和 iOS 一样是个开关
                    it.copy(type = BlockType.BODY, checked = false)
                } else {
                    it.copy(type = type, checked = if (type == BlockType.CHECKLIST) it.checked else false)
                }
            }
        dirty = true
    }

    fun changeIndent(delta: Int) {
        val target = focusedTextBlock() ?: return
        val next = (target.indent + delta).coerceIn(0, MAX_INDENT)
        if (next == target.indent) return
        pushHistory(true)
        blocks = blocks.map { if (it.id == target.id) it.copy(indent = next) else it }
        dirty = true
    }

    fun applyMark(kind: MarkKind) {
        val target = focusedTextBlock() ?: return
        val selection = focusedSelection ?: return
        val start = selection.first.coerceIn(0, target.text.length)
        val end = (selection.last + 1).coerceIn(start, target.text.length)
        if (start >= end) return
        pushHistory(true)
        blocks =
            blocks.map {
                if (it.id == target.id) it.copy(spans = toggleMark(it.spans, start, end, kind)) else it
            }
        dirty = true
    }

    fun toggleChecked(blockId: String) {
        pushHistory(true)
        blocks = blocks.map { if (it.id == blockId) it.copy(checked = !it.checked) else it }
        dirty = true
    }

    /**
     * 删附件块只删块，不调 repo.removeAttachment：附件行和文件保留，
     * 撤销恢复时块还能找到文件；孤儿行由导出过滤、真删笔记时统一清理。
     * 代价是孤儿行会攒一点，换撤销不丢附件。
     */
    fun removeAttachmentBlock(blockId: String) {
        if (blocks.none { it.id == blockId }) return
        pushHistory(true)
        blocks = blocks.filterNot { it.id == blockId }.ifEmpty { listOf(Block()) }
        if (focusedBlockId == blockId) focusedBlockId = null
        dirty = true
    }

    /** 插入附件：拷贝在 appScope 里做，完成后回主线程插块，再串行存笔记加附件行。 */
    fun insertAttachment(
        uri: Uri,
        kind: String,
    ) {
        Graph.appScope.launch {
            // 先查大小再拷贝：超限直接报「太大了」，不拷贝完再扔、也不误报读不了
            val declaredSize =
                runCatching {
                    Graph.appContext.contentResolver
                        .query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                        ?.use { cursor ->
                            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L
                        } ?: 0L
                }.getOrDefault(0L)
            if (declaredSize > MAX_ATTACHMENT_BYTES) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "文件太大了，最大 50 MB", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            val stored = AttachmentStore.copyIn(Graph.appContext, uri)
            if (stored == null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "这个文件读不了", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            if (stored.size > MAX_ATTACHMENT_BYTES || deleted) {
                // 超限或拷贝期间笔记已删：删掉刚拷的文件，不留孤儿
                AttachmentStore.delete(Graph.appContext, stored.key)
                if (!deleted) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "文件太大了，最大 50 MB", Toast.LENGTH_SHORT).show()
                    }
                }
                return@launch
            }
            val entity =
                AttachmentEntity(
                    id = UUID.randomUUID().toString(),
                    noteId = id,
                    kind = kind,
                    name = stored.name,
                    size = stored.size,
                    refType = AttachmentStore.REF_LOCAL,
                    refValue = stored.key,
                    mime = stored.mime,
                    width = 0,
                    height = 0,
                    createdAt = System.currentTimeMillis(),
                )
            // 先插块并捕获笔记快照，再在同一协程里先存笔记后写附件行，
            // 新笔记也不会出现附件行指向不存在笔记的问题
            val noteSnapshot =
                withContext(Dispatchers.Main) {
                    pushHistory(true)
                    val block =
                        Block(
                            type = if (kind == "image") BlockType.IMAGE else BlockType.FILE,
                            text = stored.name,
                            attachmentId = entity.id,
                        )
                    val anchor = blocks.indexOfFirst { it.id == focusedBlockId }
                    val updated = blocks.toMutableList()
                    if (anchor >= 0) updated.add(anchor + 1, block) else updated.add(block)
                    if (updated.last().id == block.id) updated.add(Block())
                    blocks = updated
                    dirty = true
                    captureEntity(touchState = true)
                }
            try {
                if (noteSnapshot != null) Graph.repo.saveNote(noteSnapshot, allowCreate = true)
                // 拷贝期间笔记被删了就别再写附件行，文件也一并删掉不留孤儿
                if (deleted) {
                    AttachmentStore.delete(Graph.appContext, stored.key)
                } else {
                    Graph.repo.addAttachment(entity)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                AttachmentStore.delete(Graph.appContext, stored.key)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "附件没能插入", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val exportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
            val note = pendingExport
            pendingExport = null
            if (uri != null && note != null) {
                Graph.appScope.launch {
                    val ok = Transfer.exportMarkdown(Graph.appContext, note, uri)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, if (ok) "导出好了" else "导出失败", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

    val photoLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let { insertAttachment(it, "image") }
        }

    val fileLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { insertAttachment(it, "file") }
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
        runCatching { context.startActivity(Intent.createChooser(send, "分享")) }
    }

    fun openReader() {
        saveNow()
        FlutterPages.openReader(context, id, title, markdownOf(title, blocks))
    }

    // 页内查找：只读扫描标题和文字块，不改内容、不进撤销栈
    val findHits =
        remember(findQuery, title, blocks) {
            if (findQuery.isBlank()) {
                emptyList()
            } else {
                buildList {
                    addAll(findOccurrences(title, findQuery).map { FindHit(-1, it.first, it.last + 1) })
                    blocks.forEachIndexed { index, block ->
                        if (block.type != BlockType.IMAGE && block.type != BlockType.FILE) {
                            addAll(findOccurrences(block.text, findQuery).map { FindHit(index, it.first, it.last + 1) })
                        }
                    }
                }
            }
        }
    val currentHit = findHits.getOrNull(findIndex.coerceIn(0, (findHits.size - 1).coerceAtLeast(0)))

    fun scrollToHit(hit: FindHit) {
        scope.launch {
            // LazyColumn 第 0 项是日期加标题，块下标要加一
            listState.animateScrollToItem(hit.blockIndex + 1)
        }
    }

    fun stepFind(delta: Int) {
        if (findHits.isEmpty()) return
        val next = (findIndex + delta).mod(findHits.size)
        findIndex = next
        scrollToHit(findHits[next])
    }

    LaunchedEffect(findQuery) {
        findIndex = 0
        findHits.firstOrNull()?.let { scrollToHit(it) }
    }

    val moreItems =
        remember(pinned) {
            listOf(
                MochiItem(
                    "阅读模式",
                    icon = { tint -> MochiIonicon("book-outline", size = 20.dp, tint = tint, contentDescription = null) },
                ),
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
                MochiItem(
                    "页内查找",
                    icon = { tint ->
                        MochiIonicon("search-outline", size = 20.dp, tint = tint, contentDescription = null)
                    },
                ),
                MochiItem("删除", destructive = true, icon = { tint ->
                    MochiIonicon("trash-outline", size = 20.dp, tint = tint, contentDescription = null)
                }),
            ).toImmutableList()
        }

    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val toolbarTarget = focusedTextBlock()
    val hasSelection = focusedSelection?.let { it.first <= it.last } == true

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MochiDefaults.groupedBackground())
                .statusBarsPadding()
                .imePadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MochiBarIconButton(
                onClick = {
                    focusManager.clearFocus()
                    saveNow()
                    onBack()
                },
            ) {
                MochiIonicon(name = "chevron-back", size = 22.dp, tint = palette.yellow, contentDescription = "返回")
            }
            Spacer(Modifier.weight(1f))
            // 撤销、分享、更多合成一个胶囊组，右边只留完成圆，不许独立圆并排（三屏定稿 0.1）
            MochiBarGroup {
                MochiBarGroupItem(onClick = { if (loaded && history.isNotEmpty()) undo() }) {
                    MochiIonicon(
                        name = "arrow-undo-outline",
                        size = 20.dp,
                        tint = palette.yellow,
                        contentDescription = "撤销",
                    )
                }
                MochiBarGroupItem(onClick = { if (loaded) share() }) {
                    MochiIonicon(name = "share-outline", size = 20.dp, tint = palette.yellow, contentDescription = "分享")
                }
                MochiBarGroupDropdownItem(
                    expanded = moreExpanded,
                    onExpandedChange = { if (loaded) moreExpanded = it },
                    items = moreItems,
                    onItemClick = { index ->
                        moreExpanded = false
                        when (index) {
                            0 -> {
                                openReader()
                            }

                            1 -> {
                                pinned = !pinned
                                dirty = true
                                if (persisted) {
                                    val value = pinned
                                    Graph.appScope.launch { Graph.repo.setPinned(id, value) }
                                }
                            }

                            2 -> {
                                showMove = true
                            }

                            3 -> {
                                pendingExport =
                                    NoteEntity(
                                        id = id,
                                        folderId = targetFolder,
                                        title = title,
                                        bodyPlain = BlockCodec.plainText(blocks),
                                        contentJson = BlockCodec.encode(blocks),
                                        preview = BlockCodec.previewOf(blocks),
                                        createdAt = createdAt,
                                        updatedAt = System.currentTimeMillis(),
                                        pinned = pinned,
                                        deletedAt = null,
                                    )
                                exportLauncher.launch(Transfer.safeFileName(title.ifBlank { "无标题" }) + ".md")
                            }

                            4 -> {
                                photoLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            }

                            5 -> {
                                fileLauncher.launch(arrayOf("*/*"))
                            }

                            6 -> {
                                findOpen = true
                            }

                            7 -> {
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
            Spacer(Modifier.width(6.dp))
            DoneButton(
                onClick = {
                    focusManager.clearFocus()
                    saveNow()
                    onBack()
                },
            )
        }

        if (findOpen) {
            FindBar(
                query = findQuery,
                hitCount = findHits.size,
                currentIndex = if (findHits.isEmpty()) 0 else findIndex.coerceIn(0, findHits.size - 1) + 1,
                onQueryChange = { findQuery = it },
                onPrevious = { stepFind(-1) },
                onNext = { stepFind(1) },
                onClose = {
                    findOpen = false
                    findQuery = ""
                },
            )
        }

        if (!loaded) {
            // 加载完成前不渲染任何输入框，杜绝拿空内容覆盖原文
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text =
                        if (gone) {
                            "这条备忘录已不存在"
                        } else if (loadFailed) {
                            "没能打开这条备忘录"
                        } else {
                            "加载中…"
                        },
                    style = styles.body,
                    color = palette.secondaryLabel,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                item(key = "header") {
                    Column {
                        Text(
                            text = formatDateLine(updatedAt),
                            style = styles.footnote,
                            color = palette.tertiaryLabel,
                            modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                        )
                        TitleField(
                            title = title,
                            highlights =
                                findHits.filter { it.blockIndex == -1 }.map { it.start until it.end },
                            currentHighlight =
                                currentHit?.takeIf { it.blockIndex == -1 }?.let { it.start until it.end },
                            focusRequester = titleFocus,
                            onTitleChange = { next ->
                                if (next != title) pushHistory(false)
                                title = next
                                dirty = true
                            },
                            onFocused = {
                                focusedBlockId = null
                                focusedSelection = null
                            },
                            onNext = {
                                val firstTextIndex =
                                    blocks.indexOfFirst {
                                        it.type != BlockType.IMAGE && it.type != BlockType.FILE
                                    }
                                if (firstTextIndex >= 0) {
                                    // 先滚到那一块再请求焦点，LazyColumn 没组合的块接不到焦点
                                    scope.launch { listState.animateScrollToItem(firstTextIndex + 1) }
                                    focusRequestId = blocks[firstTextIndex].id
                                    focusCursor = 0
                                }
                            },
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                }
                itemsIndexed(blocks, key = { _, block -> block.id }) { index, block ->
                    if (block.type == BlockType.IMAGE || block.type == BlockType.FILE) {
                        val attachment = block.attachmentId?.let { attachmentById[it] }
                        AttachmentRow(
                            block = block,
                            attachment = attachment,
                            onOpen = {
                                // 焦点落到附件块上，格式工具条随之禁用，不会误改别的块
                                focusedBlockId = block.id
                                focusedSelection = null
                                attachment?.let { openAttachment(context, it) }
                            },
                            onRemove = { removeAttachmentBlock(block.id) },
                        )
                    } else {
                        BlockRow(
                            block = block,
                            number = numberAt(blocks, index),
                            placeholder = if (index == 0 && block.type == BlockType.BODY) "开始写…" else null,
                            enabled = true,
                            focusRequest = focusRequestId == block.id,
                            focusCursor = focusCursor,
                            highlights =
                                findHits.filter { it.blockIndex == index }.map { it.start until it.end },
                            currentHighlight =
                                currentHit?.takeIf { it.blockIndex == index }?.let { it.start until it.end },
                            onFocusHandled = { focusRequestId = null },
                            onFocused = { focusedBlockId = block.id },
                            onSelectionChange = { selection ->
                                if (focusedBlockId == block.id) focusedSelection = selection
                            },
                            onTextChange = { text -> updateText(block.id, text) },
                            onSplit = { text -> splitBlock(block.id, text) },
                            onBackspaceAtStart = { backspaceAtStart(block.id) },
                            onToggleChecked = { toggleChecked(block.id) },
                        )
                    }
                }
                item(key = "footer") {
                    Spacer(Modifier.height(60.dp))
                }
            }
        }

        if (imeVisible && loaded) {
            FormatToolbar(
                enabled = toolbarTarget != null,
                currentType = toolbarTarget?.type ?: BlockType.BODY,
                hasSelection = hasSelection,
                onType = { type -> setBlockType(type) },
                onIndent = { delta -> changeIndent(delta) },
                onMark = { kind -> applyMark(kind) },
            )
        }
    }

    if (showSaveError) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showSaveError = false },
            title = "没能保存",
            message = "改动还没存上，留在此页重试。",
            actions =
                listOf(
                    MochiDialogAction(
                        label = "留在此页",
                        role = MochiDialogActionRole.Cancel,
                        onClick = { showSaveError = false },
                    ),
                    MochiDialogAction(
                        label = "重试",
                        role = MochiDialogActionRole.Primary,
                        onClick = {
                            showSaveError = false
                            saveNow()
                        },
                    ),
                ).toImmutableList(),
        )
    }

    if (showMove) {
        MoveFolderDialog(
            currentFolderId = targetFolder,
            onDismiss = { showMove = false },
            onPick = { picked ->
                showMove = false
                if (picked != targetFolder) {
                    targetFolder = picked
                    if (persisted) {
                        // 已落库笔记的归属以库里为准，移动走专用方法，不靠保存快照
                        Graph.appScope.launch { Graph.repo.moveNotes(listOf(id), picked) }
                    } else {
                        dirty = true
                        saveNow()
                    }
                }
            },
        )
    }

    if (showDelete) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showDelete = false },
            title = "删除这条备忘录？",
            message = "删掉的备忘录会移到最近删除。",
            actions =
                listOf(
                    MochiDialogAction(
                        label = "取消",
                        role = MochiDialogActionRole.Cancel,
                        onClick = { showDelete = false },
                    ),
                    MochiDialogAction(
                        label = "删除",
                        role = MochiDialogActionRole.Destructive,
                        onClick = {
                            showDelete = false
                            // 先立旗再删：离开页面时 onDispose 还会补一次保存，不拦住就复活了
                            deleted = true
                            dirty = false
                            Graph.appScope.launch { Graph.repo.deleteNotes(listOf(id)) }
                            onBack()
                        },
                    ),
                ).toImmutableList(),
        )
    }
}

/** 标题单行输入：回车或键盘 Next 跳到正文首块，查找命中同样高亮。 */
@Composable
private fun TitleField(
    title: String,
    highlights: List<IntRange>,
    currentHighlight: IntRange?,
    focusRequester: FocusRequester,
    onTitleChange: (String) -> Unit,
    onFocused: () -> Unit,
    onNext: () -> Unit,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    var field by remember { mutableStateOf(TextFieldValue(title)) }

    LaunchedEffect(title) {
        if (field.text != title) {
            val cursor = field.selection.start.coerceIn(0, title.length)
            field = TextFieldValue(title, TextRange(cursor))
        }
    }

    val transformation =
        remember(highlights, currentHighlight, palette) {
            VisualTransformation { text ->
                TransformedText(
                    text = annotateBlock(text.text, emptyList(), highlights, currentHighlight, palette.yellow),
                    offsetMapping = OffsetMapping.Identity,
                )
            }
        }

    BasicTextField(
        value = field,
        onValueChange = { value ->
            val singleLine = value.text.replace("\n", "")
            field = value.copy(text = singleLine)
            if (singleLine != title) onTitleChange(singleLine)
        },
        modifier =
            Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { if (it.isFocused) onFocused() },
        textStyle = styles.titleLarge.copy(fontWeight = FontWeight.Bold, color = palette.label),
        cursorBrush = SolidColor(palette.yellow),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { onNext() }),
        visualTransformation = transformation,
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
}

/** 页内查找栏：输入框、命中计数、上一个/下一个、关闭。 */
@Composable
private fun FindBar(
    query: String,
    hitCount: Int,
    currentIndex: Int,
    onQueryChange: (String) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MochiDefaults.groupedContainer())
                .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = query,
            onValueChange = { onQueryChange(it.replace("\n", "")) },
            modifier = Modifier.weight(1f),
            textStyle = styles.body.copy(color = palette.label),
            cursorBrush = SolidColor(palette.yellow),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onNext() }),
            decorationBox = { inner ->
                Box {
                    if (query.isEmpty()) {
                        Text(text = "查找", style = styles.body, color = palette.placeholderText)
                    }
                    inner()
                }
            },
        )
        Text(
            text = if (query.isBlank()) "" else "$currentIndex/$hitCount",
            style = styles.footnote,
            color = palette.secondaryLabel,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        MochiBarIconButton(onClick = onPrevious, enabled = hitCount > 0) {
            MochiIonicon(name = "chevron-up", size = 20.dp, tint = palette.yellow, contentDescription = "上一个")
        }
        MochiBarIconButton(onClick = onNext, enabled = hitCount > 0) {
            MochiIonicon(name = "chevron-down", size = 20.dp, tint = palette.yellow, contentDescription = "下一个")
        }
        MochiBarIconButton(onClick = onClose) {
            MochiIonicon(name = "close", size = 20.dp, tint = palette.yellow, contentDescription = "关闭查找")
        }
    }
}

/** 选目标文件夹：列出全部文件夹，当前所在的打勾。 */
@Composable
private fun MoveFolderDialog(
    currentFolderId: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val folders by remember { Graph.repo.folders.observeAll() }.collectAsStateWithLifecycle(emptyList())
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

/** 顶栏右上角的「完成」：黄色实心圆，黑勾（三屏定稿 3.2）。收键盘并返回。 */
@Composable
private fun DoneButton(onClick: () -> Unit) {
    val palette = LocalIosPalette.current
    val colors =
        remember(palette) {
            MochiButtonColors(
                container = palette.yellow,
                content = Color.Black,
                outline = Color.Transparent,
                pressedContainer = Color.Transparent,
                glow = palette.yellow.copy(alpha = 0.35f),
                disabledContainer = palette.yellow.copy(alpha = 0.4f),
                disabledContent = Color.Black.copy(alpha = 0.3f),
            )
        }

    MochiIconButton(
        onClick = onClick,
        style = MochiButtonStyle.Filled,
        colors = colors,
        size = 44.dp,
    ) {
        MochiIonicon(name = "checkmark", size = 17.dp, tint = Color.Black, contentDescription = "完成")
    }
}

/** 编号列表的序号：往前数同缩进的连续编号块。 */
private fun numberAt(
    blocks: List<Block>,
    index: Int,
): Int {
    val target = blocks.getOrNull(index) ?: return 0
    if (target.type != BlockType.NUMBERED) return 0
    var count = 1
    var cursor = index - 1
    while (cursor >= 0 && blocks[cursor].type == BlockType.NUMBERED && blocks[cursor].indent == target.indent) {
        count++
        cursor--
    }
    return count
}

/** 在一段文字里找全部不重叠命中，大小写不敏感。 */
private fun findOccurrences(
    text: String,
    query: String,
): List<IntRange> {
    if (query.isEmpty() || text.isEmpty()) return emptyList()
    val out = mutableListOf<IntRange>()
    var from = 0
    while (from <= text.length - query.length) {
        val at = text.indexOf(query, from, ignoreCase = true)
        if (at < 0) break
        out.add(at until at + query.length)
        from = at + query.length
    }
    return out
}

/** 给阅读模式的 Markdown：标题加块前缀，附件只留名字，字符样式暂不带。 */
private fun markdownOf(
    title: String,
    blocks: List<Block>,
): String =
    buildString {
        if (title.isNotBlank()) {
            append("# ").append(title).append("\n\n")
        }
        blocks.forEach { block ->
            val indent = "  ".repeat(block.indent.coerceIn(0, MAX_INDENT))
            when (block.type) {
                BlockType.HEADING -> {
                    append("## ").append(block.text)
                }

                BlockType.SUBHEADING -> {
                    append("### ").append(block.text)
                }

                BlockType.SUBTITLE -> {
                    append("*").append(block.text).append("*")
                }

                BlockType.BULLET -> {
                    append(indent).append("- ").append(block.text)
                }

                BlockType.NUMBERED -> {
                    append(indent).append("1. ").append(block.text)
                }

                BlockType.CHECKLIST -> {
                    append(indent).append(if (block.checked) "- [x] " else "- [ ] ").append(block.text)
                }

                BlockType.MONOSPACE -> {
                    append("`").append(block.text).append("`")
                }

                BlockType.IMAGE, BlockType.FILE -> {
                    append("[").append(block.text.ifBlank { "附件" }).append("]")
                }

                BlockType.BODY -> {
                    append(block.text)
                }
            }
            append("\n\n")
        }
    }.trim()
