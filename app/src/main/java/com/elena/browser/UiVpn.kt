package com.elena.browser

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

@Composable
fun VpnScreen() {
    val ctx = LocalContext.current
    val act = ctx as MainActivity
    val cs = MaterialTheme.colorScheme
    val s = Prefs.s
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var msg by remember { mutableStateOf<Pair<String, String>?>(null) }
    val active = Vpn.active
    val files = remember(tick, active) { Vpn.configs(ctx) }

    fun run(label: String, work: suspend () -> String?) {
        if (Vpn.busy) return
        act.askVpn { ok ->
            if (!ok) {
                msg = "VPN" to "The VPN permission was not granted. It is needed once, and it only covers this app."
                return@askVpn
            }
            scope.launch {
                Vpn.busy = true
                Vpn.status = label
                val err = withContext(Dispatchers.IO) { work() }
                Vpn.busy = false
                Vpn.status = ""
                if (err != null) msg = "VPN" to err
                tick++
            }
        }
    }

    fun connect(name: String) = run("Connecting...") { Vpn.connectChecked(ctx, name) }
    fun connectBest() = run("Measuring servers...") { Vpn.connectBest(ctx) { t -> Vpn.status = t } }

    Column(Modifier.fillMaxSize()) {
        TopTitle("VPN (this app only)", { Browser.screen = Screen.BROWSER })
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Card(
                    Modifier.fillMaxWidth().padding(16.dp),
                    colors = CardDefaults.cardColors(containerColor = if (active != null) cs.primaryContainer else cs.surfaceContainer),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Security, contentDescription = null, tint = if (active != null) cs.primary else cs.onSurfaceVariant)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (active != null) "Connected: ${active.removeSuffix(".conf")}" else "Not connected",
                                fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                            )
                            Text(
                                "Covers pages and downloads of Shadow Browser only. The rest of the phone is not affected.",
                                fontSize = 12.sp, color = cs.onSurfaceVariant,
                            )
                        }
                    }
                    if (Vpn.busy) {
                        Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(Vpn.status, fontSize = 13.sp)
                        }
                    } else if (active != null) {
                        OutlinedButton(
                            onClick = { Thread { Vpn.disconnect(ctx) }.start() },
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                        ) { Text("Turn VPN off") }
                    }
                }
                Button(
                    onClick = { connectBest() }, enabled = !Vpn.busy && files.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) { Text("Connect to the best server") }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Best = the server with the fastest answer among your imported servers. If it does not answer, the next one is tried.",
                    fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp),
                )
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            Vpn.busy = true
                            Vpn.status = "Testing servers..."
                            withContext(Dispatchers.IO) { Vpn.ranked(ctx) }
                            Vpn.busy = false
                            Vpn.status = ""
                            tick++
                        }
                    },
                    enabled = !Vpn.busy && files.isNotEmpty(),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) { Text("Test all servers (ping)") }
                HorizontalDivider()
                Section("Servers")
                if (files.isEmpty()) {
                    Text(
                        "No servers yet. Import a WireGuard .conf file below.",
                        fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            items(files.sortedBy { Vpn.pings[it.name]?.takeIf { p -> p >= 0 } ?: Int.MAX_VALUE }, key = { it.name }) { f ->
                val on = active == f.name
                val pg = Vpn.pings[f.name]
                val pt = when {
                    pg == null -> ""
                    pg < 0 -> "  -  no answer"
                    else -> "  -  $pg ms"
                }
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !Vpn.busy) {
                        if (on) Thread { Vpn.disconnect(ctx) }.start() else connect(f.name)
                    }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name.removeSuffix(".conf"), fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                        Text(
                            (if (on) "Connected. Tap to disconnect" else "Tap to connect") + pt,
                            fontSize = 12.sp, color = if (on) cs.primary else cs.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = {
                        Vpn.remove(ctx, f.name)
                        tick++
                    }) { Icon(Icons.Filled.Delete, contentDescription = "Remove") }
                }
            }
            item {
                HorizontalDivider(Modifier.padding(top = 8.dp))
                Section("Add servers")
                ClickRow("Import a .conf file", "Choose the WireGuard file you saved on this phone") {
                    act.pickConf { name, text ->
                        val err = Vpn.save(ctx, name, text)
                        msg = "VPN" to (err ?: "Added. Tap it in the list to connect.")
                        tick++
                    }
                }
                ClickRow("Import from clipboard", "Copy the whole .conf text first") {
                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val t = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() ?: ""
                    if (t.isBlank()) {
                        msg = "VPN" to "The clipboard is empty."
                    } else {
                        val err = Vpn.save(ctx, "server-" + (System.currentTimeMillis() / 1000), t)
                        msg = "VPN" to (err ?: "Added. Tap it in the list to connect.")
                        tick++
                    }
                }
                ClickRow("Get free servers (Proton VPN)", "Opens the Proton page. Sign in, then Downloads > WireGuard configuration") {
                    Browser.newTab("https://account.protonvpn.com/downloads")
                    Browser.screen = Screen.BROWSER
                }
                HorizontalDivider(Modifier.padding(top = 8.dp))
                Section("Options")
                SwitchRow(
                    "Pick the best server automatically", "Used when the VPN starts by itself.", s.vpnBest,
                ) { v -> Prefs.update { it.copy(vpnBest = v) } }
                SwitchRow(
                    "Connect when the app opens", "Needs the VPN permission to be allowed once.", s.vpnAuto,
                ) { v -> Prefs.update { it.copy(vpnAuto = v) } }
                ClickRow("Check my IP address", "See the address websites see") {
                    scope.launch {
                        val ip = withContext(Dispatchers.IO) {
                            try {
                                Engine.http.newCall(Request.Builder().url("https://api.ipify.org").build()).execute().use { it.body?.string() }
                            } catch (e: Exception) {
                                null
                            }
                        }
                        msg = "Your IP address" to (ip ?: "Could not check. Is the internet on?")
                    }
                }
                ClickRow("How to get a config", "Free Proton account works") {
                    msg = "Get a WireGuard config" to
                        "1. Open account.protonvpn.com and sign in.\n2. Downloads > WireGuard configuration.\n" +
                        "3. Choose Android, pick a server, then Create and download.\n4. Come back here and tap Import a .conf file.\n\n" +
                        "Import a few servers (for example 2 or 3 countries) so the best one can be chosen. Free configs can stop working after a while: import new ones."
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    msg?.let { (t, m) ->
        AlertDialog(
            onDismissRequest = { msg = null },
            title = { Text(t) },
            text = { Text(m) },
            confirmButton = { TextButton(onClick = { msg = null }) { Text("OK") } },
        )
    }
}
