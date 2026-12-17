package com.elena.browser

import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.Network
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** An error that retrying will not fix. The message is shown to the user. */
class Permanent(msg: String) : Exception(msg)

/** The source file changed while it was being fetched: the next try starts from the beginning. */
class RestartDownload(msg: String) : Exception(msg)

/**
 * Runs the downloads. Every download is split in two steps that can each be resumed:
 * 1. get the data into a work folder on this phone (HTTP range resume, yt-dlp .part files, torrent re-check)
 * 2. deliver it to the chosen folder, on this phone or on a paired phone.
 * Network problems never fail a download: it waits, retries and continues where it stopped.
 */
object Engine {
    lateinit var app: App
    private val jobs = ConcurrentHashMap<String, Job>()
    private val lock = Any()

    val http: OkHttpClient = OkHttpClient.Builder()
        .dns(AppDns)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    fun init(a: App) {
        app = a
        Downloads.items.value.filter { it.active }.forEach {
            Downloads.update(it.id) { copy(st = St.QUEUED, speed = 0, eta = -1, note = null) }
        }
        try {
            val cm = a.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    kick()
                }
            })
        } catch (e: Exception) {
        }
        kick()
    }

    private fun blockedByWifi() = Prefs.s.wifiOnly && !NetState.unmetered()

    fun kick() {
        synchronized(lock) {
            var free = Prefs.s.maxActive.coerceIn(1, 8) - jobs.size
            val queue = Downloads.items.value.filter { it.st == St.QUEUED && !jobs.containsKey(it.id) }.sortedBy { it.created }
            for (item in queue) {
                if (free <= 0) break
                val j = appScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) { runItem(item.id) }
                jobs[item.id] = j
                j.invokeOnCompletion {
                    jobs.remove(item.id)
                    kick()
                }
                j.start()
                free--
            }
        }
        Notif.ensureService()
    }

    // ---- controls ----

    fun pause(id: String) {
        val it = Downloads.get(id) ?: return
        if (!it.active) return
        Downloads.update(id) { copy(st = St.PAUSED, speed = 0, eta = -1, note = null) }
        jobs[id]?.cancel()
        if (it.remote && it.rid.isNotEmpty()) remoteOp(it, "dl-pause")
    }

    fun pauseAll() {
        Downloads.items.value.filter { it.active }.forEach { pause(it.id) }
    }

    fun resume(id: String) {
        val it = Downloads.get(id) ?: return
        if (it.st == St.PAUSED || it.st == St.FAILED) {
            Downloads.update(id) { copy(st = St.QUEUED, err = null, note = null) }
            kick()
        }
    }

    fun resumeAll() {
        Downloads.items.value.filter { it.st == St.PAUSED || it.st == St.FAILED }.forEach { resume(it.id) }
    }

    /** Stops and removes a download. Files already saved to the destination are kept unless [deleteSaved]. */
    fun remove(id: String, deleteSaved: Boolean = false) {
        val it = Downloads.get(id) ?: return
        jobs[id]?.cancel()
        Downloads.remove(id)
        if (it.remote && it.rid.isNotEmpty() && it.st != St.DONE) remoteOp(it, "dl-cancel")
        appScope.launch(Dispatchers.IO) {
            if (it.kind == Kind.TORRENT) TorrentCore.forget(id)
            Paths.work(id).deleteRecursively()
            if (deleteSaved && !it.dest.isPeer) it.outs.forEach { p -> File(p).deleteRecursively() }
        }
    }

    fun clearFinished() {
        Downloads.items.value.filter { it.st == St.DONE }.forEach { remove(it.id) }
    }

    private fun remoteOp(it: DlItem, op: String) {
        appScope.launch(Dispatchers.IO) {
            try {
                val p = Peers.find(app, it.dest.peerId) ?: return@launch
                PeerClient.dlOp(p, op, it.rid)
            } catch (e: Exception) {
                AppLog.e("download", "$op on ${it.dest.peerName} failed", e)
            }
        }
    }

    // ---- running one download ----

    private suspend fun awaitNetwork(wifiOnly: Boolean) {
        while (!NetState.online() || (wifiOnly && !NetState.unmetered())) delay(2000)
    }

    private suspend fun runItem(id: String) {
        var lastDone = -1L
        var noProgress = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val it = Downloads.get(id) ?: return
            if (!it.active) return
            if (blockedByWifi()) {
                Downloads.update(id) { copy(st = St.WAITING, note = "Waiting for Wi-Fi", speed = 0) }
                awaitNetwork(true)
                continue
            }
            Downloads.update(id) { copy(st = if (fetched) St.SENDING else St.RUNNING, err = null, note = null) }
            try {
                if (it.remote && !it.fetched) {
                    when (RemoteJob.run(id)) {
                        0 -> {
                            Downloads.update(id) { copy(st = St.DONE, progress = 1f, speed = 0, eta = -1, note = null, err = null) }
                            Notif.finished(Downloads.get(id))
                            return
                        }
                        1 -> return
                        else -> continue // the paired phone cannot download for us: use the old way (download here, then send)
                    }
                }
                if (!it.fetched) {
                    when (it.kind) {
                        Kind.HTTP -> HttpJob.run(id)
                        Kind.YT -> YtJob.run(id)
                        Kind.TORRENT -> TorrentJob.run(id)
                    }
                    Downloads.update(id) { copy(fetched = true, speed = 0, eta = -1, note = null) }
                }
                deliver(id)
                Downloads.update(id) { copy(st = St.DONE, progress = 1f, speed = 0, eta = -1, note = null, err = null) }
                Notif.finished(Downloads.get(id))
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                currentCoroutineContext().ensureActive()
                AppLog.e("download", "${it.kind} ${it.url} (${it.fmt}) failed, try $noProgress", e)
                if (e is Permanent) {
                    Downloads.update(id) { copy(st = St.FAILED, err = e.message, speed = 0, eta = -1, note = null) }
                    Notif.failed(Downloads.get(id))
                    return
                }
                val cur = Downloads.get(id) ?: return
                val prog = cur.done + cur.sentBytes
                if (prog > lastDone) {
                    noProgress = 0
                    lastDone = prog
                }
                noProgress++
                if (noProgress > 15) {
                    Downloads.update(id) { copy(st = St.FAILED, err = "Stopped after many failed tries: ${e.message}", speed = 0, eta = -1, note = null) }
                    Notif.failed(Downloads.get(id))
                    return
                }
                if (!NetState.online()) {
                    Downloads.update(id) { copy(st = St.WAITING, note = "Waiting for network...", err = e.message, speed = 0) }
                    awaitNetwork(false)
                } else {
                    val wait = minOf(60, 2 shl minOf(noProgress, 5))
                    Downloads.update(id) { copy(st = St.WAITING, note = "Connection problem, trying again in ${wait}s", err = e.message, speed = 0) }
                    delay(wait * 1000L)
                }
            }
        }
    }

    // ---- delivering ----

    private fun scan(f: File) {
        try {
            val l = if (f.isDirectory) f.walkTopDown().filter { it.isFile }.map { it.path }.toList() else listOf(f.path)
            MediaScannerConnection.scanFile(app, l.toTypedArray(), null, null)
        } catch (e: Exception) {
        }
    }

    private suspend fun deliver(id: String) {
        val it = Downloads.get(id) ?: return
        if (it.staged.isEmpty()) throw Permanent("Nothing to save: the downloaded file is missing.")
        if (it.dest.isPeer) deliverPeer(id) else deliverLocal(id, File(it.dest.localDir.ifEmpty { defaultDownloadDir() }))
    }

    private suspend fun deliverLocal(id: String, dir: File) {
        val it = Downloads.get(id) ?: return
        if (!Perm.hasStorage(app)) {
            throw Permanent("Allow 'All files access' for Shadow Browser (Settings > Downloader) so it can save into ${dir.path}")
        }
        dir.mkdirs()
        if (!dir.isDirectory || !dir.canWrite()) throw Permanent("Cannot write to ${dir.path}")
        val staged = it.staged.map { File(it) }
        val outs = it.outs.toMutableList()
        for (i in it.sent until staged.size) {
            currentCoroutineContext().ensureActive()
            val src = staged[i]
            if (!src.exists()) continue
            Downloads.update(id) { copy(note = "Saving ${src.name}...") }
            var target = dir
            val big = src.isFile && src.length() >= 4L * 1024 * 1024 * 1024 - 1
            if (big && !withContext(Dispatchers.IO) { canHoldFile(dir, src.length()) }) {
                // FAT32 memory card: one file cannot be 4 GB or more. Keep it whole on the phone instead.
                val alt = File(defaultDownloadDir())
                alt.mkdirs()
                if (alt.path == dir.path || !alt.canWrite()) {
                    throw Permanent("${dir.path} is FAT32 and cannot hold a file of 4 GB or more. Format the card as exFAT, or pick a folder on the internal storage.")
                }
                target = alt
                Downloads.update(id) { copy(note = "Card is FAT32 (max 4 GB per file): saving ${src.name} to internal storage") }
            }
            val dst = uniqueFile(target, src.name)
            withContext(Dispatchers.IO) { movePath(src, dst) }
            outs += dst.path
            Downloads.update(id) { copy(sent = i + 1, outs = outs.toList()) }
            scan(dst)
        }
        Paths.work(id).deleteRecursively()
        if (it.kind == Kind.TORRENT) TorrentCore.forget(id)
    }

    private fun flatten(roots: List<File>): List<Pair<File, String>> {
        val out = ArrayList<Pair<File, String>>()
        for (r in roots) {
            if (r.isFile) {
                out += r to r.name
            } else if (r.isDirectory) {
                r.walkTopDown().filter { it.isFile }.sortedBy { it.path }.forEach {
                    out += it to (r.name + "/" + it.relativeTo(r).path.replace('\\', '/'))
                }
            }
        }
        return out
    }

    private suspend fun deliverPeer(id: String) {
        val it = Downloads.get(id) ?: return
        val peer = try {
            Peers.find(app, it.dest.peerId)
        } catch (e: PeerException) {
            throw Permanent(e.message ?: "Cannot read paired devices")
        } ?: throw Permanent("The paired device '${it.dest.peerName}' was not found. Pair it again in Shadow Explorer.")
        val files = flatten(it.staged.map { File(it) })
        val totalBytes = files.sumOf { f -> f.first.length() }
        var sentBytes = it.sentBytes
        Downloads.update(id) { copy(total = totalBytes, done = sentBytes) }
        var lastT = System.currentTimeMillis()
        var lastB = sentBytes
        for (i in it.sent until files.size) {
            currentCoroutineContext().ensureActive()
            val (f, rel) = files[i]
            val remote = it.dest.peerDir.trimEnd('/') + "/" + rel
            Downloads.update(id) { copy(note = "Sending to ${peer.name} (${i + 1}/${files.size})") }
            try {
                withContext(Dispatchers.IO) {
                    PeerClient.put(peer, remote, f) { b ->
                        val now = System.currentTimeMillis()
                        if (now - lastT >= 500) {
                            val d = sentBytes + b
                            val sp = (d - lastB) * 1000 / maxOf(1, now - lastT)
                            Downloads.update(id) {
                                copy(done = d, speed = sp, progress = if (totalBytes > 0) d.toFloat() / totalBytes else 0f,
                                    eta = if (sp > 0) (totalBytes - d) / sp else -1)
                            }
                            lastT = now
                            lastB = d
                        }
                    }
                }
            } catch (e: PeerException) {
                if (e.status in 401..499 && e.status != 408 && e.status != 429) throw Permanent("${peer.name}: ${e.message}")
                throw e
            }
            sentBytes += f.length()
            Downloads.update(id) { copy(sent = i + 1, sentBytes = sentBytes, done = sentBytes) }
        }
        val staged = it.staged.map { File(it) }
        if (Prefs.s.keepLocalCopy && Perm.hasStorage(app)) {
            val dir = File(defaultDownloadDir())
            dir.mkdirs()
            staged.forEach { if (it.exists()) movePath(it, uniqueFile(dir, it.name)) }
        }
        Paths.work(id).deleteRecursively()
        if (it.kind == Kind.TORRENT) TorrentCore.forget(id)
        Downloads.update(id) { copy(outs = listOf("${peer.name}: ${it.dest.peerDir}")) }
    }
}

