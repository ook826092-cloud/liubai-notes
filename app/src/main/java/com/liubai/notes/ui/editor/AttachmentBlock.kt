package com.liubai.notes.ui.editor

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.liubai.notes.data.AttachmentEntity
import com.liubai.notes.data.AttachmentStore
import com.liubai.notes.data.Block
import com.liubai.notes.data.BlockType
import com.liubai.notes.flutter.FlutterPages
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 附件块：图片直接铺开，文件是一行卡片。长按出「删除附件」（只删块，取舍见编辑页）。
 *
 * 附件行查不到、文件没了、网址不是 http/https 时显示缺失态灰块加文件名，
 * 编辑页照常能打开能删，不因一条脏数据整篇打不开。远程图片只认 http/https，
 * 其余 scheme 一律不加载、不打开。
 */
@Composable
internal fun AttachmentRow(
    block: Block,
    attachment: AttachmentEntity?,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val palette = LocalIosPalette.current
    val styles = MochiTheme.textStyles
    val context = LocalContext.current
    val menuItems = remember { listOf(MochiItem("删除附件", destructive = true)).toImmutableList() }
    val isRemote = attachment?.refType == AttachmentStore.REF_URL
    val remoteUrl = attachment?.refValue?.takeIf { isRemote && isHttpUrl(it) }
    val file =
        if (isRemote) {
            null
        } else {
            attachment?.let { AttachmentStore.fileFor(context, it.refValue) }
        }
    val exists = remoteUrl != null || file?.exists() == true
    val displayName = attachment?.name ?: block.text.ifBlank { "附件" }

    MochiContextMenu(items = menuItems, onItemClick = { onRemove() }) {
        if (block.type == BlockType.IMAGE && exists) {
            // 灰底加文件名垫在图下面：加载中是占位，加载失败就是错误态，不留空白
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 360.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MochiDefaults.groupedContainer())
                        .clickable { onOpen() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = displayName,
                    style = styles.footnote,
                    color = palette.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                AsyncImage(
                    model = remoteUrl ?: file,
                    contentDescription = displayName,
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                )
            }
        } else {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MochiDefaults.groupedContainer())
                        .clickable(enabled = exists) { onOpen() }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MochiIonicon(
                    name = if (block.type == BlockType.IMAGE) "image-outline" else "document-outline",
                    size = 24.dp,
                    tint = palette.yellow,
                    contentDescription = null,
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = styles.body,
                        color = palette.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text =
                            when {
                                !exists -> "附件已丢失"
                                isRemote -> "来自网页"
                                else -> formatSize(attachment?.size ?: 0L)
                            },
                        style = styles.footnote,
                        color = palette.secondaryLabel,
                    )
                }
            }
        }
    }
}

/** 只放行 http/https：file、intent、javascript 之类的网址附件一律不碰。 */
internal fun isHttpUrl(url: String): Boolean {
    val scheme = Uri.parse(url).scheme?.lowercase()
    return scheme == "http" || scheme == "https"
}

/** 字节数给人看：不到 1 KB 直接给字节，再往上按 KB / MB 留一位小数。 */
internal fun formatSize(bytes: Long): String =
    when {
        bytes < 1024 -> "$bytes 字节"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }

/**
 * 用别的应用打开附件。网址附件走 Flutter 浏览器整页；本地文件在内部目录，
 * 别的应用读不了，走 FileProvider 借一个带读权限的 uri 出选择器。
 * 没装能开这个类型的应用时 startActivity 会抛，吞掉——点不动总比闪退强。
 */
internal fun openAttachment(
    context: Context,
    attachment: AttachmentEntity,
) {
    if (attachment.refType == AttachmentStore.REF_URL) {
        if (isHttpUrl(attachment.refValue)) {
            runCatching { FlutterPages.openBrowser(context, attachment.refValue) }
        }
        return
    }
    val file = AttachmentStore.fileFor(context, attachment.refValue) ?: return
    if (!file.exists()) return
    val uri =
        runCatching { FileProvider.getUriForFile(context, context.packageName + ".files", file) }
            .getOrNull() ?: return
    val intent =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, safeMime(attachment.mime))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    runCatching { context.startActivity(Intent.createChooser(intent, "打开方式")) }
}

/**
 * 存储的 MIME 是导入数据带来的，不可信：html / svg / apk / 脚本这类能被别的
 * 应用当代码或安装包执行的类型降级成 octet-stream，空值和畸形值同样降级。
 */
internal fun safeMime(mime: String): String {
    val normalized = mime.substringBefore(';').trim().lowercase()
    val dangerous =
        setOf(
            "text/html",
            "application/xhtml+xml",
            "image/svg+xml",
            "application/vnd.android.package-archive",
            "text/javascript",
            "application/javascript",
            "application/x-javascript",
            "application/x-sh",
            "text/x-shellscript",
            "application/x-msdownload",
            "application/x-executable",
        )
    return if (normalized in dangerous || !normalized.contains('/')) {
        "application/octet-stream"
    } else {
        normalized
    }
}
