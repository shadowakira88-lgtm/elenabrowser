package com.elena.browser

import android.content.Intent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Security
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

@Composable
fun Root() {
    val act = LocalContext.current as MainActivity
    val view = LocalView.current
    val custom = Browser.customView

    LaunchedEffect(custom != null) {
        val c = WindowCompat.getInsetsController(act.window, view)
        if (custom != null) {
            c.hide(WindowInsetsCompat.Type.systemBars())
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            act.setFullscreenOrientation(true)
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
            act.setFullscreenOrientation(false)
        }
    }

    BackHandler {
        val t = Browser.current()
        when {
            Browser.customView != null -> {
                val v = Browser.customView
                (v?.parent as? ViewGroup)?.removeView(v)
                Browser.customView = null
                Browser.customCb?.onCustomViewHidden()
                Browser.customCb = null
            }
            Browser.findOpen -> {
                Browser.findOpen = false
                t?.webView?.clearMatches()
            }
            Browser.screen != Screen.BROWSER -> Browser.screen = Screen.BROWSER
            t != null && t.url.isNotBlank() && t.webView?.canGoBack() == true -> {
                t.webView?.goBack()
                t.showForward = true
            }
            t != null && t.opener != null -> Browser.closeTab(t)
            else -> act.moveTaskToBack(true)
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().then(if (custom == null) Modifier.systemBarsPadding().imePadding() else Modifier)) {
            when (Browser.screen) {
                Screen.BROWSER -> BrowserScreen()
                Screen.TABS -> TabsScreen()
                Screen.DOWNLOADS -> DownloadsScreen()
                Screen.BOOKMARKS -> BookmarksScreen()
                Screen.HISTORY -> HistoryScreen()
                Screen.SETTINGS -> SettingsScreen()
                Screen.VPN -> VpnScreen()
                Screen.DNS -> DnsScreen()
            }
        }
        if (custom != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize().background(Color.Black),
                factory = { c ->
                    FrameLayout(c).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        (custom.parent as? ViewGroup)?.removeView(custom)
                        addView(custom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    }
                },
            )
        }
    }

    if (Browser.storageAsk) {
        AlertDialog(
            onDismissRequest = { Browser.storageAsk = false },
            title = { Text("Allow file access") },
            text = { Text("Shadow Browser needs permission to save downloads into your folders. Tap Allow, then switch on \"Allow access to manage all files\".") },
            confirmButton = {
                TextButton(onClick = {
                    Browser.storageAsk = false
                    try {
                        act.startActivity(Perm.settingsIntent(act))
                    } catch (e: Exception) {
                        act.askAndroidPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)) { }
                    }
                }) { Text("Allow") }
            },
            dismissButton = { TextButton(onClick = { Browser.storageAsk = false }) { Text("Later") } },
        )
    }
    Browser.translateAsk?.let { t -> TranslateDialog(t) { Browser.translateAsk = null } }
    Browser.dlAsk?.let { DlAskDialog(it) { Browser.dlAsk = null } }
    Browser.openAsk?.let { OpenAskDialog(it) { Browser.openAsk = null } }
    Browser.ctxHit?.let { CtxMenu(it) { Browser.ctxHit = null } }
    if (Browser.addTorrent) AddTorrentDialog()
}

@Composable
fun AddTorrentDialog() {
    val act = LocalContext.current as MainActivity
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { Browser.addTorrent = false },
        title = { Text("Add torrent") },
        text = {
            Column {
                Text("Paste a magnet link or the address of a .torrent file.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text("magnet:?xt=... or https://...torrent") })
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = {
                    Browser.addTorrent = false
                    act.pickTorrent()
                }) { Text("Choose a .torrent file") }
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = {
                Browser.checkStorage()
                Downloads.enqueueTorrent(text.trim(), null)
                Browser.addTorrent = false
                Browser.screen = Screen.DOWNLOADS
            }) { Text("Download") }
        },
        dismissButton = { TextButton(onClick = { Browser.addTorrent = false }) { Text("Cancel") } },
    )
}

