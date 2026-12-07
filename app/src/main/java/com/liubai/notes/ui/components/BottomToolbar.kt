package com.liubai.notes.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiBottomToolbar
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.theme.MochiDefaults

/**
 * 底部工具栏：左边搜索胶囊，右边新建圆钮，整条交给 mochi 托着。
 * 必须放进 MochiToolbarScaffold 的 toolbar 槽，玻璃才有取样源。
 * 窗口内边距把键盘算进去，边到边下键盘是浮层，不加 ime 栏会被压住。
 * 多选模式传 showCreate = false，只留搜索胶囊占满整行。
 */
@Composable
fun BottomToolbar(
    query: String,
    onQueryChange: (String) -> Unit,
    searchPlaceholder: String,
    onCreate: () -> Unit,
    createDescription: String,
    modifier: Modifier = Modifier,
    showCreate: Boolean = true,
) {
    val palette = LocalIosPalette.current
    MochiBottomToolbar(
        modifier = modifier,
        edgeColor = MochiDefaults.groupedBackground(),
        windowInsets = WindowInsets.navigationBars.union(WindowInsets.ime),
    ) {
        MochiSearchBar(
            query = query,
            onQueryChange = onQueryChange,
            modifier = Modifier.weight(1f),
            placeholder = searchPlaceholder,
        )
        if (showCreate) {
            Spacer(Modifier.width(10.dp))
            // 黄底黑图标 44dp 圆钮（三屏定稿 1.4），颜色显式传，不靠默认值
            MochiIconButton(
                onClick = onCreate,
                style = MochiButtonStyle.Filled,
                colors =
                    MochiButtonColors(
                        container = palette.yellow,
                        content = Color.Black,
                        outline = Color.Transparent,
                        pressedContainer = Color.Transparent,
                        glow = palette.yellow.copy(alpha = 0.35f),
                        disabledContainer = palette.yellow.copy(alpha = 0.4f),
                        disabledContent = Color.Black.copy(alpha = 0.3f),
                    ),
                size = 44.dp,
            ) {
                MochiIonicon(
                    name = "create",
                    style = MochiIconStyle.Outline,
                    size = 24.dp,
                    tint = Color.Black,
                    contentDescription = createDescription,
                )
            }
        }
    }
}
