package com.elena.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import androidx.compose.ui.graphics.asImageBitmap
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch

private sealed interface GrabState {
    data object Idle : GrabState
    data object Loading : GrabState
    data class Ready(val info: YtInfo) : GrabState
    data class Err(val msg: String) : GrabState
}

private val videoSites = listOf(
    "youtube.com", "youtu.be", "instagram.com", "tiktok.com", "facebook.com", "fb.watch", "twitter.com", "x.com",
    "vimeo.com", "dailymotion.com", "reddit.com", "twitch.tv", "pinterest.", "soundcloud.com", "bilibili.com", "threads.net",
)

fun isVideoSite(url: String): Boolean {
    val h = hostOf(url).lowercase()
    return videoSites.any { h.contains(it) }
}

private val adHosts = listOf(
    "adtng", "exoclick", "trafficjunky", "juicyads", "doubleclick", "googlesyndication", "tsyndicate", "popads",
    "adsterra", "propellerads", "clickadu", "ero-advertising", "realsrv", "syndication", "adnxs",
)

private fun isAd(url: String): Boolean {
    val h = hostOf(url).lowercase()
    return adHosts.any { h.contains(it) }
}

/** The quality written in a file address, like 720 in "mp4_720.mp4" or "720P_1000K_123.mp4". 0 if none. */
private fun qualityOf(url: String): Int {
    val name = android.net.Uri.parse(url).lastPathSegment ?: url
    return Regex("(?<![0-9])(2160|1440|1080|720|576|480|360|240|144)(?![0-9])").find(name)?.value?.toInt() ?: 0
}

private fun headSize(url: String, referer: String): Long {
    return try {
        val b = Request.Builder().url(url).head()
        if (referer.isNotBlank()) b.header("Referer", referer)
        webUa?.let { b.header("User-Agent", it) }
        Engine.http.newCall(b.build()).execute().use { r -> r.header("Content-Length")?.toLongOrNull() ?: -1L }
    } catch (e: Exception) {
        -1L
    }
}

