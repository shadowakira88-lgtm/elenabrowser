package com.elena.browser

import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * A tiny proxy that only listens on this phone (127.0.0.1). The web pages are pointed at it while the
 * in-app DNS is on, so every page lookup goes through [AppDns]. Nothing leaves the app because of it.
 */
object AppProxy {
    @Volatile
    var port = 0
        private set
    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "elena-proxy").apply { isDaemon = true } }

    @Synchronized
    private fun ensure() {
        if (server != null) return
        val s = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
        server = s
        port = s.localPort
        Thread({
            while (!s.isClosed) {
                try {
                    val c = s.accept()
                    pool.execute { handle(c) }
                } catch (e: Exception) {
                    if (s.isClosed) break
                }
            }
        }, "elena-proxy-accept").apply {
            isDaemon = true
            start()
        }
    }

    /** Call after the DNS setting changes (and once at start). */
    fun apply() {
        try {
            if (Prefs.s.dnsOn) ensure()
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
            val pc = ProxyController.getInstance()
            val ex = Executor { it.run() }
            if (Prefs.s.dnsOn) {
                val cfg = ProxyConfig.Builder().addProxyRule("127.0.0.1:$port").addDirect().build()
                pc.setProxyOverride(cfg, ex, Runnable { })
            } else {
                pc.clearProxyOverride(ex, Runnable { })
            }
        } catch (e: Throwable) {
        }
    }

    private fun readHead(i: InputStream): String? {
        val b = ByteArrayOutputStream()
        val exp = intArrayOf(13, 10, 13, 10)
        var m = 0
        while (b.size() < 65536) {
            val x = i.read()
            if (x < 0) return null
            b.write(x)
            if (x == exp[m]) m++ else m = if (x == 13) 1 else 0
            if (m == 4) return b.toString("ISO-8859-1")
        }
        return null
    }

    private fun open(host: String, port: Int): Socket? {
        val ips = try {
            AppDns.resolve(host)
        } catch (e: Exception) {
            return null
        }
        for (ip in ips) {
            try {
                val s = Socket()
                s.connect(InetSocketAddress(ip, port), 10000)
                s.tcpNoDelay = true
                return s
            } catch (e: Exception) {
            }
        }
        return null
    }

    private fun closeQuiet(s: Socket) {
        try {
            s.close()
        } catch (e: Exception) {
        }
    }

    private fun handle(c: Socket) {
        try {
            c.tcpNoDelay = true
            val cin = BufferedInputStream(c.getInputStream(), 16384)
            val out = c.getOutputStream()
            val head = readHead(cin)
            if (head == null) {
                closeQuiet(c)
                return
            }
            val lines = head.split("\r\n")
            val parts = lines[0].split(" ")
            if (parts.size < 3) {
                closeQuiet(c)
                return
            }
            val method = parts[0]
            val target = parts[1]
            val up: Socket?
            if (method == "CONNECT") {
                val host = target.substringBeforeLast(':').trim('[', ']')
                val p = target.substringAfterLast(':').toIntOrNull() ?: 443
                up = open(host, p)
                if (up == null) {
                    out.write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray())
                    out.flush()
                    closeQuiet(c)
                    return
                }
                out.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                out.flush()
            } else {
                val uri = java.net.URI(target)
                val host = uri.host
                if (host == null) {
                    closeQuiet(c)
                    return
                }
                up = open(host, if (uri.port > 0) uri.port else 80)
                if (up == null) {
                    out.write("HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n".toByteArray())
                    out.flush()
                    closeQuiet(c)
                    return
                }
                val path = (uri.rawPath?.ifEmpty { "/" } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
                val sb = StringBuilder("$method $path ${parts[2]}\r\n")
                for (l in lines.drop(1)) {
                    if (l.isEmpty()) continue
                    val k = l.substringBefore(':').trim().lowercase()
                    if (k == "proxy-connection" || k == "connection" || k == "proxy-authorization") continue
                    sb.append(l).append("\r\n")
                }
                sb.append("Connection: close\r\n\r\n")
                up.getOutputStream().write(sb.toString().toByteArray(Charsets.ISO_8859_1))
                up.getOutputStream().flush()
            }
            val t = Thread {
                try {
                    cin.copyTo(up.getOutputStream())
                } catch (e: Exception) {
                }
                try {
                    up.shutdownOutput()
                } catch (e: Exception) {
                }
            }
            t.isDaemon = true
            t.start()
            try {
                up.getInputStream().copyTo(out)
                out.flush()
            } catch (e: Exception) {
            }
            closeQuiet(up)
            closeQuiet(c)
        } catch (e: Exception) {
            closeQuiet(c)
        }
    }
}
