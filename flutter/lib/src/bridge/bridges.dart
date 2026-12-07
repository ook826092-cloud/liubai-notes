/// 四个桥的 Dart 侧实现（开发文档 3.5）。
///
/// IDL 在 pigeons/bridges.dart。Pigeon 生成代码需要在有 Flutter SDK
/// 的 CI / 本地跑 `dart run pigeon --input pigeons/bridges.dart`
/// 后替换本文件的手写通道；在那之前这里就是正式实现——channel 名
/// 与方法名与 IDL 一一对应，功能现在就通，不是 TODO 占位。
///
/// 约定：所有调用失败（原生没接、通道不存在）都吞掉返回默认值，
/// 整页不能因为桥断了就崩。抓取/导出这类要给用户反馈的返回 bool。
library;

import 'dart:async';

import 'package:flutter/services.dart';

/// channel 名。Kotlin 侧 FlutterBridges.kt 必须逐字一致。
abstract final class LiubaiChannels {
  static const String browser = 'com.liubai.notes.flutter/browser';
  static const String reader = 'com.liubai.notes.flutter/reader';
  static const String image = 'com.liubai.notes.flutter/image';
  static const String theme = 'com.liubai.notes.flutter/theme';
}

class BookmarkData {
  const BookmarkData({required this.title, required this.url});

  factory BookmarkData.fromMap(Map<Object?, Object?> map) {
    return BookmarkData(
      title: map['title'] as String? ?? '',
      url: map['url'] as String? ?? '',
    );
  }

  final String title;
  final String url;

  Map<String, Object?> toMap() {
    return <String, Object?>{'title': title, 'url': url};
  }
}

class ReaderDocumentData {
  const ReaderDocumentData({
    required this.noteId,
    required this.title,
    required this.markdown,
    this.fontSize = 17,
    this.progress = 0,
    this.blockIndex = 0,
  });

  factory ReaderDocumentData.fromMap(Map<Object?, Object?> map) {
    return ReaderDocumentData(
      noteId: map['noteId'] as String? ?? '',
      title: map['title'] as String? ?? '',
      markdown: map['markdown'] as String? ?? '',
      fontSize: (map['fontSize'] as num?)?.toDouble() ?? 17,
      progress: (map['progress'] as num?)?.toDouble() ?? 0,
      blockIndex: (map['blockIndex'] as num?)?.toInt() ?? 0,
    );
  }

  final String noteId;
  final String title;
  final String markdown;
  final double fontSize;
  final double progress;
  final int blockIndex;
}

class LiubaiThemeData {
  const LiubaiThemeData({
    required this.isDark,
    this.primaryColor,
    this.backgroundColor,
    this.textColor,
    this.fontFamily,
  });

  factory LiubaiThemeData.fromMap(Map<Object?, Object?> map) {
    return LiubaiThemeData(
      isDark: map['isDark'] as bool? ?? false,
      primaryColor: (map['primaryColor'] as num?)?.toInt(),
      backgroundColor: (map['backgroundColor'] as num?)?.toInt(),
      textColor: (map['textColor'] as num?)?.toInt(),
      fontFamily: map['fontFamily'] as String?,
    );
  }

  final bool isDark;
  final int? primaryColor;
  final int? backgroundColor;
  final int? textColor;
  final String? fontFamily;
}

/// 通道调用的统一兜底：桥断了返回 null，不抛给页面。
Future<T?> _invoke<T>(
  MethodChannel channel,
  String method, [
  Map<String, Object?>? arguments,
]) async {
  try {
    return await channel.invokeMethod<T>(method, arguments);
  } on PlatformException {
    return null;
  } on MissingPluginException {
    return null;
  }
}

/// BrowserBridge：Dart 调原生。
class BrowserBridge {
  BrowserBridge([MethodChannel? channel])
    : _channel = channel ?? const MethodChannel(LiubaiChannels.browser);

  final MethodChannel _channel;

  Future<String?> getPendingBrowserUrl() {
    return _invoke<String>(_channel, 'getPendingBrowserUrl');
  }

  Future<void> openUrl(String url) async {
    await _invoke<Object?>(_channel, 'openUrl', <String, Object?>{
      'url': url,
    });
  }

  Future<bool> captureMarkdown({
    required String title,
    required String url,
    required String markdown,
  }) async {
    final bool? ok = await _invoke<bool>(
      _channel,
      'captureMarkdown',
      <String, Object?>{'title': title, 'url': url, 'markdown': markdown},
    );
    return ok ?? false;
  }

  Future<bool> saveLink({
    required String title,
    required String url,
  }) async {
    final bool? ok = await _invoke<bool>(
      _channel,
      'saveLink',
      <String, Object?>{'title': title, 'url': url},
    );
    return ok ?? false;
  }

  Future<void> addBookmark({
    required String title,
    required String url,
  }) async {
    await _invoke<Object?>(_channel, 'addBookmark', <String, Object?>{
      'title': title,
      'url': url,
    });
  }

  Future<void> removeBookmark(String url) async {
    await _invoke<Object?>(_channel, 'removeBookmark', <String, Object?>{
      'url': url,
    });
  }

  Future<List<BookmarkData>> listBookmarks() async {
    final List<Object?>? raw = await _invoke<List<Object?>>(
      _channel,
      'listBookmarks',
    );
    if (raw == null) {
      return const <BookmarkData>[];
    }
    final List<BookmarkData> result = <BookmarkData>[];
    for (final Object? item in raw) {
      if (item is Map<Object?, Object?>) {
        result.add(BookmarkData.fromMap(item));
      }
    }
    return result;
  }

