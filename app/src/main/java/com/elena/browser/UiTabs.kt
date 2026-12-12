package com.elena.browser

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TopTitle(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabsScreen() {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        TopTitle("${Browser.tabs.size} tabs", { Browser.screen = Screen.BROWSER }) {
            IconButton(onClick = {
                Browser.newTab(null, true)
                Browser.screen = Screen.BROWSER
            }) { Icon(Icons.Filled.VisibilityOff, contentDescription = "New incognito tab") }
            IconButton(onClick = {
                Browser.newTab()
                Browser.screen = Screen.BROWSER
            }) { Icon(Icons.Filled.Add, contentDescription = "New tab") }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(Browser.tabs.toList(), key = { it.id }) { t ->
                val selected = Browser.current() === t
                val dismiss = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
                    if (v != SwipeToDismissBoxValue.Settled) {
                        Browser.closeTab(t)
                        true
                    } else false
                })
                SwipeToDismissBox(state = dismiss, backgroundContent = {}) {
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable {
                            Browser.cur = Browser.tabs.indexOf(t).coerceAtLeast(0)
                            Browser.screen = Screen.BROWSER
                        },
                        colors = CardDefaults.cardColors(containerColor = if (t.incognito) cs.primaryContainer else if (selected) cs.surfaceContainerHigh else cs.surfaceContainer),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val fav = t.favicon
                                if (fav != null) {
                                    Image(fav.asImageBitmap(), contentDescription = null, modifier = Modifier.size(18.dp))
                                } else {
                                    Icon(if (t.incognito) Icons.Filled.VisibilityOff else Icons.Filled.Public, contentDescription = null, modifier = Modifier.size(18.dp), tint = cs.onSurfaceVariant)
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(t.displayTitle(), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                IconButton(onClick = { Browser.closeTab(t) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Filled.Close, contentDescription = "Close tab", modifier = Modifier.size(18.dp))
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            val img = t.thumb
                            Box(Modifier.fillMaxWidth().height(if (t.hideContent || img == null) 56.dp else 150.dp).clip(RoundedCornerShape(10.dp))) {
                                if (!t.hideContent && img != null) {
                                    Image(
                                        img.asImageBitmap(), contentDescription = null,
                                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                                    )
                                } else {
                                    Column(Modifier.fillMaxSize().padding(end = 36.dp), verticalArrangement = Arrangement.Center) {
                                        Text(if (t.url.isBlank()) "New tab" else hostOf(t.url), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = cs.onSurfaceVariant)
                                        if (t.incognito) Text("Incognito", fontSize = 11.sp, color = cs.primary)
                                    }
                                }
                                if (t.url.isNotBlank()) {
                                    IconButton(
                                        onClick = { t.hideContent = !t.hideContent },
                                        modifier = Modifier.align(Alignment.TopEnd).size(32.dp),
                                    ) {
                                        Icon(
                                            if (t.hideContent) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                            contentDescription = if (t.hideContent) "Show content" else "Hide content",
                                            modifier = Modifier.size(20.dp),
                                            tint = if (!t.hideContent && img != null) androidx.compose.ui.graphics.Color.White else cs.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageList(title: String, pages: List<Page>, onRemove: (Page) -> Unit, actions: @Composable () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        TopTitle(title, { Browser.screen = Screen.BROWSER }, actions)
        if (pages.isEmpty()) {
            Text("Nothing here yet", modifier = Modifier.padding(24.dp), color = cs.onSurfaceVariant)
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(pages, key = { it.url + it.time }) { p ->
                Row(
                    Modifier.fillMaxWidth().clickable {
                        val t = Browser.current()
                        if (t != null) Browser.go(t, p.url) else Browser.newTab(p.url)
                        Browser.screen = Screen.BROWSER
                    }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Public, contentDescription = null, tint = cs.onSurfaceVariant)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.title.ifBlank { p.url }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(p.url, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = cs.onSurfaceVariant)
                    }
                    IconButton(onClick = { onRemove(p) }) { Icon(Icons.Filled.Close, contentDescription = "Remove") }
                }
            }
        }
    }
}

@Composable
fun BookmarksScreen() {
    val l by Store.bookmarks.collectAsState()
    PageList("Bookmarks", l, { Store.removeBookmark(it.url) })
}

@Composable
fun HistoryScreen() {
    val l by Store.history.collectAsState()
    PageList("History", l, { Store.removeHistory(it.url) }) {
        IconButton(onClick = { Store.clearHistory() }) { Icon(Icons.Filled.Delete, contentDescription = "Clear history") }
    }
}