/** Plain file downloads with resume (HTTP Range). */
object HttpJob {
    private fun nameFromHeaders(cd: String?, url: okhttp3.HttpUrl, title: String, mime: String?, hint: String? = null): String {
        var name: String? = null
        if (cd != null) {
            Regex("filename\\*\\s*=\\s*[^']*'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let {
                name = try { URLDecoder.decode(it.groupValues[1].trim().trim('"'), "UTF-8") } catch (e: Exception) { null }
            }
            if (name == null) {
                Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(cd)?.let { name = it.groupValues[1].trim() }
            }
        }
        if (name.isNullOrBlank()) {
            val seg = url.pathSegments.lastOrNull { it.isNotBlank() }
            name = seg?.let { try { URLDecoder.decode(it, "UTF-8") } catch (e: Exception) { it } }
        }
        var n = safeName(name ?: title)
        if (!n.substringAfterLast('.', "").let { it.length in 1..5 }) {
            val ext = mime?.substringBefore(';')?.trim()?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            val base = if (title.isNotBlank() && (n == "file" || !n.contains('.'))) safeName(title) else n
            val use = if (ext != null && ext != "bin") ext else hint
            n = if (use != null) "$base.$use" else base
        }
        return n
    }

    private const val PARTS = 6
    private const val MIN_PARALLEL = 8L * 1024 * 1024

