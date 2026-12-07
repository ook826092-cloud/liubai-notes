import 'package:flutter/cupertino.dart';
// 只引用 Scaffold 这一个符号，用来断言它不存在，不引入 Material 样式
import 'package:flutter/material.dart' show Scaffold;
import 'package:flutter_test/flutter_test.dart';
import 'package:liubai_flutter/liubai_flutter.dart';

void main() {
  group('路由表', () {
    test('两条路由不重复', () {
      expect(LiubaiRoutes.browser, isNot(LiubaiRoutes.reader));
    });

    test('路由都以斜杠开头', () {
      for (final route in [LiubaiRoutes.browser, LiubaiRoutes.reader]) {
        expect(route.startsWith('/'), isTrue, reason: '$route 必须以斜杠开头');
      }
    });
  });

  group('占位页', () {
    testWidgets('标题显示在导航栏上', (tester) async {
      await tester.pumpWidget(
        const CupertinoApp(home: PlaceholderPage(title: '浏览器')),
      );

      expect(find.text('浏览器'), findsOneWidget);
    });

    testWidgets('页面用 Cupertino 脚手架，不是 Material', (tester) async {
      await tester.pumpWidget(
        const CupertinoApp(home: PlaceholderPage(title: '阅读')),
      );

      expect(find.byType(CupertinoPageScaffold), findsOneWidget);
      expect(find.byType(Scaffold), findsNothing);
    });
  });
}
