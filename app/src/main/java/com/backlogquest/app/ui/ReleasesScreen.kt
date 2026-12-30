package com.backlogquest.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.backlogquest.app.data.ReleaseReminders
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backlogquest.app.data.BacklogViewModel
import com.backlogquest.app.data.Igdb
import com.backlogquest.app.data.normTitle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * The Upcoming and Just released tabs: games coming out (or just out) on your platforms, from IGDB.
 * Each game shows its date, your platforms it's on, and whether it's already in your lists.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReleasesScreen(vm: BacklogViewModel, upcoming: Boolean) {
    val s = vm.state
    val ctx = LocalContext.current
    val windows = if (upcoming) listOf(30 to "Next 30 days", 90 to "3 months", 365 to "12 months")
    else listOf(7 to "Last 7 days", 30 to "30 days", 90 to "3 months")
    var days by rememberSaveable(upcoming) { mutableStateOf(if (upcoming) 90 else 30) }
    var watchedOnly by rememberSaveable(upcoming) { mutableStateOf(true) }
    var platform by rememberSaveable(upcoming) { mutableStateOf("") }
    val key = vm.releaseKey(upcoming, days, watchedOnly)
    val hasKeys = s.igdbClientId.isNotBlank() && s.igdbSecret.isNotBlank()
    LaunchedEffect(key, hasKeys) { if (hasKeys) vm.loadReleases(upcoming, days, watchedOnly) }

    val list = vm.releaseLists[key]
    val busy = vm.releasesBusy == key
    val error = vm.releasesError[key]
    // Games you already have or want, by title.
    val known = remember(s.games, vm.ref.wishlist, s.hiddenWish) {
        val owned = s.games.associate { normTitle(it.title) to "IN YOUR GAMES" }
        val wished = vm.ref.wishlist.filter { it.id !in s.hiddenWish }.associate { normTitle(it.title) to "ON WISHLIST" }
        wished + owned
    }
    val platformsFound = remember(list) { list?.items?.flatMap { it.platforms }?.groupingBy { it }?.eachCount()?.entries?.sortedByDescending { it.value }?.map { it.key }.orEmpty() }
    val shown = remember(list, platform) { list?.items?.filter { platform.isBlank() || platform in it.platforms }.orEmpty() }
    // Reminders need permission to notify (Android 13 and later): asked for when an upcoming game
    // is first wishlisted. Saying no keeps the game on the wishlist, just without the reminder.
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) vm.showToast("NO REMINDERS\nNotifications are off for BacklogQuest")
    }
    fun askToNotify() {
        if (upcoming && s.releaseReminders && Build.VERSION.SDK_INT >= 33 && !ReleaseReminders.canNotify(ctx)) {
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    fun wish(r: Igdb.Release, p: String) {
        vm.addReleaseToWishlist(r, p)
        askToNotify()
    }
    // Adding several: everything shown that you don't have starts ticked.
    var selecting by rememberSaveable(upcoming) { mutableStateOf(false) }
    var unticked by remember(upcoming) { mutableStateOf(emptySet<Long>()) }
    val addable = remember(shown, known) { shown.filter { normTitle(it.title) !in known } }
    val ticked = addable.filter { it.gameId !in unticked }
    fun addTicked() {
        // On the platform you've filtered to, else on every one of yours it's out on.
        vm.addReleasesToWishlist(ticked.map { it to if (platform.isBlank()) it.platforms else listOf(platform) })
        askToNotify()
        selecting = false
        unticked = emptySet()
    }
    val reminded = remember(s.releaseWatch) { s.releaseWatch.map { it.gameId }.toSet() }
    var choosing by remember { mutableStateOf<Igdb.Release?>(null) }
    choosing?.let { r ->
        AlertDialog(
            onDismissRequest = { choosing = null },
            containerColor = BQ.Shell2,
            title = { Text("Wishlist ${r.title} for…", color = BQ.Ink, fontSize = 17.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    r.platforms.forEach { p ->
                        Text(
                            p,
                            Modifier.fillMaxWidth().clickable { wish(r, p); choosing = null }.padding(vertical = 10.dp),
                            color = BQ.B, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choosing = null }) { Text("CANCEL", color = BQ.Muted) } },
        )
    }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val byDay = remember(shown) { shown.groupBy { Instant.ofEpochSecond(it.date).atZone(zone).toLocalDate() } }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(if (upcoming) "UPCOMING" else "JUST RELEASED", Modifier.weight(1f))
                    if (list != null) Hint("${shown.size} game${if (shown.size == 1) "" else "s"}")
                }
                Hint(
                    if (upcoming) "Games coming out on your platforms (Setup → Platforms), from IGDB. + WISH adds one to your " +
                        "wishlist" + (if (s.releaseReminders) " and reminds you the day before it comes out." else ".")
                    else "Games that came out recently on your platforms, from IGDB. + WISH adds one to your wishlist.",
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    windows.forEach { (d, label) -> TabChip(label, days == d) { days = d } }
                }
                CheckRow(
                    "Only games people are watching",
                    "Hides games nobody follows on IGDB, which is most of the small store releases.",
                    watchedOnly,
                ) { watchedOnly = !watchedOnly }
                if (platformsFound.size > 1) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TabChip("All", platform.isBlank()) { platform = "" }
                        platformsFound.forEach { p -> TabChip(p, platform == p) { platform = if (platform == p) "" else p } }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (hasKeys) PixelButton(if (busy) "LOADING…" else "REFRESH", enabled = !busy) {
                        vm.loadReleases(upcoming, days, watchedOnly, force = true)
                    }
                    if (!selecting && addable.isNotEmpty()) PixelButton("ADD SEVERAL") { selecting = true }
                    if (busy && list != null) Hint("Updating…")
                }
                if (selecting) Panel {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Hint(
                            "Tap a game to tick or untick it. Games you already have are left out. " +
                                (if (platform.isBlank()) "Each is added once, on all of your platforms it's for; choose a platform above to add them for just that one."
                                else "They'll be added for $platform."),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TabChip("Tick all", false) { unticked = unticked - addable.map { it.gameId }.toSet() }
                            TabChip("Untick all", false) { unticked = unticked + addable.map { it.gameId } }
                            TabChip("Cancel", false) { selecting = false; unticked = emptySet() }
                        }
                        PixelButton("ADD ${"%,d".format(ticked.size)} TO WISHLIST", Modifier.fillMaxWidth(), kind = BtnKind.A, enabled = ticked.isNotEmpty()) { addTicked() }
                    }
                }
            }
        }

        if (!hasKeys) item {
            Panel {
                Text("Connect IGDB", color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Hint(
                    "Release dates come from IGDB, which uses a free Twitch developer app. Add its client ID and " +
                        "secret in Setup → Releases; they stay on this phone.",
                )
            }
        }
        if (error != null) item { Panel { Text(error, color = BQ.Ink, fontSize = 14.sp) } }
        if (busy && list == null) item { Hint("Asking IGDB…") }
        if (list != null && shown.isEmpty()) item {
            Hint(if (watchedOnly) "Nothing found. Try a longer time, or untick \"Only games people are watching\"." else "Nothing found for this time.")
        }

        byDay.forEach { (day, games) ->
            item(key = "d:$day") {
                Text(dayLabel(day, today), Modifier.padding(top = 6.dp), color = BQ.B, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            items(games, key = { "g:${it.gameId}" }) { r ->
                ReleaseRow(
                    r,
                    known[normTitle(r.title)]?.let { m ->
                        if (r.gameId in reminded && s.releaseReminders && upcoming) "$m · REMINDER ON" else m
                    },
                    tick = if (selecting && normTitle(r.title) !in known) r.gameId !in unticked else null,
                    onTick = { unticked = if (r.gameId in unticked) unticked - r.gameId else unticked + r.gameId },
                    onOpen = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.url))) } },
                    onWish = {
                        // One platform: straight on. Several: ask which (on this phone it can be any of them).
                        if (r.platforms.size == 1) wish(r, r.platforms[0]) else choosing = r
                    },
                )
            }
        }
        if (list != null && list.items.size >= 1000) item {
            Hint("Showing the first ${list.items.size}. Pick a shorter time or a platform to see the rest.")
        }
    }
}

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM yyyy")

