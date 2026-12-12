package com.elena.browser

import android.content.Context
import android.webkit.CookieManager
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.json.JSONObject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Writes the cookies of the browser (the user's own logged-in sessions) in the format yt-dlp reads. */
object Cookies {
    fun file(url: String, header: String? = null): File? {
        if (!Prefs.s.useCookies) return null
        return try {
            val h = header ?: CookieManager.getInstance().getCookie(url) ?: return null
            val host = hostOf(url).removePrefix("m.").removePrefix("mobile.")
            val f = File(App.instance.cacheDir, "cookies_${safeName(host)}.txt")
            val sb = StringBuilder("# Netscape HTTP Cookie File\n")
            for (part in h.split(";")) {
                val kv = part.trim()
                val i = kv.indexOf('=')
                if (i <= 0) continue
                sb.append(".$host\tTRUE\t/\tTRUE\t2147483647\t${kv.substring(0, i)}\t${kv.substring(i + 1)}\n")
            }
            f.writeText(sb.toString())
            f
        } catch (e: Exception) {
            null
        }
    }
}

/** One video quality the person can choose. [size] is the estimated total (video plus sound); 0 = unknown. */
data class YtVideoOpt(val height: Int, val fps: Int, val size: Long)

data class YtSub(val code: String, val name: String, val auto: Boolean)

data class YtAudio(val code: String, val label: String)

data class YtInfo(
    val title: String,
    val thumb: String?,
    val duration: Long,
    val uploader: String?,
    val heights: List<Int>,
    val videos: List<YtVideoOpt>,
    val audioSize: Long,
    val subs: List<YtSub>,
    val audios: List<YtAudio>,
)

/** The yt-dlp engine (downloads from YouTube, Instagram, TikTok and 1000+ other sites). */
object YtCore {
    val state = MutableStateFlow("Preparing downloader engine...")
    val version = MutableStateFlow<String?>(null)
    val updating = MutableStateFlow(false)

    @Volatile
    var ready = false

    @Volatile
    var error: String? = null

    fun init(ctx: Context) {
        try {
            YoutubeDL.getInstance().init(ctx)
            FFmpeg.getInstance().init(ctx)
            ready = true
            state.value = "Ready"
            version.value = try {
                YoutubeDL.getInstance().version(ctx)
            } catch (e: Exception) {
                null
            }
            autoUpdate(ctx)
        } catch (e: Throwable) {
            error = e.message ?: e.toString()
            state.value = "Downloader engine failed to start: $error"
        }
    }

    /** Sites change often, so the engine refreshes itself about every 3 days when online. */
    private fun autoUpdate(ctx: Context) {
        try {
            val sp = ctx.getSharedPreferences("yt", Context.MODE_PRIVATE)
            val last = sp.getLong("last_update", 0)
            if (System.currentTimeMillis() - last < 3L * 24 * 3600 * 1000 || !NetState.online()) return
            YoutubeDL.getInstance().updateYoutubeDL(ctx)
            sp.edit().putLong("last_update", System.currentTimeMillis()).apply()
            version.value = YoutubeDL.getInstance().version(ctx)
        } catch (e: Throwable) {
        }
    }

    suspend fun awaitReady() {
        var n = 0
        while (!ready) {
            error?.let { throw Permanent("Downloader engine failed to start: $it") }
            delay(500)
            if (++n > 240) throw IOException("The downloader engine is still starting")
        }
    }

    suspend fun update(ctx: Context): String = withContext(Dispatchers.IO) {
        try {
            awaitReady()
            updating.value = true
            val st = YoutubeDL.getInstance().updateYoutubeDL(ctx)
            ctx.getSharedPreferences("yt", Context.MODE_PRIVATE).edit().putLong("last_update", System.currentTimeMillis()).apply()
            version.value = YoutubeDL.getInstance().version(ctx)
            if (st?.name == "ALREADY_UP_TO_DATE") "Already up to date (${version.value})" else "Updated to ${version.value}"
        } catch (e: Throwable) {
            "Update failed: ${e.message}"
        } finally {
            updating.value = false
        }
    }

    private class Entry(val at: Long, val job: Deferred<YtInfo>)

    private val infos = java.util.concurrent.ConcurrentHashMap<String, Entry>()

    /** Where the page information of a link is kept, so the download does not have to read the page again. */
    fun infoFile(url: String): File =
        File(App.instance.filesDir, "ytinfo/" + Integer.toHexString(url.hashCode()) + ".json")

    /** Options every yt-dlp run shares: a cache that survives restarts (much faster YouTube), in-app DNS, logins. */
    fun common(req: YoutubeDLRequest, cookieUrl: String, noProxy: Boolean = false, noUa: Boolean = false) {
        req.addOption("--cache-dir", File(App.instance.noBackupFilesDir, "ytcache").also { it.mkdirs() }.path)
        if (!noProxy && Prefs.s.dnsOn && AppProxy.port > 0) req.addOption("--proxy", "http://127.0.0.1:${AppProxy.port}")
        Cookies.file(cookieUrl)?.let { req.addOption("--cookies", it.path) }
        // Sites that refuse unknown clients (403) accept the same identity as this browser. YouTube keeps its own.
        val h = hostOf(cookieUrl).lowercase()
        if (!noUa && !h.contains("youtube.") && !h.contains("youtu.be")) webUa?.let { req.addOption("--user-agent", it) }
    }

    /**
     * Some sites answer 403 to one way of asking and not to another. When that happens the page is asked again
     * without the in-app DNS proxy, without the browser identity, and without both. Every attempt goes in the log.
     */
    fun <T> retry403(tag: String, active: () -> Boolean, run: (noProxy: Boolean, noUa: Boolean) -> T): T {
        val proxy = Prefs.s.dnsOn && AppProxy.port > 0
        val variants = ArrayList<Pair<Boolean, Boolean>>()
        variants.add(false to false)
        if (proxy) variants.add(true to false)
        variants.add(false to true)
        if (proxy) variants.add(true to true)
        var last: Throwable? = null
        var first403: Throwable? = null
        for ((np, nu) in variants) {
            if (!active()) break
            try {
                val r = run(np, nu)
                if (np || nu) AppLog.add(tag, "worked with noProxy=$np noUa=$nu")
                return r
            } catch (e: Throwable) {
                last = e
                val m = (e.message ?: "").lowercase()
                AppLog.add(tag, "attempt noProxy=$np noUa=$nu failed:\n${e.message}")
                val is403 = "unable to download webpage" in m && ("http error 403" in m || "forbidden" in m)
                if (!is403) throw e
                if (first403 == null) first403 = e
            }
        }
        // Report the 403 (the site answered), not a later "timed out" from a way of asking that cannot reach the site.
        throw first403 ?: last ?: IOException("Cancelled")
    }

    /** Starts reading the page in the background so the Download panel opens at once. */
    fun prefetch(url: String) {
        if (!ready) return
        try {
            start(url)
        } catch (e: Throwable) {
        }
    }

    private fun start(url: String): Deferred<YtInfo> {
        val now = System.currentTimeMillis()
        infos[url]?.let { if (now - it.at < 20 * 60_000L) return it.job }
        val d = appScope.async(Dispatchers.IO) { load(url) }
        infos[url] = Entry(now, d)
        if (infos.size > 12) infos.entries.minByOrNull { it.value.at }?.let { infos.remove(it.key) }
        return d
    }

    suspend fun info(url: String): YtInfo {
        awaitReady()
        val d = start(url)
        return try {
            d.await()
        } catch (e: Throwable) {
            infos.remove(url)
            throw e
        }
    }

    private fun load(url: String): YtInfo {
        AppLog.add("yt-info", "reading $url")
        val out = try {
            retry403("yt-info", { true }) { np, nu ->
                val req = YoutubeDLRequest(url)
                req.addOption("--dump-single-json")
                req.addOption("--no-playlist")
                req.addOption("--skip-download")
                req.addOption("--no-warnings")
                req.addOption("--socket-timeout", "20")
                req.addOption("--verbose")
                common(req, url, np, nu)
                YoutubeDL.getInstance().execute(req).out
            }
        } catch (e: Throwable) {
            AppLog.e("yt-info", "failed for $url", e)
            throw e
        }
        AppLog.add("yt-info", "ok, ${out.length} bytes")
        val json = out.substring(out.indexOf('{').coerceAtLeast(0), out.lastIndexOf('}') + 1)
        try {
            infoFile(url).also { it.parentFile?.mkdirs() }.writeText(json)
        } catch (e: Exception) {
        }
        return parseInfo(url, JSONObject(json))
    }

    private fun parseInfo(url: String, o: JSONObject): YtInfo {
        val dur = o.optDouble("duration", 0.0).toLong()
        class F(val h: Int, val fps: Int, val vc: String, val ac: String, val size: Long, val lang: String, val note: String)
        val fs = ArrayList<F>()
        o.optJSONArray("formats")?.let { arr ->
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                val vc = f.optString("vcodec", "none").ifEmpty { "none" }
                val ac = f.optString("acodec", "none").ifEmpty { "none" }
                if (vc == "none" && ac == "none") continue
                var size = f.optLong("filesize", 0)
                if (size <= 0) size = f.optLong("filesize_approx", 0)
                if (size <= 0) {
                    val tbr = f.optDouble("tbr", 0.0)
                    if (tbr > 0 && dur > 0) size = (tbr * 125.0 * dur).toLong()
                }
                fs.add(F(f.optInt("height", 0), f.optInt("fps", 0), vc, ac, size, f.optString("language", ""), f.optString("format_note", "")))
            }
        }
        val audioOnly = fs.filter { it.vc == "none" }
        val bestAudio = (audioOnly.filter { it.ac.startsWith("mp4a") }.maxByOrNull { it.size } ?: audioOnly.maxByOrNull { it.size })?.size ?: 0L
        val videos = ArrayList<YtVideoOpt>()
        for (h in fs.filter { it.vc != "none" && it.h >= 144 }.map { it.h }.distinct().sortedDescending()) {
            val c = fs.filter { it.vc != "none" && it.h == h }
            val pick = (c.filter { it.vc.startsWith("avc") || it.vc.contains("h264") }.ifEmpty { c }).maxByOrNull { it.size } ?: continue
            val total = if (pick.size <= 0) 0L else pick.size + (if (pick.ac == "none") bestAudio else 0L)
            videos.add(YtVideoOpt(h, c.maxOf { it.fps }, total))
        }
        val subs = ArrayList<YtSub>()
        fun names(j: JSONObject?, auto: Boolean) {
            j ?: return
            for (k in j.keys()) {
                if (auto && !k.endsWith("-orig")) continue
                if (k == "live_chat") continue
                val nm = j.optJSONArray(k)?.optJSONObject(0)?.optString("name", "") ?: ""
                val label = nm.ifEmpty { java.util.Locale.forLanguageTag(k.removeSuffix("-orig")).displayName.ifEmpty { k } }
                subs.add(YtSub(k, label, auto))
            }
        }
        names(o.optJSONObject("subtitles"), false)
        names(o.optJSONObject("automatic_captions"), true)
        val audios = LinkedHashMap<String, YtAudio>()
        for (f in audioOnly) {
            if (f.lang.isEmpty() || audios.containsKey(f.lang)) continue
            val name = java.util.Locale.forLanguageTag(f.lang).displayName.ifEmpty { f.lang }
            audios[f.lang] = YtAudio(f.lang, name + if (f.note.contains("original", true)) " (original)" else "")
        }
        return YtInfo(
            title = o.optString("title", "").ifEmpty { hostOf(url) },
            thumb = o.optString("thumbnail", "").ifEmpty { null },
            duration = dur,
            uploader = o.optString("uploader", "").ifEmpty { null },
            heights = videos.map { it.height },
            videos = videos,
            audioSize = if (dur > 0) dur * 30_000L else 0L,
            subs = subs.sortedWith(compareBy({ it.auto }, { it.name })),
            audios = if (audios.size >= 2) audios.values.toList() else emptyList(),
        )
    }

    /** Turns a yt-dlp failure into a short message. Returns null if it is worth retrying. */
    fun classify(msg: String): String? {
        val line = msg.lines().lastOrNull { it.contains("ERROR", ignoreCase = true) }?.substringAfter("ERROR:")?.trim()
            ?: msg.lines().lastOrNull { it.isNotBlank() }?.trim() ?: msg
        val m = msg.lowercase()
        val trimmed = line.substringBefore("; please report")
        val short = if (trimmed.length > 220) trimmed.take(220) + "..." else trimmed
        val needBrowser = "Press and hold the video, then choose \"Files found on this page\" and download a file from the list."
        return when {
            "keyerror" in m || "an extractor error has occurred" in m ->
                "This site gave the downloader a page it cannot read, because it only trusts a real browser. $needBrowser"
            "impersonat" in m && ("connection reset" in m || "connection abort" in m) ->
                "This site cut the connection because the downloader does not look like a real browser. $needBrowser"
            "unable to download webpage" in m && ("http error 403" in m || "forbidden" in m) && "impersonat" in m ->
                "This site only accepts a real browser, and the downloader engine cannot act like one. Press and hold the video, then choose \"Files found on this page\" and download a file from the list."
            "unable to download webpage" in m && ("http error 403" in m || "forbidden" in m) ->
                "The site refused the downloader (403). Open the video page again and let it load fully, or use the files listed below."
            "unsupported url" in m -> "No downloadable video was found on this page."
            "login required" in m || "sign in" in m || "log in" in m || "private video" in m || "requiring login" in m ||
                "rate-limit reached" in m || "empty media response" in m ->
                "This needs you to be signed in. Log in to the site in this browser, keep 'Use my login' ON in Settings, then retry."
            "video unavailable" in m || "not available" in m || "has been removed" in m || "no video formats" in m ||
                "requested format is not available" in m || "is not a valid url" in m || "geo" in m && "restrict" in m -> short
            "regexnotfound" in m || "unable to extract" in m ->
                (if (short.startsWith("raise ") || short.length < 8) "" else "$short. ") +
                    "The downloader could not read this page. The site probably changed or wants you to be logged in. " +
                    "Log in to the site in this browser and Try again, or open Settings > Downloader > Update engine. " +
                    "You can also use \"Download anyway\" or the files listed below."
            "unable to download webpage" in m && "http error 4" in m ->
                "$short (the site may have changed - try Settings > Downloader > Update engine)"
            else -> null
        }
    }
}

