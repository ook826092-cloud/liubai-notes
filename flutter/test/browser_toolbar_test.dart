import 'package:flutter/cupertino.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:liubai_flutter/liubai_flutter.dart';
import 'package:liubai_flutter/src/browser/browser_page.dart'
    show BrowserTabState;

Widget _wrap(Widget child) {
  return CupertinoApp(
    theme: liubaiCupertinoTheme(Brightness.light),
    home: child,
  );
}

void main() {
  testWidgets('浏览器工具栏存在且按钮可点', (WidgetTester tester) async {
    int backCount = 0;
    int tabsCount = 0;
    await tester.pumpWidget(
      _wrap(
        CupertinoPageScaffold(
          child: BrowserToolbar(
            canGoBack: true,
            canGoForward: false,
            loading: false,
            tabCount: 2,
            bookmarked: true,
            onBack: () {
              backCount++;
            },
            onForward: () {},
            onReloadOrStop: () {},
            onTabs: () {
              tabsCount++;
            },
            onBookmarks: () {},
            onMenu: () {},
          ),
        ),
      ),
    );
    await tester.pump();

    expect(find.byIcon(CupertinoIcons.chevron_left), findsOneWidget);
    expect(find.byIcon(CupertinoIcons.chevron_right), findsOneWidget);
    expect(find.byIcon(CupertinoIcons.refresh), findsOneWidget);
    expect(find.byIcon(CupertinoIcons.bookmark_fill), findsOneWidget);
    expect(find.byIcon(CupertinoIcons.ellipsis), findsOneWidget);
    expect(find.text('2'), findsOneWidget);

    await tester.tap(find.byIcon(CupertinoIcons.chevron_left));
    await tester.tap(find.text('2'));
    expect(backCount, 1);
    expect(tabsCount, 1);
  });

  testWidgets('浏览器整页：地址栏与工具栏都在（假 WebView）', (
    WidgetTester tester,
  ) async {
    await tester.pumpWidget(
      _wrap(
        BrowserPage(
          initialUrl: 'https://example.com',
          webViewBuilder: (BuildContext context, BrowserTabState tab) {
            return Center(child: Text('假网页 ${tab.url}'));
          },
        ),
      ),
    );
    await tester.pump();

    expect(find.byType(CupertinoTextField), findsOneWidget);
    expect(find.textContaining('example.com'), findsWidgets);
    expect(find.byType(BrowserToolbar), findsOneWidget);
    expect(find.textContaining('假网页'), findsOneWidget);
  });
}
