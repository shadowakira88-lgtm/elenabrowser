package com.elena.browser

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** One picture from a saved video file, so the Downloads list shows what it is. */
private val frameCache = java.util.concurrent.ConcurrentHashMap<String, android.graphics.Bitmap>()

private fun savedFrame(path: String): android.graphics.Bitmap? {
    frameCache[path]?.let { return it }
    val r = android.media.MediaMetadataRetriever()
    return try {
        r.setDataSource(path)
        val f = r.getFrameAtTime(1_000_000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.getFrameAtTime(0)
        f?.let {
            val b = android.graphics.Bitmap.createScaledBitmap(it, 160, (160f * it.height / it.width.coerceAtLeast(1)).toInt().coerceAtLeast(1), true)
            frameCache[path] = b
            b
        }
    } catch (e: Throwable) {
        null
    } finally {
        try { r.release() } catch (e: Throwable) { }
    }
}

fun openSaved(ctx: Context, path: String) {
    try {
        val f = File(path)
        if (!f.exists()) {
            toast("The file is no longer there")
            return
        }
        if (f.isDirectory) {
            toast("Saved in ${f.path}")
            return
        }
        when (Prefs.s.openWith) {
            "explorer" -> openInExplorer(ctx, f)
            "other" -> openWithOther(ctx, f)
            else -> Browser.openAsk = f.path
        }
    } catch (e: Exception) {
        toast("No app can open this file")
    }
}

/** Opens the file in the viewer of Shadow Explorer (pictures and videos of the same folder can be swiped). */
fun openInExplorer(ctx: Context, f: File) {
    try {
        ctx.startActivity(
            Intent("com.elena.explorer.VIEW").setPackage("com.elena.explorer").putExtra("path", f.path)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (e: Exception) {
        toast("Shadow Explorer is not installed or too old. Opening with another app.")
        openWithOther(ctx, f)
    }
}

/** Lets Android list the apps that can open the file, so the person picks (no fixed default like Google Photos). */
fun openWithOther(ctx: Context, f: File) {
    try {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(f.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(view, "Open with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        toast("No app can open this file")
    }
}

@androidx.compose.runtime.Composable
fun OpenAskDialog(path: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var always by remember { mutableStateOf(false) }
    val f = File(path)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Open with") },
        text = {
            Column {
                Text(f.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().clickable { always = !always },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.Checkbox(checked = always, onCheckedChange = { always = it })
                    Text("Always do this (change it later in Settings)", fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                androidx.compose.material3.TextButton(onClick = {
                    if (always) Prefs.update { it.copy(openWith = "explorer") }
                    onClose()
                    openInExplorer(ctx, f)
                }) { Text("Shadow Explorer viewer") }
                androidx.compose.material3.TextButton(onClick = {
                    if (always) Prefs.update { it.copy(openWith = "other") }
                    onClose()
                    openWithOther(ctx, f)
                }) { Text("Other app...") }
            }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

private fun pct(d: DlItem) = if (d.progress > 0f) "${(d.progress * 100).toInt()}%" else null

fun statusText(d: DlItem): String = when (d.st) {
    St.QUEUED -> "Waiting in queue"
    St.RUNNING -> listOfNotNull(
        d.note, pct(d),
        if (d.total > 0) "${fmtSize(d.done)} of ${fmtSize(d.total)}" else if (d.done > 0) fmtSize(d.done) else null,
        if (d.speed > 0) fmtSpeed(d.speed) else null,
        if (d.eta > 0) fmtEta(d.eta) + " left" else null,
    ).joinToString("  -  ").ifEmpty { "Starting..." }
    St.WAITING -> d.note ?: "Waiting..."
    St.SENDING -> listOfNotNull(
        d.note, pct(d), if (d.speed > 0) fmtSpeed(d.speed) else null, if (d.eta > 0) fmtEta(d.eta) + " left" else null,
    ).joinToString("  -  ")
    St.PAUSED -> "Paused" + (pct(d)?.let { " at $it" } ?: "") + " - will continue where it stopped"
    St.DONE -> (if (d.total > 0) fmtSize(d.total) + "  -  " else "") + if (d.dest.isPeer) (if (d.remote) "Downloaded on ${d.dest.peerName}" else "Sent to ${d.dest.peerName}") else "Saved"
    St.FAILED -> "Failed"
}

@Composable
fun DownloadsScreen() {
    val ctx = LocalContext.current
    val items by Downloads.items.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var pickDest by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val sorted = remember(items) { items.sortedWith(compareBy<DlItem> { if (it.active) 0 else if (it.st == St.PAUSED || it.st == St.FAILED) 1 else 2 }.thenByDescending { it.created }) }

    Column(Modifier.fillMaxSize()) {
        TopTitle("Downloads", { Browser.screen = Screen.BROWSER }) {
            IconButton(onClick = { Browser.addTorrent = true }) { Icon(Icons.Filled.Add, contentDescription = "Add torrent") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Pause all") }, onClick = { Engine.pauseAll(); menu = false })
                    DropdownMenuItem(text = { Text("Resume all") }, onClick = { Engine.resumeAll(); menu = false })
                    DropdownMenuItem(text = { Text("Clear finished") }, onClick = { Engine.clearFinished(); menu = false })
                    DropdownMenuItem(text = { Text("Share log") }, onClick = { AppLog.share(ctx); menu = false })
                    DropdownMenuItem(text = { Text("Settings") }, onClick = { Browser.screen = Screen.SETTINGS; menu = false })
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(48.dp).clickable { pickDest = true }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Saving to", fontSize = 13.sp, color = cs.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text(
                Prefs.s.dest.label(), fontSize = 12.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Text("Change", color = cs.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        androidx.compose.material3.HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = cs.outlineVariant)
        if (!Perm.hasStorage(ctx)) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = cs.primaryContainer),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Allow file access so downloads can be saved into your folders.", modifier = Modifier.weight(1f), fontSize = 13.sp, color = cs.onPrimaryContainer)
                    Button(onClick = { Browser.storageAsk = true }) { Text("Allow") }
                }
            }
        }
        if (sorted.isEmpty()) {
            Text("No downloads yet. Turn on the Downloader in Settings, open a page and tap the download button.", modifier = Modifier.padding(24.dp), color = cs.onSurfaceVariant)
        }
        val live = sorted.filter { it.active || it.st == St.PAUSED || it.st == St.FAILED }
        val rest = sorted.filter { !(it.active || it.st == St.PAUSED || it.st == St.FAILED) }
        LazyColumn(Modifier.fillMaxSize()) {
            if (live.isNotEmpty()) {
                item(key = "h-live") { SectionLabel("In progress") }
                items(live, key = { it.id }) { d -> DownloadRow(d) }
            }
            if (rest.isNotEmpty()) {
                item(key = "h-rest") { SectionLabel("Finished") }
                items(rest, key = { it.id }) { d -> DownloadRow(d) }
            }
        }
    }
    if (pickDest) {
        DestPicker(Prefs.s.dest, { pickDest = false }) { dest ->
            Prefs.update { it.copy(dest = dest) }
            pickDest = false
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
    )
}

@Composable
private fun DownloadRow(d: DlItem) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var more by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val canOpen = d.st == St.DONE && !d.dest.isPeer && d.outs.isNotEmpty()
    Row(
        Modifier.fillMaxWidth()
            .then(if (canOpen) Modifier.clickable { openSaved(ctx, d.outs[0]) } else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        val saved = if (canOpen) d.outs[0] else null
        val frame by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, saved, d.thumb) {
            if (d.thumb == null && saved != null && mimeOf(saved).startsWith("video")) {
                value = withContext(Dispatchers.IO) { savedFrame(saved) }
            }
        }
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).background(cs.surfaceVariant), contentAlignment = Alignment.Center) {
            if (d.thumb != null) {
                AsyncImage(model = d.thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else if (frame != null) {
                androidx.compose.foundation.Image(
                    bitmap = frame!!.asImageBitmap(), contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    when {
                        d.kind == Kind.TORRENT -> Icons.Filled.Link
                        d.kind == Kind.YT -> Icons.Filled.Videocam
                        mimeOf(d.fileName ?: d.title).startsWith("image") -> Icons.Filled.Image
                        mimeOf(d.fileName ?: d.title).startsWith("video") -> Icons.Filled.Videocam
                        mimeOf(d.fileName ?: d.title).startsWith("audio") -> Icons.Filled.MusicNote
                        else -> Icons.Filled.Description
                    },
                    contentDescription = null, tint = cs.onSurfaceVariant,
                )
            }
            if (d.progress > 0f && d.st != St.DONE && d.st != St.FAILED) {
                Box(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth(d.progress.coerceIn(0f, 1f)).height(3.dp)
                        .background(if (d.st == St.RUNNING || d.st == St.SENDING) cs.primary else cs.outline),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(d.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
            Text(
                statusText(d), fontSize = 12.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                color = if (d.st == St.FAILED) cs.error else cs.onSurfaceVariant,
            )
            if ((d.st == St.RUNNING || d.st == St.SENDING) && d.progress <= 0f) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(3.dp))
            }
            if (d.err != null && (d.st == St.FAILED || d.st == St.WAITING)) {
                Text(d.err, fontSize = 11.sp, color = if (d.st == St.FAILED) cs.error else cs.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (d.st == St.FAILED) {
                    androidx.compose.material3.TextButton(onClick = { AppLog.share(ctx) }) { Text("Share log", fontSize = 12.sp) }
                }
            }
        }
        when {
            d.active ->
                IconButton(onClick = { Engine.pause(d.id) }) { Icon(Icons.Filled.Pause, contentDescription = "Pause") }
            d.st == St.PAUSED ->
                IconButton(onClick = { Engine.resume(d.id) }) { Icon(Icons.Filled.PlayArrow, contentDescription = "Resume") }
            d.st == St.FAILED ->
                IconButton(onClick = { Engine.resume(d.id) }) { Icon(Icons.Filled.Refresh, contentDescription = "Try again") }
            d.st == St.DONE && !d.dest.isPeer && d.outs.isNotEmpty() ->
                IconButton(onClick = { openSaved(ctx, d.outs[0]) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open") }
        }
        Box {
            IconButton(onClick = { more = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                if (d.st == St.DONE && !d.dest.isPeer && d.outs.isNotEmpty()) {
                    DropdownMenuItem(text = { Text("Share") }, onClick = {
                        more = false
                        try {
                            val f = File(d.outs[0])
                            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                            val i = Intent(Intent.ACTION_SEND).setType(mimeOf(f.name)).putExtra(Intent.EXTRA_STREAM, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            ctx.startActivity(Intent.createChooser(i, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (e: Exception) {
                            toast("Cannot share this file")
                        }
                    })
                }
                DropdownMenuItem(text = { Text("Copy link") }, onClick = {
                    more = false
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("link", d.url))
                    toast("Link copied")
                })
                DropdownMenuItem(text = { Text("Remove from list") }, onClick = { more = false; Engine.remove(d.id) })
                if (d.st == St.DONE && !d.dest.isPeer && d.outs.isNotEmpty()) {
                    DropdownMenuItem(text = { Text("Delete file too") }, onClick = { more = false; confirm = true })
                }
                if (d.st != St.DONE) {
                    DropdownMenuItem(text = { Text("Cancel and delete partial data") }, onClick = { more = false; Engine.remove(d.id) })
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete file?") },
            text = { Text(d.title) },
            confirmButton = { TextButton(onClick = { confirm = false; Engine.remove(d.id, true) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}
