package com.liubai.notes.ui.editor

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.liubai.notes.Graph
import com.liubai.notes.LiubaiApp
import com.liubai.notes.data.NoteEntity
import com.liubai.notes.ui.formatDateLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.basic.Text
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import java.util.UUID

private const val SNAPSHOT_DELAY_MS = 400L

/**
 * 编辑页：顶栏左边返回、右边「完成」黄圆勾，中间空着（iOS 备忘录同款）。
 * 正文从上到下是日期小字、标题 22 粗、正文 17，全都走主题的字阶，不写死字号。
 * 键盘弹起时底部浮一条工具条，右边「完成」直接收键盘。
 */
@Composable
fun EditorScreen(
    noteId: String?,
    folderId: String?,
    onBack: () -> Unit,
) {
    val id = remember(noteId) {
        noteId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
    }
    val freshNote = noteId.isNullOrBlank()

    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles

    // 保存走应用级作用域：返回时页面已经离开组合树，页面自己的 scope 会被取消，写到一半就没了
    val appScope = (LocalContext.current.applicationContext as LiubaiApp).scope

    var title by remember(id) { mutableStateOf("") }
    var body by remember(id) { mutableStateOf("") }
    var createdAt by remember(id) { mutableStateOf(System.currentTimeMillis()) }
    var loaded by remember(id) { mutableStateOf(false) }
    // 只有真编辑过才写库：否则打开旧笔记什么都没改，也会把「修改时间」刷成现在
    var dirty by remember(id) { mutableStateOf(false) }

    // onDispose 是最晚的一次机会，那时读普通变量拿到的是旧快照，所以统一走 updatedState
    val snapTitle = rememberUpdatedState(title)
    val snapBody = rememberUpdatedState(body)
    val snapCreatedAt = rememberUpdatedState(createdAt)
    val snapDirty = rememberUpdatedState(dirty)
    val snapLoaded = rememberUpdatedState(loaded)

    fun save() {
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
                    folderId = folderId,
                    title = t,
                    bodyPlain = b,
                    preview = b.replace("\n", " ").trim().take(60),
                    createdAt = c,
                    updatedAt = now,
                )
            )
        }
    }

    // 系统返回手势、上滑杀进程，都走这里，不经过顶栏按钮
    DisposableEffect(id) {
        onDispose { save() }
    }

    LaunchedEffect(id) {
        if (!loaded) {
            if (!freshNote) {
                Graph.notes.byId(id)?.let { note ->
                    title = note.title
                    body = note.bodyPlain
                    createdAt = note.createdAt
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

    Box(modifier = Modifier.fillMaxSize().background(MochiDefaults.groupedBackground())) {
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
                    title = it
                    dirty = true
                },
                modifier = Modifier.fillMaxWidth(),
                textStyle = styles.titleLarge.copy(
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
}

/**
 * 顶栏右上角的「完成」：30 的黄色实心圆 + 黑色勾，外面留 44 的点击区。
 * 按下去缩到 0.92，松手弹回来，和 mochi 按钮同样的手感。
 */
@Composable
private fun DoneButton(onClick: () -> Unit) {
    val palette = LocalIosPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 900f),
        label = "done-scale",
    )

    Box(
        modifier = Modifier
            .size(44.dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .semantics { contentDescription = "完成" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(palette.yellow),
            contentAlignment = Alignment.Center,
        ) {
            MochiIonicon(
                name = "checkmark",
                size = 17.dp,
                tint = Color.Black,
                contentDescription = null,
            )
        }
    }
}