    private fun baseRequest(it0: DlItem, range: String?): Request.Builder {
        val rb = Request.Builder().url(it0.url)
        for ((k, v) in it0.headers) if (k != "Cookie-Page" && k != "Ext-Hint") rb.header(k, v)
        try {
            CookieManager.getInstance().getCookie(it0.url)?.let { rb.header("Cookie", it) }
        } catch (e: Exception) {
        }
        if (range != null) rb.header("Range", range)
        return rb
    }

    /**
     * A big file is fetched in 6 parts at the same time: many providers slow down every single connection
     * but not several of them. Returns false when this download should use the normal single connection
     * (small file, no range support, or an old single-connection download that is being resumed).
     * The position of every part is kept in data.pos, so pause, retry and restart continue where they stopped.
     */
    private suspend fun parallel(id: String, it0: DlItem, part: File): Boolean {
        val work = part.parentFile ?: return false
        val posFile = File(work, "data.pos")
        val from = LongArray(PARTS)
        val to = LongArray(PARTS)
        val pos = java.util.concurrent.atomic.AtomicLongArray(PARTS)
        val total: Long
        if (posFile.exists()) {
            val j = try { JSONObject(posFile.readText()) } catch (e: Exception) { null }
            if (j == null || !part.exists()) {
                posFile.delete()
                return false
            }
            total = j.getLong("total")
            val a = j.getJSONArray("pos")
            val size = (total + PARTS - 1) / PARTS
            for (i in 0 until PARTS) {
                from[i] = i * size
                to[i] = minOf(total - 1, from[i] + size - 1)
                pos.set(i, a.getLong(i))
            }
        } else {
            if (part.exists() && part.length() > 0) return false // an older single-connection download: keep resuming it
            val probe = withContext(Dispatchers.IO) {
                val call = Engine.http.newCall(baseRequest(it0, "bytes=0-0").build())
                val reg = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
                try {
                    call.execute().use { r ->
                        if (r.code != 206) return@use null
                        val t = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1L
                        if (t < MIN_PARALLEL) return@use null
                        val name = it0.fileName ?: nameFromHeaders(r.header("Content-Disposition"), r.request.url, it0.title, r.header("Content-Type"), it0.headers["Ext-Hint"])
                        val etag = r.header("ETag")?.takeIf { !it.startsWith("W/") } ?: r.header("Last-Modified")
                        Triple(t, name, etag)
                    }
                } catch (e: IOException) {
                    null
                } finally {
                    reg?.dispose()
                }
            } ?: return false
            total = probe.first
            Downloads.update(id) { copy(fileName = probe.second, etag = probe.third, total = total, title = if (title == hostOf(url) || title.isBlank()) probe.second else title) }
            withContext(Dispatchers.IO) { java.io.RandomAccessFile(part, "rw").use { it.setLength(total) } }
            val size = (total + PARTS - 1) / PARTS
            for (i in 0 until PARTS) {
                from[i] = i * size
                to[i] = minOf(total - 1, from[i] + size - 1)
                pos.set(i, from[i])
            }
        }
        fun save() {
            try {
                val arr = org.json.JSONArray()
                for (i in 0 until PARTS) arr.put(pos.get(i))
                posFile.writeText(JSONObject().put("total", total).put("pos", arr).toString())
            } catch (e: Exception) {
            }
        }
        fun doneBytes(): Long {
            var d = 0L
            for (i in 0 until PARTS) d += pos.get(i) - from[i]
            return d
        }
        save()
        val etag = Downloads.get(id)?.etag
        try {
            coroutineScope {
                val workers = (0 until PARTS).map { i ->
                    async(Dispatchers.IO) {
                        var tries = 0
                        while (pos.get(i) <= to[i]) {
                            currentCoroutineContext().ensureActive()
                            val call = Engine.http.newCall(baseRequest(it0, "bytes=${pos.get(i)}-${to[i]}").also { rb -> etag?.let { rb.header("If-Range", it) } }.build())
                            val reg = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
                            try {
                                call.execute().use { r ->
                                    if (r.code == 200) {
                                        posFile.delete()
                                        part.delete()
                                        throw RestartDownload("The file changed on the server, restarting the download")
                                    }
                                    if (r.code != 206) {
                                        if (r.code in 400..499 && r.code != 408 && r.code != 429) throw Permanent("The server refused the download (HTTP ${r.code}).")
                                        throw IOException("HTTP ${r.code}")
                                    }
                                    val body = r.body ?: throw IOException("Empty response")
                                    java.io.RandomAccessFile(part, "rw").use { raf ->
                                        raf.seek(pos.get(i))
                                        val buf = ByteArray(128 * 1024)
                                        val inp = body.byteStream()
                                        while (pos.get(i) <= to[i]) {
                                            val n = inp.read(buf, 0, minOf(buf.size.toLong(), to[i] - pos.get(i) + 1).toInt())
                                            if (n < 0) throw IOException("The connection closed before the file was complete")
                                            raf.write(buf, 0, n)
                                            pos.addAndGet(i, n.toLong())
                                        }
                                    }
                                }
                                tries = 0
                            } catch (e: IOException) {
                                currentCoroutineContext().ensureActive()
                                if (++tries >= 4) throw e
                                delay(1000L * tries)
                            } finally {
                                reg?.dispose()
                            }
                        }
                    }
                }
                val ticker = launch {
                    var lastT = System.currentTimeMillis()
                    var lastB = doneBytes()
                    var saved = lastT
                    while (true) {
                        delay(400)
                        val now = System.currentTimeMillis()
                        val d = doneBytes()
                        val sp = (d - lastB) * 1000 / maxOf(1, now - lastT)
                        Downloads.update(id) {
                            copy(done = d, speed = sp, progress = d.toFloat() / total, eta = if (sp > 0) (total - d) / sp else -1)
                        }
                        lastT = now
                        lastB = d
                        if (now - saved > 2000) {
                            save()
                            saved = now
                        }
                    }
                }
                workers.awaitAll()
                ticker.cancel()
            }
        } finally {
            save()
        }
        if (doneBytes() < total) throw IOException("The connection closed before the file was complete")
        posFile.delete()
        return true
    }

