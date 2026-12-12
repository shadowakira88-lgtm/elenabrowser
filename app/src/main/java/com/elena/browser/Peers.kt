package com.elena.browser

import android.content.Context
import android.net.Uri
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** A phone paired in Shadow Explorer. [addrs] are "host:port". */
data class Peer(val id: String, val name: String, val token: String, val fp: String, val addrs: List<String>)

data class RemoteEntry(val name: String, val path: String, val dir: Boolean)

class PeerException(msg: String, val status: Int = 0) : IOException(msg)

/** Reads the paired devices of Shadow Explorer (same signing key) and talks to their file server. */
object Peers {
    private val uri = Uri.parse("content://com.elena.explorer.peers")

    /** Returns the paired devices, or throws PeerException with a message the user can act on. */
    fun load(ctx: Context): List<Peer> {
        val raw = try {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else "[]"
            } ?: throw PeerException("Shadow Explorer is not installed. Install it with ElenaInstaller and pair your phones first.")
        } catch (e: SecurityException) {
            throw PeerException("Shadow Browser may not read the paired devices yet. Install Shadow Explorer first, then reinstall or update Shadow Browser.")
        } catch (e: IllegalArgumentException) {
            throw PeerException("Shadow Explorer is not installed. Install it with ElenaInstaller and pair your phones first.")
        }
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                val ad = o.optJSONArray("a") ?: JSONArray()
                Peer(o.getString("id"), o.getString("n"), o.getString("t"), o.getString("f"), (0 until ad.length()).map { i -> ad.getString(i) })
            }
        } catch (e: Exception) {
            throw PeerException("Could not read the paired devices from Shadow Explorer")
        }
    }

    fun find(ctx: Context, id: String): Peer? = load(ctx).firstOrNull { it.id == id }
}

object PeerClient {
    private class PinTrust(private val fp: String) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {
            throw CertificateException("client auth not supported")
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {
            val c = chain?.firstOrNull() ?: throw CertificateException("empty certificate chain")
            val d = MessageDigest.getInstance("SHA-256").digest(c.encoded)
            val hex = d.joinToString("") { "%02x".format(it) }
            if (!hex.equals(fp, ignoreCase = true)) throw CertificateException("Certificate does not match the paired device")
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private val clients = ConcurrentHashMap<String, OkHttpClient>()
    private val lastGood = ConcurrentHashMap<String, String>()
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "peer-net").apply { isDaemon = true } }

