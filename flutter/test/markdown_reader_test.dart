import 'package:flutter/cupertino.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:liubai_flutter/liubai_flutter.dart';

const String _sample = '''
# 大标题

这是**粗体**段落，带[链接](https://example.com)。

## 小节

- 第一项
- 第二项

- [x] 已完成
- [ ] 未完成

> 一句引用

```dart
void main() {
  print('hi');
}
```

| 列一 | 列二 |
| --- | ---: |
| 甲 | 乙 |

\$\$E = mc^2\$\$
''';

Widget _wrap(Widget child) {
  return CupertinoApp(
    theme: liubaiCupertinoTheme(Brightness.light),
    home: child,
  );
}

void main() {
  testWidgets('阅读器渲染标题、列表、清单、代码块、表格', (WidgetTester tester) async {
    // 列表懒加载，公式在文末；把视口拉高让全部块都建出来。
    tester.view.physicalSize = const Size(800, 2400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      _wrap(const MarkdownReaderPage(title: '测试文档', markdown: _sample)),
    );
    await tester.pump();

    expect(find.text('大标题'), findsOneWidget);
    expect(find.text('小节'), findsOneWidget);
    expect(find.text('第一项'), findsOneWidget);
    expect(find.text('第二项'), findsOneWidget);
    expect(find.text('已完成'), findsOneWidget);
    expect(find.text('未完成'), findsOneWidget);
    expect(find.text('一句引用'), findsOneWidget);
    // 代码块带语言标签。
    expect(find.text('dart'), findsOneWidget);
    expect(find.textContaining("print('hi')"), findsOneWidget);
    // 表格首行与单元格。
    expect(find.text('列一'), findsOneWidget);
    expect(find.text('甲'), findsOneWidget);
    // 公式原文显示。
    expect(find.textContaining('E = mc^2'), findsOneWidget);
  });

  testWidgets('阅读器链接点击走回调', (WidgetTester tester) async {
    String? tapped;
    await tester.pumpWidget(
      _wrap(
        MarkdownReaderPage(
          title: '链接',
          markdown: '看[例子](https://example.com)这里。',
          onLinkTap: (String url) {
            tapped = url;
          },
        ),
      ),
    );
    await tester.pump();
    // 点在「例子」两个字上（整段文本中心不在链接跨度内）。
    final Offset topLeft = tester.getTopLeft(find.textContaining('例子'));
    await tester.tapAt(topLeft + const Offset(30, 10));
    await tester.pump();
    expect(tapped, 'https://example.com');
  });

  test('解析器：引用式链接全篇回填、块带源偏移', () {
    final MarkdownDocument document = parseMarkdown(
      '看[例子][ex]。\n\n[ex]: https://example.com\n',
    );
    expect(document.blocks.length, 1);
    expect(document.referenceLinks['ex'], 'https://example.com');
    final List<MdInline> inlines = parseInline(
      document.blocks.first.text,
      document.referenceLinks,
    );
    expect(inlines.any((MdInline inline) => inline.linkUrl != null), isTrue);
    expect(document.blocks.first.startOffset, 0);
  });

  test('解析器：HTML 块降级、清单勾选状态', () {
    final MarkdownDocument document = parseMarkdown(
      '<script>alert(1)</script>\n\n- [x] 做完\n- [ ] 没做\n',
    );
    expect(document.blocks.first.type, MdBlockType.html);
    final MdBlock checklist = document.blocks[1];
    expect(checklist.type, MdBlockType.checklist);
    expect(checklist.items[0].checked, isTrue);
    expect(checklist.items[1].checked, isFalse);
  });

  test('地址栏归一化', () {
    expect(normalizeBrowserInput('example.com'), 'https://example.com');
    expect(
      normalizeBrowserInput('https://example.com/x'),
      'https://example.com/x',
    );
    expect(
      normalizeBrowserInput('留白 笔记'),
      startsWith('https://duckduckgo.com/?q='),
    );
  });
}
