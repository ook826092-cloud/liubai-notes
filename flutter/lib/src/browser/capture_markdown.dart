/// 网页抓取为 Markdown（开发文档 7.13）。
///
/// 主路：在 WebView 里注入脚本抽正文块（标题 / 段落 / 列表 /
/// 引用 / 代码 / 图片），Dart 侧拼 Markdown。Readability +
/// turndown 的 assets 还没进工程，先用这套 DOM 抽取，接口不变。
/// 退路：脚本抽不到时用 http 拉原文剥标签；再不行返回空，
/// 页面提示「只存链接」。
library;

import 'dart:convert';

import 'package:http/http.dart' as http;

/// 注入 WebView 的抽取脚本。返回 JSON 字符串：
/// {title, url, blocks: [{type, text, level, href, src}]}
const String captureExtractionScript = r'''
(function() {
  var root = document.querySelector('article')
      || document.querySelector('main')
      || document.body;
  var blocks = [];
  var seen = new Set();
  function push(type, text, extra) {
    text = (text || '').replace(/\s+/g, ' ').trim();
    if (!text && type !== 'image') return;
    var key = type + '|' + text;
    if (seen.has(key)) return;
    seen.add(key);
    var block = {type: type, text: text};
    if (extra) { for (var k in extra) block[k] = extra[k]; }
    blocks.push(block);
  }
  var nodes = root.querySelectorAll(
    'h1,h2,h3,h4,h5,h6,p,li,blockquote,pre,img');
  nodes.forEach(function(node) {
    var tag = node.tagName.toLowerCase();
    if (tag === 'img') {
      var src = node.currentSrc || node.src || '';
      if (src && src.indexOf('data:') !== 0) {
        push('image', node.alt || '', {src: src});
      }
      return;
    }
    if (tag === 'pre') {
      push('code', node.innerText || '');
      return;
    }
    if (tag.charAt(0) === 'h') {
      push('heading', node.innerText, {level: parseInt(tag.charAt(1), 10)});
      return;
    }
    if (tag === 'li') {
      push('item', node.innerText);
      return;
    }
    if (tag === 'blockquote') {
      push('quote', node.innerText);
      return;
    }
    push('paragraph', node.innerText);
  });
  return JSON.stringify({
    title: document.title || '',
    url: location.href,
    blocks: blocks
  });
})()
''';

class CapturedPage {
  const CapturedPage({
    required this.title,
    required this.url,
    required this.markdown,
  });

  final String title;
  final String url;
  final String markdown;

  bool get isEmpty => markdown.trim().isEmpty;
}