    suspend fun run(id: String) {
        val it0 = Downloads.get(id) ?: return
        val work = Paths.work(id)
        work.mkdirs()
        val part = File(work, "data.part")
        if (parallel(id, it0, part)) {
            val cur = Downloads.get(id) ?: return
            val fin = File(work, cur.fileName ?: "download")
            fin.delete()
            if (!part.renameTo(fin)) throw IOException("Could not finish the file")
            Downloads.update(id) { copy(staged = listOf(fin.path), done = fin.length(), total = fin.length(), progress = 1f) }
            return
        }
        var have = if (part.exists()) part.length() else 0L
        val rb = Request.Builder().url(it0.url)
        for ((k, v) in it0.headers) if (k != "Cookie-Page" && k != "Ext-Hint") rb.header(k, v)
        try {
            CookieManager.getInstance().getCookie(it0.url)?.let { rb.header("Cookie", it) }
        } catch (e: Exception) {
        }
        if (have > 0) {
            rb.header("Range", "bytes=$have-")
            it0.etag?.let { rb.header("If-Range", it) }
        }
        val call = Engine.http.newCall(rb.build())
        val reg = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { r ->
                if (r.code == 416) {
                    if (it0.total > 0 && have >= it0.total) {
                        // already complete
                    } else {
                        part.delete()
                        throw IOException("Restarting the download from the beginning")
                    }
                } else {
                    if (!r.isSuccessful) {
                        if (r.code in 400..499 && r.code != 408 && r.code != 429) throw Permanent("The server refused the download (HTTP ${r.code}).")
                        throw IOException("HTTP ${r.code}")
                    }
                    val body = r.body ?: throw IOException("Empty response")
                    val append = r.code == 206 && have > 0
                    if (!append) {
                        part.delete()
                        have = 0
                    }
                    val total = if (r.code == 206) {
                        r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1L
                    } else {
                        body.contentLength()
                    }
                    val name = it0.fileName ?: nameFromHeaders(r.header("Content-Disposition"), r.request.url, it0.title, r.header("Content-Type"), it0.headers["Ext-Hint"])
                    val etag = r.header("ETag")?.takeIf { !it.startsWith("W/") } ?: r.header("Last-Modified")
                    Downloads.update(id) { copy(fileName = name, etag = etag, total = maxOf(total, 0L), title = if (title == hostOf(url) || title.isBlank()) name else title) }
                    var done = have
                    var lastT = System.currentTimeMillis()
                    var lastB = done
                    FileOutputStream(part, append).use { out ->
                        body.byteStream().use { inp ->
                            val buf = ByteArray(128 * 1024)
                            while (true) {
                                val n = inp.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                val now = System.currentTimeMillis()
                                if (now - lastT >= 400) {
                                    currentCoroutineContext().ensureActive()
                                    val sp = (done - lastB) * 1000 / maxOf(1, now - lastT)
                                    Downloads.update(id) {
                                        copy(done = done, speed = sp, progress = if (total > 0) done.toFloat() / total else 0f,
                                            eta = if (sp > 0 && total > 0) (total - done) / sp else -1)
                                    }
                                    lastT = now
                                    lastB = done
                                }
                            }
                        }
                    }
                    if (total > 0 && done < total) throw IOException("The connection closed before the file was complete")
                }
            }
        } finally {
            reg?.dispose()
        }
        val cur = Downloads.get(id) ?: return
        val name = cur.fileName ?: "download"
        val fin = File(work, name)
        fin.delete()
        if (!part.renameTo(fin)) throw IOException("Could not finish the file")
        Downloads.update(id) { copy(staged = listOf(fin.path), done = fin.length(), total = fin.length(), progress = 1f) }
    }
}

