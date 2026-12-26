package com.elena.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun Item(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Text(text, fontSize = 15.sp)
    }
}

private fun isStreamUrl(u: String) = u.substringBefore('?').let { it.endsWith(".m3u8") || it.endsWith(".mpd") }

/** Menu shown when the person presses and holds an image, video or link on a page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CtxMenu(h: CtxHit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val tab = Browser.current() ?: return
    val cs = MaterialTheme.colorScheme
    val on = Prefs.s.downloaderOn
    val direct = h.video.startsWith("http")
    fun copy(t: String) {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("url", t))
        toast("Copied")
    }
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.padding(bottom = 24.dp)) {
            val head = if (h.video.startsWith("blob:") || h.video.startsWith("data:")) h.title.ifEmpty { h.page }
                else h.video.ifEmpty { h.img.ifEmpty { h.link.ifEmpty { h.frame } } }.ifEmpty { h.page }
            Text(head, fontSize = 12.sp, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            HorizontalDivider()
            if (!on) {
                Item(Icons.Filled.Download, "Turn on downloader to save files") {
                    Prefs.update { it.copy(downloaderOn = true) }
                    Browser.checkStorage()
                    toast("Downloader is on. Press and hold again.")
                    onClose()
                }
            }
            val isPlayer = h.video.isNotEmpty() || h.player || h.frame.isNotEmpty()
            if (on && isPlayer) {
                if (direct) {
                    Item(if (h.vkind == "audio") Icons.Filled.MusicNote else Icons.Filled.Videocam, if (h.vkind == "audio") "Download audio" else "Download video") {
                        Browser.grabMediaAsk(tab, MediaItem(h.video, if (isStreamUrl(h.video)) "stream" else h.vkind, h.poster.ifEmpty { null }))
                        onClose()
                    }
                }
                Item(Icons.Filled.Videocam, if (h.video.isNotEmpty() || h.player) "Download this video (best quality)" else "Download video of this page (best quality)") {
                    Browser.grabLink(tab, h.page, true)
                    onClose()
                }
                Item(Icons.Filled.MusicNote, if (h.video.isNotEmpty() || h.player) "Download this video as audio only (MP3)" else "Download audio only (MP3)") {
                    Browser.grabLink(tab, h.page, true, "audio")
                    onClose()
                }
                if (h.frame.startsWith("http")) {
                    Item(Icons.Filled.Videocam, "Download video from this player") {
                        Browser.grabLink(tab, h.frame, true)
                        onClose()
                    }
                }
                Item(Icons.Filled.Download, "Files found on this page...") {
                    Browser.grabOpen = true
                    onClose()
                }
            }
            if (h.frame.startsWith("http")) {
                Item(Icons.Filled.OpenInNew, "Open this player in a new tab") {
                    Browser.newTab(h.frame, tab.incognito)
                    onClose()
                }
            }
            if (on && h.img.startsWith("http")) {
                Item(Icons.Filled.Image, "Download image") {
                    Browser.grabMediaAsk(tab, MediaItem(h.img, "image"))
                    onClose()
                }
            }
            if (on && h.link.startsWith("http")) {
                Item(Icons.Filled.Download, "Download file from link") {
                    Browser.grabLink(tab, h.link, false)
                    onClose()
                }
                Item(Icons.Filled.Videocam, "Download video from link") {
                    Browser.grabLink(tab, h.link, true)
                    onClose()
                }
            }
            if (h.link.isNotEmpty()) {
                Item(Icons.Filled.OpenInNew, "Open link in new tab") {
                    Browser.newTab(h.link, tab.incognito)
                    onClose()
                }
                Item(Icons.Filled.Link, "Copy link address") {
                    copy(h.link)
                    onClose()
                }
            }
            if (h.img.isNotEmpty()) {
                Item(Icons.Filled.OpenInNew, "Open image in new tab") {
                    Browser.newTab(h.img, tab.incognito)
                    onClose()
                }
                Item(Icons.Filled.ContentCopy, "Copy image address") {
                    copy(h.img)
                    onClose()
                }
            }
            if (direct) {
                Item(Icons.Filled.ContentCopy, "Copy video address") {
                    copy(h.video)
                    onClose()
                }
            }
        }
    }
}
