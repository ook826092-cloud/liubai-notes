/// 留白的 Flutter 侧 token（开发文档 5.1 / 5.2 / 5.5）。
///
/// 原生用 mochi，Flutter 用 Cupertino，两边不共享代码，共享这组值。
/// 一屏之内除强调黄外不许出现第二个彩色，链接蓝除外。
library;

import 'package:flutter/cupertino.dart';

/// 固定色值。深浅两套，跟开发文档 5.1 的表逐项对齐。
abstract final class LiubaiColors {
  static const Color accent = Color(0xFFFFD60A);
  static const Color pageLight = Color(0xFFFFFFFF);
  static const Color pageDark = Color(0xFF000000);
  static const Color groupedLight = Color(0xFFF2F2F7);
  static const Color groupedDark = Color(0xFF1C1C1E);
  static const Color cardLight = Color(0xFFFFFFFF);
  static const Color cardDark = Color(0xFF1C1C1E);
  static const Color textLight = Color(0xFF000000);
  static const Color textDark = Color(0xFFFFFFFF);
  static const Color secondaryText = Color(0xFF8E8E93);
  static const Color faintTextLight = Color(0xFFC7C7CC);
  static const Color faintTextDark = Color(0xFF48484A);
  static const Color linkLight = Color(0xFF007AFF);
  static const Color linkDark = Color(0xFF0A84FF);
  static const Color dangerLight = Color(0xFFFF3B30);
  static const Color dangerDark = Color(0xFFFF453A);

  static Color page(Brightness brightness) {
    return brightness == Brightness.dark ? pageDark : pageLight;
  }

  static Color grouped(Brightness brightness) {
    return brightness == Brightness.dark ? groupedDark : groupedLight;
  }

  static Color card(Brightness brightness) {
    return brightness == Brightness.dark ? cardDark : cardLight;
  }

  static Color text(Brightness brightness) {
    return brightness == Brightness.dark ? textDark : textLight;
  }

  static Color faintText(Brightness brightness) {
    return brightness == Brightness.dark ? faintTextDark : faintTextLight;
  }

  static Color link(Brightness brightness) {
    return brightness == Brightness.dark ? linkDark : linkLight;
  }

  static Color danger(Brightness brightness) {
    return brightness == Brightness.dark ? dangerDark : dangerLight;
  }

  /// 分隔线：浅色 #3C3C43 @18%，深色 #545458 @65%。
  static Color separator(Brightness brightness) {
    if (brightness == Brightness.dark) {
      return const Color(0xFF545458).withValues(alpha: 0.65);
    }
    return const Color(0xFF3C3C43).withValues(alpha: 0.18);
  }
}

/// 圆角（开发文档 5.3）：卡片 14 / 缩略图 6 / 按钮 10 / 胶囊 999。
abstract final class LiubaiRadius {
  static const double card = 14;
  static const double thumbnail = 6;
  static const double button = 10;
  static const double capsule = 999;
}

/// 组装 Cupertino 主题。primaryColor 是强调黄，页面底与分组底
/// 按深浅取 5.1 的值，字号走 Cupertino 默认（跟 5.2 一致，不乱改）。
CupertinoThemeData liubaiCupertinoTheme(
  Brightness brightness, {
  Color? primaryColor,
  String? fontFamily,
}) {
  final Color textColor = LiubaiColors.text(brightness);
  return CupertinoThemeData(
    brightness: brightness,
    primaryColor: primaryColor ?? LiubaiColors.accent,
    scaffoldBackgroundColor: LiubaiColors.page(brightness),
    barBackgroundColor: LiubaiColors.page(brightness),
    textTheme: CupertinoTextThemeData(
      primaryColor: textColor,
      textStyle: TextStyle(
        color: textColor,
        fontFamily: fontFamily,
        fontSize: 17,
      ),
      navTitleTextStyle: TextStyle(
        color: textColor,
        fontFamily: fontFamily,
        fontSize: 17,
        fontWeight: FontWeight.w600,
      ),
      navLargeTitleTextStyle: TextStyle(
        color: textColor,
        fontFamily: fontFamily,
        fontSize: 34,
        fontWeight: FontWeight.bold,
      ),
    ),
  );
}
