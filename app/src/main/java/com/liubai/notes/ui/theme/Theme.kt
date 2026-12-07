package com.liubai.notes.ui.theme

import androidx.compose.runtime.Composable
import ui.feice.mochi.ios.MochiIosTheme

/** 留白的主题入口：整套视觉用 mochi 的 iOS 主题默认值，不在这里覆盖。 */
@Composable
fun LiubaiTheme(content: @Composable () -> Unit) {
    MochiIosTheme(content = content)
}
