package com.elena.browser

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class Kind { HTTP, YT, TORRENT }

enum class St { QUEUED, RUNNING, WAITING, SENDING, PAUSED, DONE, FAILED }

data class DlItem(
    val id: String,
    val kind: Kind,
    val url: String,
    val title: String,
    val thumb: String? = null,
    val st: St = St.QUEUED,
    val done: Long = 0,
    val total: Long = 0,
    val speed: Long = 0,
    val eta: Long = -1,
    val progress: Float = 0f,
    val err: String? = null,
    val note: String? = null,
    val dest: Dest = Dest(),
    val headers: Map<String, String> = emptyMap(),
    val fileName: String? = null,
    val etag: String? = null,
    val fmt: String = "best",
    /** Subtitle languages to save next to the video (comma separated), and the wanted audio language. */
    val subs: String = "",
    val alang: String = "",
    /** True once the data is complete on this phone (in the work folder) and only has to be delivered. */
    val fetched: Boolean = false,
    /** True when the paired phone downloads the file itself (Shadow Explorer), [rid] is its id there. */
    val remote: Boolean = false,
    val rid: String = "",
    /** How far the "paired phone was refused" ladder went: 0 none, 1 retried as a video page there, 2 gave up and downloads here. */
    val fb: Int = 0,
    val staged: List<String> = emptyList(),
    val sent: Int = 0,
    val sentBytes: Long = 0,
    val outs: List<String> = emptyList(),
    val created: Long = System.currentTimeMillis(),
) {
    val active get() = st == St.QUEUED || st == St.RUNNING || st == St.WAITING || st == St.SENDING

    fun toJson(): JSONObject {
        val h = JSONObject()
        headers.forEach { (k, v) -> h.put(k, v) }
        return JSONObject()
            .put("id", id).put("kind", kind.name).put("url", url).put("title", title)
            .put("thumb", thumb ?: JSONObject.NULL).put("st", st.name).put("done", done).put("total", total)
            .put("err", err ?: JSONObject.NULL).put("dest", dest.toJson()).put("headers", h)
            .put("fileName", fileName ?: JSONObject.NULL).put("etag", etag ?: JSONObject.NULL)
            .put("fmt", fmt).put("subs", subs).put("alang", alang).put("fetched", fetched).put("remote", remote).put("rid", rid).put("fb", fb).put("staged", JSONArray(staged)).put("sent", sent)
            .put("sentBytes", sentBytes).put("outs", JSONArray(outs)).put("created", created)
    }

    companion object {
        private fun JSONObject.optStr(k: String): String? = if (isNull(k) || !has(k)) null else getString(k)

        private fun JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else (0 until length()).map { getString(it) }

        fun fromJson(o: JSONObject): DlItem {
            val hs = HashMap<String, String>()
            o.optJSONObject("headers")?.let { h -> h.keys().forEach { k -> hs[k] = h.getString(k) } }
            return DlItem(
                id = o.getString("id"),
                kind = Kind.valueOf(o.getString("kind")),
                url = o.getString("url"),
                title = o.optString("title", ""),
                thumb = o.optStr("thumb"),
                st = St.valueOf(o.optString("st", "QUEUED")),
                done = o.optLong("done"),
                total = o.optLong("total"),
                err = o.optStr("err"),
                dest = o.optJSONObject("dest")?.let { Dest.fromJson(it) } ?: Dest(),
                headers = hs,
                fileName = o.optStr("fileName"),
                etag = o.optStr("etag"),
                fmt = o.optString("fmt", "best"),
                subs = o.optString("subs", ""),
                alang = o.optString("alang", ""),
                fetched = o.optBoolean("fetched"),
                remote = o.optBoolean("remote"),
                rid = o.optString("rid", ""),
                fb = o.optInt("fb"),
                staged = o.optJSONArray("staged").strings(),
                sent = o.optInt("sent"),
                sentBytes = o.optLong("sentBytes"),
                outs = o.optJSONArray("outs").strings(),
                created = o.optLong("created", System.currentTimeMillis()),
            )
        }
    }
}

