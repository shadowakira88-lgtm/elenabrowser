package com.elena.browser

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** Where finished downloads go: a folder on this phone, or a folder on a phone paired in Shadow Explorer. */
data class Dest(
    val kind: String = "local",
    val localDir: String = "",
    val peerId: String = "",
    val peerName: String = "",
    val peerDir: String = "",
) {
    val isPeer get() = kind == "peer"

    fun label(): String = if (isPeer) "$peerName: $peerDir" else "This phone: ${localDir.ifEmpty { defaultDownloadDir() }}"

    fun toJson(): JSONObject = JSONObject().put("k", kind).put("l", localDir).put("pi", peerId)
        .put("pn", peerName).put("pd", peerDir)

    companion object {
        fun fromJson(o: JSONObject) = Dest(
            o.optString("k", "local"), o.optString("l", ""), o.optString("pi", ""),
            o.optString("pn", ""), o.optString("pd", ""),
        )
    }
}

data class Settings(
    val downloaderOn: Boolean = false,
    val useCookies: Boolean = true,
    val wifiOnly: Boolean = false,
    val maxActive: Int = 3,
    val keepLocalCopy: Boolean = false,
    val engine: String = "google",
    val homepage: String = "",
    val desktopDefault: Boolean = false,
    val js: Boolean = true,
    val blockPopups: Boolean = true,
    val blockAds: Boolean = true,
    val blockAppJumps: Boolean = true,
    val askWhere: Boolean = true,
    /** What a tap on a finished download does: "ask", "explorer" (Shadow Explorer viewer) or "other" (Android app chooser). */
    val openWith: String = "ask",
    val thirdPartyCookies: Boolean = true,
    val dest: Dest = Dest(localDir = defaultDownloadDir()),
    val vpnBest: Boolean = true,
    val vpnAuto: Boolean = false,
    val vpnLast: String = "",
    val dnsOn: Boolean = false,
    val dnsPreset: String = "cloudflare",
    val dnsDoh: Boolean = true,
    val dnsCustom: String = "",
)

object Prefs {
    private lateinit var sp: SharedPreferences
    var s by mutableStateOf(Settings())
        private set

    fun init(c: Context) {
        sp = c.getSharedPreferences("elena_browser", Context.MODE_PRIVATE)
        val d = Settings()
        val dest = try {
            val j = sp.getString("dest", null)
            if (j == null) d.dest else Dest.fromJson(JSONObject(j))
        } catch (e: Exception) {
            d.dest
        }
        s = Settings(
            downloaderOn = sp.getBoolean("dl_on", d.downloaderOn),
            useCookies = sp.getBoolean("cookies", d.useCookies),
            wifiOnly = sp.getBoolean("wifi_only", d.wifiOnly),
            maxActive = sp.getInt("max_active", d.maxActive),
            keepLocalCopy = sp.getBoolean("keep_copy", d.keepLocalCopy),
            engine = sp.getString("engine", d.engine) ?: d.engine,
            homepage = sp.getString("home", d.homepage) ?: "",
            desktopDefault = sp.getBoolean("desktop", d.desktopDefault),
            js = sp.getBoolean("js", d.js),
            blockPopups = sp.getBoolean("popups", d.blockPopups),
            blockAds = sp.getBoolean("block_ads", d.blockAds),
            blockAppJumps = sp.getBoolean("block_app_jumps", d.blockAppJumps),
            askWhere = sp.getBoolean("ask_where", d.askWhere),
            openWith = sp.getString("open_with", d.openWith) ?: d.openWith,
            thirdPartyCookies = sp.getBoolean("tp_cookies", d.thirdPartyCookies),
            dest = if (dest.localDir.isEmpty()) dest.copy(localDir = defaultDownloadDir()) else dest,
            vpnBest = sp.getBoolean("vpn_best", d.vpnBest),
            vpnAuto = sp.getBoolean("vpn_auto", d.vpnAuto),
            vpnLast = sp.getString("vpn_last", "") ?: "",
            dnsOn = sp.getBoolean("dns_on", d.dnsOn),
            dnsPreset = sp.getString("dns_preset", d.dnsPreset) ?: d.dnsPreset,
            dnsDoh = sp.getBoolean("dns_doh", d.dnsDoh),
            dnsCustom = sp.getString("dns_custom", "") ?: "",
        )
    }

    fun update(f: (Settings) -> Settings) {
        s = f(s)
        sp.edit()
            .putBoolean("dl_on", s.downloaderOn).putBoolean("cookies", s.useCookies)
            .putBoolean("wifi_only", s.wifiOnly).putInt("max_active", s.maxActive)
            .putBoolean("keep_copy", s.keepLocalCopy).putString("engine", s.engine)
            .putString("home", s.homepage).putBoolean("desktop", s.desktopDefault)
            .putBoolean("js", s.js).putBoolean("popups", s.blockPopups)
            .putBoolean("block_ads", s.blockAds).putBoolean("block_app_jumps", s.blockAppJumps).putBoolean("ask_where", s.askWhere).putString("open_with", s.openWith)
            .putBoolean("tp_cookies", s.thirdPartyCookies).putString("dest", s.dest.toJson().toString())
            .putBoolean("vpn_best", s.vpnBest).putBoolean("vpn_auto", s.vpnAuto).putString("vpn_last", s.vpnLast)
            .putBoolean("dns_on", s.dnsOn).putString("dns_preset", s.dnsPreset).putBoolean("dns_doh", s.dnsDoh)
            .putString("dns_custom", s.dnsCustom)
            .apply()
    }

    var translateLang: String
        get() = sp.getString("tr_lang", "ms") ?: "ms"
        set(v) { sp.edit().putString("tr_lang", v).apply() }

    fun fabPos(key: String): androidx.compose.ui.geometry.Offset =
        androidx.compose.ui.geometry.Offset(sp.getFloat("fab_${key}_x", 0f), sp.getFloat("fab_${key}_y", 0f))

    fun saveFabPos(key: String, o: androidx.compose.ui.geometry.Offset) {
        sp.edit().putFloat("fab_${key}_x", o.x).putFloat("fab_${key}_y", o.y).apply()
    }

    fun saveTabs(urls: List<String>, current: Int) {
        sp.edit().putString("tabs", JSONArray(urls).toString()).putInt("tab_cur", current).apply()
    }

    fun loadTabs(): Pair<List<String>, Int> {
        return try {
            val a = JSONArray(sp.getString("tabs", "[]"))
            Pair((0 until a.length()).map { a.getString(it) }, sp.getInt("tab_cur", 0))
        } catch (e: Exception) {
            Pair(emptyList(), 0)
        }
    }

    fun searchUrl(q: String): String {
        val e = android.net.Uri.encode(q)
        return when (s.engine) {
            "duck" -> "https://duckduckgo.com/?q=$e"
            "bing" -> "https://www.bing.com/search?q=$e"
            "brave" -> "https://search.brave.com/search?q=$e"
            else -> "https://www.google.com/search?q=$e"
        }
    }
}
