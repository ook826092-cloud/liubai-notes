package com.liubai.notes.ui.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.liubai.notes.data.Block
import com.liubai.notes.data.BlockType
import com.liubai.notes.data.SpanMark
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
 * 块首零宽哨兵：多数软键盘删字走输入连接、不发按键事件，光标在块首按退格时
 * 文本不变、回调不触发。给每块文字前垫一个零宽字符，退格先删掉它，
 * 回调里发现哨兵没了就知道是块首退格。哨兵不进数据层、不显示。
 */
private const val SENTINEL = "\u200B"

/** 缩进上限：再深在手机上没法看。 */
internal const val MAX_INDENT = 3

/** 字符级样式的四种开关，工具条和 span 运算共用。 */
internal enum class MarkKind {
    BOLD,
    ITALIC,
    UNDERLINE,
    STRIKE,
}

/**
 * 一个正文块：前缀（项目符号 / 序号 / 勾选圈）+ 一行可编辑文字。
 *
 * 每块一个 [BasicTextField]，块内文字不含换行：输入里出现换行（回车、粘贴多行）
 * 就交给 [onSplit] 拆块。字符样式和查找高亮都走 [VisualTransformation] 叠到
 * 同一份纯文本上，选区和光标位置不受影响。
 */
@Composable
internal fun BlockRow(
    block: Block,
    number: Int,
    placeholder: String?,
    enabled: Boolean,
    focusRequest: Boolean,
    focusCursor: Int?,
    highlights: List<IntRange>,
    currentHighlight: IntRange?,
    onFocusHandled: () -> Unit,
    onFocused: () -> Unit,
    onSelectionChange: (IntRange) -> Unit,
    onTextChange: (String) -> Unit,
    onSplit: (String) -> Unit,
    onBackspaceAtStart: () -> Unit,
    onToggleChecked: () -> Unit,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    val greyed = block.type == BlockType.CHECKLIST && block.checked
    val baseColor = if (greyed) palette.secondaryLabel else palette.label
    val textStyle =
        when (block.type) {
            BlockType.HEADING -> styles.titleLarge.copy(fontWeight = FontWeight.Bold, color = baseColor)
            BlockType.SUBHEADING -> styles.body.copy(fontWeight = FontWeight.SemiBold, color = baseColor)
            BlockType.SUBTITLE -> styles.subhead.copy(color = palette.secondaryLabel)
            BlockType.MONOSPACE -> styles.body.copy(fontFamily = FontFamily.Monospace, color = baseColor)
            else -> styles.body.copy(color = baseColor)
        }

    var field by remember(block.id) { mutableStateOf(TextFieldValue(SENTINEL + block.text, TextRange(1))) }
    val requester = remember { FocusRequester() }

    // 外部改了文字（撤销、拆分、合并）就同步进输入框；自己打字时两者相等，不打扰光标
    LaunchedEffect(block.text) {
        if (field.text.removePrefix(SENTINEL) != block.text) {
            val cursor = (field.selection.start - 1).coerceIn(0, block.text.length)
            field = TextFieldValue(SENTINEL + block.text, TextRange(cursor + 1))
        }
    }

    LaunchedEffect(focusRequest) {
        if (focusRequest) {
            val cursor = (focusCursor ?: block.text.length).coerceIn(0, block.text.length)
            field = TextFieldValue(SENTINEL + block.text, TextRange(cursor + 1))
            try {
                requester.requestFocus()
            } catch (_: IllegalStateException) {
                // 还没上树就请求焦点会抛，忽略，下一次点击自然聚焦
            }
            onFocusHandled()
        }
    }

    val transformation =
        remember(block.spans, highlights, currentHighlight, palette) {
            VisualTransformation { text ->
                // 显示时剥掉哨兵，偏移映射整体错一位
                TransformedText(
                    text =
                        annotateBlock(
                            text.text.removePrefix(SENTINEL),
                            block.spans,
                            highlights,
                            currentHighlight,
                            palette.yellow,
                        ),
                    offsetMapping =
                        object : OffsetMapping {
                            override fun originalToTransformed(offset: Int): Int = (offset - 1).coerceAtLeast(0)

                            override fun transformedToOriginal(offset: Int): Int = offset + 1
                        },
                )
            }
        }

    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (block.indent > 0) {
            Spacer(Modifier.width((block.indent.coerceAtMost(MAX_INDENT) * 20).dp))
        }

        when (block.type) {
            BlockType.BULLET -> {
                Text(
                    text = "•",
                    style = textStyle,
                    color = baseColor,
                    modifier = Modifier.width(24.dp),
                )
            }

            BlockType.NUMBERED -> {
                Text(
                    text = "$number.",
                    style = textStyle,
                    color = baseColor,
                    modifier = Modifier.width(28.dp),
                )
            }

            BlockType.CHECKLIST -> {
                MochiCheckbox(
                    checked = block.checked,
                    onCheckedChange = { if (enabled) onToggleChecked() },
                    colors =
                        MochiCheckboxDefaults.colors(
                            checked = palette.yellow,
                            checkmark = Color.White,
                        ),
                    modifier = Modifier.padding(end = 6.dp),
                )
            }

            else -> {
                Unit
            }
        }

        BasicTextField(
            value = field,
            onValueChange = { value ->
                if (!enabled) return@BasicTextField
                if (!value.text.startsWith(SENTINEL)) {
                    // 哨兵被删 = 光标在块首按了退格（软键盘不发按键事件，靠这个感知）。
                    // 恢复哨兵原样，合并/退标记交给上层。
                    if (value.text.length < field.text.length) {
                        field = TextFieldValue(SENTINEL + block.text, TextRange(1))
                        onBackspaceAtStart()
                    } else {
                        // 粘贴等把哨兵冲掉但文字变长：补回哨兵，按普通输入处理
                        val clean = value.text.replace(SENTINEL, "")
                        field =
                            TextFieldValue(
                                SENTINEL + clean,
                                TextRange((value.selection.start + 1).coerceIn(1, clean.length + 1)),
                            )
                        if (clean.contains('\n')) {
                            onSplit(clean)
                        } else if (clean != block.text) {
                            onTextChange(clean)
                        }
                    }
                    return@BasicTextField
                }
                field = value
                val clean = value.text.removePrefix(SENTINEL)
                onSelectionChange(
                    (value.selection.start - 1).coerceAtLeast(0) until (value.selection.end - 1).coerceAtLeast(0),
                )
                when {
                    clean.contains('\n') -> onSplit(clean)
                    clean != block.text -> onTextChange(clean)
                }
            },
            modifier =
                Modifier
                    .weight(1f)
                    .focusRequester(requester)
                    .onFocusChanged {
                        if (it.isFocused) {
                            onFocused()
                            onSelectionChange(
                                (field.selection.start - 1).coerceAtLeast(0) until
                                    (field.selection.end - 1).coerceAtLeast(0),
                            )
                        }
                    }.onPreviewKeyEvent { event ->
                        // 硬件键盘：光标在哨兵后（块首）退格交给上层；软键盘走哨兵删除那条路
                        val atStart = field.selection.start == 1 && field.selection.end == 1
                        if (enabled && event.type == KeyEventType.KeyDown && event.key == Key.Backspace && atStart) {
                            onBackspaceAtStart()
                            true
                        } else {
                            false
                        }
                    },
            enabled = enabled,
            textStyle = textStyle,
            cursorBrush = SolidColor(palette.yellow),
            visualTransformation = transformation,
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

/** 把 span 样式和查找高亮叠到纯文本上；所有区间先钳到文本长度内，脏数据不崩。 */
internal fun annotateBlock(
    text: String,
    spans: List<SpanMark>,
    highlights: List<IntRange>,
    currentHighlight: IntRange?,
    highlightColor: Color,
): AnnotatedString =
    buildAnnotatedString {
        append(text)
        spans.forEach { span ->
            val start = span.start.coerceIn(0, text.length)
            val end = span.end.coerceIn(start, text.length)
            if (start >= end) return@forEach
            val decorations =
                buildList {
                    if (span.underline) add(TextDecoration.Underline)
                    if (span.strike) add(TextDecoration.LineThrough)
                }
            addStyle(
                style =
                    SpanStyle(
                        fontWeight = if (span.bold) FontWeight.Bold else null,
                        fontStyle = if (span.italic) FontStyle.Italic else null,
                        textDecoration =
                            when (decorations.size) {
                                0 -> null
                                1 -> decorations[0]
                                else -> TextDecoration.combine(decorations)
                            },
                    ),
                start = start,
                end = end,
            )
        }
        highlights.forEach { range ->
            val start = range.first.coerceIn(0, text.length)
            val end = (range.last + 1).coerceIn(start, text.length)
            if (start < end) {
                addStyle(SpanStyle(background = highlightColor.copy(alpha = 0.35f)), start, end)
            }
        }
        currentHighlight?.let { range ->
            val start = range.first.coerceIn(0, text.length)
            val end = (range.last + 1).coerceIn(start, text.length)
            if (start < end) {
                addStyle(SpanStyle(background = highlightColor.copy(alpha = 0.65f)), start, end)
            }
        }
    }

/**
 * 给选区切换一种字符样式：选区内已全有该样式就去掉，否则全加上。
 * 按所有 span 边界切段重组，区间外原样保留，相邻同样式段合并。
 */
internal fun toggleMark(
    spans: List<SpanMark>,
    start: Int,
    end: Int,
    kind: MarkKind,
): List<SpanMark> {
    if (start >= end) return spans

    fun flagOf(span: SpanMark): Boolean =
        when (kind) {
            MarkKind.BOLD -> span.bold
            MarkKind.ITALIC -> span.italic
            MarkKind.UNDERLINE -> span.underline
            MarkKind.STRIKE -> span.strike
        }

    fun covering(pos: Int): SpanMark? = spans.firstOrNull { pos >= it.start && pos < it.end }

    val boundaries =
        sortedSetOf(start, end)
            .apply {
                spans.forEach {
                    add(it.start)
                    add(it.end)
                }
            }.toList()
    val segments = boundaries.zipWithNext().filter { (a, b) -> a < b }
    val allOn =
        segments
            .filter { (a, b) -> a >= start && b <= end }
            .all { (a, _) -> covering(a)?.let { flagOf(it) } == true }
    val rebuilt = mutableListOf<SpanMark>()
    segments.forEach { (a, b) ->
        val base = covering(a)
        var bold = base?.bold == true
        var italic = base?.italic == true
        var underline = base?.underline == true
        var strike = base?.strike == true
        if (a >= start && b <= end) {
            when (kind) {
                MarkKind.BOLD -> bold = !allOn
                MarkKind.ITALIC -> italic = !allOn
                MarkKind.UNDERLINE -> underline = !allOn
                MarkKind.STRIKE -> strike = !allOn
            }
        }
        if (!bold && !italic && !underline && !strike) return@forEach
        val last = rebuilt.lastOrNull()
        if (last != null && last.end == a && last.bold == bold && last.italic == italic &&
            last.underline == underline && last.strike == strike
        ) {
            rebuilt[rebuilt.lastIndex] = last.copy(end = b)
        } else {
            rebuilt.add(SpanMark(start = a, end = b, bold = bold, italic = italic, underline = underline, strike = strike))
        }
    }
    return rebuilt
}

/** 文字改动后把 span 跟着挪：改动点之前的保留，之后的平移，压住改动区的钳边或丢弃。 */
internal fun adjustSpans(
    oldText: String,
    newText: String,
    spans: List<SpanMark>,
): List<SpanMark> {
    if (spans.isEmpty() || oldText == newText) return spans
    var prefix = 0
    while (prefix < oldText.length && prefix < newText.length && oldText[prefix] == newText[prefix]) prefix++
    var suffix = 0
    while (suffix < oldText.length - prefix && suffix < newText.length - prefix &&
        oldText[oldText.length - 1 - suffix] == newText[newText.length - 1 - suffix]
    ) {
        suffix++
    }
    val oldEditEnd = oldText.length - suffix
    val delta = newText.length - oldText.length
    return spans
        .mapNotNull { span ->
            when {
                span.end <= prefix -> {
                    span
                }

                span.start >= oldEditEnd -> {
                    span.copy(start = span.start + delta, end = span.end + delta)
                }

                else -> {
                    val start = span.start.coerceAtMost(prefix)
                    val end = (span.end + delta).coerceAtLeast(start)
                    if (start >= end) null else span.copy(start = start, end = end)
                }
            }
        }.filter { it.start < it.end && it.start < newText.length }
        .map { it.copy(end = it.end.coerceAtMost(newText.length)) }
        .filter { it.start < it.end }
}

/**
 * 拆块时把 span 按拆分点切开：[at] 是换行符下标，前半留原块（到 [at] 为止），
 * 后半从换行符之后（[at] + 1）起平移到新块坐标，少一位样式就整体右移。
 */
internal fun splitSpans(
    spans: List<SpanMark>,
    at: Int,
): Pair<List<SpanMark>, List<SpanMark>> {
    val head =
        spans.mapNotNull { span ->
            if (span.start >= at) {
                null
            } else {
                span.copy(end = span.end.coerceAtMost(at)).takeIf { it.start < it.end }
            }
        }
    val tailStart = at + 1
    val tail =
        spans.mapNotNull { span ->
            if (span.end <= tailStart) {
                null
            } else {
                span
                    .copy(start = (span.start - tailStart).coerceAtLeast(0), end = span.end - tailStart)
                    .takeIf { it.start < it.end }
            }
        }
    return head to tail
}

/**
 * 键盘上方的格式工具条：段落样式、列表三种、字符样式四钮、缩进增减。
 *
 * 只作用于当前焦点文字块：[enabled] 为假（无焦点或焦点在附件块）时整条禁用，
 * 绝不偷偷落到最后一块。字符样式还要有选区（[hasSelection]）才可用。
 */
@Composable
internal fun FormatToolbar(
    enabled: Boolean,
    currentType: BlockType,
    hasSelection: Boolean,
    onType: (BlockType) -> Unit,
    onIndent: (Int) -> Unit,
    onMark: (MarkKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    var styleExpanded by remember { mutableStateOf(false) }
    val styleItems =
        remember {
            listOf(
                MochiItem("正文"),
                MochiItem("标题"),
                MochiItem("小标题"),
                MochiItem("副标题"),
                MochiItem("等宽"),
            ).toImmutableList()
        }
    val styleTypes =
        listOf(BlockType.BODY, BlockType.HEADING, BlockType.SUBHEADING, BlockType.SUBTITLE, BlockType.MONOSPACE)
    val selectedStyle = styleTypes.indexOf(currentType).coerceAtLeast(0)
    val tint = if (enabled) palette.yellow else palette.secondaryLabel

    Column(modifier = modifier.fillMaxWidth().background(MochiDefaults.groupedContainer())) {
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(palette.separator))
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MochiBarGroup {
                MochiBarGroupDropdownItem(
                    expanded = styleExpanded && enabled,
                    onExpandedChange = { if (enabled) styleExpanded = it },
                    items = styleItems,
                    onItemClick = { index ->
                        styleExpanded = false
                        if (enabled) styleTypes.getOrNull(index)?.let(onType)
                    },
                    selectedIndex = selectedStyle,
                ) {
                    Text(
                        text = "Aa",
                        style = styles.body.copy(fontWeight = FontWeight.SemiBold),
                        color = tint,
                    )
                }
            }

            Spacer(Modifier.width(6.dp))

            FormatIconButton(enabled = enabled, onClick = { onType(BlockType.BULLET) }) {
                Image(
                    imageVector = CupertinoIcons.Outlined.ListBulletIndent,
                    contentDescription = "项目符号",
                    colorFilter = ColorFilter.tint(tint),
                    modifier = Modifier.size(20.dp),
                )
            }
            FormatIconButton(enabled = enabled, onClick = { onType(BlockType.NUMBERED) }) {
                Image(
                    imageVector = CupertinoIcons.Outlined.ListNumber,
                    contentDescription = "编号列表",
                    colorFilter = ColorFilter.tint(tint),
                    modifier = Modifier.size(20.dp),
                )
            }
            FormatIconButton(enabled = enabled, onClick = { onType(BlockType.CHECKLIST) }) {
                Image(
                    imageVector = CupertinoIcons.Outlined.Checklist,
                    contentDescription = "核对清单",
                    colorFilter = ColorFilter.tint(tint),
                    modifier = Modifier.size(20.dp),
                )
            }

            Spacer(Modifier.width(6.dp))

            val markEnabled = enabled && hasSelection
            val markTint = if (markEnabled) palette.yellow else palette.secondaryLabel
            FormatIconButton(enabled = markEnabled, onClick = { onMark(MarkKind.BOLD) }) {
                Text(text = "B", style = styles.body.copy(fontWeight = FontWeight.Bold), color = markTint)
            }
            FormatIconButton(enabled = markEnabled, onClick = { onMark(MarkKind.ITALIC) }) {
                Text(text = "I", style = styles.body.copy(fontStyle = FontStyle.Italic), color = markTint)
            }
            FormatIconButton(enabled = markEnabled, onClick = { onMark(MarkKind.UNDERLINE) }) {
                Text(
                    text = "U",
                    style = styles.body.copy(textDecoration = TextDecoration.Underline),
                    color = markTint,
                )
            }
            FormatIconButton(enabled = markEnabled, onClick = { onMark(MarkKind.STRIKE) }) {
                Text(
                    text = "S",
                    style = styles.body.copy(textDecoration = TextDecoration.LineThrough),
                    color = markTint,
                )
            }

            Spacer(Modifier.width(6.dp))

            FormatIconButton(enabled = enabled, onClick = { onIndent(-1) }) {
                MochiIonicon(name = "arrow-back", size = 20.dp, tint = tint, contentDescription = "减少缩进")
            }
            FormatIconButton(enabled = enabled, onClick = { onIndent(1) }) {
                MochiIonicon(name = "arrow-forward", size = 20.dp, tint = tint, contentDescription = "增加缩进")
            }
        }
    }
}

@Composable
private fun FormatIconButton(
    enabled: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    MochiBarIconButton(onClick = onClick, enabled = enabled) { icon() }
}
