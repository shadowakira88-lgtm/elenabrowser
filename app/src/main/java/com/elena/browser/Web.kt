package com.elena.browser

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Message
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import androidx.core.content.ContextCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray

/**
 * Runs at the start of every page and frame. Players that feed a blob: video fetch a playlist or an API answer first.
 * This watches those answers and reports a stream (m3u8 / mpd) or a video address found inside them.
 */
private const val SNIFF_JS = """
(function(){
  if (window.__stSniff || typeof ElenaBridge === 'undefined') return;
  window.__stSniff = 1;
  var seen = {};
  function rep(u, k) {
    try {
      u = new URL(u, location.href).href;
      if (!/^https?:/.test(u) || seen[u]) return;
      seen[u] = 1;
      ElenaBridge.media(JSON.stringify([{u: u, k: k, r: location.href}]));
    } catch (e) {}
  }
  function chk(url, ct, len, getText) {
    try {
      ct = ct || '';
      if (/mpegurl/i.test(ct) || /dash\+xml/i.test(ct)) return rep(url, 'stream');
      var texty = /json|text|javascript|xml/i.test(ct) || ct === '';
      var small = /octet-stream/i.test(ct) && len > 0 && len < 100000;
      if (!texty && !small) return;
      getText(function (t) {
        if (!t || t.length > 400000) return;
        if (t.indexOf('#EXTM3U') === 0) return rep(url, 'stream');
        if (/^\s*<MPD/.test(t)) return rep(url, 'stream');
        var m = t.replace(/\\\//g, '/').match(/https?:\/\/[^"'\s\\<>]+?\.(?:m3u8|mpd|mp4)(?:\?[^"'\s\\<>]*)?/gi);
        if (m) m.slice(0, 6).forEach(function (x) { rep(x, /\.(m3u8|mpd)/i.test(x.split('?')[0]) ? 'stream' : 'video'); });
      });
    } catch (e) {}
  }
  var of = window.fetch;
  if (of) window.fetch = function () {
    var a = arguments, p = of.apply(this, a);
    try {
      var url = (a[0] && a[0].url) || String(a[0]);
      p.then(function (r) {
        chk(url, r.headers.get('content-type'), parseInt(r.headers.get('content-length') || '0'), function (cb) {
          r.clone().text().then(cb).catch(function () {});
        });
      }).catch(function () {});
    } catch (e) {}
    return p;
  };
  var oo = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function (m, u) {
    var self = this, url = u;
    try {
      this.addEventListener('load', function () {
        var ct = self.getResponseHeader('content-type');
        chk(String(url), ct, parseInt(self.getResponseHeader('content-length') || '0'), function (cb) {
          if (self.responseType === '' || self.responseType === 'text') cb(self.responseText);
        });
      });
    } catch (e) {}
    return oo.apply(this, arguments);
  };
})();
"""

