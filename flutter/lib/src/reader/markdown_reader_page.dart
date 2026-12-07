/// Markdown 阅读整页（开发文档 6.3 / 7.3）。
///
/// 顶部只有返回和「…」（目录 / 导出 / 转成笔记 / 字号），点空白
/// 收起或展开顶栏，顶部细进度条，进度经桥保存、关掉再开回到原位。
/// 文档内容不走 intent：页面拿 noteId 经 ReaderBridge 拉。
library;

import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart'
    show DefaultMaterialLocalizations, SelectionArea;

import '../bridge/bridges.dart';
import '../theme/liubai_theme.dart';
import 'markdown_parser.dart';
import 'markdown_view.dart';

class MarkdownReaderPage extends StatefulWidget {
  const MarkdownReaderPage({
    this.noteId = '',
    this.title = '',
    this.markdown,
    this.initialFontSize = 17,
    this.initialProgress = 0,
    this.readerBridge,
    this.imageBridge,
    this.onProgress,
    this.onLinkTap,
    super.key,
  });

  final String noteId;
  final String title;

  /// 直接给正文（测试、宿主已在 Dart 侧拿到内容时）。为空则经桥拉。
  final String? markdown;
  final double initialFontSize;
  final double initialProgress;
  final ReaderBridge? readerBridge;
  final ImageBridge? imageBridge;

  /// 进度保存回调（测试与宿主直连时用）；同时也会经桥保存。
  final void Function(double progress, int blockIndex)? onProgress;

  /// 链接点击回调；不给则经桥让原生决定（默认进内置浏览器）。
  final void Function(String url)? onLinkTap;

  @override
  State<MarkdownReaderPage> createState() => _MarkdownReaderPageState();
}

class _MarkdownReaderPageState extends State<MarkdownReaderPage> {
  late final ReaderBridge _readerBridge;
  late final ImageBridge _imageBridge;
  final ScrollController _scrollController = ScrollController();
  final Map<int, GlobalKey> _blockKeys = <int, GlobalKey>{};

  String _title = '';
  String _markdown = '';
  MarkdownDocument? _document;
  double _fontSize = 17;
  double _progress = 0;
  bool _chromeVisible = true;
  bool _loading = true;
  String? _error;
  Timer? _progressTimer;
  bool _restoredProgress = false;
  bool _loaded = false;

  @override
  void initState() {
    super.initState();
    _readerBridge = widget.readerBridge ?? ReaderBridge();
    _imageBridge = widget.imageBridge ?? ImageBridge();
    _title = widget.title;
    _fontSize = widget.initialFontSize;
    _progress = widget.initialProgress;
    _scrollController.addListener(_onScroll);
    unawaited(_load());
  }

