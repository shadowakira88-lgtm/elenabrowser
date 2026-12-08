package com.elena.browser

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A small log of what the app and the downloader did, so a problem can be sent to Elena with one tap. */
object AppLog {
    private val file get() = File(App.instance.filesDir, "log.txt")
    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    @Synchronized
    fun add(tag: String, msg: String) {
        try {
            val f = file
            if (f.length() > 400_000) {
                val t = f.readText()
                f.writeText(t.substring(t.length / 2))
            }
            var m = msg
            if (m.length > 9000) m = m.take(2000) + "\n   ...\n" + m.takeLast(7000)
            f.appendText("${stamp.format(Date())} [$tag] $m\n")
        } catch (e: Throwable) {
        }
    }

    fun e(tag: String, msg: String, t: Throwable?) {
        add(tag, if (t == null) msg else "$msg: ${t.javaClass.simpleName}: ${t.message}")
    }

    @Synchronized
    fun clear() {
        try {
            file.delete()
        } catch (e: Throwable) {
        }
    }

    private fun header(ctx: Context): String {
        val tab = try {
            Browser.current()?.url ?: ""
        } catch (e: Throwable) {
            ""
        }
        val s = Prefs.s
        return buildString {
            appendLine("Shadow Browser ${BuildConfig.VERSION_NAME}")
            appendLine("Android ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT}), ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            appendLine("yt-dlp: ${YtCore.version.value ?: "unknown"}, engine ready: ${YtCore.ready}${YtCore.error?.let { ", error: $it" } ?: ""}")
            appendLine("Downloader: ${s.downloaderOn}, use logins: ${s.useCookies}, Wi-Fi only: ${s.wifiOnly}")
            appendLine("VPN: ${Vpn.active ?: "off"}, DNS: ${if (s.dnsOn) s.dnsPreset + (if (s.dnsDoh) " (encrypted)" else "") else "off"}")
            appendLine("Save to: ${s.dest.label()}")
            appendLine("Online: ${NetState.online()}, unmetered: ${NetState.unmetered()}")
            if (tab.isNotEmpty()) appendLine("Page: $tab")
            appendLine("----")
        }
    }

    /** Opens the share sheet with the log as a text file. */
    fun share(ctx: Context) {
        try {
            val body = header(ctx) + (if (file.exists()) file.readText().takeLast(250_000) else "(the log is empty)\n")
            val f = File(ctx.cacheDir, "ElenaBrowser-log.txt")
            f.writeText(body)
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Shadow Browser log")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "Share log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(chooser)
        } catch (e: Throwable) {
            toast("Could not share the log: ${e.message}")
        }
    }
}
