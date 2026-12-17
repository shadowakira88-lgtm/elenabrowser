package com.elena.browser

import android.graphics.Bitmap
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature

/** A video, audio, stream or image found on the page. kind = video | audio | stream | image */
data class MediaItem(val url: String, val kind: String, val poster: String? = null, val w: Int = 0, val h: Int = 0, val ref: String? = null)

class Tab(val id: Int, val incognito: Boolean) {
    var webView: WebView? = null
    var url by mutableStateOf("")
    var title by mutableStateOf("")
    var progress by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
    var canBack by mutableStateOf(false)
    var canForward by mutableStateOf(false)
    var favicon by mutableStateOf<Bitmap?>(null)
    var thumb by mutableStateOf<Bitmap?>(null)
    var hideContent by mutableStateOf(incognito)
    var desktop by mutableStateOf(Prefs.s.desktopDefault)
    val media = mutableStateListOf<MediaItem>()
    var opener: Tab? = null
    var pendingUrl: String? = null
    var lastStarted: String = ""

    /** The original address while this tab shows a translated copy of it. */
    var translatedFrom: String? = null

    /** Target language while this tab (and only this tab) keeps translating the pages it opens. */
    var translateLang: String? = null

    /** A window another page opened and kept behind: it comes to the front when it turns out to be a sign-in window. */
    var popupCheck = false

    /** Opened by a script without a tap (blocked as a pop-up unless it is a sign-in window). */
    var autoPopup = false

    /** Saved web view state (back/forward list) from the last run, used once when the web view is created. */
    var state: ByteArray? = null

    /** True right after the person went Back, so a "Forward" button can bring them back. */
    var showForward by mutableStateOf(false)

    fun addMedia(items: List<MediaItem>) {
        for (m in items) {
            if (media.size >= 400) break
            if (media.none { it.url == m.url }) media.add(m)
        }
    }

    fun refreshNav() {
        val w = webView ?: return
        canBack = w.canGoBack()
        canForward = w.canGoForward()
        if (!canForward) showForward = false
    }

    fun displayTitle(): String = title.ifBlank { if (url.isBlank()) "New tab" else hostOf(url) }
}

enum class Screen { BROWSER, TABS, DOWNLOADS, BOOKMARKS, HISTORY, SETTINGS, VPN, DNS }

/** All browser state shared between the web views and the Compose UI. */
object Browser {
    val tabs = mutableStateListOf<Tab>()
    var cur by mutableIntStateOf(0)
    var screen by mutableStateOf(Screen.BROWSER)
    var customView by mutableStateOf<View?>(null)
    var customCb: WebChromeClient.CustomViewCallback? = null
    var findOpen by mutableStateOf(false)
    var focusOmni by mutableStateOf(false)
    var grabOpen by mutableStateOf(false)
    var addTorrent by mutableStateOf(false)
    var storageAsk by mutableStateOf(false)

    /** Set while the "download to this phone or a paired phone" question is on screen. */
    var dlAsk by mutableStateOf<DlAsk?>(null)

    /** Path of a finished download waiting for the "open with" choice. */
    var openAsk by mutableStateOf<String?>(null)

    /** The tab whose "Translate to..." language list is on screen. */
    var translateAsk by mutableStateOf<Tab?>(null)

    fun translate(tab: Tab, lang: String) {
        val w = tab.webView
        if (tab.url.isBlank() || w == null || !tab.url.startsWith("http")) {
            toast("Only web pages can be translated")
            return
        }
        Prefs.translateLang = lang
        tab.translateLang = lang
        TranslateBridge.start(w, lang)
    }

    fun isTranslated(tab: Tab) = tab.translateLang != null

    fun showOriginal(tab: Tab) {
        tab.translateLang = null
        tab.webView?.let { TranslateBridge.stop(it) }
    }

    var lastPeerDest: Dest? = null

    /** Asks where a direct download goes (when the setting is on), then calls [go] with the chosen place. */
    fun askDest(name: String, streamy: Boolean = false, go: (Dest) -> Unit) {
        if (!Prefs.s.askWhere) go(Prefs.s.dest) else dlAsk = DlAsk(name, go, streamy)
    }
    var ctxHit by mutableStateOf<CtxHit?>(null)
    var act: MainActivity? = null
    private var nextId = 1

    fun current(): Tab? = tabs.getOrNull(cur)

    fun newTab(url: String? = null, incognito: Boolean = false, select: Boolean = true, opener: Tab? = null): Tab {
        val t = Tab(nextId++, incognito)
        t.opener = opener
        tabs.add(t)
        if (select) cur = tabs.size - 1
        if (!url.isNullOrBlank()) go(t, url)
        return t
    }