  @override
  void didUpdateWidget(MarkdownReaderPage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.noteId != widget.noteId ||
        oldWidget.markdown != widget.markdown) {
      _saveProgressNow();
      _loaded = false;
      _restoredProgress = false;
      _blockKeys.clear();
      unawaited(_load());
    }
  }

  @override
  void dispose() {
    _progressTimer?.cancel();
    _saveProgressNow();
    _scrollController.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    if (widget.markdown != null) {
      setState(() {
        _markdown = widget.markdown!;
        _document = parseMarkdown(_markdown);
        _loading = false;
        _loaded = true;
        _error = null;
      });
      _restoreProgressSoon();
      return;
    }
    setState(() {
      _loading = true;
      _error = null;
    });
    final ReaderDocumentData? document = await _readerBridge.getDocument(
      widget.noteId,
    );
    if (!mounted) {
      return;
    }
    if (document == null) {
      setState(() {
        _loading = false;
        _error = '文档打不开';
      });
      return;
    }
    setState(() {
      _title = document.title.isEmpty ? widget.title : document.title;
      _markdown = document.markdown;
      _document = parseMarkdown(_markdown);
      _fontSize = document.fontSize;
      _progress = document.progress;
      _loading = false;
      _loaded = true;
    });
    _restoreProgressSoon();
  }

  void _restoreProgressSoon() {
    if (_restoredProgress || _progress <= 0) {
      return;
    }
    _restoredProgress = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!_scrollController.hasClients) {
        return;
      }
      final double max = _scrollController.position.maxScrollExtent;
      if (max > 0) {
        _scrollController.jumpTo((max * _progress).clamp(0, max));
      }
    });
  }

  void _onScroll() {
    if (!_scrollController.hasClients) {
      return;
    }
    final double max = _scrollController.position.maxScrollExtent;
    final double progress = max <= 0
        ? 0
        : (_scrollController.offset / max).clamp(0, 1).toDouble();
    if ((progress - _progress).abs() > 0.001) {
      setState(() {
        _progress = progress;
      });
    }
    _progressTimer?.cancel();
    _progressTimer = Timer(const Duration(milliseconds: 600), () {
      _saveProgressNow();
    });
  }

  int get _currentBlockIndex {
    final MarkdownDocument? document = _document;
    if (document == null || document.blocks.isEmpty) {
      return 0;
    }
    return (_progress * (document.blocks.length - 1)).round();
  }

  void _saveProgressNow() {
    // 没加载成功（还在拉 / 拉失败）不保存，免得 0 覆盖已存进度。
    if (!_loaded) {
      return;
    }
    widget.onProgress?.call(_progress, _currentBlockIndex);
    if (widget.noteId.isNotEmpty) {
      unawaited(
        _readerBridge.saveProgress(
          noteId: widget.noteId,
          progress: _progress,
          blockIndex: _currentBlockIndex,
        ),
      );
    }
  }

  void _handleLink(String url) {
    if (widget.onLinkTap != null) {
      widget.onLinkTap!(url);
      return;
    }
    if (url.startsWith('#')) {
      _jumpToAnchor(url.substring(1));
      return;
    }
    // 外链默认进内置浏览器（开发文档 7.11），由原生接力打开。
    unawaited(_readerBridge.openLink(url));
  }

  void _jumpToAnchor(String anchor) {
    final MarkdownDocument? document = _document;
    if (document == null) {
      return;
    }
    final String target = Uri.decodeComponent(anchor).toLowerCase();
    for (final ({int blockIndex, int level, String title}) entry
        in document.toc) {
      final String slug = entry.title.toLowerCase().replaceAll(
        RegExp(r'\s+'),
        '-',
      );
      if (slug == target || entry.title.toLowerCase() == target) {
        _jumpToBlock(entry.blockIndex);
        return;
      }
    }
  }

  void _jumpToBlock(int blockIndex) {
    final GlobalKey? key = _blockKeys[blockIndex];
    final BuildContext? targetContext = key?.currentContext;
    if (targetContext != null) {
      unawaited(
        Scrollable.ensureVisible(
          targetContext,
          duration: const Duration(milliseconds: 240),
          curve: Curves.easeOut,
        ),
      );
      return;
    }
    // 块还没建出来（长文档懒加载），先按比例滚过去再对齐。
    final MarkdownDocument? document = _document;
    if (document == null || !_scrollController.hasClients) {
      return;
    }
    final double fraction = document.blocks.length <= 1
        ? 0
        : blockIndex / (document.blocks.length - 1);
    unawaited(
      _scrollController.animateTo(
        _scrollController.position.maxScrollExtent * fraction,
        duration: const Duration(milliseconds: 240),
        curve: Curves.easeOut,
      ),
    );
  }

  Future<String?> _resolveImage(String ref) {
    if (ref.startsWith('http://') ||
        ref.startsWith('https://') ||
        ref.startsWith('/')) {
      return Future<String?>.value(ref);
    }
    return _imageBridge.resolveImage(ref, noteId: widget.noteId);
  }

  void _changeFontSize(double delta) {
    setState(() {
      _fontSize = (_fontSize + delta).clamp(13, 24).toDouble();
    });
    if (widget.noteId.isNotEmpty) {
      unawaited(
        _readerBridge.saveFontSize(noteId: widget.noteId, fontSize: _fontSize),
      );
    }
  }

  void _showMenu() {
    showCupertinoModalPopup<void>(
      context: context,
      builder: (BuildContext sheetContext) {
        return CupertinoActionSheet(
          actions: <Widget>[
            CupertinoActionSheetAction(
              onPressed: () {
                Navigator.of(sheetContext).pop();
                _showToc();
              },
              child: const Text('目录'),
            ),
            CupertinoActionSheetAction(
              onPressed: () {
                Navigator.of(sheetContext).pop();
                _changeFontSize(1);
              },
              child: const Text('字号增大'),
            ),
            CupertinoActionSheetAction(
              onPressed: () {
                Navigator.of(sheetContext).pop();
                _changeFontSize(-1);
              },
              child: const Text('字号减小'),
            ),
            CupertinoActionSheetAction(
              onPressed: () {
                Navigator.of(sheetContext).pop();
                unawaited(_export());
              },
              child: const Text('导出 Markdown'),
            ),
            CupertinoActionSheetAction(
              onPressed: () {
                Navigator.of(sheetContext).pop();
                unawaited(_convertToNote());
              },
              child: const Text('转成笔记'),
            ),
          ],
          cancelButton: CupertinoActionSheetAction(
            onPressed: () => Navigator.of(sheetContext).pop(),
            child: const Text('取消'),
          ),
        );
      },
    );
  }

  Future<void> _export() async {
    final bool ok = await _readerBridge.exportMarkdown(
      noteId: widget.noteId,
      title: _title,
      markdown: _markdown,
    );
    if (mounted) {
      _showMessage(ok ? '已导出' : '导出失败');
    }
  }

  Future<void> _convertToNote() async {
    final bool ok = await _readerBridge.convertToNote(
      noteId: widget.noteId,
      title: _title,
      markdown: _markdown,
    );
    if (mounted) {
      _showMessage(ok ? '已转成笔记' : '转换失败');
    }
  }

  void _showMessage(String message) {
    showCupertinoDialog<void>(
      context: context,
      builder: (BuildContext dialogContext) {
        return CupertinoAlertDialog(
          content: Text(message),
          actions: <Widget>[
            CupertinoDialogAction(
              onPressed: () => Navigator.of(dialogContext).pop(),
              child: const Text('好'),
            ),
          ],
        );
      },
    );
  }

  /// 目录抽屉：右侧滑出的标题列表，点标题跳到对应块。
  void _showToc() {
    final MarkdownDocument? document = _document;
    if (document == null || document.toc.isEmpty) {
      _showMessage('这篇没有标题');
      return;
    }
    showCupertinoModalPopup<void>(
      context: context,
      builder: (BuildContext sheetContext) {
        final Brightness brightness = CupertinoTheme.brightnessOf(sheetContext);
        return Container(
          height: MediaQuery.sizeOf(sheetContext).height * 0.7,
          decoration: BoxDecoration(
            color: LiubaiColors.page(brightness),
            borderRadius: const BorderRadius.vertical(
              top: Radius.circular(LiubaiRadius.card),
            ),
          ),
          child: Column(
            children: <Widget>[
              const Padding(
                padding: EdgeInsets.all(16),
                child: Text(
                  '目录',
                  style: TextStyle(fontSize: 17, fontWeight: FontWeight.w600),
                ),
              ),
              Expanded(
                child: ListView.builder(
                  itemCount: document.toc.length,
                  itemBuilder: (BuildContext context, int index) {
                    final ({int blockIndex, int level, String title}) entry =
                        document.toc[index];
                    return CupertinoButton(
                      padding: EdgeInsets.only(
                        left: 16 + (entry.level - 1) * 16.0,
                        right: 16,
                        top: 10,
                        bottom: 10,
                      ),
                      alignment: Alignment.centerLeft,
                      onPressed: () {
                        Navigator.of(sheetContext).pop();
                        _jumpToBlock(entry.blockIndex);
                      },
                      child: Text(
                        entry.title,
                        style: TextStyle(
                          color: LiubaiColors.text(brightness),
                          fontSize: 16,
                        ),
                      ),
                    );
                  },
                ),
              ),
            ],
          ),
        );
      },
    );
  }

  void _close() {
    _saveProgressNow();
    if (Navigator.of(context).canPop()) {
      Navigator.of(context).pop();
    } else {
      unawaited(_readerBridge.closePage());
    }
  }

  @override
  Widget build(BuildContext context) {
    final Brightness brightness = CupertinoTheme.brightnessOf(context);
    final MarkdownDocument? document = _document;
    return CupertinoPageScaffold(
      navigationBar: _chromeVisible
          ? CupertinoNavigationBar(
              leading: CupertinoButton(
                padding: EdgeInsets.zero,
                onPressed: _close,
                child: const Icon(CupertinoIcons.back),
              ),
              middle: Text(
                _title.isEmpty ? '阅读' : _title,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
              ),
              trailing: CupertinoButton(
                padding: EdgeInsets.zero,
                onPressed: _showMenu,
                child: const Icon(CupertinoIcons.ellipsis),
              ),
            )
          : null,
      child: SafeArea(
        child: Column(
          children: <Widget>[
            // 顶部细进度条（开发文档 6.3）。
            SizedBox(
              height: 2,
              child: Align(
                alignment: Alignment.centerLeft,
                child: FractionallySizedBox(
                  widthFactor: _progress.clamp(0, 1).toDouble(),
                  child: Container(color: LiubaiColors.accent),
                ),
              ),
            ),
            Expanded(child: _body(brightness, document)),
          ],
        ),
      ),
    );
  }

  Widget _body(Brightness brightness, MarkdownDocument? document) {
    if (_loading) {
      return const Center(child: CupertinoActivityIndicator());
    }
    if (_error != null || document == null) {
      return Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            const Icon(
              CupertinoIcons.exclamationmark_triangle,
              size: 40,
              color: LiubaiColors.secondaryText,
            ),
            const SizedBox(height: 12),
            Text(
              _error ?? '文档打不开',
              style: TextStyle(
                color: LiubaiColors.text(brightness),
                fontSize: 17,
              ),
            ),
            CupertinoButton(
              onPressed: () => unawaited(_load()),
              child: const Text('重试'),
            ),
          ],
        ),
      );
    }
    return GestureDetector(
      behavior: HitTestBehavior.translucent,
      onTap: () {
        setState(() {
          _chromeVisible = !_chromeVisible;
        });
      },
      // CupertinoApp 不带 MaterialLocalizations，SelectionArea 会崩，
      // 在这里就地补上默认委托。
      child: Localizations(
        locale: Localizations.localeOf(context),
        delegates: const <LocalizationsDelegate<Object?>>[
          DefaultMaterialLocalizations.delegate,
          DefaultCupertinoLocalizations.delegate,
          DefaultWidgetsLocalizations.delegate,
        ],
        child: SelectionArea(
          child: ListView.builder(
            controller: _scrollController,
            padding: const EdgeInsets.fromLTRB(20, 16, 20, 48),
            itemCount: document.blocks.length,
            itemBuilder: (BuildContext context, int index) {
              final GlobalKey key = _blockKeys.putIfAbsent(
                index,
                () => GlobalKey(),
              );
              return KeyedSubtree(
                key: key,
                child: MarkdownBlockView(
                  block: document.blocks[index],
                  referenceLinks: document.referenceLinks,
                  fontSize: _fontSize,
                  onLinkTap: _handleLink,
                  imageResolver: _resolveImage,
                ),
              );
            },
          ),
        ),
      ),
    );
  }
}