private const val SCAN_JS = """
(function(){
  if (window.__elenaInit) { try { window.__elenaScan(); } catch(e){} return; }
  window.__elenaInit = true;
  function abs(u){ try { return new URL(u, document.baseURI).href; } catch(e){ return null; } }
  function best(srcset){
    if(!srcset) return null; var bu=null, bw=0;
    srcset.split(',').forEach(function(p){ var t=p.trim().split(/\s+/); var w=parseInt(t[1])||1; if(w>=bw){bw=w;bu=t[0];} });
    return bu;
  }
  function collect(){
    var out=[], seen={};
    function add(u,k,e){ u=abs(u); if(!u||u.indexOf('http')!==0||seen[u]) return; seen[u]=1; var o={u:u,k:k}; if(e){for(var key in e){o[key]=e[key];}} out.push(o); }
    document.querySelectorAll('video').forEach(function(v){
      var p = v.poster ? abs(v.poster) : null;
      if(v.currentSrc) add(v.currentSrc,'video',{p:p});
      if(v.src) add(v.src,'video',{p:p});
      v.querySelectorAll('source').forEach(function(s){ add(s.src,'video',{p:p}); });
    });
    document.querySelectorAll('audio').forEach(function(a){ if(a.currentSrc) add(a.currentSrc,'audio'); else if(a.src) add(a.src,'audio'); });
    document.querySelectorAll('img').forEach(function(i){
      var w=i.naturalWidth||0, h=i.naturalHeight||0;
      var u=best(i.getAttribute('srcset'))||i.currentSrc||i.src||i.getAttribute('data-src')||i.getAttribute('data-original')||i.getAttribute('data-lazy-src');
      if(u && ((w>=150&&h>=150) || (!w && i.getAttribute('data-src')))) add(u,'image',{w:w,h:h});
    });
    try {
      var re=/https?:\\?\/\\?\/[^"'\s\\<>]+?\.(?:m3u8|mpd|mp4)(?:\?[^"'\s\\<>]*)?/gi;
      document.querySelectorAll('script:not([src])').forEach(function(sc){
        var t=sc.textContent||''; if(t.length>400000) return;
        var m=t.replace(/\\\//g,'/').match(re); if(!m) return;
        m.slice(0,8).forEach(function(x){ add(x, /\.(m3u8|mpd)/i.test(x.split('?')[0])?'stream':'video'); });
      });
    } catch(e){}
    document.querySelectorAll('meta[property="og:video"],meta[property="og:video:url"],meta[property="og:video:secure_url"]').forEach(function(m){ add(m.content,'video'); });
    document.querySelectorAll('meta[property="og:image"],meta[name="twitter:image"]').forEach(function(m){ add(m.content,'image',{w:0,h:0}); });
    return out;
  }
  window.__elenaScan=function(){ try{ var o=collect(); if(o.length) ElenaBridge.media(JSON.stringify(o)); }catch(e){} };
  var t=null;
  try{ new MutationObserver(function(){ if(t) clearTimeout(t); t=setTimeout(window.__elenaScan,900); }).observe(document.documentElement,{childList:true,subtree:true,attributes:true,attributeFilter:['src','srcset']}); }catch(e){}
  window.__elenaScan();
})();
"""

var webUa: String? = null
    private set
private var desktopUa: String? = null

private fun computeUas(a: Activity) {
    if (webUa != null) return
    val def = WebSettings.getDefaultUserAgent(a)
    webUa = def.replace("; wv", "").replace(" Version/4.0", "")
    val chrome = Regex("Chrome/([\\d.]+)").find(def)?.groupValues?.get(1) ?: "120.0.0.0"
    desktopUa = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"
}

fun applyUa(tab: Tab) {
    val w = tab.webView ?: return
    w.settings.userAgentString = if (tab.desktop) desktopUa else webUa
    w.settings.useWideViewPort = true
    w.settings.loadWithOverviewMode = tab.desktop
}

fun sniffKind(url: String): String? {
    val l = url.substringBefore('?').substringBefore('#').lowercase()
    if (url.contains("googlevideo.com")) return null
    val full = url.lowercase()
    return when {
        l.endsWith(".m3u8") || l.endsWith(".mpd") || full.contains(".m3u8?") || full.contains(".m3u8&") || full.contains("/m3u8/") -> "stream"
        l.endsWith(".mp4") || l.endsWith(".webm") || l.endsWith(".mov") || l.endsWith(".mkv") || l.endsWith(".m4v") || l.endsWith(".flv") -> "video"
        l.endsWith(".mp3") || l.endsWith(".m4a") || l.endsWith(".aac") || l.endsWith(".ogg") || l.endsWith(".opus") || l.endsWith(".wav") -> "audio"
        else -> null
    }
}

class ScanBridge(private val tab: Tab) {
    @JavascriptInterface
    fun media(json: String) {
        if (!Prefs.s.downloaderOn) return
        try {
            val a = JSONArray(json)
            val list = (0 until a.length()).mapNotNull {
                val o = a.getJSONObject(it)
                val u = o.getString("u")
                if (!u.startsWith("http")) return@mapNotNull null
                MediaItem(u, o.optString("k", "image"), if (o.isNull("p")) null else o.optString("p"), o.optInt("w"), o.optInt("h"), if (o.isNull("r")) null else o.optString("r"))
            }
            mainHandler.post { tab.addMedia(list) }
        } catch (e: Exception) {
        }
    }
}

