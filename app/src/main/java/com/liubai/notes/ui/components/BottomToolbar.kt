package com.liubai.notes.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiBottomToolbar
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
 * - 右边新建用 [MochiBarIconButton]：iOS 26 栏里那颗浅灰圆钮，不传颜色，
 *   底色和图标色都由组件按主题给（浅灰底 + 正文色）。
 * - 整条由 [MochiBottomToolbar] 托着，往上有一段渐隐，内容滚到下面就柔和地盖住。
 *
 * 必须放进 `MochiToolbarScaffold` 的 toolbar 槽，玻璃才有取样源；
 * 直接塞进 Column 里只会画成一块纯色。
 *
 * 键盘：窗口内边距要把键盘算进去。开了边到边之后，Manifest 里的 adjustResize
 * 不再让窗口缩，键盘是盖在界面上的浮层，栏自己不加 ime 就会被压在键盘底下。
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
        windowInsets = WindowInsets.navigationBars.union(WindowInsets.ime),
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
 * 右下角的新建钮：iOS 26 备忘录底部那颗浅灰圆钮，里面一支方框笔。
 * 用 [MochiBarIconButton] 的默认配色，不自己指定底色。
 */
@Composable
private fun NewNoteButton(
    onClick: () -> Unit,
    description: String,
) {
    val palette = LocalIosPalette.current

    MochiBarIconButton(onClick = onClick) {
        MochiIonicon(
            name = "create",
            style = MochiIconStyle.Outline,
            size = 24.dp,
            tint = palette.label,
            contentDescription = description,
        )
    }
}
