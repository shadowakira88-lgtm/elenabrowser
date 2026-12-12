package com.elena.browser

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var permCb: ((Boolean) -> Unit)? = null

    private val fileLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val cb = fileCb
        fileCb = null
        cb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
    }

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val cb = permCb
        permCb = null
        cb?.invoke(res.isNotEmpty() && res.values.all { it })
    }

    private val torrentPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) addTorrentFile(uri)
    }

    private var vpnCb: ((Boolean) -> Unit)? = null
    private val vpnLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val cb = vpnCb
        vpnCb = null
        cb?.invoke(r.resultCode == RESULT_OK)
    }

    /** Android asks once for the VPN permission. The VPN only covers this app. */
    fun askVpn(cb: (Boolean) -> Unit) {
        val i = android.net.VpnService.prepare(this)
        if (i == null) {
            cb(true)
        } else {
            vpnCb = cb
            vpnLauncher.launch(i)
        }
    }

    private var confCb: ((String, String) -> Unit)? = null
    private val confPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val cb = confCb
        confCb = null
        if (uri != null && cb != null) {
            try {
                val text = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                var name = uri.lastPathSegment?.substringAfterLast('/') ?: "server.conf"
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) name = c.getString(0) ?: name
                }
                cb(name, text)
            } catch (e: Exception) {
                toast("Cannot read the file")
            }
        }
    }

    fun pickConf(cb: (String, String) -> Unit) {
        confCb = cb
        confPicker.launch(arrayOf("*/*"))
    }

    fun openFileChooser(cb: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        fileCb?.onReceiveValue(null)
        fileCb = cb
        return try {
            fileLauncher.launch(params.createIntent())
            true
        } catch (e: Exception) {
            fileCb = null
            false
        }
    }

    fun askAndroidPermissions(perms: Array<String>, cb: (Boolean) -> Unit) {
        permCb = cb
        permLauncher.launch(perms)
    }

    private var voiceCb: ((String) -> Unit)? = null
    private val voiceLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val cb = voiceCb
        voiceCb = null
        val q = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == RESULT_OK && !q.isNullOrBlank()) cb?.invoke(q)
    }

    /** Speak a search. Uses the phone's own speech recogniser. */
    fun voiceSearch(cb: (String) -> Unit) {
        voiceCb = cb
        try {
            voiceLauncher.launch(
                Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM),
            )
        } catch (e: Exception) {
            voiceCb = null
            toast("Voice search is not available on this phone")
        }
    }

    fun pickTorrent() {
        torrentPicker.launch(arrayOf("application/x-bittorrent", "application/octet-stream", "*/*"))
    }

    fun setFullscreenOrientation(on: Boolean) {
        requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    private fun addTorrentFile(uri: Uri) {
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw Exception("Cannot read the file")
            Browser.checkStorage()
            Downloads.enqueueTorrent("torrent-file", uri.lastPathSegment?.substringAfterLast('/')?.removeSuffix(".torrent"), Prefs.s.dest, bytes)
            toast("Torrent added to Downloads")
            Browser.screen = Screen.DOWNLOADS
        } catch (e: Exception) {
            toast("Could not open the torrent: ${e.message}")
        }
    }

    private fun handleIntent(i: Intent?) {
        i ?: return
        when (i.action) {
            Intent.ACTION_VIEW -> {
                val d = i.data
                if (d != null) {
                    val s = d.scheme ?: ""
                    val path = d.toString().substringBefore('?')
                    when {
                        s == "magnet" -> Browser.confirmTorrent(d.toString())
                        (s == "content" || s == "file") -> addTorrentFile(d)
                        (s == "http" || s == "https") && path.endsWith(".torrent") -> Browser.confirmTorrent(d.toString())
                        s == "http" || s == "https" -> Browser.newTab(d.toString())
                    }
                }
            }
            Intent.ACTION_SEND -> {
                val t = i.getStringExtra(Intent.EXTRA_TEXT)
                if (!t.isNullOrBlank()) {
                    val m = Regex("https?://\\S+|magnet:\\S+").find(t)
                    Browser.newTab(m?.value ?: t)
                }
            }
        }
        if (i.getStringExtra("screen") == "downloads") Browser.screen = Screen.DOWNLOADS
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Browser.act = this
        if (Browser.tabs.isEmpty()) {
            Browser.dropIncognito()
            Browser.restoreTabs()
        }
        handleIntent(intent)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) { }.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { ElenaTheme { Root() } }
        Updater.check()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onPause() {
        Browser.saveTabs()
        super.onPause()
    }

    override fun onDestroy() {
        Browser.saveTabs()
        Browser.destroyAll()
        Browser.tabs.clear()
        Browser.customView = null
        Browser.act = null
        super.onDestroy()
    }
}
