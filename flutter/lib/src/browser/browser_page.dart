/// 浏览器整页（开发文档 7.13）。
///
/// 多标签、地址栏、前进后退、刷新、进度条、查找页内文字、书签、
/// 错误页，外加抓取为 Markdown / 保存链接两个入口（回调宿主）。
/// 视觉换留白色值，组件全 Cupertino（开发文档 5.5）。
/// WebView 底下还是系统 WebView，in_app_webview_flutter 只是皮。
library;

import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:in_app_webview_flutter/in_app_webview_flutter.dart';

import '../bridge/bridges.dart';
import '../theme/liubai_theme.dart';
import 'capture_markdown.dart';

/// 一个标签的状态。controller 在 WebView 建好后回填。
class BrowserTabState {
  BrowserTabState({required this.id, required this.url, this.title = ''});

  final int id;
  String url;
  String title;
  InAppWebViewController? controller;

  // 懒创建：测试环境没有 WebView 平台实现，建标签时急切创建会崩。
  FindInteractionController? _findController;
  FindInteractionController get findController =>
      _findController ??= FindInteractionController();
  bool canGoBack = false;
  bool canGoForward = false;
  bool loading = false;
  int progress = 0;
  String? errorMessage;

  String get displayTitle {
    if (title.isNotEmpty) {
      return title;
    }
    final Uri? uri = Uri.tryParse(url);
    if (uri != null && uri.host.isNotEmpty) {
      return uri.host;
    }
    return url.isEmpty ? '新标签' : url;
  }
}

/// WebView 构建器。测试时注入假的，避免平台视图。
typedef BrowserWebViewBuilder =
    Widget Function(BuildContext context, BrowserTabState tab);

class BrowserPage extends StatefulWidget {
  const BrowserPage({
    this.initialUrl = '',
    this.browserBridge,
    this.webViewBuilder,
    this.onCaptureMarkdown,
    this.onSaveLink,
    super.key,
  });

  final String initialUrl;
  final BrowserBridge? browserBridge;
  final BrowserWebViewBuilder? webViewBuilder;

  /// 抓取入口回调（测试与宿主直连时用）；同时也会经桥递给原生。
  final void Function(String title, String url, String markdown)?
  onCaptureMarkdown;
  final void Function(String title, String url)? onSaveLink;

  @override
  State<BrowserPage> createState() => _BrowserPageState();
}

class _BrowserPageState extends State<BrowserPage> {
  late final BrowserBridge _bridge;
  final TextEditingController _addressController = TextEditingController();
  final TextEditingController _findController = TextEditingController();
  final List<BrowserTabState> _tabs = <BrowserTabState>[];
  List<BookmarkData> _bookmarks = <BookmarkData>[];
  int _activeIndex = 0;
  int _nextTabId = 1;
  bool _findVisible = false;
  bool _addressFocused = false;

  BrowserTabState get _activeTab => _tabs[_activeIndex];

  @override
  void initState() {
    super.initState();
    _bridge = widget.browserBridge ?? BrowserBridge();
    _tabs.add(BrowserTabState(id: _nextTabId++, url: widget.initialUrl));
    _addressController.text = widget.initialUrl;
    unawaited(_loadBookmarks());
  }

