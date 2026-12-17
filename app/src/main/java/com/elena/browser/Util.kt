package com.elena.browser

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.io.File
import java.util.Locale

val mainHandler = Handler(Looper.getMainLooper())

fun toast(msg: String) {
    mainHandler.post { Toast.makeText(App.instance, msg, Toast.LENGTH_LONG).show() }
}

fun fmtSize(b: Long): String {
    if (b < 0) return "?"
    val u = arrayOf("B", "KB", "MB", "GB", "TB")
    var v = b.toDouble()
    var i = 0
    while (v >= 1024 && i < u.size - 1) {
        v /= 1024
        i++
    }
    if (i == 0) return "$b B"
    return String.format(Locale.US, if (v >= 100) "%.0f %s" else "%.1f %s", v, u[i])
}

fun fmtSpeed(b: Long) = fmtSize(b) + "/s"

fun fmtEta(s: Long): String {
    if (s < 0) return ""
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "${h}h ${m}m" else if (m > 0) "${m}m ${sec}s" else "${sec}s"
}

fun fmtDuration(sec: Long): String {
    if (sec <= 0) return ""
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

fun safeName(s: String, max: Int = 120): String {
    var t = s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.')
    if (t.isEmpty()) t = "file"
    return if (t.length > max) t.take(max) else t
}

fun mimeOf(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
}

fun uniqueFile(dir: File, name: String): File {
    var f = File(dir, name)
    if (!f.exists()) return f
    val hasExt = name.contains('.') && !name.startsWith(".")
    val base = if (hasExt) name.substringBeforeLast('.') else name
    val ext = if (hasExt) name.substringAfterLast('.') else ""
    var i = 1
    while (true) {
        f = File(dir, if (ext.isEmpty()) "$base ($i)" else "$base ($i).$ext")
        if (!f.exists()) return f
        i++
    }
}

fun copyRec(src: File, dst: File) {
    if (src.isDirectory) {
        dst.mkdirs()
        src.listFiles()?.forEach { copyRec(it, File(dst, it.name)) }
    } else {
        dst.parentFile?.mkdirs()
        src.copyTo(dst, overwrite = true)
    }
}

fun movePath(src: File, dst: File) {
    dst.parentFile?.mkdirs()
    if (src.renameTo(dst)) return
    try {
        copyRec(src, dst)
    } catch (e: Exception) {
        // never leave a half-written copy behind: a retry would make "name (1)", "name (2)"...
        try { dst.deleteRecursively() } catch (_: Exception) {}
        throw e
    }
    src.deleteRecursively()
}

/**
 * Can a single file of [size] bytes be stored in [dir]? A memory card formatted as FAT32 refuses
 * any file of 4 GB or more, so we ask the card for that size first with an empty probe file.
 */
fun canHoldFile(dir: File, size: Long): Boolean {
    if (size < 4L * 1024 * 1024 * 1024 - 1) return true
    val probe = File(dir, ".elena-size-probe")
    return try {
        java.io.RandomAccessFile(probe, "rw").use { it.setLength(size) }
        true
    } catch (e: Exception) {
        false
    } finally {
        try { probe.delete() } catch (_: Exception) {}
    }
}

fun hostOf(url: String): String = try {
    Uri.parse(url).host?.removePrefix("www.") ?: url
} catch (e: Exception) {
    url
}

fun defaultDownloadDir(): String =
    File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ElenaBrowser").path

/**
 * The storage volumes of this phone: the internal storage and any memory card or USB drive.
 * "/storage" itself cannot be listed by apps, so the folder picker shows these instead.
 */
fun storageRoots(ctx: Context): List<Pair<String, String>> {
    val out = LinkedHashMap<String, String>()
    out["/storage/emulated/0"] = "Internal storage"
    try {
        ctx.getExternalFilesDirs(null).filterNotNull().forEach { d ->
            val root = d.path.substringBefore("/Android/data")
            if (root.startsWith("/storage/") && root != "/storage/emulated/0" && !root.startsWith("/storage/emulated")) {
                out[root] = "Memory card (" + root.substringAfterLast('/') + ")"
            }
        }
    } catch (e: Exception) {
    }
    try {
        File("/storage").listFiles()?.forEach { f ->
            if (f.isDirectory && f.name != "self" && f.name != "emulated" && f.canRead() && !out.containsKey(f.path)) {
                out[f.path] = "Memory card (" + f.name + ")"
            }
        }
    } catch (e: Exception) {
    }
    return out.map { Pair(it.value, it.key) }
}

object Perm {
    fun hasStorage(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    fun hasNotifications(ctx: Context): Boolean = androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    fun notificationIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    fun installIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun unrestrictedBattery(ctx: Context): Boolean =
        (ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)

    fun batteryIntent(): Intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun settingsIntent(ctx: Context): Intent {
        val pkg = Uri.parse("package:${ctx.packageName}")
        return Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

object NetState {
    private fun cm() = App.instance.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun online(): Boolean {
        val c = cm()
        val n = c.activeNetwork ?: return false
        val caps = c.getNetworkCapabilities(n) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun unmetered(): Boolean = !cm().isActiveNetworkMetered
}
