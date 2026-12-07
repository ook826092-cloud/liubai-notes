/// 自研 Markdown 解析器（阅读整页用）。
///
/// 背景：开发文档 3.5 定的是移植 markstream（AGPL 第三方整包），
/// 但本机没有它的源码，不能假装移植。这里实现一个认真的阅读器
/// 解析层：标题 / 段落 / 列表 / 清单 / 引用 / 代码块 / 表格 /
/// 图片 / 链接 / 公式原文 / 分隔线 / HTML 块降级，引用式链接
/// 全篇扫完再回填（开发文档 7.3）。等 markstream 源码到位，
/// 渲染层接口（MdBlock）保持不变，换解析实现即可。
///
/// 每个块带源偏移（startOffset），进度保存存块索引 + 源偏移，
/// 跟开发文档 7.3 的口径一致。
library;

enum MdBlockType {
  heading,
  paragraph,
  unorderedList,
  orderedList,
  checklist,
  quote,
  code,
  table,
  image,
  formula,
  divider,
  html,
}

class MdListItem {
  const MdListItem({required this.text, this.checked, this.indent = 0});

  final String text;

  /// null 表示普通列表项，非 null 表示清单项。
  final bool? checked;
  final int indent;
}

enum MdTableAlign { left, center, right }

class MdBlock {
  const MdBlock({
    required this.type,
    required this.startOffset,
    this.text = '',
    this.level = 0,
    this.items = const <MdListItem>[],
    this.codeLanguage = '',
    this.tableHeaders = const <String>[],
    this.tableRows = const <List<String>>[],
    this.tableAligns = const <MdTableAlign>[],
    this.imageRef = '',
    this.imageAlt = '',
  });

  final MdBlockType type;

  /// 在原文中的字符偏移。
  final int startOffset;

  /// 标题 / 段落 / 引用 / 代码 / 公式 / HTML 的文本。
  final String text;

  /// 标题级别 1~6。
  final int level;
  final List<MdListItem> items;
  final String codeLanguage;
  final List<String> tableHeaders;
  final List<List<String>> tableRows;
  final List<MdTableAlign> tableAligns;
  final String imageRef;
  final String imageAlt;
}

/// 行内片段。渲染层把它转成 TextSpan。
class MdInline {
  const MdInline({
    required this.text,
    this.bold = false,
    this.italic = false,
    this.strikethrough = false,
    this.highlight = false,
    this.code = false,
    this.linkUrl,
    this.imageRef,
  });

  final String text;
  final bool bold;
  final bool italic;
  final bool strikethrough;
  final bool highlight;
  final bool code;
  final String? linkUrl;
  final String? imageRef;
}

class MarkdownDocument {
  const MarkdownDocument({required this.blocks, required this.referenceLinks});

  final List<MdBlock> blocks;
  final Map<String, String> referenceLinks;

  /// 目录：(块索引, 级别, 纯文本标题)。
  List<({int blockIndex, int level, String title})> get toc {
    final List<({int blockIndex, int level, String title})> result =
        <({int blockIndex, int level, String title})>[];
    for (int i = 0; i < blocks.length; i++) {
      final MdBlock block = blocks[i];
      if (block.type == MdBlockType.heading) {
        result.add((
          blockIndex: i,
          level: block.level,
          title: plainText(block.text, referenceLinks),
        ));
      }
    }
    return result;
  }
}

final RegExp _referenceDef = RegExp(
  r'^\s{0,3}\[([^\]^][^\]]*)\]:\s*(\S+)(?:\s+["(].*)?\s*$',
);
final RegExp _heading = RegExp(r'^(#{1,6})\s+(.*?)\s*#*\s*$');
final RegExp _divider = RegExp(r'^\s{0,3}([-*_])(\s*\1){2,}\s*$');
final RegExp _quote = RegExp(r'^\s{0,3}>\s?(.*)$');
final RegExp _unorderedItem = RegExp(r'^(\s*)[-*+]\s+(.*)$');
final RegExp _orderedItem = RegExp(r'^(\s*)\d{1,9}[.)]\s+(.*)$');
final RegExp _checkItem = RegExp(r'^\[([ xX])\]\s+(.*)$');
final RegExp _fence = RegExp(r'^\s{0,3}(```+|~~~+)\s*([^\s`]*)\s*$');
final RegExp _imageOnly = RegExp(r'^\s*!\[([^\]]*)\]\(([^)\s]+)[^)]*\)\s*$');
final RegExp _tableDivider = RegExp(
  r'^\s*\|?\s*:?-{3,}:?\s*(\|\s*:?-{3,}:?\s*)+\|?\s*$',
);
final RegExp _htmlStart = RegExp(r'^\s{0,3}</?[a-zA-Z][^>]*>');

