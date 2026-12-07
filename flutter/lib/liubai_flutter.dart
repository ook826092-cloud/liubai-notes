/// 留白的整页模块入口。
///
/// 按《留白-开发文档》3.5，这里将来只装两块：
/// 浏览器、Markdown 阅读。两块共用一个 FlutterEngine，用 route 区分。
///
/// 现在只有骨架，代码还没搬进来。
library;

export 'src/placeholder_page.dart';

/// 引擎里可用的路由。
///
/// 加新页面时先在这里登记，原生侧跳转只认这几个常量。
abstract final class LiubaiRoutes {
  /// 浏览器整页。
  static const String browser = '/browser';

  /// Markdown 阅读整页。
  static const String reader = '/reader';
}