private const val HIT_JS = """(function(x,y){
var vv=window.visualViewport,sc=window.devicePixelRatio*(vv?vv.scale:1);
var cx=x/sc+(vv?vv.offsetLeft:0),cy=y/sc+(vv?vv.offsetTop:0);
var els=document.elementsFromPoint(cx,cy),r={};
function abs(u){try{return new URL(u,document.baseURI).href}catch(e){return ''}}
for(var i=0;i<els.length&&i<12;i++){var e=els[i];var t=e.tagName;
 if(!r.video&&(t=='VIDEO'||t=='AUDIO')){var v=e.currentSrc||e.src||'';if(!v){var so=e.querySelector('source');if(so)v=so.src}
  r.video=abs(v);r.vkind=t=='AUDIO'?'audio':'video';r.poster=e.poster?abs(e.poster):''}
 if(!r.img&&t=='IMG'){r.img=abs(e.currentSrc||e.src||'')}
 if(!r.img&&t=='image'){r.img=abs(e.href&&e.href.baseVal||'')}
 if(!r.img){var bg=getComputedStyle(e).backgroundImage;var m=bg&&bg.match(/url\(["']?([^"')]+)["']?\)/);if(m&&m[1].indexOf('data:')!=0)r.img=abs(m[1])}
 if(!r.frame&&t=='IFRAME'&&e.src){r.frame=abs(e.src)}
 if(!r.player&&(t=='CANVAS'||t=='OBJECT'||t=='EMBED'||t=='IFRAME'||/player|video|vjs|jwplayer|plyr/i.test((typeof e.className=='string'?e.className:'')+' '+(e.id||'')))){r.player=true}
 if(!r.link){var a=e.closest&&e.closest('a[href]');if(a&&a.href.indexOf('javascript:')!=0){r.link=a.href;r.text=(a.innerText||a.title||'').trim().slice(0,80)}}
}
return JSON.stringify(r)})"""

/** On a video page the downloader reads the video information in the background, so the panel opens at once. */
fun maybePrefetch(url: String) {
    if (!Prefs.s.downloaderOn || !url.startsWith("http")) return
    val h = hostOf(url).lowercase()
    val p = android.net.Uri.parse(url).path ?: ""
    val video = when {
        h.contains("youtube.com") -> p.startsWith("/watch") || p.startsWith("/shorts/")
        h == "youtu.be" -> p.length > 1
        h.contains("instagram.com") -> p.startsWith("/reel") || p.startsWith("/p/") || p.startsWith("/tv/")
        h.contains("tiktok.com") -> p.contains("/video/")
        else -> false
    }
    if (video) YtCore.prefetch(url)
}

data class CtxHit(val link: String, val img: String, val video: String, val vkind: String, val poster: String, val text: String, val page: String, val title: String, val frame: String = "", val player: Boolean = false)

@SuppressLint("ClickableViewAccessibility")
private fun setupLongPress(wv: WebView, tab: Tab) {
    val pt = FloatArray(2)
    val slop = android.view.ViewConfiguration.get(wv.context).scaledTouchSlop
    var pending: Runnable? = null

    fun cancel() {
        pending?.let { mainHandler.removeCallbacks(it) }
        pending = null
    }

    fun probe() {
        val hit = wv.hitTestResult
        val nativeImg = if (hit.type == WebView.HitTestResult.IMAGE_TYPE || hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) hit.extra ?: "" else ""
        val nativeLink = if (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE || hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) hit.extra ?: "" else ""
        wv.evaluateJavascript("$HIT_JS(${pt[0]},${pt[1]})") { raw ->
            try {
                val str = org.json.JSONTokener(raw).nextValue() as? String ?: "{}"
                val o = org.json.JSONObject(str)
                val c = CtxHit(
                    link = o.optString("link").ifEmpty { if (nativeLink.startsWith("http")) nativeLink else "" },
                    img = o.optString("img").ifEmpty { if (nativeImg.startsWith("http")) nativeImg else "" },
                    video = o.optString("video"), vkind = o.optString("vkind", "video"), poster = o.optString("poster"),
                    text = o.optString("text"), page = tab.url, title = tab.title,
                    frame = o.optString("frame"), player = o.optBoolean("player", false),
                )
                val found = c.link.isNotEmpty() || c.img.isNotEmpty() || c.video.isNotEmpty() || str.contains("\"vkind\"") ||
                    c.frame.isNotEmpty() || c.player
                AppLog.add("press", "found=$found link=${c.link.take(80)} img=${c.img.take(80)} video=${c.video.take(80)} frame=${c.frame.take(80)} player=${c.player}")
                if (found) {
                    wv.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    mainHandler.post { Browser.ctxHit = c }
                }
            } catch (e: Exception) {
            }
        }
    }

    // The press is timed here, not with the WebView long-click, because video players often swallow that event.
    wv.setOnTouchListener { _, ev ->
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                cancel()
                pt[0] = ev.x
                pt[1] = ev.y
                val r = Runnable { pending = null; probe() }
                pending = r
                mainHandler.postDelayed(r, android.view.ViewConfiguration.getLongPressTimeout().toLong() + 50)
            }
            android.view.MotionEvent.ACTION_MOVE ->
                if (Math.abs(ev.x - pt[0]) > slop || Math.abs(ev.y - pt[1]) > slop) cancel()
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL, android.view.MotionEvent.ACTION_POINTER_DOWN -> cancel()
        }
        false
    }
}

