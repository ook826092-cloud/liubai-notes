package com.liubai.notes.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBottomToolbar
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 列表页底部的工具栏，整套交给 mochi，不自己画：
 * 左边一条玻璃胶囊的搜索框（[MochiBarGroup]，按下去跟手发光、和旁边按钮融球连颈），
 * 右边一颗 44 的黄色新建钮（[MochiIconButton]，按下放大、光心跟着手指走、松手带阻尼回弹）。
 * 整条由 [MochiBottomToolbar] 托着，往上有一段渐隐，内容滚到下面就柔和地盖住。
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
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles

    MochiBottomToolbar(
        modifier = modifier,
        edgeColor = MochiDefaults.groupedBackground(),
    ) {
        // 搜索：一整颗玻璃胶囊
        MochiBarGroup(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MochiIonicon(
                    name = "search",
                    size = 17.dp,
                    tint = palette.secondaryLabel,
                    contentDescription = null,
                )
                Spacer(Modifier.width(7.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = searchPlaceholder,
                            style = styles.subhead,
                            color = palette.placeholderText,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        textStyle = styles.subhead.copy(color = palette.label),
                        cursorBrush = SolidColor(palette.tint),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) { inner() }
                        },
                    )
                }
                if (query.isNotEmpty()) {
                    MochiIonicon(
                        name = "close",
                        size = 17.dp,
                        tint = palette.secondaryLabel,
                        contentDescription = "清空搜索",
                        modifier = Modifier.clip(CircleShape),
                    )
                }
            }
        }

        Spacer(Modifier.width(10.dp))

        NewNoteButton(onClick = onCreate, description = createDescription)
    }
}

/**
 * 右下角的新建钮：44 的黄色实心圆，里面 24 的方框笔。
 * 手感全部来自 [MochiIconButton]——按下放大、光心跟手、松手回弹，
 * 不是自己贴一块底色再挂个 clickable。
 */
@Composable
private fun NewNoteButton(onClick: () -> Unit, description: String) {
    val palette = LocalIosPalette.current
    val colors = remember(palette) {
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