    private fun client(p: Peer): OkHttpClient = clients.getOrPut(p.id + ":" + p.fp) {
        val tm = PinTrust(p.fp)
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf(tm), SecureRandom())
        OkHttpClient.Builder()
            .sslSocketFactory(ctx.socketFactory, tm)
            .hostnameVerifier { _, _ -> true }
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
            .build()
    }

    private fun split(hp: String): Pair<String, Int> {
        val i = hp.lastIndexOf(':')
        if (i < 0) return Pair(hp, 8443)
        return Pair(hp.substring(0, i), hp.substring(i + 1).toIntOrNull() ?: 8443)
    }

    private fun url(hp: String, ep: String, params: List<Pair<String, String>>): HttpUrl {
        val (h, port) = split(hp)
        val b = HttpUrl.Builder().scheme("https").host(h).port(port).addPathSegments("api/$ep")
        for ((k, v) in params) b.addQueryParameter(k, v)
        return b.build()
    }

    private fun ping(p: Peer, hp: String): JSONObject {
        val c = client(p).newBuilder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS).build()
        val req = Request.Builder().url(url(hp, "info", emptyList())).header("X-Token", p.token).build()
        c.newCall(req).execute().use { r ->
            if (r.code == 401) throw PeerException("Access denied. Pair this device again in Shadow Explorer.", 401)
            if (!r.isSuccessful) throw PeerException("HTTP ${r.code}", r.code)
            return JSONObject(r.body?.string() ?: "{}")
        }
    }

    /** Finds a working address of the device (all tried in parallel). */
    fun base(p: Peer, force: Boolean = false): String {
        if (!force) lastGood[p.id]?.let { return it }
        if (p.addrs.isEmpty()) throw PeerException("${p.name} has no known address. Open Shadow Explorer on both phones.")
        val tasks = p.addrs.map { a -> Callable { ping(p, a); a } }
        val res = try {
            pool.invokeAny(tasks)
        } catch (e: ExecutionException) {
            val cause = e.cause
            if (cause is PeerException && cause.status == 401) throw cause
            throw PeerException("Cannot reach ${p.name} (${cause?.message ?: "no answer"}). Is it online and sharing in Shadow Explorer?")
        }
        lastGood[p.id] = res
        return res
    }

    private fun call(p: Peer, method: String, ep: String, params: List<Pair<String, String>>, body: RequestBody? = null): okhttp3.Response {
        var attempt = 0
        while (true) {
            val hp = base(p, force = attempt > 0)
            try {
                val rb = body ?: if (method == "GET") null else ByteArray(0).toRequestBody()
                val req = Request.Builder().url(url(hp, ep, params)).header("X-Token", p.token).method(method, rb).build()
                val r = client(p).newCall(req).execute()
                if (!r.isSuccessful) {
                    val code = r.code
                    val txt = try { r.body?.string() ?: "" } catch (e: Exception) { "" }
                    r.close()
                    val msg = try { JSONObject(txt).optString("error", "HTTP $code") } catch (e: Exception) { "HTTP $code" }
                    if (code == 401) throw PeerException("Access denied. Pair this device again in Shadow Explorer.", 401)
                    throw PeerException(msg, code)
                }
                return r
            } catch (e: PeerException) {
                throw e
            } catch (e: IOException) {
                lastGood.remove(p.id)
                if (attempt++ >= 1 || body != null) throw PeerException("Connection to ${p.name} failed: ${e.message}")
            }
        }
    }

    fun roots(p: Peer): List<Pair<String, String>> {
        val j = ping(p, base(p))
        val a = j.optJSONArray("roots") ?: JSONArray()
        return (0 until a.length()).map { a.getJSONObject(it).let { o -> Pair(o.getString("p"), o.optString("l", o.getString("p"))) } }
    }

    fun list(p: Peer, path: String): List<RemoteEntry> {
        call(p, "GET", "list", listOf("path" to path)).use { r ->
            val a = JSONObject(r.body?.string() ?: "{}").optJSONArray("entries") ?: JSONArray()
            return (0 until a.length()).map {
                val o = a.getJSONObject(it)
                val n = o.getString("n")
                RemoteEntry(n, path.trimEnd('/') + "/" + n, o.optBoolean("d"))
            }
        }
    }

    fun mkdir(p: Peer, path: String) {
        call(p, "GET", "mkdir", listOf("path" to path)).close()
    }

    /** What the paired device can do (info answer of its server). */
    fun features(p: Peer): JSONObject = ping(p, base(p))

    /** Asks the paired phone to download [url] itself. Returns the id of the job there. */
    fun dlAdd(p: Peer, body: JSONObject): String {
        try {
            call(p, "PUT", "dl-add", listOf("from" to android.os.Build.MODEL), body.toString().toRequestBody("application/json".toMediaType())).use { r ->
                return JSONObject(r.body?.string() ?: "{}").getString("id")
            }
        } catch (e: PeerException) {
            if (e.status == 404 || e.status == 405) throw PeerException("Update Shadow Explorer on ${p.name} first (it cannot download for other phones yet).", 404)
            throw e
        }
    }

    fun dlList(p: Peer): List<JSONObject> {
        call(p, "GET", "dl-list", emptyList()).use { r ->
            val a = JSONObject(r.body?.string() ?: "{}").optJSONArray("jobs") ?: JSONArray()
            return (0 until a.length()).map { a.getJSONObject(it) }
        }
    }

    /** op: dl-pause, dl-resume, dl-cancel */
    fun dlOp(p: Peer, op: String, id: String) {
        call(p, "GET", op, listOf("id" to id)).close()
    }

    private class FileBody(private val f: File, private val onBytes: (Long) -> Unit) : RequestBody() {
        override fun contentType() = "application/octet-stream".toMediaType()
        override fun contentLength() = f.length()
        override fun writeTo(sink: BufferedSink) {
            f.source().use { src ->
                val buf = Buffer()
                var sent = 0L
                while (true) {
                    val n = src.read(buf, 65536)
                    if (n < 0) break
                    sink.write(buf, n)
                    sent += n
                    onBytes(sent)
                }
            }
        }
    }

    /** Uploads one file to [remotePath] on the other phone. Parent folders are created there. */
    fun put(p: Peer, remotePath: String, f: File, onBytes: (Long) -> Unit) {
        call(p, "PUT", "put", listOf("path" to remotePath, "mtime" to f.lastModified().toString()), FileBody(f, onBytes)).close()
    }
}