/** Takes a small picture of the page the person is looking at, for the tab list. */
fun captureThumb(tab: Tab) {
    if (tab.incognito || tab.url.isBlank()) return
    val w = tab.webView ?: return
    if (w.width <= 0 || w.height <= 0) return
    try {
        val s = 360f / w.width
        val bmp = Bitmap.createBitmap(360, (w.height * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(android.graphics.Color.WHITE)
        c.scale(s, s)
        w.draw(c)
        tab.thumb = bmp
    } catch (e: Throwable) {
    }
}

@SuppressLint("SetJavaScriptEnabled")
fun createWebView(a: Activity, tab: Tab): WebView {
    computeUas(a)
    val wv = WebView(a)
    if (tab.incognito) {
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                ProfileStore.getInstance().getOrCreateProfile("incognito")
                WebViewCompat.setProfile(wv, "incognito")
            }
        } catch (e: Throwable) {
        }
    }
    val s = wv.settings
    s.javaScriptEnabled = Prefs.s.js
    s.domStorageEnabled = true
    @Suppress("DEPRECATION")
    s.databaseEnabled = true
    s.mediaPlaybackRequiresUserGesture = false
    s.setSupportMultipleWindows(true)
    // Always allowed here: sign-in windows are often opened after a delay, and onCreateWindow decides about ads.
    s.javaScriptCanOpenWindowsAutomatically = true
    s.builtInZoomControls = true
    s.displayZoomControls = false
    s.setSupportZoom(true)
    s.allowFileAccess = false
    s.allowContentAccess = false
    s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
    s.setGeolocationEnabled(true)
    // Google refuses sign-in inside an app web view. It looks at the "X-Requested-With" header (the app name), so send none.
    try {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            androidx.webkit.WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, emptySet())
        }
    } catch (e: Throwable) {
    }
    // Lets the phone's password service (Google) offer to fill and save logins on web pages.
    wv.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_YES
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(wv, Prefs.s.thirdPartyCookies)
    wv.setBackgroundColor(android.graphics.Color.WHITE)
    wv.overScrollMode = android.view.View.OVER_SCROLL_NEVER
    wv.addJavascriptInterface(ScanBridge(tab), "ElenaBridge")
    try {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(wv, SNIFF_JS, setOf("*"))
        }
    } catch (e: Throwable) {
    }
    wv.addJavascriptInterface(TranslateBridge(wv), "ShadowTr")
    wv.setDownloadListener { url, ua, cd, mime, _ -> Browser.onWebDownload(tab, url, ua, cd, mime) }
    wv.webViewClient = ElenaClient(a, tab)
    wv.webChromeClient = ElenaChrome(a, tab)
    tab.webView = wv
    setupLongPress(wv, tab)
    applyUa(tab)
    return wv
}

