/// 留白 Flutter 桥的 Pigeon IDL（开发文档 3.5）。
///
/// 四个接口按域拆：BrowserBridge / ReaderBridge / ImageBridge /
/// ThemeBridge。生成命令（在有 Flutter SDK 的机器或 CI 上跑）：
///
///   dart run pigeon --input pigeons/bridges.dart
///
/// 生成的 Dart 代码落 lib/src/bridge/bridges.g.dart，Kotlin 代码落
/// 原生侧 com.liubai.notes.flutter 包。生成后用生成代码替换
/// lib/src/bridge/bridges.dart 与 Kotlin 的 FlutterBridges.kt 里的
/// 手写 MethodChannel——channel 名与方法名与本 IDL 一一对应，
/// 替换时调用方不用改。
///
/// 在生成之前，手写通道就是正式实现，不是占位：功能现在就要通。
library;

import 'package:pigeon/pigeon.dart';

@ConfigurePigeon(
  PigeonOptions(
    dartOut: 'lib/src/bridge/bridges.g.dart',
    kotlinOut:
        '../app/src/main/java/com/liubai/notes/flutter/Bridges.g.kt',
    kotlinOptions: KotlinOptions(package: 'com.liubai.notes.flutter'),
  ),
)
class BookmarkData {
  BookmarkData({required this.title, required this.url});

  String title;
  String url;
}

class ReaderDocumentData {
  ReaderDocumentData({
    required this.noteId,
    required this.title,
    required this.markdown,
    required this.fontSize,
    required this.progress,
    required this.blockIndex,
  });

  String noteId;
  String title;
  String markdown;
  double fontSize;
  double progress;
  int blockIndex;
}

class ThemeData {
  ThemeData({
    required this.isDark,
    required this.primaryColor,
    required this.backgroundColor,
    required this.textColor,
    this.fontFamily,
  });

  bool isDark;
  int primaryColor;
  int backgroundColor;
  int textColor;
  String? fontFamily;
}

/// Dart 调原生：浏览器整页往外递东西的出口。
@HostApi()
abstract class BrowserBridge {
  /// 冷启动拉取：原生打开浏览器时暂存的目标 URL，没有返回 null。
  String? getPendingBrowserUrl();

  /// 在浏览器里打开一个新地址（阅读页点链接等场景）。
  void openUrl(String url);

  /// 抓取为 Markdown：正文已经转好，原生决定新建笔记还是挂到当前笔记。
  bool captureMarkdown(String title, String url, String markdown);

  /// 只存链接（抓不到正文时的退路，开发文档 7.13）。
  bool saveLink(String title, String url);

  void addBookmark(String title, String url);

  void removeBookmark(String url);

  List<BookmarkData> listBookmarks();

  /// 交给系统浏览器打开（http/https 以外的 scheme、用户主动选择）。
  void openExternal(String url);

  /// 关掉当前 Flutter 整页（finish 宿主 Activity）。
  void closePage();
}

/// 原生调 Dart：引擎已活着时，新的打开请求从这里推。
@FlutterApi()
abstract class BrowserFlutterApi {
  void navigateTo(String url);
}

/// Dart 调原生：阅读整页的数据与进度。
@HostApi()
abstract class ReaderBridge {
  /// 冷启动拉取：原生打开阅读页时暂存的 noteId，没有返回 null。
  /// 大 markdown 不走 intent，Dart 拿 noteId 再调 getDocument 拉。
  String? getPendingReaderNoteId();

  ReaderDocumentData? getDocument(String noteId);

  /// 进度保存：0~1 的滚动比例 + 块索引（开发文档 7.3）。
  void saveProgress(String noteId, double progress, int blockIndex);

  void saveFontSize(String noteId, double fontSize);

  /// 导出当前文档的 Markdown 原文。
  bool exportMarkdown(String noteId, String title, String markdown);

  /// 转成笔记（开发文档 7.3 的只读出口）。
  bool convertToNote(String noteId, String title, String markdown);

  /// 阅读页点外链：原生决定进内置浏览器还是系统浏览器。
  void openLink(String url);

  void closePage();
}

/// 原生调 Dart：引擎已活着时换一篇文档。
@FlutterApi()
abstract class ReaderFlutterApi {
  void loadDocument(String noteId);
}

/// Dart 调原生：图片引用解析（开发文档 3.5）。
///
/// 一律解析成本地文件路径（网络图先由原生下载进缓存），只传路径
/// 字符串，不传字节流。解析不了返回 null，Dart 画灰块。
@HostApi()
abstract class ImageBridge {
  String? resolveImage(String ref, String? noteId);
}

/// Dart 调原生：色值与字体（开发文档 5.5，两边共享 token）。
@HostApi()
abstract class ThemeBridge {
  ThemeData getTheme();
}

/// 原生调 Dart：系统深浅色变了。
@FlutterApi()
abstract class ThemeFlutterApi {
  void themeChanged(ThemeData theme);
}
