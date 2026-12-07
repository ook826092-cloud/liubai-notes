package com.liubai.notes.ui.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.liubai.notes.data.Block
import com.liubai.notes.data.BlockType
import io.github.robinpcrd.cupertino.icons.CupertinoIcons
import io.github.robinpcrd.cupertino.icons.outlined.Checklist
import io.github.robinpcrd.cupertino.icons.outlined.ListBulletIndent
import io.github.robinpcrd.cupertino.icons.outlined.ListNumber
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupDropdownItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiCheckboxDefaults
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 一个正文块：前缀（项目符号 / 序号 / 勾选圈）+ 一行文字。
 *
 * 每块一个输入框，回车和粘贴多行都走 [onSplit]：输入框里出现换行就拆成多个块，
 * 所以块里的文字永远不含换行，存进 contentJson 也不用再处理换行转义。
 */
@Composable
internal fun BlockRow(
    block: Block,
    number: Int,
    placeholder: String?,
    focusRequest: Boolean,
    onFocusHandled: () -> Unit,
    onFocused: () -> Unit,
    onTextChange: (String) -> Unit,
    onSplit: (String) -> Unit,
    onBackspaceAtStart: () -> Unit,
    onToggleChecked: () -> Unit,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    val textStyle =
        when (block.type) {
            BlockType.HEADING -> styles.titleLarge.copy(fontWeight = FontWeight.Bold, color = palette.label)
            BlockType.SUBHEADING -> styles.body.copy(fontWeight = FontWeight.SemiBold, color = palette.label)
            else -> styles.body.copy(color = palette.label)
        }

    var field by remember(block.id) { mutableStateOf(TextFieldValue(block.text)) }
    val requester = remember { FocusRequester() }

    // 外部改了文字（撤销、拆分、换类型）就把输入框同步过去，光标放末尾
    LaunchedEffect(block.text) {
        if (field.text != block.text) {
            field = TextFieldValue(block.text, TextRange(block.text.length))
        }
    }

    LaunchedEffect(focusRequest) {
        if (focusRequest) {
            try {
                requester.requestFocus()
            } catch (_: IllegalStateException) {
                // 还没上树就请求会抛，忽略
            }
            onFocusHandled()
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (block.indent > 0) {
            Spacer(Modifier.width((block.indent * 20).dp))
        }

        if (block.type == BlockType.BULLET) {
            Text(
                text = "•",
                style = textStyle,
                color = palette.label,
                modifier = Modifier.width(24.dp),
            )
        } else if (block.type == BlockType.NUMBER) {
            Text(
                text = "$number.",
                style = textStyle,
                color = palette.label,
                modifier = Modifier.width(28.dp),
            )
        } else if (block.type == BlockType.CHECK) {
            MochiCheckbox(
                checked = block.checked,
                onCheckedChange = { onToggleChecked() },
                colors = MochiCheckboxDefaults.colors(checked = palette.yellow, checkmark = Color.White),
                modifier = Modifier.padding(end = 6.dp),
            )
        }

        BasicTextField(
            value = field,
            onValueChange = { value ->
                field = value
                if (value.text.contains('\n')) {
                    onSplit(value.text)
                } else if (value.text != block.text) {
                    onTextChange(value.text)
                }
            },
            modifier =
                Modifier
                    .weight(1f)
                    .focusRequester(requester)
                    .onFocusChanged { if (it.isFocused) onFocused() }
                    .onPreviewKeyEvent { event ->
                        val atStart = field.selection.start == 0 && field.selection.end == 0
                        if (event.type == KeyEventType.KeyDown && event.key == Key.Backspace && atStart) {
                            onBackspaceAtStart()
                            true
                        } else {
                            false
                        }
                    },
            textStyle = textStyle,
            cursorBrush = SolidColor(palette.yellow),
            decorationBox = { inner ->
                Box {
                    if (placeholder != null && block.text.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = textStyle,
                            color = palette.placeholderText,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

/**
 * 键盘上方的格式工具条：段落样式（正文 / 小标题 / 标题）、项目符号、编号、核对清单、缩进。
 *
 * 永远不放「完成」——那个动作在顶栏右上角只出现一次（见《组件与依赖管理》6.2）。
 * 图标按分工取：SF Symbols 那几个用 cupertino，mochi 没有的用 ionicons。
 */
@Composable
internal fun FormatToolbar(
    currentType: BlockType,
    onType: (BlockType) -> Unit,
    onIndent: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    var styleExpanded by remember { mutableStateOf(false) }
    val styleItems =
        remember {
            listOf(
                MochiItem("正文"),
                MochiItem("小标题"),
                MochiItem("标题"),
            ).toImmutableList()
        }
    val selectedStyle =
        when (currentType) {
            BlockType.SUBHEADING -> 1
            BlockType.HEADING -> 2
            else -> 0
        }

    Column(modifier = modifier.fillMaxWidth().background(MochiDefaults.groupedContainer())) {
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(palette.separator))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MochiBarGroup {
                MochiBarGroupDropdownItem(
                    expanded = styleExpanded,
                    onExpandedChange = { styleExpanded = it },
                    items = styleItems,
                    onItemClick = { index ->
                        styleExpanded = false
                        val picked =
                            when (index) {
                                1 -> BlockType.SUBHEADING
                                2 -> BlockType.HEADING
                                else -> BlockType.BODY
                            }
                        onType(picked)
                    },
                    selectedIndex = selectedStyle,
                ) {
                    Text(
                        text = "Aa",
                        style = styles.body.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.yellow,
                    )
                }
            }

            Spacer(Modifier.width(6.dp))

            FormatIconButton(onClick = { onType(BlockType.BULLET) }) {
                Image(
                    imageVector = CupertinoIcons.Outlined.ListBulletIndent,
                    contentDescription = "项目符号",
                    colorFilter = ColorFilter.tint(palette.yellow),
                    modifier = Modifier.size(20.dp),
                )
            }
            FormatIconButton(onClick = { onType(BlockType.NUMBER) }) {
                Image(
                    imageVector = CupertinoIcons.Outlined.ListNumber,
                    contentDescription = "编号列表",
                    colorFilter = ColorFilter.tint(palette.yellow),
                    modifier = Modifier.size(20.dp),
                )
            }
            FormatIconButton(onClick = { onType(BlockType.CHECK) }) {
                Image(
                    imageVector = CupertinoIcons.Outlined.Checklist,
                    contentDescription = "核对清单",
                    colorFilter = ColorFilter.tint(palette.yellow),
                    modifier = Modifier.size(20.dp),
                )
            }
            FormatIconButton(onClick = { onIndent(-1) }) {
                MochiIonicon(
                    name = "arrow-back",
                    size = 20.dp,
                    tint = palette.yellow,
                    contentDescription = "减少缩进",
                )
            }
            FormatIconButton(onClick = { onIndent(1) }) {
                MochiIonicon(
                    name = "arrow-forward",
                    size = 20.dp,
                    tint = palette.yellow,
                    contentDescription = "增加缩进",
                )
            }
        }
    }
}

@Composable
private fun FormatIconButton(
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    MochiBarIconButton(onClick = onClick) { icon() }
}