private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private class ElenaClient(private val a: Activity, private val tab: Tab) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val u = request.url
        if (request.isForMainFrame && Browser.popupNavigated(tab, u)) {
            mainHandler.post { Browser.closeTab(tab) }
            return true
        }
        val scheme = u.scheme ?: return false
        when (scheme) {
            "http", "https", "about", "data", "blob", "javascript" -> return false
            "magnet" -> {
                Browser.confirmTorrent(u.toString())
                return true
            }
            "intent" -> {
                if (Prefs.s.blockAppJumps || !request.hasGesture()) return true
                try {
                    val i = Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME)
                    i.addCategory(Intent.CATEGORY_BROWSABLE)
                    i.component = null
                    i.selector = null
                    try {
                        a.startActivity(i)
                    } catch (e: Exception) {
                        i.getStringExtra("browser_fallback_url")?.let { view.loadUrl(it) }
                    }
                } catch (e: Exception) {
                }
                return true
            }
            else -> {
                if (Prefs.s.blockAppJumps && scheme != "tel" && scheme != "mailto") return true
                if (!request.hasGesture()) return true
                try {
                    a.startActivity(Intent(Intent.ACTION_VIEW, u))
                } catch (e: Exception) {
                }
                return true
            }
        }
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        tab.url = url
        tab.loading = true
        tab.progress = 0
        tab.lastStarted = url
        tab.media.clear()
        tab.refreshNav()
    }

    override fun onPageFinished(view: WebView, url: String) {
        tab.loading = false
        tab.url = url
        tab.refreshNav()
        val t = view.title ?: ""
        if (t.isNotBlank()) tab.title = t
        if (!tab.incognito && url.startsWith("http")) Store.addHistory(t, url)
        tab.translateLang?.let { TranslateBridge.start(view, it) }
        // a page must never sit pushed sideways with an empty strip beside it
        if (view.scrollX != 0 && !tab.desktop) view.scrollTo(0, view.scrollY)
        if (Prefs.s.downloaderOn) view.evaluateJavascript(SCAN_JS, null)
        if (Prefs.s.blockAds) {
            view.evaluateJavascript(AdBlock.CLEAN_JS, null)
            view.postDelayed({ view.evaluateJavascript(AdBlock.CLEAN_JS, null) }, 2000)
            view.postDelayed({ view.evaluateJavascript(AdBlock.CLEAN_JS, null) }, 6000)
        }
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        tab.url = url
        maybePrefetch(url)
        tab.refreshNav()
        if (!isReload && url != tab.lastStarted) {
            // a single-page site (YouTube, Instagram, TikTok) changed page without a full load
            tab.lastStarted = url
            tab.media.clear()
            if (Prefs.s.downloaderOn) view.postDelayed({ view.evaluateJavascript(SCAN_JS, null) }, 1500)
        }
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (request.isForMainFrame && Browser.popupNavigated(tab, request.url)) {
            mainHandler.post { Browser.closeTab(tab) }
            return WebResourceResponse("text/plain", "UTF-8", 200, "OK", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
        }
        if (Prefs.s.blockAds && !request.isForMainFrame && AdBlock.isAd(request.url.host)) {
            return WebResourceResponse("text/plain", "UTF-8", 200, "OK", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
        }
        run {
            val u = request.url.toString()
            val k = sniffKind(u)
            if (k != null) mainHandler.post { tab.addMedia(listOf(MediaItem(u, k))) }
        }
        return null
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (!request.isForMainFrame) return
        val failing = request.url.toString()
        if (!failing.startsWith("http")) return
        val html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'>" +
            "<style>body{font-family:sans-serif;padding:28px;background:#0d1520;color:#e8eef7}a{color:#6aa8ff;font-size:18px}</style></head>" +
            "<body><h2>This page can't be reached</h2><p>${esc(hostOf(failing))}: ${esc(error.description.toString())}</p>" +
            "<p><a href=\"${esc(failing)}\">Try again</a></p></body></html>"
        view.loadDataWithBaseURL(failing, html, "text/html", "UTF-8", failing)
    }

    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        AlertDialog.Builder(a)
            .setTitle("Connection is not private")
            .setMessage("The security certificate of ${hostOf(error.url)} is not trusted. Attackers might be trying to steal your information.")
            .setPositiveButton("Go back") { _, _ -> handler.cancel() }
            .setNegativeButton("Continue anyway") { _, _ -> handler.proceed() }
            .setOnCancelListener { handler.cancel() }
            .show()
    }
}

private class ElenaChrome(private val a: Activity, private val tab: Tab) : WebChromeClient() {
    override fun onProgressChanged(view: WebView, newProgress: Int) {
        tab.progress = newProgress
        if (newProgress >= 100) tab.loading = false
    }

    override fun onReceivedTitle(view: WebView, title: String?) {
        if (!title.isNullOrBlank()) {
            tab.title = title
            if (!tab.incognito) Store.updateHistoryTitle(tab.url, title)
        }
    }