  @override
  void didUpdateWidget(BrowserPage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.initialUrl.isNotEmpty &&
        widget.initialUrl != oldWidget.initialUrl) {
      unawaited(_openUrl(widget.initialUrl));
    }
  }

  @override
  void dispose() {
    _addressController.dispose();
    _findController.dispose();
    super.dispose();
  }

  Future<void> _loadBookmarks() async {
    final List<BookmarkData> bookmarks = await _bridge.listBookmarks();
    if (mounted) {
      setState(() {
        _bookmarks = bookmarks;
      });
    }
  }

  bool get _isBookmarked {
    return _bookmarks.any(
      (BookmarkData bookmark) => bookmark.url == _activeTab.url,
    );
  }

  Future<void> _openUrl(String url) async {
    final BrowserTabState tab = _activeTab;
    setState(() {
      tab.url = url;
      tab.errorMessage = null;
      _addressController.text = url;
    });
    final InAppWebViewController? controller = tab.controller;
    if (controller != null) {
      await controller.loadUrl(urlRequest: URLRequest(url: WebUri(url)));
    }
  }

  void _submitAddress(String input) {
    final String url = normalizeBrowserInput(input);
    if (url.isEmpty) {
      return;
    }
    FocusScope.of(context).unfocus();
    unawaited(_openUrl(url));
  }

  void _addTab({String url = ''}) {
    setState(() {
      _tabs.add(BrowserTabState(id: _nextTabId++, url: url));
      _activeIndex = _tabs.length - 1;
      _addressController.text = url;
    });
  }

  void _closeTab(int index) {
    if (_tabs.length == 1) {
      setState(() {
        _tabs[0] = BrowserTabState(id: _nextTabId++, url: '');
        _activeIndex = 0;
        _addressController.clear();
      });
      return;
    }
    setState(() {
      _tabs.removeAt(index);
      if (index < _activeIndex) {
        _activeIndex--;
      }
      if (_activeIndex >= _tabs.length) {
        _activeIndex = _tabs.length - 1;
      }
      _addressController.text = _activeTab.url;
    });
  }

  void _switchTab(int index) {
    setState(() {
      _activeIndex = index;
      _addressController.text = _activeTab.url;
    });
  }

  Future<void> _refreshNavigationState(BrowserTabState tab) async {
    final InAppWebViewController? controller = tab.controller;
    if (controller == null) {
      return;
    }
    final bool canGoBack = await controller.canGoBack();
    final bool canGoForward = await controller.canGoForward();
    final WebUri? url = await controller.getUrl();
    final String? title = await controller.getTitle();
    if (!mounted) {
      return;
    }
    setState(() {
      tab.canGoBack = canGoBack;
      tab.canGoForward = canGoForward;
      if (url != null) {
        tab.url = url.toString();
        if (!_addressFocused && tab.id == _activeTab.id) {
          _addressController.text = tab.url;
        }
      }
      if (title != null && title.isNotEmpty) {
        tab.title = title;
      }
    });
  }

  Future<void> _goBack() async {
    final InAppWebViewController? controller = _activeTab.controller;
    if (controller != null && await controller.canGoBack()) {
      await controller.goBack();
    }
  }

  Future<void> _goForward() async {
    final InAppWebViewController? controller = _activeTab.controller;
    if (controller != null && await controller.canGoForward()) {
      await controller.goForward();
    }
  }

  Future<void> _reloadOrStop() async {
    final InAppWebViewController? controller = _activeTab.controller;
    if (controller == null) {
      if (_activeTab.url.isNotEmpty) {
        await _openUrl(_activeTab.url);
      }
      return;
    }
    if (_activeTab.loading) {
      await controller.stopLoading();
    } else {
      await controller.reload();
    }
  }

  Future<void> _findInPage(String query) async {
    final InAppWebViewController? controller = _activeTab.controller;
    if (controller == null) {
      return;
    }
    if (query.isEmpty) {
      await _activeTab.findController.clearMatches();
      return;
    }
    await _activeTab.findController.findAll(find: query);
  }

  Future<void> _findNext(bool forward) async {
    final InAppWebViewController? controller = _activeTab.controller;
    if (controller == null) {
      return;
    }
    await _activeTab.findController.findNext(forward: forward);
  }

  Future<void> _closeFind() async {
    setState(() {
      _findVisible = false;
      _findController.clear();
    });
    final InAppWebViewController? controller = _activeTab.controller;
    if (controller != null) {
      await _activeTab.findController.clearMatches();
    }
  }

  Future<void> _toggleBookmark() async {
    final BrowserTabState tab = _activeTab;
    if (tab.url.isEmpty) {
      return;
    }
    if (_isBookmarked) {
      await _bridge.removeBookmark(tab.url);
      if (!mounted) {
        return;
      }
      setState(() {
        _bookmarks = _bookmarks
            .where((BookmarkData bookmark) => bookmark.url != tab.url)
            .toList();
      });
    } else {
      final BookmarkData bookmark = BookmarkData(
        title: tab.displayTitle,
        url: tab.url,
      );
      await _bridge.addBookmark(title: bookmark.title, url: bookmark.url);
      if (!mounted) {
        return;
      }
      setState(() {
        _bookmarks = <BookmarkData>[bookmark, ..._bookmarks];
      });
    }
  }

  Future<void> _captureMarkdown() async {
    final BrowserTabState tab = _activeTab;
    if (tab.url.isEmpty) {
      return;
    }
    CapturedPage captured = CapturedPage(
      title: tab.title,
      url: tab.url,
      markdown: '',
    );
    final InAppWebViewController? controller = tab.controller;
    if (controller != null) {
      try {
        final Object? raw = await controller.evaluateJavascript(
          source: captureExtractionScript,
        );
        captured = capturedPageFromJson(raw, fallbackUrl: tab.url);
      } on Exception {
        // 脚本抽取失败走 http 退路，不把异常抛给用户。
        captured = CapturedPage(title: tab.title, url: tab.url, markdown: '');
      }
    }
    if (captured.isEmpty) {
      captured = await captureViaHttp(tab.url);
    }
    if (!mounted) {
      return;
    }
    if (captured.isEmpty) {
      _showMessage('抓不到正文，可以只存链接');
      return;
    }
    widget.onCaptureMarkdown?.call(
      captured.title,
      captured.url,
      captured.markdown,
    );
    final bool ok = await _bridge.captureMarkdown(
      title: captured.title,
      url: captured.url,
      markdown: captured.markdown,
    );
    if (mounted) {
      _showMessage(ok ? '已抓取为 Markdown' : '抓取递交失败');
    }
  }

  Future<void> _saveLink() async {
    final BrowserTabState tab = _activeTab;
    if (tab.url.isEmpty) {
      return;
    }
    widget.onSaveLink?.call(tab.displayTitle, tab.url);
    final bool ok = await _bridge.saveLink(
      title: tab.displayTitle,
      url: tab.url,
    );
    if (mounted) {
      _showMessage(ok ? '链接已保存' : '保存失败');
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

  void _showMenu() {
    showCupertinoModalPopup<void>(
      context: context,
      builder: (BuildContext sheetContext) {
        return CupertinoActionSheet(
          actions: <Widget>[
            CupertinoActionSheetAction(
              onPressed: () {
                Navigator.of(sheetContext).pop();
                unawaited(_captureMarkdown());
              },
              child: const Text('抓取为 Markdown'),
            ),
            CupertinoActionSheetAction(
              onPressed: () {
                Navigator.of(sheetContext).pop();
                unawaited(_saveLink());
              },
              child: const Text('保存链接'),
            ),
            CupertinoActionSheetAction(
              onPressed: () {
                Navigator.of(sheetContext).pop();
                setState(() {
                  _findVisible = true;
                });
              },
              child: const Text('查找页内文字'),
            ),
            CupertinoActionSheetAction(
              onPressed: () {
                Navigator.of(sheetContext).pop();
                unawaited(_toggleBookmark());
              },
              child: Text(_isBookmarked ? '取消书签' : '加书签'),
            ),
            CupertinoActionSheetAction(
              onPressed: () {
                Navigator.of(sheetContext).pop();
                _showBookmarks();
              },
              child: const Text('书签'),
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

  void _showTabs() {
    showCupertinoModalPopup<void>(
      context: context,
      builder: (BuildContext sheetContext) {
        final Brightness brightness = CupertinoTheme.brightnessOf(sheetContext);
        return Container(
          height: MediaQuery.sizeOf(sheetContext).height * 0.6,
          decoration: BoxDecoration(
            color: LiubaiColors.page(brightness),
            borderRadius: const BorderRadius.vertical(
              top: Radius.circular(LiubaiRadius.card),
            ),
          ),
          child: Column(
            children: <Widget>[
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 16, 8, 8),
                child: Row(
                  children: <Widget>[
                    const Expanded(
                      child: Text(
                        '标签',
                        style: TextStyle(
                          fontSize: 17,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ),
                    CupertinoButton(
                      padding: EdgeInsets.zero,
                      onPressed: () {
                        Navigator.of(sheetContext).pop();
                        _addTab();
                      },
                      child: const Icon(CupertinoIcons.plus),
                    ),
                  ],
                ),
              ),
              Expanded(
                child: ListView.builder(
                  itemCount: _tabs.length,
                  itemBuilder: (BuildContext context, int index) {
                    final BrowserTabState tab = _tabs[index];
                    return Row(
                      children: <Widget>[
                        Expanded(
                          child: CupertinoButton(
                            alignment: Alignment.centerLeft,
                            onPressed: () {
                              Navigator.of(sheetContext).pop();
                              _switchTab(index);
                            },
                            child: Text(
                              tab.displayTitle,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: TextStyle(
                                color: index == _activeIndex
                                    ? LiubaiColors.link(brightness)
                                    : LiubaiColors.text(brightness),
                                fontSize: 16,
                              ),
                            ),
                          ),
                        ),
                        CupertinoButton(
                          padding: const EdgeInsets.only(right: 16),
                          onPressed: () {
                            Navigator.of(sheetContext).pop();
                            _closeTab(index);
                          },
                          child: const Icon(
                            CupertinoIcons.xmark,
                            size: 18,
                            color: LiubaiColors.secondaryText,
                          ),
                        ),
                      ],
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

  void _showBookmarks() {
    showCupertinoModalPopup<void>(
      context: context,
      builder: (BuildContext sheetContext) {
        final Brightness brightness = CupertinoTheme.brightnessOf(sheetContext);
        return Container(
          height: MediaQuery.sizeOf(sheetContext).height * 0.6,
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
                  '书签',
                  style: TextStyle(fontSize: 17, fontWeight: FontWeight.w600),
                ),
              ),
              Expanded(
                child: _bookmarks.isEmpty
                    ? const Center(
                        child: Text(
                          '还没有书签',
                          style: TextStyle(
                            color: LiubaiColors.secondaryText,
                            fontSize: 15,
                          ),
                        ),
                      )
                    : ListView.builder(
                        itemCount: _bookmarks.length,
                        itemBuilder: (BuildContext context, int index) {
                          final BookmarkData bookmark = _bookmarks[index];
                          return Row(
                            children: <Widget>[
                              Expanded(
                                child: CupertinoButton(
                                  alignment: Alignment.centerLeft,
                                  onPressed: () {
                                    Navigator.of(sheetContext).pop();
                                    unawaited(_openUrl(bookmark.url));
                                  },
                                  child: Column(
                                    crossAxisAlignment:
                                        CrossAxisAlignment.start,
                                    children: <Widget>[
                                      Text(
                                        bookmark.title.isEmpty
                                            ? bookmark.url
                                            : bookmark.title,
                                        maxLines: 1,
                                        overflow: TextOverflow.ellipsis,
                                        style: TextStyle(
                                          color: LiubaiColors.text(brightness),
                                          fontSize: 16,
                                        ),
                                      ),
                                      Text(
                                        bookmark.url,
                                        maxLines: 1,
                                        overflow: TextOverflow.ellipsis,
                                        style: const TextStyle(
                                          color: LiubaiColors.secondaryText,
                                          fontSize: 13,
                                        ),
                                      ),
                                    ],
                                  ),
                                ),
                              ),
                              CupertinoButton(
                                padding: const EdgeInsets.only(right: 16),
                                onPressed: () {
                                  Navigator.of(sheetContext).pop();
                                  unawaited(
                                    _bridge.removeBookmark(bookmark.url),
                                  );
                                  setState(() {
                                    _bookmarks = _bookmarks
                                        .where(
                                          (BookmarkData item) =>
                                              item.url != bookmark.url,
                                        )
                                        .toList();
                                  });
                                },
                                child: const Icon(
                                  CupertinoIcons.trash,
                                  size: 18,
                                  color: LiubaiColors.secondaryText,
                                ),
                              ),
                            ],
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

  void _closePage() {
    if (Navigator.of(context).canPop()) {
      Navigator.of(context).pop();
    } else {
      unawaited(_bridge.closePage());
    }
  }

  /// 返回键语义（开发文档 6.6）：先网页历史后退，退到头才退出浏览器。
  Future<void> _handleBack() async {
    final InAppWebViewController? controller = _activeTab.controller;
    if (controller != null && await controller.canGoBack()) {
      await controller.goBack();
      return;
    }
    if (mounted) {
      _closePage();
    }
  }

  @override
  Widget build(BuildContext context) {
    final Brightness brightness = CupertinoTheme.brightnessOf(context);
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (bool didPop, Object? result) {
        if (!didPop) {
          unawaited(_handleBack());
        }
      },
      child: CupertinoPageScaffold(
        navigationBar: CupertinoNavigationBar(
          leading: CupertinoButton(
            padding: EdgeInsets.zero,
            onPressed: _closePage,
            child: const Icon(CupertinoIcons.back),
          ),
          middle: CupertinoTextField(
            controller: _addressController,
            placeholder: '搜索或输入网址',
            keyboardType: TextInputType.url,
            textInputAction: TextInputAction.go,
            autocorrect: false,
            clearButtonMode: OverlayVisibilityMode.editing,
            prefix: const Padding(
              padding: EdgeInsets.only(left: 8),
              child: Icon(
                CupertinoIcons.lock_fill,
                size: 14,
                color: LiubaiColors.secondaryText,
              ),
            ),
            decoration: BoxDecoration(
              color: LiubaiColors.grouped(brightness),
              borderRadius: BorderRadius.circular(LiubaiRadius.capsule),
            ),
            onTap: () {
              _addressFocused = true;
              _addressController.selection = TextSelection(
                baseOffset: 0,
                extentOffset: _addressController.text.length,
              );
            },
            onSubmitted: (String value) {
              _addressFocused = false;
              _submitAddress(value);
            },
            onEditingComplete: () {
              _addressFocused = false;
            },
          ),
          trailing: CupertinoButton(
            padding: EdgeInsets.zero,
            onPressed: _showMenu,
            child: const Icon(CupertinoIcons.ellipsis),
          ),
        ),
        child: SafeArea(
          child: Column(
            children: <Widget>[
              if (_activeTab.loading && _activeTab.progress < 100)
                SizedBox(
                  height: 2,
                  child: Align(
                    alignment: Alignment.centerLeft,
                    child: FractionallySizedBox(
                      widthFactor: (_activeTab.progress / 100)
                          .clamp(0.02, 1)
                          .toDouble(),
                      child: Container(color: LiubaiColors.accent),
                    ),
                  ),
                ),
              if (_findVisible) _findBar(brightness),
              Expanded(
                child: IndexedStack(
                  index: _activeIndex,
                  children: <Widget>[
                    for (final BrowserTabState tab in _tabs)
                      _tabBody(context, brightness, tab),
                  ],
                ),
              ),
              BrowserToolbar(
                canGoBack: _activeTab.canGoBack,
                canGoForward: _activeTab.canGoForward,
                loading: _activeTab.loading,
                tabCount: _tabs.length,
                bookmarked: _isBookmarked,
                onBack: () => unawaited(_goBack()),
                onForward: () => unawaited(_goForward()),
                onReloadOrStop: () => unawaited(_reloadOrStop()),
                onTabs: _showTabs,
                onBookmarks: _showBookmarks,
                onMenu: _showMenu,
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _findBar(Brightness brightness) {
    return Container(
      padding: const EdgeInsets.fromLTRB(16, 8, 8, 8),
      color: LiubaiColors.page(brightness),
      child: Row(
        children: <Widget>[
          Expanded(
            child: CupertinoSearchTextField(
              controller: _findController,
              placeholder: '查找页内文字',
              autofocus: true,
              onChanged: (String value) => unawaited(_findInPage(value)),
              onSubmitted: (String value) => unawaited(_findNext(true)),
            ),
          ),
          CupertinoButton(
            padding: const EdgeInsets.symmetric(horizontal: 8),
            onPressed: () => unawaited(_findNext(false)),
            child: const Icon(CupertinoIcons.chevron_up),
          ),
          CupertinoButton(
            padding: const EdgeInsets.symmetric(horizontal: 8),
            onPressed: () => unawaited(_findNext(true)),
            child: const Icon(CupertinoIcons.chevron_down),
          ),
          CupertinoButton(
            padding: const EdgeInsets.symmetric(horizontal: 8),
            onPressed: () => unawaited(_closeFind()),
            child: const Text('完成'),
          ),
        ],
      ),
    );
  }

  Widget _tabBody(
    BuildContext context,
    Brightness brightness,
    BrowserTabState tab,
  ) {
    if (tab.url.isEmpty) {
      return _startPage(brightness);
    }
    final BrowserWebViewBuilder? builder = widget.webViewBuilder;
    if (builder != null) {
      return builder(context, tab);
    }
    // 错误页叠加在 WebView 上，不卸载它：controller 不变野指针，
    // 重试时还能对同一个 WebView 重新 loadUrl。
    return Stack(
      children: <Widget>[
        Positioned.fill(child: _webView(tab)),
        if (tab.errorMessage != null)
          Positioned.fill(
            child: ColoredBox(
              color: LiubaiColors.page(brightness),
              child: _errorPage(brightness, tab),
            ),
          ),
      ],
    );
  }

  Widget _webView(BrowserTabState tab) {
    return InAppWebView(
      key: ValueKey<int>(tab.id),
      findInteractionController: tab.findController,
      initialUrlRequest: URLRequest(url: WebUri(tab.url)),
      initialSettings: InAppWebViewSettings(
        javaScriptEnabled: true,
        // 不设 false 会静默吞掉 target=_blank 链接（开发文档 11.7）。
        supportMultipleWindows: false,
        useShouldOverrideUrlLoading: true,
      ),
      onWebViewCreated: (InAppWebViewController controller) {
        tab.controller = controller;
      },
      onLoadStart: (InAppWebViewController controller, WebUri? url) {
        setState(() {
          tab.loading = true;
          tab.errorMessage = null;
          if (url != null) {
            tab.url = url.toString();
          }
        });
      },
      onLoadStop: (InAppWebViewController controller, WebUri? url) {
        setState(() {
          tab.loading = false;
          tab.progress = 100;
        });
        unawaited(_refreshNavigationState(tab));
      },
      onProgressChanged: (InAppWebViewController controller, int progress) {
        setState(() {
          tab.progress = progress;
          tab.loading = progress < 100;
        });
      },
      onTitleChanged: (InAppWebViewController controller, String? title) {
        if (title != null && title.isNotEmpty) {
          setState(() {
            tab.title = title;
          });
        }
      },
      onReceivedError:
          (
            InAppWebViewController controller,
            WebResourceRequest request,
            WebResourceError error,
          ) {
            if (request.isForMainFrame ?? false) {
              setState(() {
                tab.loading = false;
                tab.errorMessage = error.description;
              });
            }
          },
      shouldOverrideUrlLoading:
          (
            InAppWebViewController controller,
            NavigationAction navigationAction,
          ) async {
            final WebUri? uri = navigationAction.request.url;
            if (uri == null) {
              return NavigationActionPolicy.CANCEL;
            }
            final String scheme = uri.scheme.toLowerCase();
            // 只放行 http/https/about（开发文档 7.11 安全边界）。
            if (scheme == 'http' || scheme == 'https' || scheme == 'about') {
              return NavigationActionPolicy.ALLOW;
            }
            if (scheme == 'mailto' || scheme == 'tel') {
              await _bridge.openExternal(uri.toString());
            }
            return NavigationActionPolicy.CANCEL;
          },
    );
  }

  Widget _errorPage(Brightness brightness, BrowserTabState tab) {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(32),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            const Icon(
              CupertinoIcons.exclamationmark_triangle,
              size: 44,
              color: LiubaiColors.secondaryText,
            ),
            const SizedBox(height: 16),
            Text(
              '页面打不开',
              style: TextStyle(
                color: LiubaiColors.text(brightness),
                fontSize: 20,
                fontWeight: FontWeight.w600,
              ),
            ),
            const SizedBox(height: 8),
            Text(
              tab.errorMessage ?? '',
              textAlign: TextAlign.center,
              style: const TextStyle(
                color: LiubaiColors.secondaryText,
                fontSize: 15,
              ),
            ),
            const SizedBox(height: 8),
            Text(
              tab.url,
              textAlign: TextAlign.center,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(
                color: LiubaiColors.secondaryText,
                fontSize: 13,
              ),
            ),
            const SizedBox(height: 20),
            CupertinoButton.filled(
              onPressed: () {
                setState(() {
                  tab.errorMessage = null;
                });
                unawaited(_openUrl(tab.url));
              },
              child: const Text('重试'),
            ),
            CupertinoButton(
              onPressed: () => unawaited(_bridge.openExternal(tab.url)),
              child: const Text('用系统浏览器打开'),
            ),
          ],
        ),
      ),
    );
  }

  Widget _startPage(Brightness brightness) {
    return ListView(
      padding: const EdgeInsets.all(16),
      children: <Widget>[
        const SizedBox(height: 32),
        Text(
          '浏览器',
          style: TextStyle(
            color: LiubaiColors.text(brightness),
            fontSize: 34,
            fontWeight: FontWeight.bold,
          ),
        ),
        const SizedBox(height: 8),
        const Text(
          '在地址栏输入网址或搜索词。',
          style: TextStyle(color: LiubaiColors.secondaryText, fontSize: 15),
        ),
        if (_bookmarks.isNotEmpty) ...<Widget>[
          const SizedBox(height: 32),
          Text(
            '书签',
            style: TextStyle(
              color: LiubaiColors.text(brightness),
              fontSize: 20,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 8),
          for (final BookmarkData bookmark in _bookmarks)
            CupertinoButton(
              alignment: Alignment.centerLeft,
              padding: const EdgeInsets.symmetric(vertical: 10),
              onPressed: () => unawaited(_openUrl(bookmark.url)),
              child: Text(
                bookmark.title.isEmpty ? bookmark.url : bookmark.title,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(
                  color: LiubaiColors.text(brightness),
                  fontSize: 16,
                ),
              ),
            ),
        ],
      ],
    );
  }
}

/// 浏览器底部工具栏。单独抽出来方便 widget 测试。
class BrowserToolbar extends StatelessWidget {
  const BrowserToolbar({
    required this.canGoBack,
    required this.canGoForward,
    required this.loading,
    required this.tabCount,
    required this.bookmarked,
    required this.onBack,
    required this.onForward,
    required this.onReloadOrStop,
    required this.onTabs,
    required this.onBookmarks,
    required this.onMenu,
    super.key,
  });

  final bool canGoBack;
  final bool canGoForward;
  final bool loading;
  final int tabCount;
  final bool bookmarked;
  final VoidCallback onBack;
  final VoidCallback onForward;
  final VoidCallback onReloadOrStop;
  final VoidCallback onTabs;
  final VoidCallback onBookmarks;
  final VoidCallback onMenu;

  @override
  Widget build(BuildContext context) {
    final Brightness brightness = CupertinoTheme.brightnessOf(context);
    final Color enabled = LiubaiColors.link(brightness);
    const Color disabled = LiubaiColors.faintTextLight;
    return Container(
      decoration: BoxDecoration(
        color: LiubaiColors.page(brightness),
        border: Border(
          top: BorderSide(
            color: LiubaiColors.separator(brightness),
            width: 0.5,
          ),
        ),
      ),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceAround,
        children: <Widget>[
          CupertinoButton(
            padding: const EdgeInsets.all(10),
            onPressed: canGoBack ? onBack : null,
            child: Icon(
              CupertinoIcons.chevron_left,
              color: canGoBack ? enabled : disabled,
            ),
          ),
          CupertinoButton(
            padding: const EdgeInsets.all(10),
            onPressed: canGoForward ? onForward : null,
            child: Icon(
              CupertinoIcons.chevron_right,
              color: canGoForward ? enabled : disabled,
            ),
          ),
          CupertinoButton(
            padding: const EdgeInsets.all(10),
            onPressed: onReloadOrStop,
            child: Icon(
              loading ? CupertinoIcons.xmark : CupertinoIcons.refresh,
              color: enabled,
            ),
          ),
          CupertinoButton(
            padding: const EdgeInsets.all(10),
            onPressed: onTabs,
            child: Container(
              width: 24,
              height: 24,
              decoration: BoxDecoration(
                border: Border.all(color: enabled, width: 1.5),
                borderRadius: BorderRadius.circular(6),
              ),
              child: Center(
                child: Text(
                  '$tabCount',
                  style: TextStyle(
                    color: enabled,
                    fontSize: 13,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
            ),
          ),
          CupertinoButton(
            padding: const EdgeInsets.all(10),
            onPressed: onBookmarks,
            child: Icon(
              bookmarked
                  ? CupertinoIcons.bookmark_fill
                  : CupertinoIcons.bookmark,
              color: enabled,
            ),
          ),
          CupertinoButton(
            padding: const EdgeInsets.all(10),
            onPressed: onMenu,
            child: Icon(CupertinoIcons.ellipsis, color: enabled),
          ),
        ],
      ),
    );
  }
}
