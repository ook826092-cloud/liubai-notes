package com.liubai.notes.ui.editor

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 附件块：图片直接铺开，文件是一行卡片。长按出「删除附件」。
 *
 * 附件行查不到、或者磁盘上的文件没了（清过库、从别处导进来的空块），就显示「附件已丢失」——
 * 编辑页照常能打开、能删，不会因为一条脏数据整篇打不开。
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
    // 网址导入进来的图片不落盘，refValue 就是一个网址，直接交给 Coil 拉
    val isRemote = attachment?.refType == AttachmentStore.REF_URL
    val file = if (isRemote) null else attachment?.let { AttachmentStore.file(context, it.refValue) }
    val exists = isRemote || file?.exists() == true

    MochiContextMenu(items = menuItems, onItemClick = { onRemove() }) {
        if (block.type == BlockType.IMAGE && exists) {
            AsyncImage(
                model = if (isRemote) attachment?.refValue else file,
                contentDescription = attachment?.name,
                contentScale = ContentScale.FillWidth,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpen() },
            )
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
                        text = attachment?.name ?: block.text.ifBlank { "附件" },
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

/** 字节数给人看：不到 1 KB 直接给字节，再往上按 KB / MB 留一位小数。 */
internal fun formatSize(bytes: Long): String =
    when {
        bytes < 1024 -> "$bytes 字节"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }

/**
 * 用别的应用打开附件。
 *
 * 附件在内部目录，别的应用没有权限直接读，所以走 FileProvider 借一个带读权限的 uri。
 * 没装能开这个类型的应用时 startActivity 会抛，这里吞掉——点不动总比闪退强。
 */
internal fun openAttachment(
    context: Context,
    attachment: AttachmentEntity,
) {
    if (attachment.refType == AttachmentStore.REF_URL) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(attachment.refValue))) }
        return
    }
    val file = AttachmentStore.file(context, attachment.refValue)
    if (!file.exists()) return
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val intent =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, attachment.mime.ifBlank { "application/octet-stream" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    runCatching { context.startActivity(Intent.createChooser(intent, "打开方式")) }
}
