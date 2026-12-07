package com.liubai.notes.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
 * 列表页底部的工具栏，整套交给 mochi，一行代码都不自己画：
 *
 * - 左边搜索用 [MochiSearchBar]（iOS 原生那颗）：胶囊、放大镜、有字时出清除、
 *   聚焦时右边滑进来一颗 ✕ 让位，输入框同步收窄。不用自己拼 TextField。
 * - 右边新建用 [MochiIconButton]（Filled）：按下放大、光心跟手、松手带阻尼回弹。
 * - 整条由 [MochiBottomToolbar] 托着，往上有一段渐隐，内容滚到下面就柔和地盖住。
 *
 * 必须放进 `MochiToolbarScaffold` 的 toolbar 槽，玻璃才有取样源；
 * 直接塞进 Column 里只会画成一块纯色。
 */
@Composable
fun BottomToolbar(
    query: String,
    onQueryChange: (String) -> Unit,
    searchPlaceholder: String,
    onCreate: () -> Unit,
    createDescription: String,
    modifier: Modifier = Modifier,
) {
    MochiBottomToolbar(
        modifier = modifier,
        edgeColor = MochiDefaults.groupedBackground(),
    ) {
        MochiSearchBar(
            query = query,
            onQueryChange = onQueryChange,
            modifier = Modifier.weight(1f),
            placeholder = searchPlaceholder,
        )

        Spacer(Modifier.width(10.dp))

        NewNoteButton(onClick = onCreate, description = createDescription)
    }
}

/**
 * 右下角的新建钮：44 的黄色实心圆，里面 24 的方框笔。
 * 颜色必须显式传，不能靠默认值——默认值取的是 Material 主题的 primary，是安卓蓝。
 */
@Composable
private fun NewNoteButton(
    onClick: () -> Unit,
    description: String,
) {
    val palette = LocalIosPalette.current
    val colors =
        remember(palette) {
            MochiButtonColors(
                container = palette.yellow,
                content = Color.Black,
                outline = Color.Transparent,
                pressedContainer = Color.Transparent,
                glow = Color.White.copy(alpha = 0.35f),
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
        MochiIonicon(
            name = "create",
            style = MochiIconStyle.Outline,
            size = 24.dp,
            tint = Color.Black,
            contentDescription = description,
        )
    }
}