object Paths {
    fun work(id: String): File {
        val base = App.instance.getExternalFilesDir(null) ?: App.instance.filesDir
        return File(base, "work/$id")
    }

    fun torrentFile(id: String): File = File(App.instance.filesDir, "torrents/$id.torrent")
}

/** The list of downloads, saved to disk so everything can continue after the app is closed. */
object Downloads {
    val items = MutableStateFlow<List<DlItem>>(emptyList())
    private lateinit var file: File
    private var saving = false
    private var dirty = false

    fun init(c: Context) {
        file = File(c.filesDir, "downloads.json")
        items.value = try {
            if (!file.exists()) {
                emptyList()
            } else {
                val a = JSONArray(file.readText())
                (0 until a.length()).mapNotNull {
                    try {
                        DlItem.fromJson(a.getJSONObject(it))
                    } catch (e: Exception) {
                        null
                    }
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

    fun get(id: String): DlItem? = items.value.firstOrNull { it.id == id }

    fun add(item: DlItem) {
        items.update { listOf(item) + it }
        save()
    }

    fun update(id: String, f: DlItem.() -> DlItem) {
        items.update { l -> l.map { if (it.id == id) it.f() else it } }
        save()
    }

    fun remove(id: String) {
        items.update { l -> l.filter { it.id != id } }
        save()
    }

    private fun save() {
        synchronized(this) {
            dirty = true
            if (saving) return
            saving = true
        }
        Thread {
            while (true) {
                try {
                    Thread.sleep(1500)
                } catch (e: InterruptedException) {
                }
                synchronized(this) {
                    if (!dirty) {
                        saving = false
                        return@Thread
                    }
                    dirty = false
                }
                try {
                    val a = JSONArray()
                    items.value.forEach { a.put(it.toJson()) }
                    file.writeText(a.toString())
                } catch (e: Exception) {
                }
            }
        }.apply { isDaemon = true }.start()
    }

    // ---- creating downloads ----

    fun enqueueHttp(
        url: String,
        fileName: String?,
        title: String?,
        headers: Map<String, String>,
        dest: Dest = Prefs.s.dest,
        thumb: String? = null,
    ): String {
        val id = newId()
        val t = title?.takeIf { it.isNotBlank() } ?: fileName ?: hostOf(url)
        add(DlItem(id = id, kind = Kind.HTTP, url = url, title = t, thumb = thumb, dest = dest, headers = headers, fileName = fileName, remote = dest.isPeer))
        Engine.kick()
        return id
    }

    fun enqueueYt(
        url: String,
        title: String,
        thumb: String?,
        fmt: String,
        dest: Dest = Prefs.s.dest,
        headers: Map<String, String> = emptyMap(),
        subs: String = "",
        alang: String = "",
    ): String {
        val id = newId()
        add(DlItem(id = id, kind = Kind.YT, url = url, title = title.ifBlank { hostOf(url) }, thumb = thumb, dest = dest, fmt = fmt, headers = headers, subs = subs, alang = alang, remote = dest.isPeer))
        Engine.kick()
        return id
    }

    fun enqueueTorrent(url: String, title: String?, dest: Dest = Prefs.s.dest, torrentBytes: ByteArray? = null): String {
        val id = newId()
        if (torrentBytes != null) {
            val f = Paths.torrentFile(id)
            f.parentFile?.mkdirs()
            f.writeBytes(torrentBytes)
        }
        val name = title?.takeIf { it.isNotBlank() }
            ?: Regex("[?&]dn=([^&]+)").find(url)?.groupValues?.get(1)?.let { android.net.Uri.decode(it.replace('+', ' ')) }
            ?: "Torrent"
        add(DlItem(id = id, kind = Kind.TORRENT, url = url, title = name, dest = dest))
        Engine.kick()
        return id
    }
}
