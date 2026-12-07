/// 网页抓取为 Markdown（开发文档 7.13）。
///
/// 主路：在 WebView 里注入脚本抽正文块（标题 / 段落 / 列表 /
/// 引用 / 代码 / 图片），Dart 侧拼 Markdown。Readability +
/// turndown 的 assets 还没进工程，先用这套 DOM 抽取，接口不变。
/// 退路：脚本抽不到时用 http 拉原文剥标签；再不行返回空，
/// 页面提示「只存链接」。
library;

import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:http/http.dart' as http;
import 'package:http/io_client.dart';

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
///
/// 安全边界与原生 WebImport 对齐：只放行 http/https，逐跳（含
/// 重定向）解析域名并拒绝内网/保留地址，连接钉在已校验的 IP 上
/// 防 DNS rebinding，响应流式读取、超过 5MB 立即放弃。
const int _maxCaptureBytes = 5 * 1024 * 1024;
const int _maxRedirects = 5;

Future<CapturedPage> captureViaHttp(String url) async {
  final Uri? parsed = Uri.tryParse(url);
  if (parsed == null) {
    return CapturedPage(title: '', url: url, markdown: '');
  }
  Uri uri = parsed;
  for (int hop = 0; hop <= _maxRedirects; hop++) {
    final List<InternetAddress>? addresses = await _publicAddresses(uri);
    if (addresses == null) {
      return CapturedPage(title: '', url: url, markdown: '');
    }
    final http.Client client = _pinnedClient(uri, addresses.first);
    try {
      final http.Request request = http.Request('GET', uri)
        ..followRedirects = false
        ..headers['User-Agent'] =
            'Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 '
            '(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36';
      final http.StreamedResponse response = await client
          .send(request)
          .timeout(const Duration(seconds: 10));
      if (response.statusCode >= 300 && response.statusCode < 400) {
        final String? location = response.headers['location'];
        await response.stream.drain<void>().timeout(const Duration(seconds: 5));
        if (location == null || hop == _maxRedirects) {
          return CapturedPage(title: '', url: url, markdown: '');
        }
        uri = uri.resolve(location);
        continue;
      }
      if (response.statusCode < 200 || response.statusCode >= 300) {
        return CapturedPage(title: '', url: url, markdown: '');
      }
      if ((response.contentLength ?? 0) > _maxCaptureBytes) {
        return CapturedPage(title: '', url: url, markdown: '');
      }
      final List<int> bytes = <int>[];
      await for (final List<int> chunk in response.stream.timeout(
        const Duration(seconds: 10),
      )) {
        bytes.addAll(chunk);
        if (bytes.length > _maxCaptureBytes) {
          return CapturedPage(title: '', url: url, markdown: '');
        }
      }
      final String html = utf8.decode(bytes, allowMalformed: true);
      return _capturedFromHtml(html, url);
    } on Exception {
      return CapturedPage(title: '', url: url, markdown: '');
    } finally {
      client.close();
    }
  }
  return CapturedPage(title: '', url: url, markdown: '');
}

/// 解析并校验目标地址：任一解析结果是内网/保留地址就整跳拒绝。
Future<List<InternetAddress>?> _publicAddresses(Uri uri) async {
  if ((uri.scheme != 'http' && uri.scheme != 'https') ||
      uri.host.isEmpty ||
      uri.userInfo.isNotEmpty) {
    return null;
  }
  final String host = uri.host.toLowerCase();
  if (host == 'localhost' || host.endsWith('.local')) {
    return null;
  }
  final InternetAddress? literal = InternetAddress.tryParse(uri.host);
  final List<InternetAddress> addresses;
  try {
    addresses = literal != null
        ? <InternetAddress>[literal]
        : await InternetAddress.lookup(
            uri.host,
          ).timeout(const Duration(seconds: 5));
  } on Exception {
    return null;
  }
  if (addresses.isEmpty ||
      addresses.any((InternetAddress a) => !isPublicAddress(a))) {
    return null;
  }
  return addresses;
}