@Composable
fun BrowserScreen() {
    val tab = Browser.current() ?: return
    var focused by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(TextFieldValue("")) }
    val cs = MaterialTheme.colorScheme
    val focusMgr = LocalFocusManager.current
    // Back closes the address suggestions first (stays on the page), instead of going back or closing the app.
    BackHandler(enabled = focused) {
        focused = false
        focusMgr.clearFocus()
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(tab, focused, { focused = it }, text) { text = it }
        if (tab.loading && tab.progress in 1..99) {
            LinearProgressIndicator(progress = { tab.progress / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp))
        } else {
            Spacer(Modifier.height(2.dp))
        }
        if (Browser.findOpen) FindBar(tab)
        var area by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
        Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { area = it }) {
            if (focused) {
                Suggestions(tab, text.text) {
                    focused = false
                    Browser.go(tab, it)
                }
            } else if (tab.url.isBlank()) {
                HomePage(tab)
            } else {
                WebHost(tab)
            }
            if (!focused && Prefs.s.downloaderOn && tab.url.isNotBlank()) {
                DownloadFab(tab, Modifier.align(Alignment.BottomEnd).padding(16.dp).dragFab("dl", area, true))
            }
            if (!focused && tab.showForward && tab.canForward && tab.url.isNotBlank()) {
                SmallFloatingActionButton(
                    onClick = { tab.webView?.goForward(); tab.showForward = false },
                    modifier = Modifier.align(Alignment.BottomStart).padding(16.dp).dragFab("fwd", area, false),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Go forward to the page you just left")
                }
            }
        }
        if (Browser.grabOpen) GrabSheet(tab) { Browser.grabOpen = false }
    }
}

@Composable
fun WebHost(tab: Tab) {
    key(tab.id) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> FrameLayout(ctx) },
            update = { frame ->
                val wv = Browser.ensureWeb(tab)
                if (wv.parent !== frame) {
                    (wv.parent as? ViewGroup)?.removeView(wv)
                    frame.removeAllViews()
                    frame.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            },
            onRelease = { frame -> frame.removeAllViews() },
        )
    }
}

