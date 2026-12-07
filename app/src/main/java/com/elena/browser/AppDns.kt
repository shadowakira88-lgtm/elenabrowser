package com.elena.browser

import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * DNS used only inside this app (pages, downloads, updates). The phone and other apps keep their own DNS.
 * Uses DNS-over-HTTPS so the internet provider cannot see or redirect the lookups; falls back to plain DNS.
 */
object AppDns : Dns {
    class Preset(val id: String, val name: String, val ips: List<String>, val doh: String, val note: String)

    val PRESETS = listOf(
        Preset("cloudflare", "Cloudflare", listOf("1.1.1.1", "1.0.0.1"), "https://cloudflare-dns.com/dns-query", "Usually the fastest. No filtering, private."),
        Preset("google", "Google", listOf("8.8.8.8", "8.8.4.4"), "https://dns.google/dns-query", "Very reliable and fast everywhere. No filtering."),
        Preset("opendns", "OpenDNS (Cisco)", listOf("208.67.222.222", "208.67.220.220"), "https://doh.opendns.com/dns-query", "Reliable, blocks some phishing sites."),
        Preset("quad9", "Quad9", listOf("9.9.9.9", "149.112.112.112"), "https://dns.quad9.net/dns-query", "Blocks malware and phishing domains. Private."),
        Preset("adguard", "AdGuard", listOf("94.140.14.14", "94.140.15.15"), "https://dns.adguard-dns.com/dns-query", "Blocks ads and trackers (can break some sites)."),
        Preset("cloudflare-sec", "Cloudflare (malware block)", listOf("1.1.1.2", "1.0.0.2"), "https://security.cloudflare-dns.com/dns-query", "Cloudflare speed plus malware blocking."),
        Preset("custom", "Custom", emptyList(), "", "Your own DNS server addresses."),
    )

    fun preset(): Preset? = if (!Prefs.s.dnsOn) null else PRESETS.firstOrNull { it.id == Prefs.s.dnsPreset }

    fun servers(): List<String> {
        val p = preset() ?: return emptyList()
        return if (p.id == "custom") Prefs.s.dnsCustom.split(',', ' ', ';').map { it.trim() }.filter { it.isNotEmpty() } else p.ips
    }

    private class Cached(val ips: List<InetAddress>, val until: Long)

    private val cache = ConcurrentHashMap<String, Cached>()

    private val dohClient: OkHttpClient by lazy {
        // the DoH host itself is looked up with the phone DNS (or its known IPs) to avoid a loop
        OkHttpClient.Builder()
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val known = PRESETS.firstOrNull { it.doh.contains("//$hostname/") }?.ips
                    return try {
                        Dns.SYSTEM.lookup(hostname)
                    } catch (e: Exception) {
                        known?.map { InetAddress.getByName(it) } ?: throw e
                    }
                }
            })
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private fun query(host: String, type: Int): ByteArray {
        val o = ByteArrayOutputStream()
        val id = (System.nanoTime() and 0xffff).toInt()
        o.write(byteArrayOf((id shr 8).toByte(), id.toByte(), 0x01, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
        for (label in host.trimEnd('.').split('.')) {
            val b = label.toByteArray()
            o.write(b.size)
            o.write(b)
        }
        o.write(byteArrayOf(0, 0, type.toByte(), 0, 1))
        return o.toByteArray()
    }

    /** Returns (addresses, ttl seconds) from a DNS wire-format answer. */
    private fun parse(msg: ByteArray): Pair<List<InetAddress>, Int> {
        fun u16(i: Int) = ((msg[i].toInt() and 0xff) shl 8) or (msg[i + 1].toInt() and 0xff)
        fun skipName(start: Int): Int {
            var i = start
            while (true) {
                val len = msg[i].toInt() and 0xff
                if (len == 0) return i + 1
                if (len and 0xc0 == 0xc0) return i + 2
                i += len + 1
            }
        }
        val qd = u16(4)
        val an = u16(6)
        var i = 12
        repeat(qd) { i = skipName(i) + 4 }
        val out = ArrayList<InetAddress>()
        var ttl = 300
        repeat(an) {
            i = skipName(i)
            val type = u16(i)
            val t = (u16(i + 4) shl 16) or u16(i + 6)
            val rdlen = u16(i + 8)
            i += 10
            if (type == 1 && rdlen == 4) {
                out.add(InetAddress.getByAddress(msg.copyOfRange(i, i + 4)))
                ttl = minOf(ttl, maxOf(t, 30))
            } else if (type == 28 && rdlen == 16) {
                out.add(InetAddress.getByAddress(msg.copyOfRange(i, i + 16)))
            }
            i += rdlen
        }
        return out to ttl
    }

    private fun viaDoh(url: String, host: String): Pair<List<InetAddress>, Int> {
        val body = query(host, 1).toRequestBody("application/dns-message".toMediaType())
        val req = Request.Builder().url(url).post(body).header("Accept", "application/dns-message").build()
        dohClient.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw Exception("DoH HTTP ${r.code}")
            return parse(r.body!!.bytes())
        }
    }

    private fun viaUdp(server: String, host: String): Pair<List<InetAddress>, Int> {
        DatagramSocket().use { s ->
            s.soTimeout = 2500
            val q = query(host, 1)
            s.send(DatagramPacket(q, q.size, InetSocketAddress(server, 53)))
            val buf = ByteArray(1500)
            val p = DatagramPacket(buf, buf.size)
            s.receive(p)
            return parse(buf.copyOf(p.length))
        }
    }

    private fun isIp(h: String) = h.matches(Regex("^[0-9.]+$")) || h.contains(':')

    /** Lookup with the in-app DNS. Throws UnknownHostException when nothing answers. */
    fun resolve(host: String): List<InetAddress> {
        val p = preset()
        if (p == null || isIp(host) || host == "localhost") return Dns.SYSTEM.lookup(host)
        val key = host.lowercase()
        cache[key]?.let { if (it.until > System.currentTimeMillis()) return it.ips }
        var last: Exception? = null
        val attempts = ArrayList<() -> Pair<List<InetAddress>, Int>>()
        if (Prefs.s.dnsDoh && p.doh.isNotEmpty()) attempts.add { viaDoh(p.doh, host) }
        for (s in servers()) attempts.add { viaUdp(s, host) }
        for (a in attempts) {
            try {
                val (ips, ttl) = a()
                val v4 = ips.filterIsInstance<Inet4Address>()
                if (v4.isNotEmpty()) {
                    cache[key] = Cached(v4, System.currentTimeMillis() + ttl * 1000L)
                    return v4
                }
            } catch (e: Exception) {
                last = e
            }
        }
        // Nothing answered (for example a blocked network): use the phone DNS rather than failing.
        return try {
            Dns.SYSTEM.lookup(host)
        } catch (e: Exception) {
            throw java.net.UnknownHostException("$host: ${last?.message ?: e.message}")
        }
    }

    override fun lookup(hostname: String): List<InetAddress> = resolve(hostname)

    /** Time a lookup of a few common hosts (ms), for the settings screen. */
    fun test(): String {
        val hosts = listOf("www.google.com", "www.youtube.com", "www.tiktok.com")
        val sb = StringBuilder()
        for (h in hosts) {
            cache.remove(h)
            val t0 = System.nanoTime()
            val r = try {
                resolve(h).joinToString { it.hostAddress ?: "" }
            } catch (e: Exception) {
                "failed: ${e.message}"
            }
            sb.append("$h: ${(System.nanoTime() - t0) / 1_000_000} ms\n   $r\n")
        }
        return sb.toString()
    }

    fun clearCache() = cache.clear()
}