private fun dayLabel(day: LocalDate, today: LocalDate): String {
    val d = ChronoUnit.DAYS.between(today, day)
    val name = DAY.format(day).uppercase()
    return when (d) {
        0L -> "TODAY · $name"
        1L -> "TOMORROW · $name"
        -1L -> "YESTERDAY · $name"
        else -> if (d > 0) "IN $d DAYS · $name" else "${-d} DAYS AGO · $name"
    }
}

@Composable
private fun ReleaseRow(r: Igdb.Release, mark: String?, tick: Boolean?, onTick: () -> Unit, onOpen: () -> Unit, onWish: () -> Unit) {
    Tile(Modifier.fillMaxWidth(), onClick = if (tick != null) onTick else onOpen, padding = 8.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(r.title, r.platforms.firstOrNull().orEmpty(), r.cover, Modifier.width(56.dp), small = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(r.title, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(r.platforms.joinToString(" · "), color = BQ.B, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val about = listOfNotNull(
                    r.genres.take(2).joinToString(", ").ifBlank { null },
                    if (r.hype > 0) "${r.hype} watching" else null,
                ).joinToString(" · ")
                if (about.isNotBlank()) Text(about, color = BQ.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (mark != null) Text(mark, color = BQ.A, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
            if (tick != null) {
                Text(if (tick) "☑" else "☐", Modifier.padding(horizontal = 8.dp), color = if (tick) BQ.B else BQ.Muted, fontSize = 22.sp)
            } else if (mark == null) {
                Text(
                    "+ WISH",
                    Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onWish).padding(horizontal = 8.dp, vertical = 10.dp),
                    color = BQ.B, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                )
            }
        }
    }
}