@Composable
fun TopBar(tab: Tab, focused: Boolean, setFocused: (Boolean) -> Unit, text: TextFieldValue, setText: (TextFieldValue) -> Unit) {
    val act = LocalContext.current as MainActivity
    val fm = LocalFocusManager.current
    val fr = remember { FocusRequester() }
    var menu by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme

    LaunchedEffect(Browser.focusOmni) {
        if (Browser.focusOmni) {
            Browser.focusOmni = false
            try {
                fr.requestFocus()
            } catch (e: Exception) {
            }
        }
    }

    fun submit() {
        val t = text.text
        fm.clearFocus()
        setFocused(false)
        if (t.isNotBlank()) Browser.go(tab, t)
    }

    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (tab.incognito) cs.primaryContainer else cs.surfaceContainerHigh,
            modifier = Modifier.weight(1f).height(44.dp),
        ) {
            Row(Modifier.padding(start = 14.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    when {
                        tab.incognito -> Icons.Filled.VisibilityOff
                        tab.url.startsWith("https") -> Icons.Filled.Lock
                        tab.url.isBlank() -> Icons.Filled.Search
                        else -> Icons.Filled.Info
                    },
                    contentDescription = null, modifier = Modifier.size(16.dp), tint = cs.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    val shown = if (focused) text else TextFieldValue(if (tab.url.isBlank()) "" else displayUrl(tab.url))
                    if (shown.text.isEmpty()) {
                        Text(if (tab.incognito) "Incognito - search or type URL" else "Search or type web address", color = cs.onSurfaceVariant, fontSize = 15.sp, maxLines = 1)
                    }
                    BasicTextField(
                        value = shown,
                        onValueChange = { if (focused) setText(it) },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = cs.onSurface, fontSize = 15.sp),
                        cursorBrush = SolidColor(cs.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submit() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(fr).onFocusChanged {
                            if (it.isFocused && !focused) {
                                setFocused(true)
                                setText(TextFieldValue(tab.url, TextRange(0, tab.url.length)))
                            } else if (!it.isFocused && focused) {
                                setFocused(false)
                            }
                        },
                    )
                }
                if (focused && text.text.isNotEmpty()) {
                    IconButton(onClick = { setText(TextFieldValue("")) }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear", modifier = Modifier.size(20.dp))
                    }
                } else if (tab.url.isNotBlank()) {
                    IconButton(
                        onClick = { if (tab.loading) tab.webView?.stopLoading() else tab.webView?.reload() },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(if (tab.loading) Icons.Filled.Close else Icons.Filled.Refresh, contentDescription = "Reload", modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        NetIcon(Icons.Filled.Security, "VPN", Vpn.active != null,
            onTap = {
                if (Vpn.active != null) Thread { Vpn.disconnect(act) }.start() else Browser.screen = Screen.VPN
            },
            onHold = { Browser.screen = Screen.VPN })
        NetIcon(Icons.Filled.Dns, "DNS", Prefs.s.dnsOn,
            onTap = {
                if (Prefs.s.dnsOn) {
                    Prefs.update { it.copy(dnsOn = false) }
                    AppDns.clearCache()
                    AppProxy.apply()
                } else {
                    Browser.screen = Screen.DNS
                }
            },
            onHold = { Browser.screen = Screen.DNS })
        Spacer(Modifier.width(4.dp))
        Box(
            Modifier.size(32.dp).border(BorderStroke(1.dp, cs.onSurface.copy(alpha = 0.2f)), RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp))
                .clickable {
                    Browser.current()?.let { captureThumb(it) }
                    Browser.screen = Screen.TABS
                },
            contentAlignment = Alignment.Center,
        ) {
            Text("${Browser.tabs.size}", fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 12.sp)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Menu") }
            BrowserMenu(tab, menu) { menu = false }
        }
    }
}

fun displayUrl(u: String): String {
    val h = hostOf(u)
    return if (u.startsWith("http")) h else u
}

@Composable
fun BrowserMenu(tab: Tab, open: Boolean, close: () -> Unit) {
    val ctx = LocalContext.current
    val bms by Store.bookmarks.collectAsState()
    val isBm = tab.url.isNotBlank() && bms.any { it.url == tab.url }

    DropdownMenu(expanded = open, onDismissRequest = close) {
        Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            IconButton(enabled = tab.canForward, onClick = { tab.webView?.goForward(); close() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Forward")
            }
            IconButton(enabled = tab.url.isNotBlank(), onClick = { Store.toggleBookmark(tab.title, tab.url); close() }) {
                Icon(if (isBm) Icons.Filled.Star else Icons.Filled.StarBorder, contentDescription = "Bookmark")
            }
            IconButton(onClick = { Browser.screen = Screen.DOWNLOADS; close() }) {
                Icon(Icons.Filled.Download, contentDescription = "Downloads")
            }
            IconButton(enabled = tab.url.isNotBlank(), onClick = { tab.webView?.reload(); close() }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Reload")
            }
        }
        HorizontalDivider()
        DropdownMenuItem(text = { Text("New tab") }, onClick = { Browser.newTab(); close() })
        DropdownMenuItem(text = { Text("New incognito tab") }, onClick = { Browser.newTab(null, true); close() })
        DropdownMenuItem(text = { Text("Downloads") }, onClick = { Browser.screen = Screen.DOWNLOADS; close() })
        DropdownMenuItem(text = { Text("Bookmarks") }, onClick = { Browser.screen = Screen.BOOKMARKS; close() })
        DropdownMenuItem(text = { Text("History") }, onClick = { Browser.screen = Screen.HISTORY; close() })
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("Downloader") },
            trailingIcon = { Checkbox(checked = Prefs.s.downloaderOn, onCheckedChange = null) },
            onClick = {
                Prefs.update { it.copy(downloaderOn = !it.downloaderOn) }
                if (Prefs.s.downloaderOn) tab.webView?.reload()
                close()
            },
        )
        DropdownMenuItem(text = { Text("Add torrent or magnet") }, onClick = { Browser.addTorrent = true; close() })
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("Find in page") },
            enabled = tab.url.isNotBlank(),
            onClick = { Browser.findOpen = true; close() },
        )
        DropdownMenuItem(
            text = { Text("Desktop site") },
            enabled = tab.url.isNotBlank(),
            trailingIcon = { Checkbox(checked = tab.desktop, onCheckedChange = null) },
            onClick = {
                tab.desktop = !tab.desktop
                applyUa(tab)
                tab.webView?.reload()
                close()
            },
        )
        val translated = Browser.isTranslated(tab)
        DropdownMenuItem(
            text = { Text("Translate…") },
            enabled = tab.url.isNotBlank(),
            onClick = { Browser.translateAsk = tab; close() },
        )
        DropdownMenuItem(
            text = { Text("Show original") },
            enabled = translated,
            onClick = { Browser.showOriginal(tab); close() },
        )
        DropdownMenuItem(
            text = { Text("Share") },
            enabled = tab.url.isNotBlank(),
            onClick = {
                val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, tab.url)
                ctx.startActivity(Intent.createChooser(i, "Share page").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                close()
            },
        )
        HorizontalDivider()
        DropdownMenuItem(text = { Text("Settings") }, onClick = { Browser.screen = Screen.SETTINGS; close() })
    }
}