    fun bringToFront(tab: Tab) {
        val i = tabs.indexOf(tab)
        if (i >= 0) cur = i
    }

    /** Sign-in pages (Google, Facebook, Apple, Microsoft, any OAuth address) that must be allowed to show. */
    fun isAuthUrl(u: android.net.Uri): Boolean {
        val h = (u.host ?: "").lowercase()
        val p = (u.path ?: "").lowercase()
        if (h == "accounts.google.com" || h == "accounts.youtube.com" || h == "appleid.apple.com") return true
        if (h == "login.microsoftonline.com" || h == "login.live.com" || h == "id.twitch.tv") return true
        if (h.endsWith("facebook.com") && (p.contains("oauth") || p.contains("login") || p.contains("dialog"))) return true
        if (h.endsWith("google.com") && (p.startsWith("/o/oauth2") || p.startsWith("/signin"))) return true
        if (p.contains("/oauth") || p.contains("/authorize") || p.contains("/sso")) return true
        return h.startsWith("login.") || h.startsWith("auth.") || h.startsWith("sso.") || h.startsWith("signin.")
    }

    private fun siteOf(host: String?): String = (host ?: "").lowercase().split('.').takeLast(2).joinToString(".")

    /**
     * First address of a window that was kept behind. Returns true when the window should be closed (a pop-up ad).
     */
    fun popupNavigated(tab: Tab, u: android.net.Uri): Boolean {
        if (!tab.popupCheck) return false
        val s = u.toString()
        if (!s.startsWith("http")) return false
        if (isAuthUrl(u)) {
            tab.popupCheck = false
            tab.autoPopup = false
            mainHandler.post { bringToFront(tab) }
            return false
        }
        if (tab.autoPopup) {
            val from = tab.opener?.url?.let { android.net.Uri.parse(it).host }
            // The site may send its own window through its own address first on the way to the sign-in page.
            if (siteOf(u.host) == siteOf(from)) return false
            tab.popupCheck = false
            return true
        }
        return false
    }

    fun ensureWeb(tab: Tab): WebView {
        tab.webView?.let { return it }
        val a = act ?: throw IllegalStateException("No activity")
        val wv = createWebView(a, tab)
        tab.webView = wv
        val u = tab.pendingUrl
        tab.pendingUrl = null
        val st = tab.state
        tab.state = null
        if (st != null && restoreWebState(wv, st)) {
            if (!u.isNullOrBlank()) tab.url = u
            tab.refreshNav()
        } else if (!u.isNullOrBlank()) {
            tab.url = u
            wv.loadUrl(u)
        }
        return wv
    }

    fun resolve(input: String): String {
        val t = input.trim()
        if (t.isEmpty()) return ""
        if (t.startsWith("http://") || t.startsWith("https://") || t.startsWith("file://") || t.startsWith("about:") ||
            t.startsWith("magnet:") || t.startsWith("data:")
        ) return t
        val looksUrl = !t.contains(' ') && (t.contains('.') || t.startsWith("localhost")) && !t.endsWith(".")
        if (looksUrl) return "https://$t"
        return Prefs.searchUrl(t)
    }

    fun go(tab: Tab, input: String) {
        val u = resolve(input)
        if (u.isBlank()) return
        if (u.startsWith("magnet:")) {
            confirmTorrent(u)
            return
        }
        tab.url = u
        tab.media.clear()
        ensureWeb(tab).loadUrl(u)
        screen = Screen.BROWSER
    }

    fun goHome(tab: Tab) {
        val hp = Prefs.s.homepage
        if (hp.isNotBlank()) {
            go(tab, hp)
        } else {
            destroyWeb(tab)
            tab.url = ""
            tab.title = ""
            tab.media.clear()
            tab.canBack = false
            tab.canForward = false
            tab.state = null
        }
    }

    private fun restoreWebState(wv: WebView, bytes: ByteArray): Boolean = try {
        val p = android.os.Parcel.obtain()
        try {
            p.unmarshall(bytes, 0, bytes.size)
            p.setDataPosition(0)
            val b = p.readBundle(Browser::class.java.classLoader)
            b != null && wv.restoreState(b) != null
        } finally {
            p.recycle()
        }
    } catch (e: Throwable) {
        false
    }

    private fun webStateOf(w: WebView): ByteArray? = try {
        val b = android.os.Bundle()
        w.saveState(b)
        val p = android.os.Parcel.obtain()
        try {
            p.writeBundle(b)
            p.marshall()
        } finally {
            p.recycle()
        }
    } catch (e: Throwable) {
        null
    }

