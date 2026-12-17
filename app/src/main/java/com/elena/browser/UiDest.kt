package com.elena.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Pick where downloads go: a folder on this phone, or a folder on a phone paired in Shadow Explorer. */
@Composable
fun DestPicker(initial: Dest, onDismiss: () -> Unit, onPick: (Dest) -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var peers by remember { mutableStateOf<List<Peer>>(emptyList()) }
    var peersErr by remember { mutableStateOf<String?>(null) }
    var device by remember { mutableStateOf(if (initial.isPeer) initial.peerId else "") }
    var path by remember { mutableStateOf(if (initial.isPeer) initial.peerDir else initial.localDir.ifEmpty { defaultDownloadDir() }) }
    var folders by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var newFolder by remember { mutableStateOf(false) }
    var roots by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try {
                peers = Peers.load(ctx)
            } catch (e: PeerException) {
                peersErr = e.message
            }
        }
    }

    val peer = peers.firstOrNull { it.id == device }

    LaunchedEffect(device, path, reload, peers) {
        err = null
        if (device.isNotEmpty() && peer == null) {
            folders = emptyList()
            return@LaunchedEffect
        }
        loading = true
        withContext(Dispatchers.IO) {
            try {
                if (peer == null && path.trimEnd('/') == "/storage") {
                    folders = storageRoots(ctx)
                } else if (peer == null) {
                    val d = File(path)
                    val l = d.listFiles()
                    if (l == null) {
                        folders = emptyList()
                        err = if (!Perm.hasStorage(ctx)) "Allow file access first (Settings > Downloader)." else "Cannot open this folder."
                    } else {
                        folders = l.filter { it.isDirectory && !it.name.startsWith(".") }.sortedBy { it.name.lowercase() }.map { Pair(it.name, it.path) }
                    }
                } else if (path.isEmpty()) {
                    val r = PeerClient.roots(peer)
                    roots = r.map { it.first }
                    folders = r.map { Pair(it.second, it.first) }
                } else {
                    folders = PeerClient.list(peer, path).filter { it.dir }.sortedBy { it.name.lowercase() }.map { Pair(it.name, it.path) }
                }
            } catch (e: Exception) {
                folders = emptyList()
                err = e.message ?: "Could not open the folder"
            }
        }
        loading = false
    }

    fun up() {
        if (peer == null) {
            val p = File(path).parent
            if (p != null && p.length >= "/storage".length) path = p
        } else {
            val p = path.trimEnd('/').substringBeforeLast('/', "")
            path = if (p.isEmpty() || path in roots) "" else p
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = cs.background) {
            Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Save downloads to", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = device.isEmpty(), onClick = {
                        device = ""
                        path = if (!initial.isPeer && initial.localDir.isNotEmpty()) initial.localDir else defaultDownloadDir()
                    }, label = { Text("This phone") })
                    peers.forEach { p ->
                        FilterChip(selected = device == p.id, onClick = {
                            device = p.id
                            path = if (initial.isPeer && initial.peerId == p.id) initial.peerDir else ""
                        }, label = { Text(p.name) })
                    }
                }
                if (peersErr != null) {
                    Text(
                        "To send downloads to another phone: $peersErr",
                        fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                } else if (peers.isEmpty()) {
                    Text(
                        "No paired phones yet. Pair them in Shadow Explorer and they will show up here.",
                        fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                HorizontalDivider(Modifier.padding(top = 8.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { up() }, enabled = !(peer != null && path.isEmpty())) { Icon(Icons.Filled.ArrowUpward, contentDescription = "Up") }
                    Text(
                        if (peer != null && path.isEmpty()) "Storage of ${peer.name}" else path, fontSize = 13.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { newFolder = true }, enabled = !(peer != null && path.isEmpty()) && !(peer == null && path.trimEnd('/') == "/storage")) {
                        Icon(Icons.Filled.CreateNewFolder, contentDescription = "New folder")
                    }
                }
                HorizontalDivider()
                Column(Modifier.weight(1f)) {
                    if (loading) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Loading...", fontSize = 13.sp)
                        }
                    }
                    err?.let { Text(it, color = cs.error, fontSize = 13.sp, modifier = Modifier.padding(16.dp)) }
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(folders, key = { it.second }) { f ->
                            Row(Modifier.fillMaxWidth().clickable { path = f.second }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Folder, contentDescription = null, tint = cs.primary)
                                Spacer(Modifier.width(12.dp))
                                Text(f.first, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                    Button(
                        enabled = !(peer != null && path.isEmpty()) && !(device.isNotEmpty() && peer == null) && !(peer == null && path.trimEnd('/') == "/storage"),
                        onClick = {
                            onPick(
                                if (peer == null) Dest("local", localDir = path)
                                else Dest("peer", peerId = peer.id, peerName = peer.name, peerDir = path),
                            )
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Use this folder") }
                }
            }
        }
    }

    if (newFolder) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newFolder = false },
            title = { Text("New folder") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Folder name") }) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    val n = safeName(name)
                    newFolder = false
                    val p = path
                    val pr = peer
                    Thread {
                        try {
                            if (pr == null) File(p, n).mkdirs() else PeerClient.mkdir(pr, p.trimEnd('/') + "/" + n)
                        } catch (e: Exception) {
                            toast("Could not create the folder: ${e.message}")
                        }
                        mainHandler.post { reload++ }
                    }.start()
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { newFolder = false }) { Text("Cancel") } },
        )
    }
}

/** "Download here or on a paired phone?" - shown when a direct download starts. */
@Composable
fun DlAskDialog(a: DlAsk, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var peers by remember { mutableStateOf<List<Peer>>(emptyList()) }
    var peersErr by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf<Dest?>(null) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try {
                peers = Peers.load(ctx)
            } catch (e: PeerException) {
                peersErr = e.message
            }
        }
        loaded = true
    }
    fun done(d: Dest) {
        if (d.isPeer) Browser.lastPeerDest = d
        onClose()
        a.go(d)
    }
    val cur = Prefs.s.dest
    val local = Dest("local", if (cur.isPeer) "" else cur.localDir, "", "", "")
    picker?.let { init ->
        DestPicker(init, { picker = null }) { d -> picker = null; done(d) }
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Download to") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(a.name, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                OutlinedButton(onClick = { done(local) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        Text("Download here")
                        Text(local.label().removePrefix("This phone: "), fontSize = 11.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
                if (!loaded) {
                    CircularProgressIndicator(Modifier.padding(8.dp))
                } else {
                    peers.forEach { p ->
                        val last = Browser.lastPeerDest?.takeIf { it.peerId == p.id } ?: cur.takeIf { it.isPeer && it.peerId == p.id }
                        OutlinedButton(
                            onClick = {
                                if (last != null) done(last) else picker = Dest("peer", "", p.id, p.name, "")
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Text("Download on ${p.name}")
                                Text(
                                    (last?.peerDir ?: "Choose a folder") + (if (a.streamy) "  -  this phone downloads it, then sends it there" else "  -  this phone does not download it"),
                                    fontSize = 11.sp, color = cs.onSurfaceVariant, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (last != null) {
                            TextButton(onClick = { picker = Dest("peer", "", p.id, p.name, last.peerDir) }) { Text("Other folder on ${p.name}", fontSize = 12.sp) }
                        }
                    }
                    if (peers.isEmpty()) Text(peersErr ?: "No paired phones yet. Pair phones in Shadow Explorer to download on another phone.", fontSize = 12.sp, color = cs.onSurfaceVariant)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