@Composable
fun FindBar(tab: Tab) {
    var q by remember { mutableStateOf("") }
    val w = tab.webView
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = q,
            onValueChange = {
                q = it
                if (it.isEmpty()) w?.clearMatches() else w?.findAllAsync(it)
            },
            singleLine = true,
            placeholder = { Text("Find in page") },
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { w?.findNext(false) }) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Previous") }
        IconButton(onClick = { w?.findNext(true) }) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Next") }
        IconButton(onClick = {
            Browser.findOpen = false
            w?.clearMatches()
        }) { Icon(Icons.Filled.Close, contentDescription = "Close") }
    }
}

@Composable
fun Suggestions(tab: Tab, query: String, onPick: (String) -> Unit) {
    val bms by Store.bookmarks.collectAsState()
    val hist by Store.history.collectAsState()
    val q = query.trim()
    val list = remember(q, bms, hist) {
        if (q.isEmpty() || q == tab.url) {
            (bms.take(4) + hist.take(8)).distinctBy { it.url }
        } else {
            (bms + hist).filter { it.url.contains(q, true) || it.title.contains(q, true) }.distinctBy { it.url }.take(8)
        }
    }
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (q.isNotEmpty() && q != tab.url) {
            item {
                val isUrl = Browser.resolve(q).let { !it.contains("search?q=") && !it.contains("?q=") }
                SuggestRow(if (isUrl) "Go to $q" else "Search for \"$q\"", Browser.resolve(q), true) { onPick(q) }
            }
        }
        items(list) { p -> SuggestRow(p.title.ifBlank { p.url }, p.url, false) { onPick(p.url) } }
    }
}

@Composable
private fun SuggestRow(title: String, sub: String, search: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (search) Icons.Filled.Search else Icons.Filled.Public, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!search) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Lets a floating button be dragged anywhere inside [area]; the spot is remembered. */
@Composable
fun Modifier.dragFab(key: String, area: androidx.compose.ui.unit.IntSize, endAnchored: Boolean): Modifier {
    val s = with(androidx.compose.ui.platform.LocalDensity.current) { 88.dp.toPx() }
    var off by remember(key) { mutableStateOf(Prefs.fabPos(key)) }
    fun clamp(o: androidx.compose.ui.geometry.Offset): androidx.compose.ui.geometry.Offset {
        val w = (area.width - s).coerceAtLeast(0f)
        val h = (area.height - s).coerceAtLeast(0f)
        val x = if (endAnchored) o.x.coerceIn(-w, 0f) else o.x.coerceIn(0f, w)
        return androidx.compose.ui.geometry.Offset(x, o.y.coerceIn(-h, 0f))
    }
    return this
        .offset { clamp(off).let { androidx.compose.ui.unit.IntOffset(it.x.toInt(), it.y.toInt()) } }
        .pointerInput(key, area) {
            detectDragGestures(onDragEnd = { Prefs.saveFabPos(key, clamp(off)) }) { change, drag ->
                change.consume()
                off = clamp(off + drag)
            }
        }
}

