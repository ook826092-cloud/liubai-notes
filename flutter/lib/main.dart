/// add-to-app module 的 Dart 入口。
///
/// 原生首次进 Flutter 页时建引擎并执行这里；冷启动不预初始化
/// （开发文档 3.5 引擎生命周期）。
library;

import 'package:flutter/cupertino.dart';

import 'src/app.dart';

void main() {
  runApp(const LiubaiApp());
}