/** A direct download that the paired phone (Shadow Explorer) does. This phone only asks, then shows its progress. */
object RemoteJob {
    private fun peerOf(it: DlItem): Peer {
        return Peers.find(Engine.app, it.dest.peerId) ?: throw Permanent("${it.dest.peerName} is not paired any more. Pair it again in Shadow Explorer.")
    }

    /** 0 = finished, 1 = stopped (paused there), 2 = the other phone is too old, download the old way. */
    suspend fun run(id: String): Int = withContext(Dispatchers.IO) {
        val it0 = Downloads.get(id) ?: return@withContext 1
        val p = peerOf(it0)
        var rid = it0.rid
        if (it0.kind == Kind.YT && rid.isEmpty()) {
            val f = try { PeerClient.features(p) } catch (e: PeerException) { throw e }
            if (f.optInt("yt", 0) != 1) {
                Downloads.update(id) { copy(remote = false, note = "${p.name} cannot read video pages yet (update Shadow Explorer there), downloading here and sending") }
                return@withContext 2
            }
        }
        // Find out whether the job still exists there (after an app restart or a pause).
        if (rid.isNotEmpty()) {
            val j = PeerClient.dlList(p).firstOrNull { it.optString("id") == rid }
            if (j == null) {
                rid = ""
            } else if (j.optString("st") == "paused" || j.optString("st") == "failed") {
                PeerClient.dlOp(p, "dl-resume", rid)
            }
        }
        if (rid.isEmpty()) {
            val body = JSONObject().put("url", it0.url).put("dir", it0.dest.peerDir).put("title", it0.title)
            it0.fileName?.let { body.put("name", it) }
            val h = JSONObject()
            val yt = it0.kind == Kind.YT
            if (yt) body.put("kind", "yt").put("fmt", it0.fmt).put("subs", it0.subs).put("alang", it0.alang)
            for ((k, v) in it0.headers) {
                if (k == "Ext-Hint") body.put("hint", v) else if (k != "Cookie-Page" || yt) h.put(k, v)
            }
            try {
                val cu = if (yt) (it0.headers["Cookie-Page"] ?: it0.url) else it0.url
                if (!yt || Prefs.s.useCookies) {
                    android.webkit.CookieManager.getInstance().getCookie(cu)?.let { c -> if (!h.has("Cookie")) h.put("Cookie", c) }
                }
            } catch (e: Exception) {
            }
            if (yt && !h.has("User-Agent")) webUa?.let { h.put("User-Agent", it) }
            body.put("headers", h)
            rid = try {
                PeerClient.dlAdd(p, body)
            } catch (e: PeerException) {
                if (e.status == 404) {
                    Downloads.update(id) { copy(remote = false, note = "${p.name} cannot download for you yet, downloading here and sending") }
                    return@withContext 2
                }
                if (e.status in 400..499 && e.status != 401 && e.status != 408 && e.status != 429) throw Permanent(e.message ?: "Refused")
                throw e
            }
            val r = rid
            Downloads.update(id) { copy(rid = r) }
        }
        while (true) {
            currentCoroutineContext().ensureActive()
            delay(1500)
            val cur = Downloads.get(id) ?: return@withContext 1
            if (!cur.active) return@withContext 1
            val j = PeerClient.dlList(p).firstOrNull { it.optString("id") == rid }
            if (j == null) {
                Downloads.update(id) { copy(rid = "") }
                throw PeerException("The download is gone from ${p.name}. Starting it again.")
            }
            val done = j.optLong("done")
            val total = j.optLong("total")
            val speed = j.optLong("speed")
            val st = j.optString("st")
            val note = "On ${p.name}"
            when (st) {
                "done" -> {
                    val path = j.optString("path")
                    Downloads.update(id) {
                        copy(
                            done = total.coerceAtLeast(done), total = total.coerceAtLeast(done), speed = 0, eta = -1, progress = 1f, note = null,
                            outs = listOf("${p.name}: " + path.ifEmpty { it0.dest.peerDir }),
                            fileName = path.substringAfterLast('/').ifEmpty { fileName },
                        )
                    }
                    return@withContext 0
                }
                "failed" -> {
                    val err = j.optString("err").ifEmpty { "Download failed on ${p.name}" }
                    val low = err.lowercase()
                    val refused = "403" in low || "refused" in low || "login" in low || "expired" in low
                    val cur2 = Downloads.get(id)
                    if (refused && cur2 != null && cur2.fb < 2) {
                        try { PeerClient.dlOp(p, "dl-cancel", rid) } catch (e: Exception) { }
                        val page = cur2.headers["Referer"]
                        val canYt = cur2.kind == Kind.HTTP && cur2.fb == 0 && !page.isNullOrBlank() &&
                            try { PeerClient.features(p).optInt("yt", 0) == 1 } catch (e: Exception) { false }
                        if (canYt) {
                            // The link only works for the phone that opened the page. Let the other device find the video on the page itself.
                            Downloads.update(id) {
                                copy(kind = Kind.YT, url = page!!, headers = headers + ("Cookie-Page" to page), fmt = "best", fb = 1, rid = "",
                                    st = St.RUNNING, err = null, note = "The link was refused on ${p.name}, it now reads the page itself", done = 0, total = 0, progress = 0f)
                            }
                            return@withContext 3
                        }
                        Downloads.update(id) {
                            copy(remote = false, fb = 2, rid = "", note = "${p.name} was refused by the site, trying on this phone", err = null)
                        }
                        return@withContext 2
                    }
                    throw Permanent(err)
                }
                "paused" -> {
                    // paused on the other phone (by hand): show it, resume with the button
                    Downloads.update(id) { copy(st = St.PAUSED, speed = 0, eta = -1, note = "Paused on ${p.name}", done = done, total = total, progress = if (total > 0) done.toFloat() / total else 0f) }
                    return@withContext 1
                }
                else -> {
                    val eta = if (speed > 0 && total > done) (total - done) / speed else -1L
                    val rn = j.optString("note")
                    val n = if (st == "waiting") (rn.ifEmpty { "Waiting" }) + " - " + note else if (rn.isNotEmpty() && rn != "null") "$rn - $note" else note
                    Downloads.update(id) {
                        copy(st = St.RUNNING, done = done, total = total, speed = speed, eta = eta, note = n, err = null,
                            progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f)
                    }
                }
            }
        }
        @Suppress("UNREACHABLE_CODE")
        1
    }
}