    private val stateLock = Any()

    private fun stateDir(): java.io.File? = act?.filesDir?.let { java.io.File(it, "tabstate") }

    private fun writeStates(dir: java.io.File, blobs: List<ByteArray?>) {
        Thread {
            synchronized(stateLock) {
                try {
                    dir.mkdirs()
                    dir.listFiles()?.forEach { it.delete() }
                    blobs.forEachIndexed { i, b -> if (b != null && b.isNotEmpty()) java.io.File(dir, "$i.bin").writeBytes(b) }
                } catch (e: Throwable) {
                }
            }
        }.start()
    }

    private fun destroyWeb(tab: Tab) {
        val w = tab.webView ?: return
        tab.webView = null
        try {
            (w.parent as? android.view.ViewGroup)?.removeView(w)
            w.stopLoading()
            w.destroy()
        } catch (e: Exception) {
        }
    }

    fun closeTab(tab: Tab) {
        val idx = tabs.indexOf(tab)
        if (idx < 0) return
        val wasCur = idx == cur
        destroyWeb(tab)
        tabs.removeAt(idx)
        if (tabs.isEmpty()) {
            newTab()
        } else if (wasCur) {
            val op = tab.opener
            val oi = if (op != null) tabs.indexOf(op) else -1
            cur = if (oi >= 0) oi else minOf(idx, tabs.size - 1)
        } else if (idx < cur) {
            cur--
        }
        if (tab.incognito && tabs.none { it.incognito }) dropIncognito()
    }

