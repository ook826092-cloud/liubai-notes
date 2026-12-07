package com.liubai.notes.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liubai.notes.Graph
import com.liubai.notes.data.NoteEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

private const val SNAPSHOT_DELAY_MS = 400L

@Composable
fun EditorScreen(
    noteId: String?,
    folderId: String?,
    onBack: () -> Unit
) {
    val id = remember(noteId) {
        noteId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
    }
    val scope = rememberCoroutineScope()

    var title by remember(id) { mutableStateOf("") }
    var body by remember(id) { mutableStateOf("") }
    var createdAt by remember(id) { mutableStateOf(System.currentTimeMillis()) }
    var loaded by remember(id) { mutableStateOf(false) }

    suspend fun persist() {
        val now = System.currentTimeMillis()
        Graph.notes.upsert(
            NoteEntity(
                id = id,
                folderId = folderId,
                title = title,
                bodyPlain = body,
                preview = body.replace("\n", " ").trim().take(60),
                createdAt = createdAt,
                updatedAt = now
            )
        )
    }

    LaunchedEffect(id) {
        if (!loaded) {
            Graph.notes.byId(id)?.let { note ->
                title = note.title
                body = note.bodyPlain
                createdAt = note.createdAt
            }
            loaded = true
        }
    }

    // 草稿快照：固定 400ms，不给用户开关
    LaunchedEffect(title, body, loaded) {
        if (!loaded) return@LaunchedEffect
        delay(SNAPSHOT_DELAY_MS)
        persist()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    scope.launch {
                        if (loaded) persist()
                        onBack()
                    }
                }
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            BasicTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(),
                textStyle = TextStyle(
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { inner ->
                    Box {
                        if (title.isEmpty()) {
                            Text(
                                text = "标题",
                                fontSize = 22.sp,
                                lineHeight = 28.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        inner()
                    }
                }
            )

            BasicTextField(
                value = body,
                onValueChange = { body = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                textStyle = TextStyle(
                    fontSize = 17.sp,
                    lineHeight = 24.sp,
                    color = MaterialTheme.colorScheme.onBackground
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { inner ->
                    Box {
                        if (body.isEmpty()) {
                            Text(
                                text = "开始写…",
                                fontSize = 17.sp,
                                lineHeight = 24.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        inner()
                    }
                }
            )
        }
    }
}
