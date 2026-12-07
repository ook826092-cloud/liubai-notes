import 'package:flutter/cupertino.dart';

/// 模块还没搬进来时的占位页。
///
/// 整页只用 Cupertino，不碰 Material——规矩在《留白-开发文档》5.5：
/// Flutter 页不许出现 Scaffold、AppBar、FloatingActionButton、SnackBar。
class PlaceholderPage extends StatelessWidget {
  const PlaceholderPage({super.key, required this.title});

  /// 页面标题，显示在导航栏中间。
  final String title;

  @override
  Widget build(BuildContext context) {
    return CupertinoPageScaffold(
      navigationBar: CupertinoNavigationBar(middle: Text(title)),
      child: const Center(
        child: Text('这一页还在搬'),
      ),
    );
  }
}