    fun dropIncognito() {
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                ProfileStore.getInstance().deleteProfile("incognito")
            }
        } catch (e: Throwable) {
        }
    }

    fun destroyAll() {
        tabs.forEach { destroyWeb(it) }
    }

    fun saveTabs() {
        val normal = tabs.filter { !it.incognito }
        val urls = normal.map { it.url }
        val curTab = current()
        val idx = if (curTab != null) normal.indexOf(curTab).coerceAtLeast(0) else 0
        Prefs.saveTabs(urls, idx)
        val dir = stateDir() ?: return
        val blobs = normal.map { t -> t.webView?.let { webStateOf(it) } ?: t.state }
        writeStates(dir, blobs)
    }

    fun restoreTabs() {
        val (urls, _) = Prefs.loadTabs()
        // The home page is always the first tab. Pages from last time follow it, as the last tabs.
        newTab()
        if (urls.any { it.isNotBlank() }) {
            val dir = stateDir()
            urls.forEachIndexed { i, it ->
                if (it.isBlank()) return@forEachIndexed
                val t = Tab(nextId++, false)
                t.pendingUrl = it.ifBlank { null }
                t.url = it
                if (it.isNotBlank() && dir != null) {
                    try {
                        val f = java.io.File(dir, "$i.bin")
                        if (f.exists()) t.state = f.readBytes()
                    } catch (e: Throwable) {
                    }
                }
                tabs.add(t)
            }
            cur = 0
        }
    }

    // ---- things the web views ask the UI to do ----

    fun confirmTorrent(magnetOrUrl: String) {
        val a = act ?: return
        mainHandler.post {
            android.app.AlertDialog.Builder(a)
                .setTitle("Download torrent?")
                .setMessage(magnetOrUrl.take(160))
                .setPositiveButton("Download") { _, _ ->
                    checkStorage()
                    Downloads.enqueueTorrent(magnetOrUrl, null)
                    toast("Torrent added to Downloads")
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    fun checkStorage() {
        val a = act ?: return
        if (!Perm.hasStorage(a)) storageAsk = true
    }

    fun onWebDownload(tab: Tab, url: String, ua: String?, cd: String?, mime: String?) {
        if (url.startsWith("blob:") || url.startsWith("data:")) {
            toast("This kind of download cannot be saved directly. Use the Downloader button on the page.")
            return
        }
        val guess = android.webkit.URLUtil.guessFileName(url, cd, mime)
        val noName = guess.endsWith(".bin") || guess.startsWith("downloadfile")
        val name = if (noName) tab.title.ifBlank { hostOf(url) } else guess
        val headers = HashMap<String, String>()
        if (tab.url.isNotBlank()) headers["Referer"] = tab.url
        if (!ua.isNullOrBlank()) headers["User-Agent"] = ua
        if (noName && mime?.startsWith("video/") == true) headers["Ext-Hint"] = "mp4"
        checkStorage()
        if (mime == "application/x-bittorrent" || url.substringBefore('?').endsWith(".torrent")) {
            val id = Downloads.enqueueTorrent(url, null)
            Downloads.update(id) { copy(headers = headers) }
        } else {
            askDest(name) { d ->
                Downloads.enqueueHttp(url, if (noName) null else name, name, headers, d)
                toast("Download started: $name")
            }
        }
    }

    fun grabMedia(tab: Tab, m0: MediaItem, dest: Dest) {
        val m = m0.copy(url = cleanMediaUrl(m0.url))
        checkStorage()
        val headers = HashMap<String, String>()
        val refUrl = m.ref?.takeIf { it.startsWith("http") } ?: tab.url
        if (refUrl.isNotBlank()) headers["Referer"] = refUrl
        webUa?.let { headers["User-Agent"] = it }
        val title = tab.title.ifBlank { hostOf(tab.url) }
        if (m.kind == "stream") {
            headers["Cookie-Page"] = tab.url
            Downloads.enqueueYt(m.url, title, m.poster, "best", dest, headers)
        } else {
            val guess = android.webkit.URLUtil.guessFileName(m.url, null, null)
            if (guess.endsWith(".bin") || guess.startsWith("downloadfile")) {
                // The address has no file name (like .../get_file/53/abc/20). Name it after the page and let the server's type give the extension.
                headers["Ext-Hint"] = if (m.kind == "image") "jpg" else "mp4"
                Downloads.enqueueHttp(m.url, null, title, headers, dest, m.poster ?: if (m.kind == "image") m.url else null)
            } else {
                Downloads.enqueueHttp(m.url, guess, guess, headers, dest, m.poster ?: if (m.kind == "image") m.url else null)
            }
        }
    }

    /** Like [grabMedia] but asks where to download first, for plain files. Streams always download here (yt-dlp). */
    fun grabMediaAsk(tab: Tab, m: MediaItem) {
        if (m.kind == "stream") {
            askDest(tab.title.ifBlank { hostOf(m.url) }, true) { d ->
                grabMedia(tab, m, d)
                toast("Added to Downloads")
            }
        } else {
            val n = android.webkit.URLUtil.guessFileName(m.url, null, null).let { if (it.endsWith(".bin") || it.startsWith("downloadfile")) tab.title.ifBlank { hostOf(m.url) } else it }
            askDest(n) { d ->
                grabMedia(tab, m, d)
                toast("Added to Downloads")
            }
        }
    }

    fun grabPage(tab: Tab, title: String, thumb: String?, fmt: String, dest: Dest, subs: String = "", alang: String = "") {
        checkStorage()
        Downloads.enqueueYt(tab.url, title, thumb, fmt, dest, mapOf("Cookie-Page" to tab.url, "Referer" to tab.url), subs, alang)
    }

    /** Download a link target. Plain files use HTTP; video pages go through yt-dlp. */
    fun grabLink(tab: Tab, url: String, asPage: Boolean, fmt: String = "best") {
        checkStorage()
        if (asPage) {
            askDest(hostOf(url), true) { d ->
                Downloads.enqueueYt(url, hostOf(url), null, fmt, d, mapOf("Cookie-Page" to url, "Referer" to tab.url))
                toast("Added to Downloads")
            }
        } else {
            grabMediaAsk(tab, MediaItem(url, "file"))
        }
    }
}

class DlAsk(val name: String, val go: (Dest) -> Unit, val streamy: Boolean = false)

/**
 * Instagram and Facebook serve a video in many small pieces: the address carries bytestart= and byteend=, and asking for
 * it gives only that slice (often a tiny index that does not play). Without those two the server sends the whole track.
 */
fun cleanMediaUrl(url: String): String {
    if (!url.contains("bytestart=") && !url.contains("byteend=")) return url
    return try {
        val u = android.net.Uri.parse(url)
        val b = u.buildUpon().clearQuery()
        for (k in u.queryParameterNames) {
            if (k == "bytestart" || k == "byteend") continue
            for (v in u.getQueryParameters(k)) b.appendQueryParameter(k, v)
        }
        b.build().toString()
    } catch (e: Exception) {
        url
    }
}

/** "audio" or "video" when the address says the file holds only the sound or only the picture of a video; otherwise "". */
fun dashPart(url: String): String {
    return try {
        val efg = android.net.Uri.parse(url).getQueryParameter("efg") ?: return ""
        val txt = String(android.util.Base64.decode(efg, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP), Charsets.UTF_8).lowercase()
        when {
            "audio" in txt -> "audio"
            "dash" in txt && "video" in txt -> "video"
            else -> ""
        }
    } catch (e: Exception) {
        ""
    }
}