  Future<void> openExternal(String url) async {
    await _invoke<Object?>(_channel, 'openExternal', <String, Object?>{
      'url': url,
    });
  }

  Future<void> closePage() async {
    await _invoke<Object?>(_channel, 'closePage');
  }
}

/// ReaderBridge：Dart 调原生。
class ReaderBridge {
  ReaderBridge([MethodChannel? channel])
    : _channel = channel ?? const MethodChannel(LiubaiChannels.reader);

  final MethodChannel _channel;

  Future<String?> getPendingReaderNoteId() {
    return _invoke<String>(_channel, 'getPendingReaderNoteId');
  }

  Future<ReaderDocumentData?> getDocument(String noteId) async {
    final Map<Object?, Object?>? raw =
        await _invoke<Map<Object?, Object?>>(
          _channel,
          'getDocument',
          <String, Object?>{'noteId': noteId},
        );
    if (raw == null) {
      return null;
    }
    return ReaderDocumentData.fromMap(raw);
  }

  Future<void> saveProgress({
    required String noteId,
    required double progress,
    required int blockIndex,
  }) async {
    await _invoke<Object?>(_channel, 'saveProgress', <String, Object?>{
      'noteId': noteId,
      'progress': progress,
      'blockIndex': blockIndex,
    });
  }

  Future<void> saveFontSize({
    required String noteId,
    required double fontSize,
  }) async {
    await _invoke<Object?>(_channel, 'saveFontSize', <String, Object?>{
      'noteId': noteId,
      'fontSize': fontSize,
    });
  }

  Future<bool> exportMarkdown({
    required String noteId,
    required String title,
    required String markdown,
  }) async {
    final bool? ok = await _invoke<bool>(
      _channel,
      'exportMarkdown',
      <String, Object?>{
        'noteId': noteId,
        'title': title,
        'markdown': markdown,
      },
    );
    return ok ?? false;
  }

  Future<bool> convertToNote({
    required String noteId,
    required String title,
    required String markdown,
  }) async {
    final bool? ok = await _invoke<bool>(
      _channel,
      'convertToNote',
      <String, Object?>{
        'noteId': noteId,
        'title': title,
        'markdown': markdown,
      },
    );
    return ok ?? false;
  }

  Future<void> openLink(String url) async {
    await _invoke<Object?>(_channel, 'openLink', <String, Object?>{
      'url': url,
    });
  }

  Future<void> closePage() async {
    await _invoke<Object?>(_channel, 'closePage');
  }
}

/// ImageBridge：引用解析成本地路径（开发文档 3.5，只传路径字符串）。
class ImageBridge {
  ImageBridge([MethodChannel? channel])
    : _channel = channel ?? const MethodChannel(LiubaiChannels.image);

  final MethodChannel _channel;

  Future<String?> resolveImage(String ref, {String? noteId}) {
    return _invoke<String>(_channel, 'resolveImage', <String, Object?>{
      'ref': ref,
      'noteId': noteId,
    });
  }
}

/// ThemeBridge：色值与字体。
class ThemeBridge {
  ThemeBridge([MethodChannel? channel])
    : _channel = channel ?? const MethodChannel(LiubaiChannels.theme);

  final MethodChannel _channel;

  Future<LiubaiThemeData?> getTheme() async {
    final Map<Object?, Object?>? raw =
        await _invoke<Map<Object?, Object?>>(_channel, 'getTheme');
    if (raw == null) {
      return null;
    }
    return LiubaiThemeData.fromMap(raw);
  }
}

/// 原生调 Dart 的入口集合。App 启动时注册一次，引擎活着期间
/// 新的打开请求（navigateTo / loadDocument / themeChanged）从这里进。
class LiubaiFlutterApi {
  LiubaiFlutterApi({
    required this.onNavigateTo,
    required this.onLoadDocument,
    required this.onThemeChanged,
  });

  final void Function(String url) onNavigateTo;
  final void Function(String noteId) onLoadDocument;
  final void Function(LiubaiThemeData theme) onThemeChanged;

  void register() {
    const MethodChannel browser = MethodChannel(LiubaiChannels.browser);
    browser.setMethodCallHandler((MethodCall call) async {
      if (call.method == 'navigateTo') {
        final Map<Object?, Object?> args = _args(call);
        final String? url = args['url'] as String?;
        if (url != null && url.isNotEmpty) {
          onNavigateTo(url);
        }
      }
      return null;
    });
    const MethodChannel reader = MethodChannel(LiubaiChannels.reader);
    reader.setMethodCallHandler((MethodCall call) async {
      if (call.method == 'loadDocument') {
        final Map<Object?, Object?> args = _args(call);
        final String? noteId = args['noteId'] as String?;
        if (noteId != null && noteId.isNotEmpty) {
          onLoadDocument(noteId);
        }
      }
      return null;
    });
    const MethodChannel theme = MethodChannel(LiubaiChannels.theme);
    theme.setMethodCallHandler((MethodCall call) async {
      if (call.method == 'themeChanged') {
        onThemeChanged(LiubaiThemeData.fromMap(_args(call)));
      }
      return null;
    });
  }

  Map<Object?, Object?> _args(MethodCall call) {
    final Object? raw = call.arguments;
    if (raw is Map<Object?, Object?>) {
      return raw;
    }
    return const <Object?, Object?>{};
  }
}
