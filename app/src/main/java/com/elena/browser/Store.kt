package com.elena.browser

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Page(val title: String, val url: String, val time: Long = System.currentTimeMillis())

/** Bookmarks and history, saved as small JSON files. */
object Store {
    private lateinit var dir: File
    val bookmarks = MutableStateFlow<List<Page>>(emptyList())
    val history = MutableStateFlow<List<Page>>(emptyList())
    val shortcuts = MutableStateFlow<List<Page>>(emptyList())

    private val defaultShortcuts = listOf(
        Page("Google", "https://www.google.com"), Page("YouTube", "https://m.youtube.com"),
        Page("Instagram", "https://www.instagram.com"), Page("TikTok", "https://www.tiktok.com"),
        Page("Facebook", "https://m.facebook.com"), Page("X", "https://x.com"),
        Page("Wikipedia", "https://www.wikipedia.org"), Page("Reddit", "https://www.reddit.com"),
    )

    @Synchronized
    fun setShortcuts(l: List<Page>) {
        shortcuts.value = l
        write("shortcuts.json", l)
    }

    fun init(c: Context) {
        dir = c.filesDir
        bookmarks.value = read("bookmarks.json")
        history.value = read("history.json")
        shortcuts.value = if (File(dir, "shortcuts.json").exists()) read("shortcuts.json") else defaultShortcuts
    }

    private fun read(name: String): List<Page> = try {
        val f = File(dir, name)
        if (!f.exists()) {
            emptyList()
        } else {
            val a = JSONArray(f.readText())
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                Page(o.optString("t"), o.getString("u"), o.optLong("m"))
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun write(name: String, list: List<Page>) {
        try {
            val a = JSONArray()
            list.forEach { a.put(JSONObject().put("t", it.title).put("u", it.url).put("m", it.time)) }
            File(dir, name).writeText(a.toString())
        } catch (e: Exception) {
        }
    }

    fun isBookmarked(url: String) = bookmarks.value.any { it.url == url }

    @Synchronized
    fun toggleBookmark(title: String, url: String) {
        val l = if (isBookmarked(url)) bookmarks.value.filter { it.url != url } else listOf(Page(title.ifBlank { url }, url)) + bookmarks.value
        bookmarks.value = l
        write("bookmarks.json", l)
    }

    @Synchronized
    fun removeBookmark(url: String) {
        bookmarks.value = bookmarks.value.filter { it.url != url }
        write("bookmarks.json", bookmarks.value)
    }

    @Synchronized
    fun addHistory(title: String, url: String) {
        if (!url.startsWith("http")) return
        val cur = history.value
        val l = (listOf(Page(title.ifBlank { url }, url)) + cur.filter { it.url != url }).take(1500)
        history.value = l
        write("history.json", l)
    }

    @Synchronized
    fun updateHistoryTitle(url: String, title: String) {
        val cur = history.value
        if (cur.isEmpty() || cur[0].url != url || title.isBlank()) return
        val l = listOf(cur[0].copy(title = title)) + cur.drop(1)
        history.value = l
        write("history.json", l)
    }

    @Synchronized
    fun removeHistory(url: String) {
        history.value = history.value.filter { it.url != url }
        write("history.json", history.value)
    }

    @Synchronized
    fun clearHistory() {
        history.value = emptyList()
        write("history.json", emptyList())
    }
}
