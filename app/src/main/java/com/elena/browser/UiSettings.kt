package com.elena.browser

import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private fun openSys(ctx: Context, i: Intent) {
    try {
        ctx.startActivity(i)
    } catch (e: Exception) {
        try {
            ctx.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e2: Exception) {
            toast("Open Android Settings > Apps > Shadow Browser")
        }
    }
}

@Composable
internal fun Section(title: String) {
    Text(title, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp))
}

@Composable
internal fun SwitchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            if (sub != null) Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
internal fun ClickRow(title: String, sub: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, fontSize = 15.sp)
        if (sub != null) Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val s = Prefs.s
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val ytVersion by YtCore.version.collectAsState()
    val ytState by YtCore.state.collectAsState()
    val ytUpdating by YtCore.updating.collectAsState()
    val upd by Updater.state.collectAsState()
    var ytMsg by remember { mutableStateOf<String?>(null) }
    var pickDest by remember { mutableStateOf(false) }
    var engineDialog by remember { mutableStateOf(false) }
    var homeDialog by remember { mutableStateOf(false) }
    var clearDialog by remember { mutableStateOf(false) }
    var permTick by remember { mutableStateOf(0) }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) permTick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    Column(Modifier.fillMaxSize()) {
        TopTitle("Settings", { Browser.screen = Screen.BROWSER })
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Section("Downloader")
                SwitchRow(
                    "Enable downloader",
                    "Shows a download button on pages. Saves videos and images from any website, including YouTube, Instagram and TikTok.",
                    s.downloaderOn,
                ) { v ->
                    Prefs.update { it.copy(downloaderOn = v) }
                    if (v) {
                        Browser.checkStorage()
                        Browser.current()?.webView?.reload()
                    }
                }
                SwitchRow(
                    "Use my logged-in sessions",
                    "Lets the downloader use the logins you made in this browser (needed for login-only posts).",
                    s.useCookies,
                ) { v -> Prefs.update { it.copy(useCookies = v) } }
                ClickRow("Save downloads to", s.dest.label()) { pickDest = true }
                SwitchRow(
                    "Keep a copy on this phone",
                    "When a download is sent to a paired phone, also keep it in the ElenaBrowser folder here.",
                    s.keepLocalCopy,
                ) { v -> Prefs.update { it.copy(keepLocalCopy = v) } }
                SwitchRow("Download only on Wi-Fi", "Downloads wait until Wi-Fi is available.", s.wifiOnly) { v ->
                    Prefs.update { it.copy(wifiOnly = v) }
                    if (!v) Engine.kick()
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Downloads at the same time", fontSize = 15.sp)
                        Text("Others wait in the queue", fontSize = 12.sp, color = cs.onSurfaceVariant)
                    }
                    IconButton(onClick = { Prefs.update { it.copy(maxActive = (it.maxActive - 1).coerceAtLeast(1)) } }) { Icon(Icons.Filled.Remove, contentDescription = "Less") }
                    Text("${s.maxActive}", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    IconButton(onClick = {
                        Prefs.update { it.copy(maxActive = (it.maxActive + 1).coerceAtMost(6)) }
                        Engine.kick()
                    }) { Icon(Icons.Filled.Add, contentDescription = "More") }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("Downloader engine (yt-dlp)", fontSize = 15.sp)
                    Text(
                        if (YtCore.ready) "Version ${ytVersion ?: "unknown"}" else ytState,
                        fontSize = 12.sp, color = cs.onSurfaceVariant,
                    )
                    Text(
                        "Websites change often. If a site stops working, update the engine. It also updates itself every few days.",
                        fontSize = 12.sp, color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(enabled = !ytUpdating && YtCore.ready, onClick = {
                            ytMsg = null
                            scope.launch { ytMsg = YtCore.update(ctx) }
                        }) { Text("Update engine") }
                        if (ytUpdating) {
                            Spacer(Modifier.width(12.dp))
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                    ytMsg?.let { Text(it, fontSize = 12.sp, color = cs.primary) }
                }
                HorizontalDivider(Modifier.padding(top = 8.dp))

                Section("Permissions")
                Text(
                    "Switch these on so downloads work properly. Tap a switch to open the Android screen, then come back.",
                    fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp),
                )
                key(permTick) {
                    SwitchRow("Access to files", "Save downloads into your folders and send them to other phones.", Perm.hasStorage(ctx)) {
                        Browser.storageAsk = true
                    }
                    SwitchRow("Notifications", "Show download progress and when a download is finished.", Perm.hasNotifications(ctx)) {
                        openSys(ctx, Perm.notificationIntent(ctx))
                    }
                    SwitchRow("No battery limit", "Lets long downloads keep going with the screen off.", Perm.unrestrictedBattery(ctx)) {
                        openSys(ctx, Perm.batteryIntent())
                    }
                    SwitchRow("Install updates", "Lets Shadow Browser install its own updates.", Perm.canInstall(ctx)) {
                        openSys(ctx, Perm.installIntent(ctx))
                    }
                }
                HorizontalDivider(Modifier.padding(top = 8.dp))

                Section("Browser")
                ClickRow(
                    "Search engine",
                    when (s.engine) { "duck" -> "DuckDuckGo"; "bing" -> "Bing"; "brave" -> "Brave Search"; else -> "Google" },
                ) { engineDialog = true }
                ClickRow("Homepage", s.homepage.ifBlank { "New tab page" }) { homeDialog = true }
                SwitchRow("Desktop site by default", null, s.desktopDefault) { v -> Prefs.update { it.copy(desktopDefault = v) } }
                SwitchRow("JavaScript", "Turn off only if a page misbehaves. Applies to new tabs.", s.js) { v -> Prefs.update { it.copy(js = v) } }
                SwitchRow("Block pop-ups", "Applies to new tabs.", s.blockPopups) { v -> Prefs.update { it.copy(blockPopups = v) } }
                SwitchRow("Block ads and trackers", "Stops known ad networks from loading. Applies to new pages.", s.blockAds) { v -> Prefs.update { it.copy(blockAds = v) } }
                ClickRow(
                    "Open finished downloads with",
                    when (s.openWith) { "explorer" -> "Shadow Explorer viewer"; "other" -> "Another app (you choose)"; else -> "Ask each time" },
                ) {
                    val next = when (s.openWith) { "ask" -> "explorer"; "explorer" -> "other"; else -> "ask" }
                    Prefs.update { it.copy(openWith = next) }
                }
                SwitchRow("Ask where to download", "Each time you download a file, choose this phone or a paired phone that downloads it for you.", s.askWhere) { v -> Prefs.update { it.copy(askWhere = v) } }
                SwitchRow("Stop pages opening other apps", "A tap on a page can only open a new tab, never jump to another app or store.", s.blockAppJumps) { v -> Prefs.update { it.copy(blockAppJumps = v) } }
                SwitchRow("Third-party cookies", "Applies to new tabs.", s.thirdPartyCookies) { v -> Prefs.update { it.copy(thirdPartyCookies = v) } }
                ClickRow("Clear browsing data", "History, cookies and cache") { clearDialog = true }
                ClickRow("Make Shadow Browser your default browser", null) {
                    try {
                        ctx.startActivity(Intent(AndroidSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: Exception) {
                        toast("Open Android Settings > Apps > Default apps")
                    }
                }
                HorizontalDivider(Modifier.padding(top = 8.dp))

                Section("Help")
                ClickRow("Share log", "Send the log to Elena when something goes wrong") { AppLog.share(ctx) }
                ClickRow("Clear log", "Start with an empty log before you try again") {
                    AppLog.clear()
                    toast("Log cleared")
                }
                HorizontalDivider(Modifier.padding(top = 8.dp))

                Section("About and updates")
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.foundation.Image(
                            painter = androidx.compose.ui.res.painterResource(R.drawable.shadow_logo),
                            contentDescription = null,
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text("Shadow Browser ${BuildConfig.VERSION_NAME}", fontSize = 15.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    Spacer(Modifier.height(6.dp))
                    when {
                        upd.downloading -> {
                            Text("Downloading update...", fontSize = 13.sp)
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(progress = { upd.progress }, modifier = Modifier.fillMaxWidth())
                        }
                        upd.info != null -> {
                            Text("Version ${upd.info!!.name} is available", fontSize = 13.sp, color = cs.primary)
                            Spacer(Modifier.height(6.dp))
                            Button(onClick = { Updater.downloadAndInstall(ctx) }) { Text("Update now") }
                        }
                        upd.checking -> Text("Checking for updates...", fontSize = 13.sp)
                        else -> {
                            Text(upd.error ?: if (upd.upToDate) "You have the latest version" else "Not checked yet", fontSize = 13.sp, color = if (upd.error != null) cs.error else cs.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(onClick = { Updater.check(true) }) { Text("Check for updates") }
                        }
                    }
                    upd.error?.let { if (upd.info != null || upd.downloading) Text(it, fontSize = 12.sp, color = cs.error) }
                    Spacer(Modifier.height(6.dp))
                    Text("Updates are also listed in ElenaInstaller.", fontSize = 12.sp, color = cs.onSurfaceVariant)
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    if (pickDest) {
        DestPicker(s.dest, { pickDest = false }) { d ->
            Prefs.update { it.copy(dest = d) }
            pickDest = false
        }
    }
    if (engineDialog) {
        val opts = listOf("google" to "Google", "duck" to "DuckDuckGo", "bing" to "Bing", "brave" to "Brave Search")
        AlertDialog(
            onDismissRequest = { engineDialog = false },
            title = { Text("Search engine") },
            text = {
                Column {
                    opts.forEach { (k, n) ->
                        Row(Modifier.fillMaxWidth().clickable {
                            Prefs.update { it.copy(engine = k) }
                            engineDialog = false
                        }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = s.engine == k, onClick = null)
                            Spacer(Modifier.width(10.dp))
                            Text(n, modifier = Modifier.padding(vertical = 12.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { engineDialog = false }) { Text("Close") } },
        )
    }
    if (homeDialog) {
        var t by remember { mutableStateOf(s.homepage) }
        AlertDialog(
            onDismissRequest = { homeDialog = false },
            title = { Text("Homepage") },
            text = {
                Column {
                    Text("Leave empty to open the New tab page.", fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = t, onValueChange = { t = it }, singleLine = true, label = { Text("https://...") })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Prefs.update { it.copy(homepage = t.trim()) }
                    homeDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { homeDialog = false }) { Text("Cancel") } },
        )
    }
    if (clearDialog) {
        var h by remember { mutableStateOf(true) }
        var c by remember { mutableStateOf(true) }
        var k by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { clearDialog = false },
            title = { Text("Clear browsing data") },
            text = {
                Column {
                    Row(Modifier.clickable { h = !h }, verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = h, onCheckedChange = { h = it }); Text("Browsing history") }
                    Row(Modifier.clickable { c = !c }, verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = c, onCheckedChange = { c = it }); Text("Cookies and site data (signs you out)") }
                    Row(Modifier.clickable { k = !k }, verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = k, onCheckedChange = { k = it }); Text("Cached images and files") }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (h) Store.clearHistory()
                    if (c) {
                        CookieManager.getInstance().removeAllCookies(null)
                        WebStorage.getInstance().deleteAllData()
                    }
                    if (k) Browser.tabs.forEach { it.webView?.clearCache(true) }
                    clearDialog = false
                    toast("Cleared")
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { clearDialog = false }) { Text("Cancel") } },
        )
    }
}
