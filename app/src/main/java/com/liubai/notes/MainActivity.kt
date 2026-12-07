package com.liubai.notes

import android.content.Intent
import android.net.Uri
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
import com.liubai.notes.data.FolderEntity
import com.liubai.notes.ui.editor.EditorScreen
import com.liubai.notes.ui.home.FoldersScreen
import com.liubai.notes.ui.notes.NotesScreen
import com.liubai.notes.ui.notes.TrashScreen
import com.liubai.notes.ui.settings.SettingsScreen
import com.liubai.notes.ui.theme.LiubaiTheme
import ui.feice.mochi.theme.MochiDefaults
import kotlin.coroutines.cancellation.CancellationException

/** 新建笔记默认落这里：文件夹页新建、深链新建，都进「我的备忘录」。 */
const val DEFAULT_FOLDER_ID = "inbox"

/** 导航栈里的一页。Flutter 整页（浏览器、阅读模式）是独立 Activity，不进这个栈。 */
sealed interface Screen {
    data object Folders : Screen

    data class Notes(
        val folderId: String?,
        val title: String,
    ) : Screen

    data class Editor(
        val noteId: String?,
        val folderId: String,
    ) : Screen

    data object Trash : Screen

    data object Settings : Screen
}

/** 深链只认这三个动作，scheme 和 host 都严格匹配，其余一律忽略。 */
private enum class DeepLink {
    NEW,
    SEARCH,
    TRASH,
}

private fun parseDeepLink(uri: Uri?): DeepLink? {
    if (uri == null) return null
    if (uri.scheme != "liubai") return null
    if (!uri.path.isNullOrEmpty() && uri.path != "/") return null
    return when (uri.host) {
        "new" -> DeepLink.NEW
        "search" -> DeepLink.SEARCH
        "trash" -> DeepLink.TRASH
        else -> null
    }
}

class MainActivity : ComponentActivity() {
    // 深链用状态持有：冷启动和热启动（singleTask 的 onNewIntent）走同一条路。
    // 存整个 Intent 而不是解析结果，同一个深链连点两次也能各触发一次。
    private var deepLinkIntent by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        deepLinkIntent = intent

        setContent {
            LiubaiTheme {
                LiubaiRoot(deepLinkIntent)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkIntent = intent
    }
}

@Composable
private fun LiubaiRoot(deepLinkIntent: Intent?) {
    var stack by remember { mutableStateOf(listOf<Screen>(Screen.Folders)) }
    var backProgress by remember { mutableStateOf(0f) }

    fun push(screen: Screen) {
        stack = stack + screen
    }

    fun pop() {
        if (stack.size > 1) stack = stack.dropLast(1)
    }

    // 深链一律压栈不替换：编辑中点桌面快捷方式新建，当前页还在栈里，
    // 返回就能回去，正在写的内容不丢（离开组合时编辑页自己会落盘）。
    LaunchedEffect(deepLinkIntent) {
        when (parseDeepLink(deepLinkIntent?.data)) {
            DeepLink.NEW -> push(Screen.Editor(noteId = null, folderId = DEFAULT_FOLDER_ID))
            DeepLink.SEARCH -> push(Screen.Notes(folderId = null, title = "搜索"))
            DeepLink.TRASH -> push(Screen.Trash)
            null -> Unit
        }
    }

    PredictiveBackHandler(enabled = stack.size > 1) { progress ->
        try {
            progress.collect { backProgress = it.progress }
        } catch (e: CancellationException) {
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
                    onOpenFolder = { folder: FolderEntity -> push(Screen.Notes(folder.id, folder.name)) },
                    onOpenNote = { noteId: String -> push(Screen.Editor(noteId, DEFAULT_FOLDER_ID)) },
                    onOpenTrash = { push(Screen.Trash) },
                    onOpenSettings = { push(Screen.Settings) },
                    onNewNote = { push(Screen.Editor(noteId = null, folderId = DEFAULT_FOLDER_ID)) },
                )
            }

            is Screen.Notes -> {
                NotesScreen(
                    folderId = top.folderId,
                    title = top.title,
                    onBack = { pop() },
                    onOpenNote = { noteId: String ->
                        push(Screen.Editor(noteId, top.folderId ?: DEFAULT_FOLDER_ID))
                    },
                    onOpenFolder = { child: FolderEntity -> push(Screen.Notes(child.id, child.name)) },
                    onOpenAncestor = { ancestor: FolderEntity? ->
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