    override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
        tab.favicon = icon
    }

    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
        Browser.customCb?.onCustomViewHidden()
        Browser.customCb = callback
        Browser.customView = view
    }

    override fun onHideCustomView() {
        val v = Browser.customView
        (v?.parent as? android.view.ViewGroup)?.removeView(v)
        Browser.customView = null
        Browser.customCb?.onCustomViewHidden()
        Browser.customCb = null
    }

    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
        // Pages open extra windows for ads, for sign-in and for target=_blank links. Keep the person on the page: add the tab behind.
        // A window kept behind that turns out to be a sign-in page (Google, Facebook...) is brought to the front.
        val front = isUserGesture && !Prefs.s.blockAppJumps
        val t = Browser.newTab(null, tab.incognito, front, tab)
        t.popupCheck = !front
        t.autoPopup = Prefs.s.blockPopups && !isUserGesture
        val wv = Browser.ensureWeb(t)
        val transport = resultMsg.obj as WebView.WebViewTransport
        transport.webView = wv
        resultMsg.sendToTarget()
        return true
    }

    override fun onCloseWindow(window: WebView) {
        Browser.tabs.firstOrNull { it.webView === window }?.let { Browser.closeTab(it) }
    }

    override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
        AlertDialog.Builder(a).setTitle(hostOf(url)).setMessage(message)
            .setPositiveButton("OK") { _, _ -> result.confirm() }
            .setOnCancelListener { result.cancel() }.show()
        return true
    }

    override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
        AlertDialog.Builder(a).setTitle(hostOf(url)).setMessage(message)
            .setPositiveButton("OK") { _, _ -> result.confirm() }
            .setNegativeButton("Cancel") { _, _ -> result.cancel() }
            .setOnCancelListener { result.cancel() }.show()
        return true
    }

    override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String?, result: JsPromptResult): Boolean {
        val et = EditText(a)
        et.setText(defaultValue ?: "")
        AlertDialog.Builder(a).setTitle(hostOf(url)).setMessage(message).setView(et)
            .setPositiveButton("OK") { _, _ -> result.confirm(et.text.toString()) }
            .setNegativeButton("Cancel") { _, _ -> result.cancel() }
            .setOnCancelListener { result.cancel() }.show()
        return true
    }

    override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<android.net.Uri>>, params: FileChooserParams): Boolean {
        val act = Browser.act ?: return false
        return act.openFileChooser(cb, params)
    }

    override fun onPermissionRequest(request: PermissionRequest) {
        val needs = ArrayList<String>()
        val names = ArrayList<String>()
        for (r in request.resources) {
            when (r) {
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> {
                    needs += Manifest.permission.CAMERA
                    names += "camera"
                }
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> {
                    needs += Manifest.permission.RECORD_AUDIO
                    names += "microphone"
                }
            }
        }
        if (names.isEmpty()) {
            request.grant(request.resources)
            return
        }
        AlertDialog.Builder(a)
            .setTitle(hostOf(request.origin.toString()))
            .setMessage("Allow this site to use your ${names.joinToString(" and ")}?")
            .setPositiveButton("Allow") { _, _ ->
                val missing = needs.filter { ContextCompat.checkSelfPermission(a, it) != PackageManager.PERMISSION_GRANTED }
                if (missing.isEmpty()) {
                    request.grant(request.resources)
                } else {
                    Browser.act?.askAndroidPermissions(missing.toTypedArray()) { ok ->
                        if (ok) request.grant(request.resources) else request.deny()
                    } ?: request.deny()
                }
            }
            .setNegativeButton("Block") { _, _ -> request.deny() }
            .setOnCancelListener { request.deny() }
            .show()
    }

    override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
        AlertDialog.Builder(a)
            .setTitle(hostOf(origin))
            .setMessage("Allow this site to know your location?")
            .setPositiveButton("Allow") { _, _ ->
                val p = Manifest.permission.ACCESS_FINE_LOCATION
                if (ContextCompat.checkSelfPermission(a, p) == PackageManager.PERMISSION_GRANTED) {
                    callback.invoke(origin, true, false)
                } else {
                    Browser.act?.askAndroidPermissions(arrayOf(p)) { ok -> callback.invoke(origin, ok, false) }
                        ?: callback.invoke(origin, false, false)
                }
            }
            .setNegativeButton("Block") { _, _ -> callback.invoke(origin, false, false) }
            .setOnCancelListener { callback.invoke(origin, false, false) }
            .show()
    }

    override fun onConsoleMessage(m: ConsoleMessage): Boolean = true
}