/// 解析整篇 Markdown。先扫引用式链接定义，再逐块解析。
MarkdownDocument parseMarkdown(String source) {
  final String normalized = source.replaceAll('\r\n', '\n');
  final List<String> lines = normalized.split('\n');

  // 第一遍：引用式链接定义全篇收集（开发文档 7.3），定义行不渲染。
  final Map<String, String> references = <String, String>{};
  final Set<int> definitionLines = <int>{};
  String? fenceMarker;
  for (int i = 0; i < lines.length; i++) {
    final RegExpMatch? fence = _fence.firstMatch(lines[i]);
    if (fence != null) {
      final String marker = fence.group(1)!;
      if (fenceMarker == null) {
        fenceMarker = marker;
      } else if (marker.startsWith(fenceMarker[0]) &&
          marker.length >= fenceMarker.length) {
        fenceMarker = null;
      }
      continue;
    }
    if (fenceMarker != null) {
      continue; // 代码块里的同形行不是引用定义。
    }
    final RegExpMatch? match = _referenceDef.firstMatch(lines[i]);
    if (match != null) {
      references[match.group(1)!.trim().toLowerCase()] = match.group(2)!;
      definitionLines.add(i);
    }
  }

  final List<MdBlock> blocks = <MdBlock>[];
  int i = 0;

  final List<int> lineOffsets = <int>[0];
  for (final String line in lines) {
    lineOffsets.add(lineOffsets.last + line.length + 1);
  }

  int lineOffset(int index) => lineOffsets[index];

  while (i < lines.length) {
    final String line = lines[i];
    final int start = lineOffset(i);
    if (line.trim().isEmpty || definitionLines.contains(i)) {
      i++;
      continue;
    }

    // 代码块（围栏）。
    final RegExpMatch? fence = _fence.firstMatch(line);
    if (fence != null) {
      final String marker = fence.group(1)!;
      final String language = fence.group(2) ?? '';
      final List<String> codeLines = <String>[];
      i++;
      while (i < lines.length) {
        final RegExpMatch? close = _fence.firstMatch(lines[i]);
        if (close != null &&
            close.group(1)!.startsWith(marker[0]) &&
            close.group(1)!.length >= marker.length) {
          i++;
          break;
        }
        codeLines.add(lines[i]);
        i++;
      }
      blocks.add(
        MdBlock(
          type: MdBlockType.code,
          startOffset: start,
          text: codeLines.join('\n'),
          codeLanguage: language,
        ),
      );
      continue;
    }

    // 公式块 $$...$$：原文显示，不渲染（公式引擎随 markstream 再说）。
    if (line.trim().startsWith(r'$$')) {
      final List<String> formulaLines = <String>[line.trim()];
      final bool singleLine =
          line.trim().length > 4 && line.trim().endsWith(r'$$');
      i++;
      if (!singleLine) {
        while (i < lines.length) {
          formulaLines.add(lines[i]);
          final bool ends = lines[i].trim().endsWith(r'$$');
          i++;
          if (ends) {
            break;
          }
        }
      }
      blocks.add(
        MdBlock(
          type: MdBlockType.formula,
          startOffset: start,
          text: formulaLines.join('\n'),
        ),
      );
      continue;
    }

    // 标题。
    final RegExpMatch? heading = _heading.firstMatch(line);
    if (heading != null) {
      blocks.add(
        MdBlock(
          type: MdBlockType.heading,
          startOffset: start,
          text: heading.group(2)!,
          level: heading.group(1)!.length,
        ),
      );
      i++;
      continue;
    }

    // 分隔线（放在列表之前，--- 不是列表项）。
    if (_divider.hasMatch(line)) {
      blocks.add(MdBlock(type: MdBlockType.divider, startOffset: start));
      i++;
      continue;
    }

    // 表格：当前行含 | 且下一行是分隔行。
    if (line.contains('|') &&
        i + 1 < lines.length &&
        _tableDivider.hasMatch(lines[i + 1])) {
      final List<String> headers = _splitTableRow(line);
      final List<MdTableAlign> aligns = _splitTableRow(lines[i + 1]).map((
        String cell,
      ) {
        final String trimmed = cell.trim();
        if (trimmed.startsWith(':') && trimmed.endsWith(':')) {
          return MdTableAlign.center;
        }
        if (trimmed.endsWith(':')) {
          return MdTableAlign.right;
        }
        return MdTableAlign.left;
      }).toList();
      final List<List<String>> rows = <List<String>>[];
      i += 2;
      while (i < lines.length &&
          lines[i].trim().isNotEmpty &&
          lines[i].contains('|')) {
        rows.add(_splitTableRow(lines[i]));
        i++;
      }
      blocks.add(
        MdBlock(
          type: MdBlockType.table,
          startOffset: start,
          tableHeaders: headers,
          tableRows: rows,
          tableAligns: aligns,
        ),
      );
      continue;
    }

    // 独占一行的图片。
    final RegExpMatch? image = _imageOnly.firstMatch(line);
    if (image != null) {
      blocks.add(
        MdBlock(
          type: MdBlockType.image,
          startOffset: start,
          imageAlt: image.group(1)!,
          imageRef: image.group(2)!,
        ),
      );
      i++;
      continue;
    }

    // 引用：连续 > 行合并，内部保留换行。
    if (_quote.hasMatch(line)) {
      final List<String> quoteLines = <String>[];
      while (i < lines.length) {
        final RegExpMatch? match = _quote.firstMatch(lines[i]);
        if (match == null) {
          break;
        }
        quoteLines.add(match.group(1)!);
        i++;
      }
      blocks.add(
        MdBlock(
          type: MdBlockType.quote,
          startOffset: start,
          text: quoteLines.join('\n'),
        ),
      );
      continue;
    }

    // 列表 / 清单：连续同类行合并，缩进记层级。
    if (_unorderedItem.hasMatch(line) || _orderedItem.hasMatch(line)) {
      final bool ordered = _orderedItem.hasMatch(line);
      final List<MdListItem> items = <MdListItem>[];
      bool anyChecked = false;
      while (i < lines.length) {
        final RegExpMatch? match = ordered
            ? _orderedItem.firstMatch(lines[i])
            : _unorderedItem.firstMatch(lines[i]);
        if (match == null) {
          break;
        }
        final int indent = match.group(1)!.length ~/ 2;
        String text = match.group(2)!;
        bool? checked;
        final RegExpMatch? check = _checkItem.firstMatch(text);
        if (check != null) {
          checked = check.group(1)!.toLowerCase() == 'x';
          anyChecked = true;
          text = check.group(2)!;
        }
        items.add(MdListItem(text: text, checked: checked, indent: indent));
        i++;
      }
      blocks.add(
        MdBlock(
          type: anyChecked
              ? MdBlockType.checklist
              : (ordered ? MdBlockType.orderedList : MdBlockType.unorderedList),
          startOffset: start,
          items: items,
        ),
      );
      continue;
    }

    // HTML 块：不执行 JS，降级成代码显示（开发文档 3.5 边界）。
    if (_htmlStart.hasMatch(line)) {
      final List<String> htmlLines = <String>[];
      while (i < lines.length && lines[i].trim().isNotEmpty) {
        htmlLines.add(lines[i]);
        i++;
      }
      blocks.add(
        MdBlock(
          type: MdBlockType.html,
          startOffset: start,
          text: htmlLines.join('\n'),
        ),
      );
      continue;
    }

    // 段落：连续普通行合并，行尾两空格是硬换行。
    final List<String> paragraphLines = <String>[];
    while (i < lines.length) {
      final String current = lines[i];
      if (current.trim().isEmpty ||
          definitionLines.contains(i) ||
          _heading.hasMatch(current) ||
          _fence.hasMatch(current) ||
          _quote.hasMatch(current) ||
          _unorderedItem.hasMatch(current) ||
          _orderedItem.hasMatch(current) ||
          _divider.hasMatch(current)) {
        break;
      }
      paragraphLines.add(current);
      i++;
      // 下一行是表格分隔行时，本行其实是表头，退回去让表格分支处理。
      if (paragraphLines.length == 1 &&
          current.contains('|') &&
          i < lines.length &&
          _tableDivider.hasMatch(lines[i])) {
        paragraphLines.clear();
        i--;
        break;
      }
    }
    if (paragraphLines.isEmpty) {
      // 表头回退路径：把控制权交回主循环的表格分支。
      final List<String> headers = _splitTableRow(lines[i]);
      final List<MdTableAlign> aligns = _splitTableRow(lines[i + 1]).map((
        String cell,
      ) {
        final String trimmed = cell.trim();
        if (trimmed.startsWith(':') && trimmed.endsWith(':')) {
          return MdTableAlign.center;
        }
        if (trimmed.endsWith(':')) {
          return MdTableAlign.right;
        }
        return MdTableAlign.left;
      }).toList();
      final List<List<String>> rows = <List<String>>[];
      i += 2;
      while (i < lines.length &&
          lines[i].trim().isNotEmpty &&
          lines[i].contains('|')) {
        rows.add(_splitTableRow(lines[i]));
        i++;
      }
      blocks.add(
        MdBlock(
          type: MdBlockType.table,
          startOffset: start,
          tableHeaders: headers,
          tableRows: rows,
          tableAligns: aligns,
        ),
      );
      continue;
    }
    blocks.add(
      MdBlock(
        type: MdBlockType.paragraph,
        startOffset: start,
        text: paragraphLines.join('\n'),
      ),
    );
  }
  return MarkdownDocument(blocks: blocks, referenceLinks: references);
}