/// 是否公网地址。内网、回环、链路本地、CGNAT、多播、保留与
/// 文档段一律不算；IPv4-mapped / NAT64 嵌入的 IPv4 按内层判。
bool isPublicAddress(InternetAddress address) {
  final List<int> b = address.rawAddress;
  if (address.type == InternetAddressType.IPv4) {
    return _isPublicIpv4(b);
  }
  if (b.length != 16) {
    return false;
  }
  // ::ffff:a.b.c.d 与 64:ff9b::a.b.c.d 按嵌入的 IPv4 判。
  final bool mapped =
      b.sublist(0, 10).every((int x) => x == 0) &&
      b[10] == 0xff &&
      b[11] == 0xff;
  final bool nat64 =
      b[0] == 0x00 &&
      b[1] == 0x64 &&
      b[2] == 0xff &&
      b[3] == 0x9b &&
      b.sublist(4, 12).every((int x) => x == 0);
  if (mapped || nat64) {
    return _isPublicIpv4(b.sublist(12));
  }
  if (b.every((int x) => x == 0)) {
    return false; // ::
  }
  if (b.sublist(0, 15).every((int x) => x == 0) && b[15] == 1) {
    return false; // ::1
  }
  if ((b[0] & 0xfe) == 0xfc) {
    return false; // fc00::/7 唯一本地
  }
  if (b[0] == 0xfe && (b[1] & 0xc0) == 0x80) {
    return false; // fe80::/10 链路本地
  }
  if (b[0] == 0xff) {
    return false; // ff00::/8 多播
  }
  if (b[0] == 0x20 && b[1] == 0x01 && b[2] == 0x0d && b[3] == 0xb8) {
    return false; // 2001:db8::/32 文档段
  }
  return true;
}

bool _isPublicIpv4(List<int> b) {
  if (b.length != 4) {
    return false;
  }
  final int a = b[0];
  final int c = b[1];
  if (a == 0 || a == 10 || a == 127) {
    return false;
  }
  if (a == 100 && c >= 64 && c <= 127) {
    return false; // 100.64.0.0/10 CGNAT
  }
  if (a == 169 && c == 254) {
    return false;
  }
  if (a == 172 && c >= 16 && c <= 31) {
    return false;
  }
  if (a == 192 && (c == 168 || c == 0 || c == 88)) {
    return false;
  }
  if (a == 198 && (c == 18 || c == 19 || c == 51)) {
    return false;
  }
  if (a == 203 && c == 0 && b[2] == 113) {
    return false;
  }
  if (a >= 224) {
    return false; // 多播与保留
  }
  return true;
}

/// 连接钉在已校验 IP 上：TLS 仍按原域名做 SNI 与证书校验。
http.Client _pinnedClient(Uri uri, InternetAddress address) {
  final HttpClient inner = HttpClient()
    ..connectionTimeout = const Duration(seconds: 10)
    ..connectionFactory = (Uri url, String? proxyHost, int? proxyPort) async {
      final int port = url.hasPort
          ? url.port
          : (url.scheme == 'https' ? 443 : 80);
      if (url.scheme == 'https') {
        // 先连已校验 IP，再按原域名升级 TLS（SNI 与证书校验）。
        return ConnectionTask.fromSocket<SecureSocket>(
          Socket.connect(address, port).then(
            (Socket socket) => SecureSocket.secure(socket, host: url.host),
          ),
          () {},
        );
      }
      return ConnectionTask.fromSocket<Socket>(
        Socket.connect(address, port),
        () {},
      );
    };
  return IOClient(inner);
}

CapturedPage _capturedFromHtml(String html, String url) {
  final RegExpMatch? titleMatch = _titlePattern.firstMatch(html);
  final String title = _stripTags(titleMatch?.group(1) ?? '').trim();
  final String body = html
      .replaceAll(_scriptPattern, ' ')
      .replaceAll(_blockEndPattern, '\n\n');
  final String text = _stripTags(body)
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
}

final RegExp _titlePattern = RegExp(
  r'<title[^>]*>(.*?)</title>',
  caseSensitive: false,
  dotAll: true,
);
final RegExp _scriptPattern = RegExp(
  r'<(script|style|noscript)[^>]*>.*?</\1>',
  caseSensitive: false,
  dotAll: true,
);
final RegExp _blockEndPattern = RegExp(
  r'</(p|div|h[1-6]|li|blockquote)>',
  caseSensitive: false,
);
final RegExp _tagPattern = RegExp(r'<[^>]+>');

String _stripTags(String html) {
  return html
      .replaceAll(_tagPattern, ' ')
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
