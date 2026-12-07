/// Markdown 块渲染（阅读整页）。
///
/// 排版按开发文档 7.3：h1 26 / h2 22 / h3 19，正文 17、行高 28
/// （字号调节时等比缩放），代码块等宽 + 语言标签 + 横向滚动，
/// 表格横向滚动首行加粗，引用左侧 3dp 竖线 + 灰字。
/// 代码高亮是简化版（关键字 / 字符串 / 注释 / 数字四色），
/// 真高亮随 markstream 的 re_highlight 再说。
library;

import 'dart:io';

import 'package:flutter/cupertino.dart';
import 'package:flutter/gestures.dart';
import 'package:flutter/services.dart';

import '../theme/liubai_theme.dart';
import 'markdown_parser.dart';

/// 图片解析回调：给引用，返回本地路径或 URL，解析不了返回 null。
typedef MarkdownImageResolver = Future<String?> Function(String ref);

typedef MarkdownLinkTap = void Function(String url);

class MarkdownBlockView extends StatelessWidget {
  const MarkdownBlockView({
    required this.block,
    required this.referenceLinks,
    required this.fontSize,
    required this.onLinkTap,
    this.imageResolver,
    super.key,
  });

  final MdBlock block;
  final Map<String, String> referenceLinks;
  final double fontSize;
  final MarkdownLinkTap onLinkTap;
  final MarkdownImageResolver? imageResolver;

  @override
  Widget build(BuildContext context) {
    final Brightness brightness = CupertinoTheme.brightnessOf(context);
    switch (block.type) {
      case MdBlockType.heading:
        return Padding(
          padding: EdgeInsets.only(top: block.level <= 2 ? 24 : 18, bottom: 8),
          child: _InlineText(
            text: block.text,
            referenceLinks: referenceLinks,
            onLinkTap: onLinkTap,
            imageResolver: imageResolver,
            style: TextStyle(
              color: LiubaiColors.text(brightness),
              fontSize: _headingSize(block.level),
              fontWeight: FontWeight.bold,
              height: 1.3,
            ),
          ),
        );
      case MdBlockType.paragraph:
        return Padding(
          padding: const EdgeInsets.only(bottom: 12),
          child: _InlineText(
            text: block.text.replaceAll('\n', ' '),
            referenceLinks: referenceLinks,
            onLinkTap: onLinkTap,
            imageResolver: imageResolver,
            style: _bodyStyle(brightness),
          ),
        );
      case MdBlockType.unorderedList:
      case MdBlockType.orderedList:
      case MdBlockType.checklist:
        return Padding(
          padding: const EdgeInsets.only(bottom: 12),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              for (int index = 0; index < block.items.length; index++)
                _listItem(context, brightness, block.items[index], index),
            ],
          ),
        );
      case MdBlockType.quote:
        return Container(
          margin: const EdgeInsets.only(bottom: 12),
          padding: const EdgeInsets.only(left: 12),
          decoration: BoxDecoration(
            border: Border(
              left: BorderSide(
                color: LiubaiColors.faintText(brightness),
                width: 3,
              ),
            ),
          ),
          child: _InlineText(
            text: block.text.replaceAll('\n', ' '),
            referenceLinks: referenceLinks,
            onLinkTap: onLinkTap,
            imageResolver: imageResolver,
            style: _bodyStyle(
              brightness,
            ).copyWith(color: LiubaiColors.secondaryText),
          ),
        );
      case MdBlockType.code:
      case MdBlockType.html:
        return _CodeBlock(
          code: block.text,
          language: block.type == MdBlockType.html
              ? 'html（未执行）'
              : block.codeLanguage,
          fontSize: fontSize,
        );
      case MdBlockType.table:
        return _TableBlock(
          block: block,
          referenceLinks: referenceLinks,
          fontSize: fontSize,
          onLinkTap: onLinkTap,
        );
      case MdBlockType.image:
        return Padding(
          padding: const EdgeInsets.only(bottom: 12),
          child: MarkdownImage(
            ref: block.imageRef,
            alt: block.imageAlt,
            resolver: imageResolver,
          ),
        );
      case MdBlockType.formula:
        return Container(
          width: double.infinity,
          margin: const EdgeInsets.only(bottom: 12),
          padding: const EdgeInsets.all(12),
          decoration: BoxDecoration(
            color: LiubaiColors.grouped(brightness),
            borderRadius: BorderRadius.circular(LiubaiRadius.button),
          ),
          child: Text(
            block.text,
            style: TextStyle(
              color: LiubaiColors.text(brightness),
              fontFamily: 'monospace',
              fontSize: fontSize - 1,
              height: 1.5,
            ),
          ),
        );
      case MdBlockType.divider:
        return Padding(
          padding: const EdgeInsets.symmetric(vertical: 16),
          child: Container(
            height: 0.5,
            color: LiubaiColors.separator(brightness),
          ),
        );
    }
  }

  double _headingSize(int level) {
    final double scale = fontSize / 17;
    switch (level) {
      case 1:
        return 26 * scale;
      case 2:
        return 22 * scale;
      case 3:
        return 19 * scale;
      default:
        return fontSize;
    }
  }

  TextStyle _bodyStyle(Brightness brightness) {
    return TextStyle(
      color: LiubaiColors.text(brightness),
      fontSize: fontSize,
      height: 28 / 17,
    );
  }

  Widget _listItem(
    BuildContext context,
    Brightness brightness,
    MdListItem item,
    int index,
  ) {
    final Widget marker;
    if (item.checked != null) {
      marker = Container(
        width: 22,
        height: 22,
        decoration: BoxDecoration(
          shape: BoxShape.circle,
          color: item.checked! ? LiubaiColors.accent : null,
          border: Border.all(
            color: item.checked!
                ? LiubaiColors.accent
                : LiubaiColors.faintText(brightness),
            width: 1.5,
          ),
        ),
        child: item.checked!
            ? const Icon(
                CupertinoIcons.checkmark,
                size: 13,
                color: Color(0xFF000000),
              )
            : null,
      );
    } else if (block.type == MdBlockType.orderedList) {
      marker = SizedBox(
        width: 22,
        child: Text(
          '${index + 1}.',
          style: _bodyStyle(
            brightness,
          ).copyWith(color: LiubaiColors.secondaryText),
        ),
      );
    } else {
      marker = Container(
        width: 6,
        height: 6,
        margin: const EdgeInsets.only(top: 10, left: 8, right: 8),
        decoration: const BoxDecoration(
          shape: BoxShape.circle,
          color: LiubaiColors.secondaryText,
        ),
      );
    }
    final TextStyle style = _bodyStyle(brightness).copyWith(
      color: (item.checked ?? false)
          ? LiubaiColors.secondaryText
          : LiubaiColors.text(brightness),
    );
    return Padding(
      padding: EdgeInsets.only(left: item.indent * 20.0, bottom: 6),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Padding(
            padding: const EdgeInsets.only(top: 3, right: 8),
            child: marker,
          ),
          Expanded(
            child: _InlineText(
              text: item.text,
              referenceLinks: referenceLinks,
              onLinkTap: onLinkTap,
              imageResolver: imageResolver,
              style: style,
            ),
          ),
        ],
      ),
    );
  }
}

