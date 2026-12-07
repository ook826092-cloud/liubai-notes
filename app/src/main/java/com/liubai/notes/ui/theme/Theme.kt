package com.liubai.notes.ui.theme

import androidx.compose.runtime.Composable
import ui.feice.mochi.ios.MochiIosTheme

/**
 * 留白的主题入口。整套视觉来自 mochi-compose 的 iOS 26 皮肤：
 * 语义色、字阶、材质、动效、触感全用它的默认值，不在这里覆盖任何一项。
 * 品牌黄取 iOS 系统黄（LocalIosPalette 里的 yellow），只用在图标和两个圆钮上。
 */
@Composable
fun LiubaiTheme(content: @Composable () -> Unit) {
    MochiIosTheme(content = content)
}
