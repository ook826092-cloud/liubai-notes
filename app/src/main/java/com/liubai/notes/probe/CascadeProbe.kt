package com.liubai.notes.probe

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.linreal.cascade.editor.core.Block
import io.github.linreal.cascade.editor.state.rememberEditorState
import io.github.linreal.cascade.editor.ui.CascadeEditor

/**
 * 兼容性探针，只为让 cascade-editor 真正参与一次编译。
 *
 * 要验的是开发文档第 11 节第 1 条那个坑：cascade-editor 1.10.1 是照 Compose Multiplatform
 * 1.12.2 编译的，我们是 Jetpack Compose BOM 2026.12.00，两套坐标能不能在一个 APK 里共存，
 * 光看 pom 看不出来，必须编一次。验证通过就删掉这个文件，把编辑器正接进来。
 *
 * 这里故意不接任何导航，也没有人调用它。
 */
@Composable
fun CascadeProbe() {
    val holder = rememberEditorState(
        initialBlocks = listOf(Block.paragraph(text = "")),
    )
    CascadeEditor(
        stateHolder = holder,
        modifier = Modifier.fillMaxWidth(),
    )
}