/// 行内文本：把 MdInline 转 TextSpan，链接可点，行内图片降级为
/// 可点的图注（块级图片才真渲染，避免行内图把行高撑爆）。
class _InlineText extends StatefulWidget {
  const _InlineText({
    required this.text,
    required this.referenceLinks,
    required this.style,
    required this.onLinkTap,
    this.imageResolver,
  });

  final String text;
  final Map<String, String> referenceLinks;
  final TextStyle style;
  final MarkdownLinkTap onLinkTap;
  final MarkdownImageResolver? imageResolver;

  @override
  State<_InlineText> createState() => _InlineTextState();
}

class _InlineTextState extends State<_InlineText> {
  final List<TapGestureRecognizer> _recognizers = <TapGestureRecognizer>[];

  @override
  void dispose() {
    for (final TapGestureRecognizer recognizer in _recognizers) {
      recognizer.dispose();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final Brightness brightness = CupertinoTheme.brightnessOf(context);
    for (final TapGestureRecognizer recognizer in _recognizers) {
      recognizer.dispose();
    }
    _recognizers.clear();
    final List<MdInline> inlines = parseInline(
      widget.text,
      widget.referenceLinks,
    );
    final List<TextSpan> spans = <TextSpan>[];
    for (final MdInline inline in inlines) {
      TextStyle style = widget.style;
      if (inline.bold) {
        style = style.copyWith(fontWeight: FontWeight.bold);
      }
      if (inline.italic) {
        style = style.copyWith(fontStyle: FontStyle.italic);
      }
      if (inline.strikethrough) {
        style = style.copyWith(decoration: TextDecoration.lineThrough);
      }
      if (inline.highlight) {
        style = style.copyWith(
          backgroundColor: LiubaiColors.accent.withValues(alpha: 0.45),
        );
      }
      if (inline.code) {
        style = style.copyWith(
          fontFamily: 'monospace',
          fontSize: (widget.style.fontSize ?? 17) - 1.5,
          backgroundColor: LiubaiColors.grouped(brightness),
        );
      }
      TapGestureRecognizer? recognizer;
      if (inline.linkUrl != null) {
        style = style.copyWith(color: LiubaiColors.link(brightness));
        final String url = inline.linkUrl!;
        recognizer = TapGestureRecognizer()
          ..onTap = () => widget.onLinkTap(url);
        _recognizers.add(recognizer);
      } else if (inline.imageRef != null) {
        style = style.copyWith(color: LiubaiColors.link(brightness));
        final String ref = inline.imageRef!;
        recognizer = TapGestureRecognizer()
          ..onTap = () => widget.onLinkTap(ref);
        _recognizers.add(recognizer);
      }
      spans.add(
        TextSpan(
          text: inline.imageRef != null
              ? '[图片${inline.text.isEmpty ? '' : '：${inline.text}'}]'
              : inline.text,
          style: style,
          recognizer: recognizer,
        ),
      );
    }
    return Text.rich(TextSpan(children: spans), style: widget.style);
  }
}

/// 代码块：语言标签 + 复制 + 横向滚动 + 简化高亮。
class _CodeBlock extends StatelessWidget {
  const _CodeBlock({
    required this.code,
    required this.language,
    required this.fontSize,
  });

