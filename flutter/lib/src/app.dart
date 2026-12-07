/// Flutter 整页的根：CupertinoApp + route 分发（开发文档 3.5 / 5.5）。
///
/// 浏览器与阅读共用一个引擎，靠 route 区分。冷启动 route 来自
/// FlutterActivity 的 initialRoute，参数经桥拉取（大 markdown
/// 不走 intent）；引擎活着时新的打开请求经桥推过来切换页面。
library;

import 'dart:async';
import 'dart:ui' as ui;

import 'package:flutter/cupertino.dart';

import 'bridge/bridges.dart';
import 'browser/browser_page.dart';
import 'reader/markdown_reader_page.dart';
import 'theme/liubai_theme.dart';

/// 引擎里可用的路由。原生侧跳转只认这几个常量。
abstract final class LiubaiRoutes {
  static const String browser = '/browser';
  static const String reader = '/reader';
}

sealed class LiubaiPageRequest {
  const LiubaiPageRequest();
}

class BrowserRequest extends LiubaiPageRequest {
  const BrowserRequest(this.url);

  final String url;
}

class ReaderRequest extends LiubaiPageRequest {
  const ReaderRequest(this.noteId);

  final String noteId;
}

class LiubaiApp extends StatefulWidget {
  const LiubaiApp({this.initialRoute, super.key});

  /// 测试时直接给 route；不给则读引擎的 defaultRouteName。
  final String? initialRoute;

  @override
  State<LiubaiApp> createState() => _LiubaiAppState();
}

class _LiubaiAppState extends State<LiubaiApp> {
  final BrowserBridge _browserBridge = BrowserBridge();
  final ReaderBridge _readerBridge = ReaderBridge();
  LiubaiPageRequest _request = const BrowserRequest('');
  LiubaiThemeData? _themeData;

  @override
  void initState() {
    super.initState();
    final String route =
        widget.initialRoute ??
        ui.PlatformDispatcher.instance.defaultRouteName;
    if (route == LiubaiRoutes.reader) {
      _request = const ReaderRequest('');
    }
    LiubaiFlutterApi(
      onNavigateTo: (String url) {
        setState(() {
          _request = BrowserRequest(url);
        });
      },
      onLoadDocument: (String noteId) {
        setState(() {
          _request = ReaderRequest(noteId);
        });
      },
      onThemeChanged: (LiubaiThemeData theme) {
        setState(() {
          _themeData = theme;
        });
      },
    ).register();
    unawaited(_pullPending(route));
    unawaited(_pullTheme());
  }

  /// 冷启动拉取：原生暂存了什么就打开什么，route 只定先后。
  Future<void> _pullPending(String route) async {
    if (route == LiubaiRoutes.reader) {
      final String? noteId = await _readerBridge.getPendingReaderNoteId();
      if (mounted && noteId != null && noteId.isNotEmpty) {
        setState(() {
          _request = ReaderRequest(noteId);
        });
      }
      return;
    }
    final String? url = await _browserBridge.getPendingBrowserUrl();
    if (mounted && url != null && url.isNotEmpty) {
      setState(() {
        _request = BrowserRequest(url);
      });
    }
  }

  Future<void> _pullTheme() async {
    final LiubaiThemeData? theme = await ThemeBridge().getTheme();
    if (mounted && theme != null) {
      setState(() {
        _themeData = theme;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final Brightness brightness = _themeData == null
        ? ui.PlatformDispatcher.instance.platformBrightness
        : (_themeData!.isDark ? Brightness.dark : Brightness.light);
    final int? primary = _themeData?.primaryColor;
    return CupertinoApp(
      title: '留白',
      debugShowCheckedModeBanner: false,
      theme: liubaiCupertinoTheme(
        brightness,
        primaryColor: primary == null ? null : Color(primary),
        fontFamily: _themeData?.fontFamily,
      ),
      home: switch (_request) {
        BrowserRequest(:final String url) => BrowserPage(
          key: ValueKey<String>('browser:$url'),
          initialUrl: url,
          browserBridge: _browserBridge,
        ),
        ReaderRequest(:final String noteId) => MarkdownReaderPage(
          key: ValueKey<String>('reader:$noteId'),
          noteId: noteId,
          readerBridge: _readerBridge,
        ),
      },
    );
  }
}
