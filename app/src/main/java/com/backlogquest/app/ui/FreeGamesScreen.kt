package com.backlogquest.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backlogquest.app.data.BacklogViewModel
import com.backlogquest.app.data.FreeGame
import com.backlogquest.app.data.FreeGames
import com.backlogquest.app.data.Game
import com.backlogquest.app.data.Platforms
import com.backlogquest.app.data.ReleaseReminders
import com.backlogquest.app.data.newId
import com.backlogquest.app.data.normTitle
import com.backlogquest.app.data.today
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The Free tab: games stores are giving away to keep, from Epic's own list and GamerPower's
 * tracker. GET opens the store's page to claim it there; CLAIMED marks it and adds it to your
 * backlog. Epic's next free games are listed under Coming next.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FreeGamesScreen(vm: BacklogViewModel) {
    val ctx = LocalContext.current
    val dir = ctx.filesDir
    val scope = rememberCoroutineScope()
    var book by remember { mutableStateOf(FreeGames.load(dir)) }
    // Bumped after each change to the book, so the list redraws.
    var rev by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var store by rememberSaveable { mutableStateOf("") }
    var showDone by rememberSaveable { mutableStateOf(false) }

    fun refresh() {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { FreeGames.fetch() }
            withContext(Dispatchers.IO) {
                val b = FreeGames.load(dir)
                if (r.games.isNotEmpty() || r.failed.isEmpty()) {
                    b.games = r.games
                    b.fetchedAt = System.currentTimeMillis()
                }
                // What's on screen now has been seen, so it isn't announced again later.
                b.announced += r.games.filter { !it.upcoming }.map { it.key }
                FreeGames.save(dir, b)
                book = b
            }
            if (r.failed.isNotEmpty()) error = "Couldn't reach ${r.failed.joinToString(" or ")}. " +
                if (r.games.isEmpty()) "Check your connection and try again." else "Showing the rest."
            busy = false
            rev++
        }
    }
    // Fetched again when the list is over half an hour old.
    LaunchedEffect(Unit) {
        if (System.currentTimeMillis() - book.fetchedAt > 30 * 60_000L) refresh()
    }

    fun change(edit: (FreeGames.Book) -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) {
                val b = FreeGames.load(dir)
                edit(b)
                FreeGames.save(dir, b)
                book = b
            }
            rev++
        }
    }

    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) vm.showToast("NO NOTIFICATIONS\nNotifications are off for BacklogQuest")
    }

    val s = vm.state
    val owned = remember(s.games) { s.games.map { normTitle(it.title) }.toSet() }
    val live = remember(book, rev) { FreeGames.live(book.games) }
    val stores = remember(live) { live.groupingBy { it.store }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val shown = remember(live, store, showDone, rev, book) {
        live.filter { g ->
            (store.isBlank() || g.store == store) &&
                (showDone || (g.key !in book.claimed && g.key !in book.hidden))
        }
    }
    val now = shown.filter { !it.upcoming }
    val next = shown.filter { it.upcoming }
    val doneCount = live.count { it.key in book.claimed || it.key in book.hidden }

    fun claim(g: FreeGame) {
        change { it.claimed += g.key; it.hidden -= g.key }
        if (normTitle(g.title) in owned) {
            vm.showToast("MARKED CLAIMED\n${g.title}")
            return
        }
        val st = vm.state
        val platform = Platforms.Matcher(st.platforms).of(g.platform) ?: g.platform
        val game = Game(
            id = newId(), title = g.title, device = st.devices.first().id, status = "backlog",
            desc = g.description.take(400), cover = g.cover, platform = platform,
            source = g.store, addedAt = today(), order = System.currentTimeMillis(),
        )
        vm.update { it.copy(games = it.games + game) }
        vm.showToast("CLAIMED · ADDED TO BACKLOG\n${g.title}")
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("FREE GAMES", Modifier.weight(1f))
                    Hint("${now.size} free now")
                }
                Hint(
                    "Games the stores are giving away to keep: Epic, Steam, GOG, Prime Gaming, itch.io, Ubisoft, EA, " +
                        "Battle.net, IndieGala, Google Play, consoles and more. GET opens the store's page to claim it " +
                        "there; CLAIMED adds it to your backlog.",
                )
                CheckRow(
                    "Tell me about new free games",
                    "Checks every few hours and sends a notification when a store starts giving one away.",
                    book.notify,
                ) {
                    val on = !book.notify
                    change { b ->
                        b.notify = on
                        // Turning it on: what's free now counts as seen, so only new ones are announced.
                        if (on) b.announced += FreeGames.live(b.games).filter { !it.upcoming }.map { it.key }
                    }
                    FreeGames.schedule(ctx, on)
                    if (on && Build.VERSION.SDK_INT >= 33 && !ReleaseReminders.canNotify(ctx)) {
                        askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                if (stores.size > 1) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TabChip("All", store.isBlank()) { store = "" }
                        stores.forEach { st -> TabChip(st, store == st) { store = if (store == st) "" else st } }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PixelButton(if (busy) "LOADING…" else "REFRESH", enabled = !busy) { refresh() }
                    if (doneCount > 0) TabChip(if (showDone) "Hide claimed ($doneCount)" else "Show claimed ($doneCount)", showDone) {
                        showDone = !showDone
                    }
                }
                if (book.fetchedAt > 0) Hint("Checked ${UPDATED.format(Instant.ofEpochMilli(book.fetchedAt).atZone(ZoneId.systemDefault()))}")
            }
        }
        error?.let { e -> item { Panel { Text(e, color = BQ.Ink, fontSize = 14.sp) } } }
        if (busy && live.isEmpty()) item { Hint("Looking for free games…") }
        if (!busy && book.fetchedAt > 0 && shown.isEmpty()) item {
            Hint(if (live.isEmpty()) "Nothing's being given away right now." else "Nothing left here: you've claimed or hidden them all.")
        }

        if (now.isNotEmpty()) item(key = "h:now") { Group("FREE NOW") }
        items(now, key = { "n:" + it.key }) { g ->
            FreeRow(
                g, mark(g, book, owned), rev,
                onGet = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(g.url))) } },
                onClaim = { claim(g) },
                onHide = {
                    if (g.key in book.claimed || g.key in book.hidden) change { it.claimed -= g.key; it.hidden -= g.key }
                    else change { it.hidden += g.key }
                },
            )
        }
        if (next.isNotEmpty()) {
            item(key = "h:next") { Group("COMING NEXT") }
            items(next, key = { "u:" + it.key }) { g ->
                FreeRow(
                    g, mark(g, book, owned), rev,
                    onGet = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(g.url))) } },
                    onClaim = null,
                    onHide = {
                        if (g.key in book.hidden) change { it.hidden -= g.key } else change { it.hidden += g.key }
                    },
                )
            }
        }
        item {
            Hint(
                "Lists from the Epic Games Store and GamerPower (gamerpower.com). Prices are what the game usually costs.",
                Modifier.padding(top = 8.dp),
            )
        }
    }
}

