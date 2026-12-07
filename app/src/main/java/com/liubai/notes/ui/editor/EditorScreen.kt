package com.liubai.notes.ui.editor

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.liubai.notes.DEFAULT_FOLDER_ID
import com.liubai.notes.Graph
import com.liubai.notes.LiubaiApp
import com.liubai.notes.data.NoteEntity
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
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import java.util.UUID

private const val SNAPSHOT_DELAY_MS = 400L

/** 撤销栈最多留这么多步，再多也用不上。 */
private const val MAX_UNDO = 50

/**
 * 编辑页：顶栏左边返回；右边是撤销圆钮、「分享 / 更多」胶囊、「完成」黄圆白勾（iOS 26 备忘录同款）。
 * 正文从上到下是日期小字、标题 22 粗、正文 17，全都走主题的字阶，不写死字号。
 * 键盘弹起时正文区整体从下面收上去（imePadding），不另加键盘工具条。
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
    // 兜底：从搜索页、深链进来的新建，folderId 可能是空。
    // 空着就等于挂在「不属于任何文件夹」下面，列表永远查不到，看起来就是没保存。
    val targetFolder = folderId ?: DEFAULT_FOLDER_ID

    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    // 新建的笔记进来就能打字，不用先点一下标题
    val titleFocus = remember { FocusRequester() }
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles

    // 保存走应用级作用域：返回时页面已经离开组合树，页面自己的 scope 会被取消，写到一半就没了
    val appScope = (LocalContext.current.applicationContext as LiubaiApp).scope

    var title by remember(id) { mutableStateOf("") }
    var body by remember(id) { mutableStateOf("") }
    var createdAt by remember(id) { mutableStateOf(System.currentTimeMillis()) }
    // 置顶和锁定是列表那边管的，编辑页只是原样带回去：
    // 不带上就会在保存时把一条已置顶的笔记悄悄改回未置顶。
    var pinned by remember(id) { mutableStateOf(false) }
    var locked by remember(id) { mutableStateOf(false) }
    var loaded by remember(id) { mutableStateOf(false) }
    // 只有真编辑过才写库：否则打开旧笔记什么都没改，也会把「修改时间」刷成现在
    var dirty by remember(id) { mutableStateOf(false) }
    // 删掉之后不能再被 save() 救回来：离开页面时 onDispose 还会再存一次
    var deleted by remember(id) { mutableStateOf(false) }
    // 撤销栈：每次改动前把上一版（标题 + 正文）压进去
    val history = remember(id) { mutableStateListOf<Pair<String, String>>() }
    var moreExpanded by remember(id) { mutableStateOf(false) }
    var showDelete by remember(id) { mutableStateOf(false) }

    // onDispose 是最晚的一次机会，那时读普通变量拿到的是旧快照，所以统一走 updatedState
    val snapTitle = rememberUpdatedState(title)
    val snapBody = rememberUpdatedState(body)
    val snapCreatedAt = rememberUpdatedState(createdAt)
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
        val b = snapBody.value
        val c = snapCreatedAt.value
        // 新建的空白笔记不落库，免得列表里多一条空壳
        if (freshNote && t.isBlank() && b.isBlank()) return
        val now = System.currentTimeMillis()
        appScope.launch {
            Graph.notes.upsert(
                NoteEntity(
                    id = id,
                    folderId = targetFolder,
                    title = t,
                    bodyPlain = b,
                    preview = b.replace("\n", " ").trim().take(60),
                    createdAt = c,
                    updatedAt = now,
                    pinned = snapPinned.value,
                    locked = snapLocked.value,
                ),
            )
        }
    }

    // 系统返回手势、上滑杀进程，都走这里，不经过顶栏按钮
    DisposableEffect(id) {
        onDispose { save() }
    }

    fun pushHistory() {
        history.add(title to body)
        if (history.size > MAX_UNDO) history.removeAt(0)
    }

    fun undo() {
        val last = history.removeLastOrNull() ?: return
        title = last.first
        body = last.second
        dirty = true
    }

    val context = LocalContext.current

    fun share() {
        val text = listOf(title, body).filter { it.isNotBlank() }.joinToString("\n\n").trim()
        if (text.isBlank()) return
        val send =
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
        context.startActivity(Intent.createChooser(send, "分享"))
    }

    // 「更多」菜单：置顶和删除两项，跟列表页长按菜单一致
    val moreItems =
        remember(pinned) {
            listOf(
                MochiItem(
                    if (pinned) "取消置顶" else "置顶",
                    icon = { tint -> MochiIonicon("pin", size = 20.dp, tint = tint, contentDescription = null) },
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
                    body = note.bodyPlain
                    createdAt = note.createdAt
                    pinned = note.pinned
                    locked = note.locked
                }
            }
            loaded = true
        }
    }

    // 草稿快照：停手 400ms 落一次，固定不给开关
    LaunchedEffect(title, body, loaded, dirty) {
        if (!loaded || !dirty) return@LaunchedEffect
        delay(SNAPSHOT_DELAY_MS)
        save()
    }

    // imePadding：键盘弹起时正文区从下面收上去，光标不会被键盘盖住。
    // 开了边到边之后窗口不会自己缩，不加这一句正文最后几行就藏在键盘后面。
    Box(modifier = Modifier.fillMaxSize().background(MochiDefaults.groupedBackground()).imePadding()) {
        MochiCompactTitleScaffold(
            title = "",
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
                    if (it != title) pushHistory()
                    title = it
                    dirty = true
                },
                modifier = Modifier.fillMaxWidth().focusRequester(titleFocus),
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

            BasicTextField(
                value = body,
                onValueChange = {
                    if (it != body) pushHistory()
                    body = it
                    dirty = true
                },
                modifier = Modifier.fillMaxWidth(),
                textStyle = styles.body.copy(color = palette.label),
                cursorBrush = SolidColor(palette.yellow),
                decorationBox = { inner ->
                    Box {
                        if (body.isEmpty()) {
                            Text(
                                text = "开始写…",
                                style = styles.body,
                                color = palette.placeholderText,
                            )
                        }
                        inner()
                    }
                },
            )

            Spacer(Modifier.height(60.dp))
        }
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
