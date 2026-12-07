package com.liubai.notes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.liubai.notes.ui.editor.EditorScreen
import com.liubai.notes.ui.home.FoldersScreen
import com.liubai.notes.ui.notes.NotesScreen
import com.liubai.notes.ui.notes.TrashScreen
import com.liubai.notes.ui.theme.LiubaiTheme

/** 新建笔记默认落这里：文件夹页进来新建、深链新建，都进「我的备忘录」。 */
const val DEFAULT_FOLDER_ID = "inbox"

sealed interface Screen {
    data object Folders : Screen
    data class Notes(val folderId: String?, val folderName: String) : Screen
    data class Editor(val noteId: String?, val folderId: String?) : Screen
    data object Trash : Screen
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

    BackHandler(enabled = stack.size > 1) { pop() }

    when (val top = stack.last()) {
        is Screen.Folders -> FoldersScreen(
            onOpenFolder = { push(Screen.Notes(it.id, it.name)) },
            onOpenTrash = { push(Screen.Trash) },
            onNewNote = { push(Screen.Editor(noteId = null, folderId = DEFAULT_FOLDER_ID)) }
        )

        is Screen.Notes -> NotesScreen(
            folderId = top.folderId,
            title = top.folderName,
            onBack = { pop() },
            onOpenNote = { push(Screen.Editor(it, top.folderId)) }
        )

        is Screen.Editor -> EditorScreen(
            noteId = top.noteId,
            folderId = top.folderId,
            onBack = { pop() }
        )

        is Screen.Trash -> TrashScreen(onBack = { pop() })
    }
}
