package com.elena.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DnsScreen() {
    val s = Prefs.s
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var custom by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    fun change(f: (Settings) -> Settings) {
        Prefs.update(f)
        AppDns.clearCache()
        AppProxy.apply()
    }

    Column(Modifier.fillMaxSize()) {
        TopTitle("DNS (this app only)", { Browser.screen = Screen.BROWSER })
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Text(
                    "Pages, downloads and updates of Shadow Browser look up websites with the DNS you choose here. The rest of the phone keeps its own DNS.",
                    fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(16.dp),
                )
                SwitchRow("Use in-app DNS", if (s.dnsOn) "On: using ${AppDns.preset()?.name ?: "your choice"}" else "Off: using the phone DNS", s.dnsOn) { v ->
                    change { it.copy(dnsOn = v) }
                }
                SwitchRow(
                    "Encrypted (DNS-over-HTTPS)", "On: the internet provider cannot see or redirect lookups (recommended). Off: plain DNS on port 53.",
                    s.dnsDoh,
                ) { v -> change { it.copy(dnsDoh = v) } }
                HorizontalDivider(Modifier.padding(top = 8.dp))
                Section("DNS server")
            }
            item {
                AppDns.PRESETS.forEach { p ->
                    val sel = s.dnsPreset == p.id
                    val ips = if (p.id == "custom") s.dnsCustom.ifEmpty { "tap to enter" } else p.ips.joinToString(" / ")
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            if (p.id == "custom") custom = true else change { it.copy(dnsPreset = p.id, dnsOn = true) }
                        }.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = sel, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontSize = 15.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                            Text("$ips  -  ${p.note}", fontSize = 12.sp, color = cs.onSurfaceVariant)
                        }
                    }
                }
                OutlinedButton(
                    enabled = !testing,
                    onClick = {
                        testing = true
                        scope.launch {
                            val r = withContext(Dispatchers.IO) { AppDns.test() }
                            testing = false
                            result = r
                        }
                    },
                    modifier = Modifier.padding(16.dp),
                ) { Text(if (testing) "Testing..." else "Test DNS") }
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    if (custom) {
        var t by remember { mutableStateOf(s.dnsCustom) }
        AlertDialog(
            onDismissRequest = { custom = false },
            title = { Text("Custom DNS") },
            text = {
                Column {
                    Text("DNS server addresses, separated by commas. Example: 1.1.1.1, 8.8.8.8", fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = t, onValueChange = { t = it }, singleLine = true, label = { Text("1.1.1.1, 1.0.0.1") })
                }
            },
            confirmButton = {
                TextButton(enabled = t.isNotBlank(), onClick = {
                    change { it.copy(dnsCustom = t.trim(), dnsPreset = "custom", dnsOn = true, dnsDoh = false) }
                    custom = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { custom = false }) { Text("Cancel") } },
        )
    }
    result?.let { r ->
        AlertDialog(
            onDismissRequest = { result = null },
            title = { Text("DNS test (${AppDns.preset()?.name ?: "phone DNS"})") },
            text = { Text(r, fontSize = 13.sp) },
            confirmButton = { TextButton(onClick = { result = null }) { Text("OK") } },
        )
    }
}
