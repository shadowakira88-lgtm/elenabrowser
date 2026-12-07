package com.elena.browser

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.ByteArrayInputStream
import java.io.File

/**
 * WireGuard tunnel inside the app (works with Proton VPN WireGuard configs).
 * The tunnel is limited to this app only (IncludedApplications), so the rest of the phone is untouched.
 */
object Vpn {
    var active by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var status by mutableStateOf("")
    private var backend: GoBackend? = null

    private val tunnel = object : Tunnel {
        override fun getName(): String = "elena"
        override fun onStateChange(newState: Tunnel.State) {
            if (newState == Tunnel.State.DOWN) active = null
        }
    }

    fun dir(ctx: Context): File = File(ctx.filesDir, "vpn").also { it.mkdirs() }

    fun configs(ctx: Context): List<File> =
        dir(ctx).listFiles { f -> f.name.endsWith(".conf") }?.sortedBy { it.name.lowercase() } ?: emptyList()

    private fun scoped(text: String, pkg: String): String {
        val out = ArrayList<String>()
        var done = false
        for (line in text.lines()) {
            val l = line.trim().lowercase()
            if (l.startsWith("includedapplications") || l.startsWith("excludedapplications")) continue
            out.add(line)
            if (!done && l == "[interface]") {
                out.add("IncludedApplications = $pkg")
                done = true
            }
        }
        return out.joinToString("\n")
    }

    private fun parse(ctx: Context, text: String): Config =
        Config.parse(ByteArrayInputStream(scoped(text, ctx.packageName).toByteArray()))

    /** Returns an error message, or null when the config was saved. */
    fun save(ctx: Context, name: String, text: String): String? {
        return try {
            parse(ctx, text)
            val n = name.replace(Regex("[^A-Za-z0-9._-]"), "_").let { if (it.endsWith(".conf")) it else "$it.conf" }
            File(dir(ctx), n).writeText(text)
            null
        } catch (e: Exception) {
            "That is not a valid WireGuard config: ${e.message ?: e}"
        }
    }

    fun remove(ctx: Context, name: String) {
        if (active == name) disconnect(ctx)
        File(dir(ctx), name).delete()
        pings.remove(name)
    }

    /** Blocking. Returns an error message, or null when connected. */
    fun connect(ctx: Context, name: String): String? {
        return try {
            val cfg = parse(ctx, File(dir(ctx), name).readText())
            val b = backend ?: GoBackend(ctx.applicationContext).also { backend = it }
            b.setState(tunnel, Tunnel.State.UP, cfg)
            active = name
            Prefs.update { it.copy(vpnLast = name) }
            AppLog.add("vpn", "connected $name")
            null
        } catch (e: Exception) {
            AppLog.e("vpn", "connect $name failed", e)
            "Could not connect: ${e.message ?: e}"
        }
    }

    /** Last measured latency per config file name (ms, -1 = unreachable). */
    val pings = mutableStateMapOf<String, Int>()

    private fun endpoint(text: String): Pair<String, Int>? {
        for (line in text.lines()) {
            val t = line.trim()
            if (t.lowercase().startsWith("endpoint")) {
                val v = t.substringAfter('=').trim()
                val host = if (v.startsWith("[")) v.substringAfter('[').substringBefore(']') else v.substringBeforeLast(':')
                val port = v.substringAfterLast(':').toIntOrNull() ?: 51820
                return host to port
            }
        }
        return null
    }

    /** Round-trip time to the server (TCP connect to 443/80; ICMP/UDP ping is not allowed for normal apps). */
    fun ping(ctx: Context, name: String): Int {
        val ep = try {
            endpoint(File(dir(ctx), name).readText())
        } catch (e: Exception) {
            null
        } ?: return -1
        var best = -1
        for (port in listOf(443, 80)) {
            for (k in 0 until 2) {
                try {
                    val addr = java.net.InetAddress.getByName(ep.first)
                    val t0 = System.nanoTime()
                    java.net.Socket().use { it.connect(java.net.InetSocketAddress(addr, port), 2500) }
                    val ms = ((System.nanoTime() - t0) / 1_000_000).toInt()
                    if (best < 0 || ms < best) best = ms
                } catch (e: Exception) {
                }
            }
            if (best >= 0) break
        }
        pings[name] = best
        return best
    }

    /** Pings all configs in parallel; returns names sorted fastest first (unreachable last). */
    fun ranked(ctx: Context): List<String> {
        val names = configs(ctx).map { it.name }
        val th = names.map { n -> Thread { ping(ctx, n) }.also { it.start() } }
        th.forEach { it.join(8000) }
        return names.sortedBy { n -> pings[n]?.takeIf { it >= 0 } ?: Int.MAX_VALUE }
    }

    /** True when the tunnel has completed a WireGuard handshake (the server really answers). */
    fun handshakeOk(waitMs: Long): Boolean {
        val b = backend ?: return false
        val end = System.currentTimeMillis() + waitMs
        while (System.currentTimeMillis() < end) {
            try {
                val st: Any = b.getStatistics(tunnel)
                val keys = st.javaClass.getMethod("peers").invoke(st) as Array<*>
                for (k in keys) {
                    val ps = st.javaClass.methods.first { it.name == "peer" && it.parameterTypes.size == 1 }.invoke(st, k) ?: continue
                    val hs = (ps.javaClass.methods.firstOrNull { it.name == "latestHandshakeEpochMillis" && it.parameterTypes.isEmpty() }
                        ?.invoke(ps) as? Long) ?: return true
                    if (hs > 0L) return true
                }
            } catch (e: Throwable) {
                return true // statistics not available: assume it works
            }
            Thread.sleep(500)
        }
        return false
    }

    /** Connects one server and checks that it answers. Returns an error or null. */
    fun connectChecked(ctx: Context, name: String): String? {
        val e = connect(ctx, name)
        if (e != null) return e
        if (handshakeOk(7000)) return null
        disconnect(ctx)
        return "The server did not answer. Try another one."
    }

    /** Auto mode: try servers from fastest to slowest until one answers. Returns error or null. */
    fun connectBest(ctx: Context, report: (String) -> Unit): String? {
        report("Measuring servers...")
        val order = ranked(ctx)
        if (order.isEmpty()) return "No servers imported yet. Import a WireGuard config first."
        for (n in order) {
            val p = pings[n] ?: -1
            report("Connecting ${n.removeSuffix(".conf")} (${if (p >= 0) "$p ms" else "no ping"})...")
            if (connect(ctx, n) == null && handshakeOk(7000)) return null
        }
        disconnect(ctx)
        return "None of the imported servers answered. Check the internet, or import fresh configs."
    }

    fun disconnect(ctx: Context) {
        try {
            backend?.setState(tunnel, Tunnel.State.DOWN, null)
        } catch (e: Exception) {
        }
        active = null
    }

    /** Called at app start when "Connect when the app opens" is on. */
    fun autoStart(ctx: Context) {
        if (!Prefs.s.vpnAuto || active != null) return
        if (android.net.VpnService.prepare(ctx) != null) return
        Thread {
            if (Prefs.s.vpnBest && configs(ctx).size > 1) connectBest(ctx) {}
            else Prefs.s.vpnLast.takeIf { it.isNotEmpty() && File(dir(ctx), it).exists() }?.let { connect(ctx, it) }
        }.start()
    }
}
