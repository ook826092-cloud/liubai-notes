package com.liubai.notes.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 列表页底部的工具条（iOS 备忘录同款）：左边一条 36 高的搜索胶囊，右边一颗 44 的黄色圆钮。
 * 键盘弹起时整条跟着上移，不会被遮。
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
    val bg = MochiDefaults.groupedBackground()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .drawBehind {
                val h = 0.5.dp.toPx()
                drawLine(
                    color = palette.separator,
                    start = Offset(0f, h / 2f),
                    end = Offset(size.width, h / 2f),
                    strokeWidth = h,
                )
            }
            .background(bg)
            .navigationBarsPadding()
            .height(49.dp)
            .padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 搜索胶囊
        Row(
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .clip(CircleShape)
                .background(MochiDefaults.fill())
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MochiIonicon(
                name = "search",
                size = 16.dp,
                tint = palette.secondaryLabel,
                contentDescription = null,
            )
            Spacer(Modifier.width(6.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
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
                    decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { inner() } },
                )
            }
            if (query.isNotEmpty()) {
                MochiIonicon(
                    name = "close",
                    size = 16.dp,
                    tint = palette.secondaryLabel,
                    contentDescription = "清空搜索",
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onQueryChange("") },
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        // 黄色新建圆钮
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(palette.yellow)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onCreate,
                ),
            contentAlignment = Alignment.Center,
        ) {
            MochiIonicon(
                name = "create-outline",
                style = MochiIconStyle.Outline,
                size = 22.dp,
                tint = Color.Black,
                contentDescription = createDescription,
            )
        }
    }
}