object YtJob {
    private val speedRe = Regex("at\\s+~?\\s*([\\d.]+)\\s*([KMGT]?i?B)/s")
    private val sizeRe = Regex("of\\s+~?\\s*([\\d.]+)\\s*([KMGT]?i?B)")

    private fun toBytes(v: String, u: String): Long {
        val n = v.toDoubleOrNull() ?: return 0
        val mult = when (u.uppercase().firstOrNull()) {
            'K' -> 1024.0
            'M' -> 1024.0 * 1024
            'G' -> 1024.0 * 1024 * 1024
            'T' -> 1024.0 * 1024 * 1024 * 1024
            else -> 1.0
        }
        return (n * mult).toLong()
    }

    private fun finished(f: File): Boolean {
        val n = f.name
        return f.isFile && f.length() > 0 && !n.endsWith(".part") && !n.endsWith(".ytdl") && !n.endsWith(".temp") &&
            !n.endsWith(".tmp") && !Regex("\\.f\\d+\\.").containsMatchIn(n) && !n.endsWith(".txt")
    }

    suspend fun run(id: String) {
        YtCore.awaitReady()
        val it0 = Downloads.get(id) ?: return
        val work = Paths.work(id)
        work.mkdirs()
        val pid = "dl-$id"
        val infoF = YtCore.infoFile(it0.url)
        val useInfo = infoF.isFile && System.currentTimeMillis() - infoF.lastModified() < 4 * 3600_000L
        Downloads.update(id) { copy(note = if (useInfo) "Starting..." else "Reading the page...") }
        AppLog.add("yt", "start ${it0.url} fmt=${it0.fmt} subs=${it0.subs} alang=${it0.alang} savedInfo=$useInfo")

        fun build(np: Boolean, nu: Boolean): YoutubeDLRequest {
            val req = if (useInfo) YoutubeDLRequest(emptyList()) else YoutubeDLRequest(it0.url)
            if (useInfo) req.addOption("--load-info-json", infoF.path)
            req.addOption("--verbose")
            req.addOption("--no-playlist")
            req.addOption("--newline")
            req.addOption("--no-mtime")
            req.addOption("--windows-filenames")
            req.addOption("--retries", "10")
            req.addOption("--fragment-retries", "10")
            req.addOption("--socket-timeout", "30")
            req.addOption("-N", "4")
            req.addOption("-o", File(work, "%(title).100s [%(id)s].%(ext)s").absolutePath)
            val fmt = it0.fmt
            val ba = if (it0.alang.isNotEmpty()) "ba[language=${it0.alang}]/ba" else "ba"
            when {
                fmt == "audio" -> {
                    req.addOption("-f", "$ba/b")
                    req.addOption("-x")
                    req.addOption("--audio-format", "mp3")
                    req.addOption("--audio-quality", "0")
                }
                fmt.startsWith("h:") -> {
                    val h = fmt.removePrefix("h:").toIntOrNull() ?: 720
                    req.addOption("-f", "bv*[height<=$h]+$ba/b[height<=$h]/b")
                    req.addOption("-S", "res,vcodec:h264,acodec:m4a")
                    req.addOption("--merge-output-format", "mp4")
                }
                else -> {
                    req.addOption("-f", "bv*+$ba/b")
                    req.addOption("-S", "res,vcodec:h264,acodec:m4a")
                    req.addOption("--merge-output-format", "mp4")
                }
            }
            if (it0.subs.isNotEmpty()) {
                req.addOption("--write-subs")
                req.addOption("--write-auto-subs")
                req.addOption("--sub-langs", it0.subs)
                req.addOption("--convert-subs", "srt")
            }
            it0.headers["Referer"]?.let { req.addOption("--referer", it) }
            YtCore.common(req, it0.headers["Cookie-Page"] ?: it0.url, np, nu)

            return req
        }

        var lastUpdate = 0L
        val reg = currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion {
            try {
                YoutubeDL.getInstance().destroyProcessById(pid)
            } catch (e: Exception) {
            }
        }
        val job = currentCoroutineContext()[kotlinx.coroutines.Job]
        try {
            YtCore.retry403("yt", { job?.isActive != false }) { np, nu ->
            YoutubeDL.getInstance().execute(build(np, nu), pid) { progress, eta, line ->
                val now = System.currentTimeMillis()
                if (now - lastUpdate < 500) return@execute
                lastUpdate = now
                val size = sizeRe.find(line)?.let { toBytes(it.groupValues[1], it.groupValues[2]) } ?: 0L
                val speed = speedRe.find(line)?.let { toBytes(it.groupValues[1], it.groupValues[2]) } ?: 0L
                val p = if (progress < 0) 0f else (progress / 100f).coerceIn(0f, 1f)
                val merging = line.contains("[Merger]") || line.contains("[ExtractAudio]") || line.contains("[VideoConvertor]") ||
                    line.contains("[FixupM3u8]") || line.contains("[Fixup")
                Downloads.update(id) {
                    copy(
                        progress = p,
                        done = if (size > 0) (size * p).toLong() else done,
                        total = if (size > 0) size else total,
                        speed = speed,
                        eta = eta,
                        note = if (merging) "Merging..." else null,
                    )
                }
            }
            }
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            if (useInfo) infoF.delete() // the saved links may have expired: read the page again on the next try
            val msg = e.message ?: e.toString()
            AppLog.add("yt", "raw error:\n$msg")
            val perm = YtCore.classify(msg)
            if (perm != null) throw Permanent(perm)
            throw IOException(msg.lines().lastOrNull { it.isNotBlank() } ?: msg)
        } finally {
            reg?.dispose()
        }
        val outs = work.listFiles()?.filter { finished(it) }.orEmpty().sortedBy { it.name }
        if (outs.isEmpty()) throw Permanent("The downloader did not produce a file for this link.")
        Downloads.update(id) {
            copy(
                staged = outs.map { it.path },
                total = outs.sumOf { it.length() },
                done = outs.sumOf { it.length() },
                title = if (outs.size == 1) outs[0].nameWithoutExtension.replace(Regex(" \\[[^\\]]+\\]$"), "") else title,
            )
        }
    }
}
