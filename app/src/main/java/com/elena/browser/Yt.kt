package com.elena.browser

import android.content.Context
import android.webkit.CookieManager
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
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

data class YtInfo(
    val title: String,
    val thumb: String?,
    val duration: Long,
    val uploader: String?,
    val heights: List<Int>,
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

    suspend fun info(url: String): YtInfo = withContext(Dispatchers.IO) {
        awaitReady()
        val req = YoutubeDLRequest(url)
        req.addOption("--no-playlist")
        req.addOption("--socket-timeout", "20")
        Cookies.file(url)?.let { req.addOption("--cookies", it.path) }
        val inf = YoutubeDL.getInstance().getInfo(req)
        val hs = HashSet<Int>()
        inf.formats?.forEach { f ->
            val h = (f.height as Int?) ?: 0
            val vc = f.vcodec as String?
            if (h >= 144 && vc != null && vc != "none") hs += h
        }
        YtInfo(
            title = (inf.title as String?) ?: hostOf(url),
            thumb = inf.thumbnail as String?,
            duration = ((inf.duration as Int?) ?: 0).toLong(),
            uploader = inf.uploader as String?,
            heights = hs.sortedDescending(),
        )
    }

    /** Turns a yt-dlp failure into a short message. Returns null if it is worth retrying. */
    fun classify(msg: String): String? {
        val line = msg.lines().lastOrNull { it.contains("ERROR", ignoreCase = true) }?.substringAfter("ERROR:")?.trim()
            ?: msg.lines().lastOrNull { it.isNotBlank() }?.trim() ?: msg
        val m = msg.lowercase()
        val short = if (line.length > 220) line.take(220) + "..." else line
        return when {
            "unsupported url" in m -> "No downloadable video was found on this page."
            "login required" in m || "sign in" in m || "log in" in m || "private video" in m || "requiring login" in m ||
                "rate-limit reached" in m || "empty media response" in m ->
                "This needs you to be signed in. Log in to the site in this browser, keep 'Use my login' ON in Settings, then retry."
            "video unavailable" in m || "not available" in m || "has been removed" in m || "no video formats" in m ||
                "requested format is not available" in m || "is not a valid url" in m || "geo" in m && "restrict" in m -> short
            "unable to extract" in m || "unable to download webpage" in m && "http error 4" in m ->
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
        val req = YoutubeDLRequest(it0.url)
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
        when {
            fmt == "audio" -> {
                req.addOption("-f", "ba/b")
                req.addOption("-x")
                req.addOption("--audio-format", "mp3")
                req.addOption("--audio-quality", "0")
            }
            fmt.startsWith("h:") -> {
                val h = fmt.removePrefix("h:").toIntOrNull() ?: 720
                req.addOption("-f", "bv*[height<=$h]+ba/b[height<=$h]/b")
                req.addOption("-S", "res,vcodec:h264,acodec:m4a")
                req.addOption("--merge-output-format", "mp4")
            }
            else -> {
                req.addOption("-f", "bv*+ba/b")
                req.addOption("-S", "res,vcodec:h264,acodec:m4a")
                req.addOption("--merge-output-format", "mp4")
            }
        }
        it0.headers["Referer"]?.let { req.addOption("--referer", it) }
        val ck = it0.headers["Cookie-Page"] ?: it0.url
        Cookies.file(ck)?.let { req.addOption("--cookies", it.path) }

        var lastUpdate = 0L
        val reg = currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion {
            try {
                YoutubeDL.getInstance().destroyProcessById(pid)
            } catch (e: Exception) {
            }
        }
        try {
            YoutubeDL.getInstance().execute(req, pid) { progress, eta, line ->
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
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            val msg = e.message ?: e.toString()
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