  final String code;
  final String language;
  final double fontSize;

  @override
  Widget build(BuildContext context) {
    final Brightness brightness = CupertinoTheme.brightnessOf(context);
    return Container(
      width: double.infinity,
      margin: const EdgeInsets.only(bottom: 12),
      decoration: BoxDecoration(
        color: LiubaiColors.grouped(brightness),
        borderRadius: BorderRadius.circular(LiubaiRadius.button),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(
                child: Padding(
                  padding: const EdgeInsets.only(left: 12, top: 8),
                  child: Text(
                    language.isEmpty ? '代码' : language,
                    style: const TextStyle(
                      color: LiubaiColors.secondaryText,
                      fontSize: 13,
                    ),
                  ),
                ),
              ),
              CupertinoButton(
                padding: const EdgeInsets.symmetric(
                  horizontal: 12,
                  vertical: 4,
                ),
                minimumSize: Size.zero,
                onPressed: () {
                  Clipboard.setData(ClipboardData(text: code));
                },
                child: const Text('复制', style: TextStyle(fontSize: 13)),
              ),
            ],
          ),
          SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsets.fromLTRB(12, 4, 12, 12),
            child: Text.rich(
              TextSpan(children: highlightCode(code, brightness)),
              style: TextStyle(
                color: LiubaiColors.text(brightness),
                fontFamily: 'monospace',
                fontSize: fontSize - 2,
                height: 1.5,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

const Set<String> _keywords = <String>{
  'abstract',
  'async',
  'await',
  'bool',
  'break',
  'case',
  'catch',
  'class',
  'const',
  'continue',
  'def',
  'else',
  'enum',
  'export',
  'extends',
  'false',
  'final',
  'for',
  'fun',
  'function',
  'if',
  'import',
  'in',
  'int',
  'interface',
  'let',
  'new',
  'null',
  'package',
  'private',
  'public',
  'return',
  'static',
  'string',
  'switch',
  'this',
  'throw',
  'true',
  'try',
  'type',
  'val',
  'var',
  'void',
  'while',
};

final RegExp _highlightPattern = RegExp(
  r'(//[^\n]*|#[^\n]*|/\*[\s\S]*?\*/)'
  r'''|('(?:[^'\\]|\\.)*'|"(?:[^"\\]|\\.)*")'''
  r'|(\b\d+(?:\.\d+)?\b)'
  r'|(\b[A-Za-z_][A-Za-z0-9_]*\b)',
);

/// 简化高亮：注释灰、字符串绿、数字橙、关键字蓝紫。
/// 一屏一彩的规矩在代码块里让位于可读性，色值都压低饱和。
List<TextSpan> highlightCode(String code, Brightness brightness) {
  final bool dark = brightness == Brightness.dark;
  const Color commentColor = LiubaiColors.secondaryText;
  final Color stringColor = dark
      ? const Color(0xFF7EE787)
      : const Color(0xFF116329);
  final Color numberColor = dark
      ? const Color(0xFFFFA657)
      : const Color(0xFF953800);
  final Color keywordColor = dark
      ? const Color(0xFFD2A8FF)
      : const Color(0xFF8250DF);
  final RegExp pattern = _highlightPattern;
  final List<TextSpan> spans = <TextSpan>[];
  int last = 0;
  for (final RegExpMatch match in pattern.allMatches(code)) {
    if (match.start > last) {
      spans.add(TextSpan(text: code.substring(last, match.start)));
    }
    Color? color;
    if (match.group(1) != null) {
      color = commentColor;
    } else if (match.group(2) != null) {
      color = stringColor;
    } else if (match.group(3) != null) {
      color = numberColor;
    } else if (_keywords.contains(match.group(4))) {
      color = keywordColor;
    }
    spans.add(
      TextSpan(
        text: match.group(0),
        style: color == null ? null : TextStyle(color: color),
      ),
    );
    last = match.end;
  }
  if (last < code.length) {
    spans.add(TextSpan(text: code.substring(last)));
  }
  return spans;
}

/// 表格：横向滚动，首行加粗，按分隔行对齐。
class _TableBlock extends StatelessWidget {
  const _TableBlock({
    required this.block,
    required this.referenceLinks,
    required this.fontSize,
    required this.onLinkTap,
  });

  final MdBlock block;
  final Map<String, String> referenceLinks;
  final double fontSize;
  final MarkdownLinkTap onLinkTap;

  @override
  Widget build(BuildContext context) {
    final Brightness brightness = CupertinoTheme.brightnessOf(context);
    final int columns = block.tableHeaders.length;
    TextAlign alignOf(int column) {
      if (column >= block.tableAligns.length) {
        return TextAlign.left;
      }
      switch (block.tableAligns[column]) {
        case MdTableAlign.center:
          return TextAlign.center;
        case MdTableAlign.right:
          return TextAlign.right;
        case MdTableAlign.left:
          return TextAlign.left;
      }
    }

    Widget cell(String text, int column, {required bool header}) {
      return Container(
        constraints: const BoxConstraints(minWidth: 72, maxWidth: 260),
        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
        decoration: BoxDecoration(
          border: Border(
            bottom: BorderSide(
              color: LiubaiColors.separator(brightness),
              width: 0.5,
            ),
          ),
        ),
        child: Text(
          plainText(text, referenceLinks),
          textAlign: alignOf(column),
          style: TextStyle(
            color: LiubaiColors.text(brightness),
            fontSize: fontSize - 1,
            fontWeight: header ? FontWeight.bold : FontWeight.normal,
            height: 1.4,
          ),
        ),
      );
    }

    List<Widget> row(List<String> cells, {required bool header}) {
      return <Widget>[
        for (int column = 0; column < columns; column++)
          cell(
            column < cells.length ? cells[column] : '',
            column,
            header: header,
          ),
      ];
    }

    return Container(
      margin: const EdgeInsets.only(bottom: 12),
      decoration: BoxDecoration(
        border: Border.all(
          color: LiubaiColors.separator(brightness),
          width: 0.5,
        ),
        borderRadius: BorderRadius.circular(LiubaiRadius.button),
      ),
      child: SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        child: Table(
          defaultColumnWidth: const IntrinsicColumnWidth(),
          children: <TableRow>[
            TableRow(
              decoration: BoxDecoration(
                color: LiubaiColors.grouped(brightness),
              ),
              children: row(block.tableHeaders, header: true),
            ),
            for (final List<String> cells in block.tableRows)
              TableRow(children: row(cells, header: false)),
          ],
        ),
      ),
    );
  }
}

/// 块级图片：宿主传本地路径走 Image.file，URL 走 Image.network，
/// 解析不了画灰块，点了提示「图片缺失」（开发文档 7.3）。
/// 点击全屏、双指缩放（开发文档 6.3）。
class MarkdownImage extends StatefulWidget {
  const MarkdownImage({
    required this.ref,
    required this.alt,
    this.resolver,
    super.key,
  });

  final String ref;
  final String alt;
  final MarkdownImageResolver? resolver;

  @override
  State<MarkdownImage> createState() => _MarkdownImageState();
}

class _MarkdownImageState extends State<MarkdownImage> {
  // future 缓存住，重建不重新 resolve、不闪占位。
  Future<String?>? _resolved;

  @override
  void initState() {
    super.initState();
    _resolved = widget.resolver?.call(widget.ref);
  }

  @override
  void didUpdateWidget(MarkdownImage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.ref != widget.ref || oldWidget.resolver != widget.resolver) {
      _resolved = widget.resolver?.call(widget.ref);
    }
  }

  String get ref => widget.ref;
  String get alt => widget.alt;

  @override
  Widget build(BuildContext context) {
    if (widget.resolver == null) {
      return _imageFor(context, ref);
    }
    return FutureBuilder<String?>(
      future: _resolved,
      builder: (BuildContext context, AsyncSnapshot<String?> snapshot) {
        if (snapshot.connectionState == ConnectionState.waiting) {
          return _placeholder(context, '图片加载中');
        }
        final String? resolved = snapshot.data;
        if (resolved == null || resolved.isEmpty) {
          return _placeholder(context, '图片缺失');
        }
        return _imageFor(context, resolved);
      },
    );
  }

  Widget _placeholder(BuildContext context, String label) {
    final Brightness brightness = CupertinoTheme.brightnessOf(context);
    return GestureDetector(
      onTap: () => _showMessage(context, label),
      child: Container(
        width: double.infinity,
        height: 120,
        decoration: BoxDecoration(
          color: LiubaiColors.grouped(brightness),
          borderRadius: BorderRadius.circular(LiubaiRadius.button),
        ),
        child: Center(
          child: Text(
            alt.isEmpty ? label : '$label：$alt',
            style: const TextStyle(
              color: LiubaiColors.secondaryText,
              fontSize: 15,
            ),
          ),
        ),
      ),
    );
  }

  Widget _imageFor(BuildContext context, String pathOrUrl) {
    final Widget image;
    if (pathOrUrl.startsWith('http://') || pathOrUrl.startsWith('https://')) {
      image = Image.network(
        pathOrUrl,
        fit: BoxFit.contain,
        errorBuilder: (BuildContext context, Object error, StackTrace? stack) {
          return _placeholder(context, '图片缺失');
        },
      );
    } else {
      final String path = pathOrUrl.startsWith('file://')
          ? Uri.parse(pathOrUrl).toFilePath()
          : pathOrUrl;
      image = Image.file(
        File(path),
        fit: BoxFit.contain,
        errorBuilder: (BuildContext context, Object error, StackTrace? stack) {
          return _placeholder(context, '图片缺失');
        },
      );
    }
    return GestureDetector(
      onTap: () {
        Navigator.of(context).push(
          CupertinoPageRoute<void>(
            builder: (BuildContext context) {
              return _FullScreenImage(pathOrUrl: pathOrUrl, alt: alt);
            },
          ),
        );
      },
      child: ClipRRect(
        borderRadius: BorderRadius.circular(LiubaiRadius.button),
        child: image,
      ),
    );
  }

  void _showMessage(BuildContext context, String message) {
    showCupertinoDialog<void>(
      context: context,
      builder: (BuildContext context) {
        return CupertinoAlertDialog(
          content: Text(message),
          actions: <Widget>[
            CupertinoDialogAction(
              onPressed: () => Navigator.of(context).pop(),
              child: const Text('好'),
            ),
          ],
        );
      },
    );
  }
}

class _FullScreenImage extends StatelessWidget {
  const _FullScreenImage({required this.pathOrUrl, required this.alt});

  final String pathOrUrl;
  final String alt;

  @override
  Widget build(BuildContext context) {
    final Widget image =
        pathOrUrl.startsWith('http://') || pathOrUrl.startsWith('https://')
        ? Image.network(pathOrUrl, fit: BoxFit.contain)
        : Image.file(
            File(
              pathOrUrl.startsWith('file://')
                  ? Uri.parse(pathOrUrl).toFilePath()
                  : pathOrUrl,
            ),
            fit: BoxFit.contain,
          );
    return CupertinoPageScaffold(
      backgroundColor: const Color(0xFF000000),
      child: GestureDetector(
        onVerticalDragEnd: (DragEndDetails details) {
          if ((details.primaryVelocity ?? 0) > 200) {
            Navigator.of(context).pop();
          }
        },
        onTap: () => Navigator.of(context).pop(),
        child: InteractiveViewer(
          minScale: 0.5,
          maxScale: 4,
          child: Center(child: image),
        ),
      ),
    );
  }
}
