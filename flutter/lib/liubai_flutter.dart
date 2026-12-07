/// 留白的整页模块入口。
///
/// 按《留白-开发文档》3.5，这里只装两块：浏览器、Markdown 阅读。
/// 两块共用一个 FlutterEngine，用 route 区分（见 LiubaiRoutes）。
library;

export 'src/app.dart' show LiubaiApp, LiubaiRoutes;
export 'src/bridge/bridges.dart';
export 'src/browser/browser_page.dart' show BrowserPage, BrowserToolbar;
export 'src/browser/capture_markdown.dart'
    show normalizeBrowserInput, CapturedPage;
export 'src/reader/markdown_parser.dart';
export 'src/reader/markdown_reader_page.dart' show MarkdownReaderPage;
export 'src/reader/markdown_view.dart' show MarkdownBlockView;
export 'src/theme/liubai_theme.dart';