private val UPDATED = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm")
private val WHEN = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm")

private fun mark(g: FreeGame, b: FreeGames.Book, owned: Set<String>): String? = when {
    g.key in b.claimed -> "CLAIMED"
    g.key in b.hidden -> "HIDDEN"
    normTitle(g.title) in owned -> "IN YOUR GAMES"
    else -> null
}

/** "Free until Thu 17 Dec, 16:00 · 3 days left", or when an upcoming one starts. */
private fun timing(g: FreeGame): String {
    val zone = ZoneId.systemDefault()
    val nowS = System.currentTimeMillis() / 1000
    fun at(t: Long) = WHEN.format(Instant.ofEpochSecond(t).atZone(zone))
    fun left(t: Long): String {
        val h = (t - nowS) / 3600
        return when {
            h < 1 -> "under an hour left"
            h < 48 -> "$h hours left"
            else -> "${h / 24} days left"
        }
    }
    return when {
        g.upcoming && g.starts > 0 -> "Free from ${at(g.starts)}" + (if (g.ends > 0) " to ${at(g.ends)}" else "")
        g.ends > 0 -> "Free until ${at(g.ends)} · ${left(g.ends)}"
        else -> "No end date given"
    }
}

@Composable
private fun Group(text: String) {
    Text(text, Modifier.padding(top = 6.dp), color = BQ.B, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 13.sp)
}

@Composable
private fun FreeRow(
    g: FreeGame,
    mark: String?,
    @Suppress("UNUSED_PARAMETER") rev: Int,
    onGet: () -> Unit,
    onClaim: (() -> Unit)?,
    onHide: () -> Unit,
) {
    Tile(Modifier.fillMaxWidth(), onClick = onGet, padding = 8.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(g.title, g.store, g.cover, Modifier.width(56.dp), small = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(g.title, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(g.store, g.worth.takeIf { it.isNotBlank() }?.let { "usually $it" }).filterNotNull().joinToString(" · "),
                    color = BQ.B, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(timing(g), color = BQ.Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (mark != null) Text(mark, color = BQ.A, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                SmallAction(if (g.upcoming) "VIEW" else "GET", BQ.B, onGet)
                if (onClaim != null && mark != "CLAIMED") SmallAction("✓ CLAIMED", BQ.A, onClaim)
                SmallAction(if (mark == "CLAIMED" || mark == "HIDDEN") "UNDO" else "HIDE", BQ.Muted, onHide)
            }
        }
    }
}

@Composable
private fun SmallAction(text: String, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 7.dp),
        color = color, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 12.sp,
    )
}