/** One picture from the video itself, so the person can tell what it is (and spot ads). */
private fun frameOf(url: String, referer: String): android.graphics.Bitmap? {
    val r = android.media.MediaMetadataRetriever()
    return try {
        val h = HashMap<String, String>()
        if (referer.isNotBlank()) h["Referer"] = referer
        webUa?.let { h["User-Agent"] = it }
        try {
            android.webkit.CookieManager.getInstance().getCookie(url)?.let { h["Cookie"] = it }
        } catch (e: Exception) {
        }
        var ok = try {
            r.setDataSource(url, h)
            true
        } catch (e: Throwable) {
            false
        }
        if (!ok) {
            // Reading straight from the web failed: fetch the first part of the file and read the picture from that.
            val tmp = java.io.File(App.instance.cacheDir, "thumb_" + Integer.toHexString(url.hashCode()) + ".bin")
            try {
                val b = Request.Builder().url(url).header("Range", "bytes=0-2097151")
                for ((k, v) in h) b.header(k, v)
                Engine.http.newCall(b.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return null
                    var left = 2_097_152L
                    tmp.outputStream().use { out ->
                        resp.body?.byteStream()?.use { inp ->
                            val buf = ByteArray(65536)
                            while (left > 0) {
                                val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                                if (n < 0) break
                                out.write(buf, 0, n)
                                left -= n
                            }
                        }
                    }
                }
                r.setDataSource(tmp.path)
                ok = true
            } finally {
                tmp.delete()
            }
        }
        val f = r.getFrameAtTime(1_000_000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.getFrameAtTime(0)
        f?.let { android.graphics.Bitmap.createScaledBitmap(it, 192, (192f * it.height / it.width.coerceAtLeast(1)).toInt().coerceAtLeast(1), true) }
    } catch (e: Throwable) {
        null
    } finally {
        try {
            r.release()
        } catch (e: Throwable) {
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrabSheet(tab: Tab, onClose: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var dest by remember { mutableStateOf(Prefs.s.dest) }
    var pick by remember { mutableStateOf(false) }
    val sel = remember { mutableStateListOf<String>() }
    val cs = MaterialTheme.colorScheme
    val media = tab.media.toList()
    var showAllVideos by remember { mutableStateOf(false) }
    val allVideos = media.filter { it.kind != "image" && !isAd(it.url) }
        .map { it.copy(url = cleanMediaUrl(it.url)) }
        .distinctBy { it.url }
        .sortedWith(compareByDescending<MediaItem> { qualityOf(it.url) }.thenBy { it.kind == "stream" })
    val videos = if (showAllVideos) allVideos else allVideos.take(5)
    val sizes = remember { mutableStateMapOf<String, Long>() }
    LaunchedEffect(videos.map { it.url }) {
        withContext(Dispatchers.IO) {
            for (m in videos.take(30)) {
                if (m.kind == "stream" || m.url in sizes) continue
                sizes[m.url] = headSize(m.url, tab.url)
            }
        }
    }
    val thumbs = remember { mutableStateMapOf<String, android.graphics.Bitmap>() }
    LaunchedEffect(videos.map { it.url }) {
        withContext(Dispatchers.IO) {
            for (m in videos.take(24)) {
                if (m.poster != null || m.kind == "audio" || m.url in thumbs) continue
                frameOf(m.url, tab.url)?.let { thumbs[m.url] = it }
            }
        }
    }
    val images = media.filter { it.kind == "image" }.sortedByDescending { it.w * it.h }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item {
                Text("Download from this page", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(hostOf(tab.url), fontSize = 12.sp, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                if (!Prefs.s.askWhere) Card(
                    modifier = Modifier.fillMaxWidth().clickable { pick = true },
                    colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Cloud, contentDescription = null, tint = cs.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Save to", fontSize = 11.sp, color = cs.onSurfaceVariant)
                            Text(dest.label(), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text("Change", color = cs.primary, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            item { PageVideoCard(tab, dest, onClose) }
            if (videos.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(16.dp))
                    Text("Media found on this page", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Video and picture files that this page loaded by itself. Some are only the picture or only the sound of a video, " +
                            "or just a small piece. For a normal video use \"Download video\" above.",
                        fontSize = 11.sp, color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                items(videos, key = { it.url }) { m ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.foundation.layout.Box(
                            Modifier.size(width = 96.dp, height = 60.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                                .background(cs.surfaceContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            val bmp = thumbs[m.url]
                            if (m.poster != null) {
                                AsyncImage(
                                    model = ImageRequest.Builder(androidx.compose.ui.platform.LocalContext.current).data(m.poster).build(),
                                    contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                                )
                            } else if (bmp != null) {
                                androidx.compose.foundation.Image(
                                    bitmap = bmp.asImageBitmap(), contentDescription = null,
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(
                                    if (m.kind == "audio") Icons.Filled.MusicNote else Icons.Filled.Videocam,
                                    contentDescription = null, tint = cs.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                android.webkit.URLUtil.guessFileName(m.url, null, null).let { if (it.endsWith(".bin")) (if (m.kind == "image") "Image" else "Video") else it }, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, fontSize = 14.sp,
                            )
                            Text(
                                (if (m.kind == "stream") "Stream  -  " else "") +
                                    (when (dashPart(m.url)) { "audio" -> "Sound only  -  "; "video" -> "Picture only, no sound  -  "; else -> "" }) +
                                    (qualityOf(m.url).takeIf { it > 0 }?.let { "${it}p  -  " } ?: "") +
                                    (sizes[m.url]?.takeIf { it > 0 }?.let { fmtSize(it) + "  -  " } ?: "") + hostOf(m.url), maxLines = 1,
                                overflow = TextOverflow.Ellipsis, fontSize = 11.sp, color = cs.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = {
                            Browser.askDest(tab.title.ifBlank { hostOf(m.url) }, m.kind == "stream") { d ->
                                Browser.grabMedia(tab, m, d)
                                toast("Added to Downloads")
                            }
                        }) { Icon(Icons.Filled.Download, contentDescription = "Download") }
                    }
                }
            }
            if (allVideos.size > 5) {
                item {
                    TextButton(onClick = { showAllVideos = !showAllVideos }) {
                        Text(if (showAllVideos) "Show fewer" else "Show ${allVideos.size - 5} more")
                    }
                }
            }
            if (images.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Images (${images.size})", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            if (sel.size == images.size) sel.clear() else {
                                sel.clear()
                                sel.addAll(images.map { it.url })
                            }
                        }) { Text(if (sel.size == images.size) "Clear" else "Select all") }
                    }
                    Button(
                        enabled = sel.isNotEmpty(),
                        onClick = {
                            val chosen = images.filter { it.url in sel }
                            Browser.askDest("${chosen.size} image(s)") { d ->
                                chosen.forEach { Browser.grabMedia(tab, it, d) }
                                toast("${chosen.size} image(s) added to Downloads")
                            }
                            sel.clear()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (sel.isEmpty()) "Tap images to select" else "Download ${sel.size} selected") }
                    Spacer(Modifier.height(8.dp))
                }
                items(images.chunked(3)) { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { m -> ImageCell(tab, m, m.url in sel, Modifier.weight(1f)) { if (m.url in sel) sel.remove(m.url) else sel.add(m.url) } }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            if (videos.isEmpty() && images.isEmpty()) {
                item {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "No separate files found yet. Play the video or scroll the page, then open this panel again.",
                        fontSize = 13.sp, color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
    if (pick) DestPicker(dest, { pick = false }) {
        dest = it
        pick = false
    }
}

@Composable
private fun ImageCell(tab: Tab, m: MediaItem, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(cs.surfaceVariant).clickable(onClick = onClick)) {
        AsyncImage(
            model = ImageRequest.Builder(ctx).data(m.url).addHeader("Referer", tab.url).crossfade(true).build(),
            contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
        if (selected) {
            Box(Modifier.fillMaxSize().background(cs.primary.copy(alpha = 0.35f)))
            Icon(Icons.Filled.CheckCircle, contentDescription = "Selected", tint = cs.onPrimary, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp))
        }
        if (m.w > 0) {
            Text(
                "${m.w}x${m.h}", fontSize = 10.sp, color = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.align(Alignment.BottomStart).background(androidx.compose.ui.graphics.Color(0x99000000)).padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
private fun PageVideoCard(tab: Tab, dest: Dest, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val known = remember(tab.url) { isVideoSite(tab.url) }
    var st by remember(tab.url) { mutableStateOf<GrabState>(if (known) GrabState.Loading else GrabState.Idle) }
    var fmt by remember(tab.url) { mutableStateOf("best") }
    val subs = remember(tab.url) { mutableStateListOf<String>() }
    var alang by remember(tab.url) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val engine by YtCore.state.collectAsState()

    fun load() {
        st = GrabState.Loading
        scope.launch {
            st = try {
                GrabState.Ready(kotlinx.coroutines.withTimeout(120_000L) { YtCore.info(tab.url) })
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                GrabState.Err("Reading this page took more than 2 minutes. Tap Try again, or Share log so Elena can see why.")
            } catch (e: Throwable) {
                GrabState.Err(YtCore.classify(e.message ?: "") ?: (e.message ?: "Could not read this page").lines().last().take(200))
            }
        }
    }
    LaunchedEffect(tab.url) { if (known) load() }

    fun start(title: String, thumb: String?) {
        val sb = if (fmt == "audio" && subs.isEmpty()) "" else subs.joinToString(",")
        Browser.askDest(title, true) { d ->
            Browser.grabPage(tab, title, thumb, fmt, d, sb, alang)
            toast("Added to Downloads")
        }
        onClose()
    }

    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer)) {
        Column(Modifier.padding(12.dp)) {
            Text("Video or audio of this page", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text("YouTube, Instagram, TikTok, Facebook, X and 1000+ other sites", fontSize = 11.sp, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            when (val s = st) {
                GrabState.Idle -> {
                    OutlinedButton(onClick = { load() }) { Text("Look for a video on this page") }
                }
                GrabState.Loading -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(if (YtCore.ready) "Reading the page..." else engine, fontSize = 13.sp)
                            if (YtCore.ready) Text("The first time can take up to a minute.", fontSize = 11.sp, color = cs.onSurfaceVariant)
                        }
                    }
                }
                is GrabState.Err -> {
                    Text(s.msg, fontSize = 13.sp, color = cs.error)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { load() }) { Text("Try again") }
                        OutlinedButton(onClick = { start(tab.title, null) }) { Text("Download anyway") }
                    }
                    val shareCtx = LocalContext.current
                    TextButton(onClick = { AppLog.share(shareCtx) }) { Text("Share log") }
                }
                is GrabState.Ready -> {
                    val info = s.info
                    Row(verticalAlignment = Alignment.Top) {
                        if (info.thumb != null) {
                            AsyncImage(
                                model = info.thumb, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.width(120.dp).height(68.dp).clip(RoundedCornerShape(8.dp)),
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(info.title, maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            val sub = listOfNotNull(info.uploader, fmtDuration(info.duration).ifEmpty { null }).joinToString("  -  ")
                            if (sub.isNotEmpty()) Text(sub, fontSize = 11.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Quality", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    fun sizeText(b: Long) = if (b > 0) "~" + fmtSize(b) else "size unknown"
                    QualityRow("Best available", sizeText(info.videos.firstOrNull()?.size ?: 0), fmt == "best") { fmt = "best" }
                    info.videos.filter { it.height >= 144 }.take(8).forEach { v ->
                        val label = "${v.height}p" + if (v.fps > 30) " ${v.fps}fps" else ""
                        QualityRow(label, sizeText(v.size), fmt == "h:${v.height}") { fmt = "h:${v.height}" }
                    }
                    QualityRow("Audio only (MP3)", sizeText(info.audioSize), fmt == "audio") { fmt = "audio" }

                    if (info.audios.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Sound language", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = alang.isEmpty(), onClick = { alang = "" }, label = { Text("Default") })
                            info.audios.forEach { a ->
                                FilterChip(selected = alang == a.code, onClick = { alang = a.code }, label = { Text(a.label) })
                            }
                        }
                    }
                    if (info.subs.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Subtitles (saved as .srt next to the video)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            info.subs.forEach { sb ->
                                FilterChip(
                                    selected = sb.code in subs,
                                    onClick = { if (sb.code in subs) subs.remove(sb.code) else subs.add(sb.code) },
                                    label = { Text(sb.name + if (sb.auto) " (auto)" else "") },
                                )
                            }
                        }
                    } else {
                        Spacer(Modifier.height(4.dp))
                        Text("No subtitles are offered for this video.", fontSize = 11.sp, color = cs.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(10.dp))
                    val est = when {
                        fmt == "audio" -> info.audioSize
                        fmt.startsWith("h:") -> info.videos.firstOrNull { "h:${it.height}" == fmt }?.size ?: 0L
                        else -> info.videos.firstOrNull()?.size ?: 0L
                    }
                    Text(
                        if (est > 0) "Estimated size: ~" + fmtSize(est) else "Size is not known for this site",
                        fontSize = 12.sp, color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = { start(info.title, info.thumb) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (fmt == "audio") "Download audio" else "Download video")
                    }
                }
            }
        }
    }
}

@Composable
private fun QualityRow(label: String, size: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.RadioButton(selected = selected, onClick = onClick)
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(size, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