/// 把抽取脚本的 JSON 结果拼成 Markdown。抽不到正文返回空串。
CapturedPage capturedPageFromJson(Object? raw, {required String fallbackUrl}) {
  if (raw is! String || raw.isEmpty) {
    return CapturedPage(title: '', url: fallbackUrl, markdown: '');
  }
  Object? decoded;
  try {
    decoded = jsonDecode(raw);
  } on FormatException {
    return CapturedPage(title: '', url: fallbackUrl, markdown: '');
  }
  if (decoded is! Map<String, Object?>) {
    return CapturedPage(title: '', url: fallbackUrl, markdown: '');
  }
  final String title = decoded['title'] as String? ?? '';
  final String url = decoded['url'] as String? ?? fallbackUrl;
  final Object? rawBlocks = decoded['blocks'];
  if (rawBlocks is! List<Object?>) {
    return CapturedPage(title: title, url: url, markdown: '');
  }
  final StringBuffer buffer = StringBuffer();
  if (title.isNotEmpty) {
    buffer.writeln('# $title');
    buffer.writeln();
  }
  for (final Object? item in rawBlocks) {
    if (item is! Map<String, Object?>) {
      continue;
    }
    final String type = item['type'] as String? ?? '';
    final String text = item['text'] as String? ?? '';
    switch (type) {
      case 'heading':
        final int level = (item['level'] as num?)?.toInt() ?? 2;
        buffer.writeln('${'#' * level.clamp(1, 6)} $text');
        buffer.writeln();
      case 'item':
        buffer.writeln('- $text');
      case 'quote':
        buffer.writeln('> $text');
        buffer.writeln();
      case 'code':
        buffer.writeln('```');
        buffer.writeln(text);
        buffer.writeln('```');
        buffer.writeln();
      case 'image':
        final String src = item['src'] as String? ?? '';
        if (src.isNotEmpty) {
          buffer.writeln('![$text]($src)');
          buffer.writeln();
        }
      default:
        if (text.isNotEmpty) {
          buffer.writeln(text);
          buffer.writeln();
        }
    }
  }
  buffer.writeln('来源：$url');
  final String markdown = buffer.toString().trim();
  // 只有标题和来源不算抓到正文。
  final bool onlyTitle = rawBlocks.length < 2;
  return CapturedPage(
    title: title,
    url: url,
    markdown: onlyTitle ? '' : markdown,
  );
}

/// 退路：http 拉原文，剥掉 script/style/标签拼纯文本段落。
/// 登录墙、纯 JS 站这里也救不了，返回空让页面提示只存链接。
Future<CapturedPage> captureViaHttp(String url) async {
  try {
    final http.Response response = await http
        .get(
          Uri.parse(url),
          headers: const <String, String>{
            'User-Agent':
                'Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 '
                '(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36',
          },
        )
        .timeout(const Duration(seconds: 10));
    if (response.statusCode < 200 || response.statusCode >= 300) {
      return CapturedPage(title: '', url: url, markdown: '');
    }
    String html = response.body;
    final RegExpMatch? titleMatch = RegExp(
      r'<title[^>]*>(.*?)</title>',
      caseSensitive: false,
      dotAll: true,
    ).firstMatch(html);
    final String title = _stripTags(titleMatch?.group(1) ?? '').trim();
    html = html
        .replaceAll(
          RegExp(
            r'<(script|style|noscript)[^>]*>.*?</\1>',
            caseSensitive: false,
            dotAll: true,
          ),
          ' ',
        )
        .replaceAll(
          RegExp(r'</(p|div|h[1-6]|li|blockquote)>', caseSensitive: false),
          '\n\n',
        );
    final String text = _stripTags(html)
        .split('\n')
        .map((String line) => line.trim())
        .where((String line) => line.isNotEmpty)
        .join('\n\n');
    if (text.length < 80) {
      return CapturedPage(title: title, url: url, markdown: '');
    }
    final StringBuffer buffer = StringBuffer();
    if (title.isNotEmpty) {
      buffer.writeln('# $title');
      buffer.writeln();
    }
    buffer.writeln(text);
    buffer.writeln();
    buffer.writeln('来源：$url');
    return CapturedPage(
      title: title,
      url: url,
      markdown: buffer.toString().trim(),
    );
  } on Exception {
    return CapturedPage(title: '', url: url, markdown: '');
  }
}

String _stripTags(String html) {
  return html
      .replaceAll(RegExp(r'<[^>]+>'), ' ')
      .replaceAll('&nbsp;', ' ')
      .replaceAll('&amp;', '&')
      .replaceAll('&lt;', '<')
      .replaceAll('&gt;', '>')
      .replaceAll('&quot;', '"')
      .replaceAll('&#39;', "'");
}

/// 地址栏输入归一化：裸域名补 https，带空格或无点走搜索。
String normalizeBrowserInput(String input) {
  final String trimmed = input.trim();
  if (trimmed.isEmpty) {
    return '';
  }
  if (trimmed.startsWith('http://') || trimmed.startsWith('https://')) {
    return trimmed;
  }
  final bool looksLikeHost =
      !trimmed.contains(' ') &&
      (trimmed.contains('.') || trimmed.startsWith('localhost'));
  if (looksLikeHost) {
    return 'https://$trimmed';
  }
  return 'https://duckduckgo.com/?q=${Uri.encodeQueryComponent(trimmed)}';
}