@Composable
fun DownloadFab(tab: Tab, modifier: Modifier) {
    val n = tab.media.size
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.size(48.dp)) {
        Box(
            Modifier.fillMaxSize().clip(shape).background(cs.surfaceContainerHigh)
                .border(BorderStroke(1.dp, cs.onSurface.copy(alpha = 0.12f)), shape)
                .clickable { Browser.grabOpen = true },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Download, contentDescription = "Download from this page", modifier = Modifier.size(20.dp),
                tint = if (n > 0) cs.onSurface else cs.onSurfaceVariant,
            )
        }
        if (n > 0) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(6.dp, (-6).dp).defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                    .clip(RoundedCornerShape(6.dp)).background(cs.onSurface).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (n > 99) "99+" else "$n", fontSize = 11.sp, color = cs.background,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                )
            }
        }
    }
}

private data class Tile(val name: String, val url: String)

@Composable
private fun ShortcutDialog(cur: Page?, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf(cur?.title ?: "") }
    var url by remember { mutableStateOf(cur?.url ?: "https://") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (cur == null) "Add shortcut" else "Edit shortcut") },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url, onValueChange = { url = it }, label = { Text("Website address") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                var u = url.trim()
                if (u.isNotBlank() && !u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
                if (u.length > 8) onSave(name.trim().ifBlank { hostOf(u).removePrefix("www.") }, u)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HomePage(tab: Tab) {
    val cs = MaterialTheme.colorScheme
    val shortcuts by Store.shortcuts.collectAsState()
    val upd by Updater.state.collectAsState()
    var editing by remember { mutableStateOf<Int?>(null) } // index in the list, or -1 to add
    var menuFor by remember { mutableStateOf<Int?>(null) }
    val tiles = remember(shortcuts) { shortcuts.mapIndexed { i, p -> i to Tile(p.title, p.url) } + (-1 to Tile("Add", "")) }
    editing?.let { i ->
        val cur = if (i >= 0) Store.shortcuts.value.getOrNull(i) else null
        ShortcutDialog(cur, onDismiss = { editing = null }) { name, url ->
            val l = Store.shortcuts.value
            Store.setShortcuts(if (cur != null) l.mapIndexed { k, p -> if (k == i) Page(name, url) else p } else l + Page(name, url))
            editing = null
        }
    }
    LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        item {
            Spacer(Modifier.height(28.dp))
            if (!tab.incognito) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(R.drawable.shadow_logo),
                    contentDescription = "Shadow Browser",
                    modifier = Modifier.size(96.dp).clip(RoundedCornerShape(22.dp)),
                )
                Spacer(Modifier.height(10.dp))
            }
            Text(if (tab.incognito) "Incognito" else "Shadow Browser", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = cs.primary)
            Text(
                if (tab.incognito) "Pages you open here are not saved in history." else "Fast browsing with a built-in downloader",
                color = cs.onSurfaceVariant, fontSize = 13.sp,
            )
            Spacer(Modifier.height(20.dp))
            val homeAct = LocalContext.current as MainActivity
            Surface(
                shape = RoundedCornerShape(30.dp), color = cs.surfaceVariant,
                border = BorderStroke(1.dp, cs.outline),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(56.dp).clickable { Browser.focusOmni = true },
            ) {
                Row(Modifier.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = cs.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text("Search or type web address", color = cs.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1)
                    IconButton(onClick = { homeAct.voiceSearch { q -> Browser.go(tab, q) } }) {
                        Icon(Icons.Filled.Mic, contentDescription = "Voice search", tint = cs.primary)
                    }
                    IconButton(onClick = { Browser.go(tab, "https://lens.google.com/") }) {
                        Icon(Icons.Filled.PhotoCamera, contentDescription = "Search with Google Lens", tint = cs.primary)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
        items(tiles.chunked(4)) { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { (idx, t) ->
                    Box {
                        Column(
                            Modifier.width(78.dp).clip(RoundedCornerShape(12.dp)).combinedClickable(
                                onClick = { if (idx < 0) editing = -1 else Browser.go(tab, t.url) },
                                onLongClick = { if (idx >= 0) menuFor = idx },
                            ).padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.size(52.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                                if (idx < 0) {
                                    Icon(Icons.Filled.Add, contentDescription = "Add shortcut", tint = cs.onPrimaryContainer)
                                } else {
                                    val letter: @Composable () -> Unit = {
                                        Text(t.name.take(1).uppercase(), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = cs.onPrimaryContainer)
                                    }
                                    coil.compose.SubcomposeAsyncImage(
                                        model = "https://www.google.com/s2/favicons?domain=${hostOf(t.url)}&sz=128",
                                        contentDescription = t.name,
                                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(6.dp)),
                                        loading = { letter() },
                                        error = { letter() },
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                        }
                        DropdownMenu(expanded = menuFor == idx && idx >= 0, onDismissRequest = { menuFor = null }) {
                            DropdownMenuItem(text = { Text("Edit") }, onClick = { editing = idx; menuFor = null })
                            DropdownMenuItem(text = { Text("Remove") }, onClick = {
                                Store.setShortcuts(Store.shortcuts.value.filterIndexed { i, _ -> i != idx })
                                menuFor = null
                            })
                        }
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.width(78.dp)) }
            }
        }
        item {
            Spacer(Modifier.height(20.dp))
            if (!Prefs.s.downloaderOn) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Downloader is off", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Turn it on to save videos and images from any website, including YouTube, Instagram and TikTok.",
                            fontSize = 13.sp, color = cs.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { Prefs.update { it.copy(downloaderOn = true) } }) { Text("Turn on") }
                    }
                }
            }
            upd.info?.let { info ->
                Spacer(Modifier.height(12.dp))
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    colors = CardDefaults.cardColors(containerColor = cs.primaryContainer),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Update available", fontWeight = FontWeight.SemiBold, color = cs.onPrimaryContainer)
                            Text("Version ${info.name}", fontSize = 13.sp, color = cs.onPrimaryContainer)
                        }
                        Button(onClick = { Browser.screen = Screen.SETTINGS }) { Text("Update") }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Small round button next to the address bar: dim when off, bright when on. Tap a bright one to switch it off. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun NetIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, on: Boolean, onTap: () -> Unit, onHold: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
            .background(if (on) cs.primaryContainer else Color.Transparent)
            .combinedClickable(onClick = onTap, onLongClick = onHold),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = if (on) "$name is on. Tap to turn off" else "$name is off. Tap to set up",
            tint = if (on) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.size(20.dp),
        )
    }
}

private val TRANSLATE_LANGS = listOf(
    "ms" to "Bahasa Melayu", "en" to "English", "id" to "Bahasa Indonesia", "zh-CN" to "中文 (简体)",
    "zh-TW" to "中文 (繁體)", "ja" to "日本語", "ko" to "한국어", "ar" to "العربية", "th" to "ไทย",
    "vi" to "Tiếng Việt", "hi" to "हिन्दी", "es" to "Español", "fr" to "Français", "de" to "Deutsch", "ru" to "Русский",
)

@Composable
fun TranslateDialog(tab: Tab, onDismiss: () -> Unit) {
    val last = remember { Prefs.translateLang }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Translate this page to") },
        text = {
            LazyColumn {
                items(TRANSLATE_LANGS) { (code, name) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { Browser.translate(tab, code); onDismiss() }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name, modifier = Modifier.weight(1f), fontWeight = if (code == last) FontWeight.Bold else FontWeight.Normal)
                        if (code == last) Text("last used", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