List<String> _splitTableRow(String line) {
  String trimmed = line.trim();
  if (trimmed.startsWith('|')) {
    trimmed = trimmed.substring(1);
  }
  if (trimmed.endsWith('|')) {
    trimmed = trimmed.substring(0, trimmed.length - 1);
  }
  return trimmed
      .split('|')
      .map((String cell) => cell.trim().replaceAll(r'\|', '|'))
      .toList();
}

final RegExp _inlineImage = RegExp(r'!\[([^\]]*)\]\(([^)\s]+)[^)]*\)');
final RegExp _inlineLink = RegExp(
  r'\[([^\]]+)\](?:\(([^)\s]+)[^)]*\)|\[([^\]]*)\])?',
);
final RegExp _autoLink = RegExp(r'<(https?://[^>\s]+)>');
final RegExp _bareUrl = RegExp(r'https?://[^\s，。；：、）】」』]+');

/// 行内解析：粗 / 斜 / 删 / 高亮 / 行内码 / 链接 / 图片 / 自动链接。
///
/// 递归下降，够阅读用；不追求 CommonMark 全量合规（那是
/// markstream 的活）。转义字符按字面显示。
List<MdInline> parseInline(
  String text,
  Map<String, String> referenceLinks, {
  bool bold = false,
  bool italic = false,
  bool strikethrough = false,
  bool highlight = false,
}) {
  final List<MdInline> result = <MdInline>[];
  final StringBuffer buffer = StringBuffer();

  void flush() {
    if (buffer.isNotEmpty) {
      result.add(
        MdInline(
          text: buffer.toString(),
          bold: bold,
          italic: italic,
          strikethrough: strikethrough,
          highlight: highlight,
        ),
      );
      buffer.clear();
    }
  }

  void addNested(String inner, {bool? b, bool? it, bool? st, bool? hl}) {
    flush();
    result.addAll(
      parseInline(
        inner,
        referenceLinks,
        bold: b ?? bold,
        italic: it ?? italic,
        strikethrough: st ?? strikethrough,
        highlight: hl ?? highlight,
      ),
    );
  }

  int i = 0;
  while (i < text.length) {
    // 转义。
    if (text.startsWith(r'\', i) && i + 1 < text.length) {
      buffer.write(text[i + 1]);
      i += 2;
      continue;
    }

    // 行内码。
    if (text.startsWith('`', i)) {
      final int end = text.indexOf('`', i + 1);
      if (end > i) {
        flush();
        result.add(MdInline(text: text.substring(i + 1, end), code: true));
        i = end + 1;
        continue;
      }
    }

    // 图片 ![alt](ref) 与引用式 ![alt][id]。
    final Match? imageMatch = _inlineImage.matchAsPrefix(text, i);
    if (imageMatch != null) {
      flush();
      result.add(
        MdInline(text: imageMatch.group(1)!, imageRef: imageMatch.group(2)!),
      );
      i = imageMatch.end;
      continue;
    }

    // 链接 [text](url) / [text][id] / [text]（引用同名）。
    final Match? linkMatch = _inlineLink.matchAsPrefix(text, i);
    if (linkMatch != null && text.startsWith('[', i)) {
      final String label = linkMatch.group(1)!;
      String? url = linkMatch.group(2);
      if (url == null) {
        final String refId = (linkMatch.group(3)?.isNotEmpty ?? false)
            ? linkMatch.group(3)!
            : label;
        url = referenceLinks[refId.trim().toLowerCase()];
      }
      if (url != null) {
        flush();
        for (final MdInline inner in parseInline(
          label,
          referenceLinks,
          bold: bold,
          italic: italic,
          strikethrough: strikethrough,
          highlight: highlight,
        )) {
          result.add(
            MdInline(
              text: inner.text,
              bold: inner.bold,
              italic: inner.italic,
              strikethrough: inner.strikethrough,
              highlight: inner.highlight,
              code: inner.code,
              linkUrl: url,
            ),
          );
        }
        i = linkMatch.end;
        continue;
      }
    }

    // 自动链接 <https://...> 与裸 URL。中文标点不吃进链接（7.11）。
    final Match? autoMatch = _autoLink.matchAsPrefix(text, i);
    if (autoMatch != null) {
      flush();
      result.add(
        MdInline(text: autoMatch.group(1)!, linkUrl: autoMatch.group(1)!),
      );
      i = autoMatch.end;
      continue;
    }
    final Match? bareMatch = _bareUrl.matchAsPrefix(text, i);
    if (bareMatch != null) {
      flush();
      final String url = bareMatch.group(0)!;
      result.add(MdInline(text: url, linkUrl: url));
      i = bareMatch.end;
      continue;
    }

    // 粗体 ** / __。
    if (text.startsWith('**', i) || text.startsWith('__', i)) {
      final String marker = text.substring(i, i + 2);
      final int end = text.indexOf(marker, i + 2);
      if (end > i + 2) {
        addNested(text.substring(i + 2, end), b: true);
        i = end + 2;
        continue;
      }
    }

    // 删除线 ~~、高亮 ==。
    if (text.startsWith('~~', i)) {
      final int end = text.indexOf('~~', i + 2);
      if (end > i + 2) {
        addNested(text.substring(i + 2, end), st: true);
        i = end + 2;
        continue;
      }
    }
    if (text.startsWith('==', i)) {
      final int end = text.indexOf('==', i + 2);
      if (end > i + 2) {
        addNested(text.substring(i + 2, end), hl: true);
        i = end + 2;
        continue;
      }
    }

    // 斜体 * / _（单字符，避开 ** 已处理的情况）。
    if ((text.startsWith('*', i) || text.startsWith('_', i)) &&
        !text.startsWith('**', i) &&
        !text.startsWith('__', i)) {
      final String marker = text[i];
      final int end = text.indexOf(marker, i + 1);
      if (end > i + 1) {
        addNested(text.substring(i + 1, end), it: true);
        i = end + 1;
        continue;
      }
    }

    // 行内公式 $...$：原文显示，等宽呈现。
    if (text.startsWith(r'$', i)) {
      final int end = text.indexOf(r'$', i + 1);
      if (end > i + 1) {
        flush();
        result.add(MdInline(text: text.substring(i, end + 1), code: true));
        i = end + 1;
        continue;
      }
    }

    buffer.write(text[i]);
    i++;
  }
  flush();
  return result;
}

/// 去掉行内标记的纯文本（目录、摘要用）。
String plainText(String text, Map<String, String> referenceLinks) {
  return parseInline(
    text,
    referenceLinks,
  ).map((MdInline inline) => inline.text).join();
}
