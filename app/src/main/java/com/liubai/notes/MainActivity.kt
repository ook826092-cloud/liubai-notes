package com.liubai.notes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.liubai.notes.ui.editor.EditorScreen
import com.liubai.notes.ui.home.FoldersScreen
import com.liubai.notes.ui.notes.NotesScreen
import com.liubai.notes.ui.notes.TrashScreen
import com.liubai.notes.ui.settings.SettingsScreen
import com.liubai.notes.ui.theme.LiubaiTheme
import ui.feice.mochi.theme.MochiDefaults
import kotlin.coroutines.cancellation.CancellationException

/** 新建笔记默认落这里：文件夹页进来新建、深链新建，都进「我的备忘录」。 */
const val DEFAULT_FOLDER_ID = "inbox"

sealed interface Screen {
    data object Folders : Screen

    data class Notes(
        val folderId: String?,
        val folderName: String,
    ) : Screen

    data class Editor(
        val noteId: String?,
        val folderId: String?,
    ) : Screen

    data object Trash : Screen

    data object Settings : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val deepLink = intent?.data?.toString()

        setContent {
            LiubaiTheme {
                LiubaiRoot(deepLink)
            }
        }
    }
}

@Composable
private fun LiubaiRoot(deepLink: String?) {
    var stack by remember { mutableStateOf(listOf<Screen>(Screen.Folders)) }
    // 预测性返回：手指往回拖的时候当前页就跟着缩小、右移，松手才真退，中途划回来就弹回去。
    // 这是 Android 13 起系统级的返回手势，不是我们自己模拟的。
    var backProgress by remember { mutableStateOf(0f) }

    fun push(screen: Screen) {
        stack = stack + screen
    }

    fun pop() {
        if (stack.size > 1) stack = stack.dropLast(1)
    }

    LaunchedEffect(deepLink) {
        when {
            deepLink == null -> Unit
            deepLink.endsWith("new") -> push(Screen.Editor(noteId = null, folderId = DEFAULT_FOLDER_ID))
            deepLink.endsWith("search") -> push(Screen.Notes(folderId = null, folderName = "搜索"))
            deepLink.endsWith("trash") -> push(Screen.Trash)
        }
    }

    PredictiveBackHandler(enabled = stack.size > 1) { progress ->
        try {
            progress.collect { backProgress = it.progress }
        } catch (e: CancellationException) {
            // 手指划回来了，退回去
            backProgress = 0f
            throw e
        }
        backProgress = 0f
        pop()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MochiDefaults.groupedBackground())
            .graphicsLayer {
                val p = backProgress
                if (p > 0f) {
                    scaleX = 1f - 0.06f * p
                    scaleY = 1f - 0.06f * p
                    translationX = 28.dp.toPx() * p
                }
            },
    ) {
        when (val top = stack.last()) {
            is Screen.Folders -> {
                FoldersScreen(
                    onOpenFolder = { push(Screen.Notes(it.id, it.name)) },
                    // 从搜索结果进编辑页时不带文件夹：编辑页自己会去库里读这条笔记归属哪个文件夹
                    onOpenNote = { push(Screen.Editor(it, null)) },
                    onOpenTrash = { push(Screen.Trash) },
                    onOpenSettings = { push(Screen.Settings) },
                    onNewNote = { push(Screen.Editor(noteId = null, folderId = DEFAULT_FOLDER_ID)) },
                )
            }

            is Screen.Notes -> {
                NotesScreen(
                    folderId = top.folderId,
                    title = top.folderName,
                    onBack = { pop() },
                    onOpenNote = { push(Screen.Editor(it, top.folderId)) },
                    onOpenFolder = { child -> push(Screen.Notes(child.id, child.name)) },
                    // 面包屑：点哪一段就回到哪一层。栈里本来就有那一页就截断回去，
                    // 没有（少见，比如从别的路径绕过来的）就再压一页上去。
                    onOpenAncestor = { ancestor ->
                        if (ancestor == null) {
                            stack = listOf(Screen.Folders)
                        } else {
                            val index = stack.indexOfLast { it is Screen.Notes && it.folderId == ancestor.id }
                            if (index >= 0) {
                                stack = stack.take(index + 1)
                            } else {
                                push(Screen.Notes(ancestor.id, ancestor.name))
                            }
                        }
                    },
                )
            }

            is Screen.Editor -> {
                EditorScreen(
                    noteId = top.noteId,
                    folderId = top.folderId,
                    onBack = { pop() },
                )
            }

            is Screen.Trash -> {
                TrashScreen(onBack = { pop() })
            }

            is Screen.Settings -> {
                SettingsScreen(onBack = { pop() })
            }
        }
    }
}
