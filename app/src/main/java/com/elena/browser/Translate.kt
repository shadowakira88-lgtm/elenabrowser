package com.elena.browser

import android.webkit.JavascriptInterface
import android.webkit.WebView
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.Executors

/**
 * Translates the text of a page inside the page itself, like Chrome does. The phone loads the page as usual;
 * only the pieces of text are sent to Google Translate and put back in place.
 */
class TranslateBridge(private val wv: WebView) {
    @JavascriptInterface
    fun tr(rid: Int, lang: String, json: String) {
        if (json.length > 300_000 || !lang.matches(Regex("[A-Za-z-]{2,8}"))) return
        pool.execute {
            val out = JSONArray()
            try {
                val arr = JSONArray(json)
                for (i in 0 until arr.length()) out.put(one(lang, arr.optString(i)))
            } catch (e: Throwable) {
            }
            mainHandler.post { wv.evaluateJavascript("window.__stRes&&window.__stRes($rid,$out)", null) }
        }
    }

    private fun one(lang: String, text: String): String {
        if (text.isBlank()) return ""
        val key = "$lang\u0000$text"
        synchronized(cache) { cache[key] }?.let { return it }
        return try {
            val body = FormBody.Builder().add("q", text).build()
            val req = Request.Builder()
                .url("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$lang&dt=t")
                .post(body).build()
            Engine.http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return ""
                val segs = JSONArray(r.body?.string() ?: return "").getJSONArray(0)
                val sb = StringBuilder()
                for (i in 0 until segs.length()) sb.append(segs.getJSONArray(i).optString(0, ""))
                val s = sb.toString()
                if (s.isNotEmpty()) synchronized(cache) { cache[key] = s }
                s
            }
        } catch (e: Throwable) {
            ""
        }
    }

    companion object {
        private val pool = Executors.newFixedThreadPool(6)
        private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
            override fun removeEldestEntry(e: MutableMap.MutableEntry<String, String>) = size > 5000
        }

        private const val JS = """
(function(L){
  if (window.__stOff) window.__stOff();
  var SKIP = {SCRIPT:1,STYLE:1,NOSCRIPT:1,TEXTAREA:1,CODE:1,PRE:1,INPUT:1,SELECT:1,OPTION:1};
  var rid = 0, pending = {}, done = [], mine = new WeakMap(), on = true, timer = 0;
  var hasLetter = /\p{L}/u;
  function collect(root) {
    var out = [], w = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, null), n;
    while ((n = w.nextNode())) {
      var p = n.parentNode, v = n.nodeValue;
      if (!p || SKIP[p.nodeName] || p.isContentEditable) continue;
      if (!v || !hasLetter.test(v)) continue;
      if (mine.get(n) === v) continue;
      out.push(n);
    }
    return out;
  }
  function run(root) {
    if (!on || !root) return;
    var nodes = collect(root);
    for (var i = 0; i < nodes.length; i += 12) {
      var part = nodes.slice(i, i + 12), id = ++rid;
      pending[id] = part.map(function (n) { return {n: n, v: n.nodeValue}; });
      ShadowTr.tr(id, L, JSON.stringify(part.map(function (n) { return n.nodeValue.trim(); })));
    }
  }
  window.__stRes = function (id, arr) {
    var items = pending[id]; delete pending[id];
    if (!items || !on) return;
    for (var i = 0; i < items.length; i++) {
      var it = items[i], t = arr && arr[i];
      if (!t || !it.n.isConnected || it.n.nodeValue !== it.v) continue;
      var lead = it.v.match(/^\s*/)[0], trail = it.v.match(/\s*$/)[0];
      var nv = lead + t + trail;
      mine.set(it.n, nv);
      done.push({n: it.n, o: it.v});
      it.n.nodeValue = nv;
    }
  };
  var mo = new MutationObserver(function () {
    clearTimeout(timer);
    timer = setTimeout(function () { run(document.body); }, 500);
  });
  mo.observe(document.documentElement, {childList: true, subtree: true, characterData: true});
  window.__stOff = function () {
    on = false; mo.disconnect(); clearTimeout(timer);
    for (var i = 0; i < done.length; i++) { var d = done[i]; try { if (d.n.isConnected && mine.get(d.n) === d.n.nodeValue) d.n.nodeValue = d.o; } catch (e) {} }
    done = []; window.__stOff = null; window.__stRes = null;
  };
  if (document.body) run(document.body);
})
"""

        fun start(wv: WebView, lang: String) {
            wv.evaluateJavascript("$JS('$lang');", null)
        }

        fun stop(wv: WebView) {
            wv.evaluateJavascript("window.__stOff&&window.__stOff()", null)
        }
    }
}
