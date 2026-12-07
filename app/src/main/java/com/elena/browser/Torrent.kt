package com.elena.browser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentInfo
import java.io.File
import java.io.IOException

object TorrentCore {
    private var sm: SessionManager? = null

    @Synchronized
    fun session(): SessionManager {
        sm?.let { return it }
        val s = SessionManager()
        s.start()
        sm = s
        return s
    }

    /** Stops a torrent and forgets it. Data stays on disk (the caller deletes the work folder if needed). */
    fun forget(id: String) {
        try {
            val f = Paths.torrentFile(id)
            if (sm != null && f.exists()) {
                val ti = TorrentInfo(f)
                val h = sm!!.find(ti.infoHash())
                if (h != null && h.isValid) sm!!.remove(h)
            }
        } catch (e: Throwable) {
        }
        Paths.torrentFile(id).delete()
    }
}

object TorrentJob {
    private suspend fun obtainTorrentFile(id: String, url: String, headers: Map<String, String>, tf: File) {
        tf.parentFile?.mkdirs()
        when {
            url.startsWith("magnet:") -> {
                val s = try {
                    TorrentCore.session()
                } catch (e: Throwable) {
                    throw Permanent("The torrent engine could not start: ${e.message}")
                }
                Downloads.update(id) { copy(note = "Finding peers for the torrent info...") }
                val tmp = File(Paths.work(id), "meta")
                tmp.mkdirs()
                val data = withContext(Dispatchers.IO) { s.fetchMagnet(url, 90, tmp) }
                    ?: throw IOException("No torrent info yet (no peers found). Trying again...")
                tf.writeBytes(data)
            }
            url.startsWith("http") -> {
                val rb = Request.Builder().url(url)
                headers.forEach { (k, v) -> if (k != "Cookie-Page") rb.header(k, v) }
                Engine.http.newCall(rb.build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    tf.writeBytes(r.body?.bytes() ?: throw IOException("Empty response"))
                }
            }
            else -> throw Permanent("The .torrent file is missing. Add the torrent again.")
        }
    }

    suspend fun run(id: String) {
        val it0 = Downloads.get(id) ?: return
        val work = Paths.work(id)
        work.mkdirs()
        val tf = Paths.torrentFile(id)
        if (!tf.exists()) obtainTorrentFile(id, it0.url, it0.headers, tf)
        val ti = try {
            TorrentInfo(tf)
        } catch (e: Throwable) {
            tf.delete()
            throw Permanent("This is not a valid torrent file.")
        }
        val s = try {
            TorrentCore.session()
        } catch (e: Throwable) {
            throw Permanent("The torrent engine could not start: ${e.message}")
        }
        val total = ti.totalSize()
        Downloads.update(id) { copy(title = ti.name(), total = total, note = null) }
        var h = s.find(ti.infoHash())
        if (h == null || !h.isValid) {
            s.download(ti, work)
            h = s.find(ti.infoHash())
        }
        if (h == null) throw IOException("The torrent engine did not accept the torrent")
        h.resume()
        var finished = false
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                delay(1000)
                val st = h.status()
                val p = st.progress().coerceIn(0f, 1f)
                val rate = st.downloadPayloadRate().toLong()
                val done = (total * p).toLong()
                val eta = if (rate > 0) (total - done) / rate else -1L
                val stateName = st.state().name
                val note = when {
                    stateName.contains("CHECKING") -> "Checking files..."
                    stateName.contains("METADATA") -> "Getting info..."
                    p < 1f -> "${st.numPeers()} peers"
                    else -> null
                }
                Downloads.update(id) { copy(progress = p, done = done, speed = rate, eta = eta, note = note) }
                if (st.isFinished || st.isSeeding || p >= 1f) {
                    finished = true
                    break
                }
            }
        } finally {
            if (!finished) {
                try {
                    h.pause()
                } catch (e: Throwable) {
                }
            }
        }
        try {
            s.remove(h)
        } catch (e: Throwable) {
        }
        val root = File(work, ti.name())
        if (!root.exists()) throw Permanent("The torrent finished but its files were not found.")
        Downloads.update(id) { copy(staged = listOf(root.path), done = total, progress = 1f, speed = 0) }
    }
}
