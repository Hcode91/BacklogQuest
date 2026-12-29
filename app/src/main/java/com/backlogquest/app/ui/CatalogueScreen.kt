package com.backlogquest.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.backlogquest.app.data.Catalogue
import com.backlogquest.app.data.GameLists
import com.backlogquest.app.data.Platforms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The All games tab: every game for a platform, from MAME's lists (arcade boards such as NAOMI,
 * and the software lists of consoles, computers and PocketPlug machines). Games can be added to
 * the backlog or the wishlist from here.
 */
@Composable
fun CatalogueScreen(vm: BacklogViewModel) {
    val s = vm.state
    val ctx = LocalContext.current
    val loaded = remember { runCatching { Catalogue.index(ctx) } }
    val index = loaded.getOrNull()
    val available = index?.second.orEmpty()
    val matcher = remember(s.platforms) { Platforms.Matcher(s.platforms) }
    // Your platforms that have a list first (in your order), then the rest of yours (a list can be
    // added to them), then every other list. No built-in list: the second name is empty.
    val yours = remember(s.platforms, available, vm.gameLists) {
        val named = s.platforms.map { p -> p to Catalogue.nameFor(p, available.keys, matcher).orEmpty() }
        val taken = HashSet<String>()
        val once = named.filter { (p, n) -> n.isEmpty() || p in vm.gameLists || taken.add(n) }.distinctBy { it.first }
        once.filter { (p, n) -> n.isNotEmpty() || p in vm.gameLists } + once.filter { (p, n) -> n.isEmpty() && p !in vm.gameLists }
    }
    val others = remember(yours, available) {
        val taken = yours.flatMap { listOf(it.first, it.second) }.toSet()
        available.keys.filter { it !in taken }.sorted().map { it to it }
    }
    val withoutList = remember(s.platforms, available) {
        if (available.isEmpty()) emptyList() else s.platforms.filter { p -> Catalogue.nameFor(p, available.keys, matcher) == null && p in Platforms.pocketPlugSets }
    }

    // (your platform's name, the catalogue's name)
    var picked by rememberSaveable { mutableStateOf("") }
    val choice = (yours + others).firstOrNull { it.first == picked } ?: yours.firstOrNull() ?: others.firstOrNull()
    var choosing by remember { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var versions by rememberSaveable { mutableStateOf(false) }
    var byYear by rememberSaveable { mutableStateOf(false) }

    var games by remember { mutableStateOf<List<Catalogue.Entry>?>(null) }
    var loadedFor by remember { mutableStateOf("") }
    LaunchedEffect(choice, choice?.let { vm.gameLists[it.first] }) {
        val c = choice ?: return@LaunchedEffect
        games = null
        games = withContext(Dispatchers.IO) { GameLists.games(ctx, c.first, c.second.ifEmpty { null }) }
        loadedFor = c.first
    }

    val known = remember(s.games, vm.ref.wishlist, s.hiddenWish) {
        val owned = s.games.associate { Catalogue.key(it.title) to "IN YOUR GAMES" }
        val wished = vm.ref.wishlist.filter { it.id !in s.hiddenWish }
            .associate { Catalogue.key(it.title) to "ON WISHLIST" }
        wished + owned
    }
    val q = search.trim()
    val shown = remember(games, q, versions, byYear) {
        val g = games.orEmpty().filter {
            (versions || !it.isVersion || q.isNotEmpty()) &&
                (q.isEmpty() || it.title.contains(q, true) || it.maker.contains(q, true) || it.set.equals(q, true))
        }
        if (byYear) g.sortedWith(compareBy({ it.year.take(4).ifBlank { "9999" } }, { it.title.lowercase() })) else g
    }
    val platformName = choice?.first.orEmpty()
    val arcade = choice?.second?.let { it in Catalogue.ARCADE } == true
    // Added games are played on the device named like the platform, else the phone.
    val device = remember(s.devices, platformName) {
        s.devices.firstOrNull { matcher.of(it.name) == platformName }?.id
            ?: s.devices.firstOrNull { it.name.contains("phone", ignoreCase = true) }?.id
            ?: s.devices.firstOrNull()?.id.orEmpty()
    }

    if (choosing) PlatformPicker(yours, others, { p -> (available[p.second]?.count ?: 0) + (vm.gameLists[p.first]?.count ?: 0) }, onPick = { picked = it; search = ""; choosing = false }) { choosing = false }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("ALL GAMES", Modifier.weight(1f))
                    if (games != null) Hint("${"%,d".format(shown.size)} game${if (shown.size == 1) "" else "s"}")
                }
                Hint(
                    "Every game for a platform, mostly from MAME" + (index?.first?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") +
                        ": arcade boards like NAOMI, and the cartridges, discs and tapes of consoles, computers and " +
                        "PocketPlug machines; the \"x in 1\" units list the games in their own menus. Phones, Ouya, ScummVM and others come from their own lists, and you can add your own to any platform from a JSON file. Tap a game to look it up.",
                )
                AddJsonLists(vm, "", Modifier.fillMaxWidth())
                if (choice == null) {
                    Panel {
                        Hint(
                            "Couldn't read the game lists in this build" +
                                (loaded.exceptionOrNull()?.let { ": " + (it.message ?: it.javaClass.simpleName) } ?: "."),
                        )
                    }
                } else {
                    Tile(Modifier.fillMaxWidth(), onClick = { choosing = true }, padding = 10.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(platformName, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text(available[choice.second]?.from.orEmpty(), color = BQ.Muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Text("CHANGE", color = BQ.B, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                    GameListButtons(vm, platformName)
                    OutlinedTextField(
                        value = search, onValueChange = { search = it },
                        label = { Text("Search titles or makers") }, singleLine = true,
                        colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TabChip("A–Z", !byYear) { byYear = false }
                        TabChip("By year", byYear) { byYear = true }
                        TabChip(if (arcade) "Show other versions" else "Show other releases", versions) { versions = !versions }
                    }
                    if (!versions && q.isEmpty()) Hint(
                        if (arcade) "Other versions of a game (revisions, regions) are hidden." else "Other releases of a game (regions, revisions) are hidden.",
                    )
                }
            }
        }
        if (choice != null && (games == null || loadedFor != choice.first)) item { Hint("Loading…") }
        else if (choice != null && shown.isEmpty()) item { Hint(if (games.isNullOrEmpty()) "No list for $platformName yet. Add one from a JSON file above." else "Nothing matches.") }
        items(shown, key = { it.set + "|" + it.title }) { e ->
            val mark = known[Catalogue.key(e.title)]
            CatalogueRow(
                e, mark,
                onOpen = {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Catalogue.url(platformName, e, arcade)))) }
                },
                onBacklog = { vm.addCatalogueToBacklog(e, platformName, device) },
                onWish = { vm.addCatalogueToWishlist(e, platformName, if (arcade || e.url.isNotEmpty()) Catalogue.url(platformName, e, arcade) else "") },
            )
        }
        if (withoutList.isNotEmpty()) item {
            Panel {
                Text("No list for these", color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Hint(
                    "Nobody has listed the games for these PocketPlug machines yet: " +
                        withoutList.take(12).joinToString(", ") + (if (withoutList.size > 12) " and ${withoutList.size - 12} more." else "."),
                )
            }
        }
    }
}

@Composable
private fun CatalogueRow(e: Catalogue.Entry, mark: String?, onOpen: () -> Unit, onBacklog: () -> Unit, onWish: () -> Unit) {
    Tile(Modifier.fillMaxWidth(), onClick = onOpen, padding = 8.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(e.title, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val about = listOf(e.year, e.maker, e.genre).filter { it.isNotBlank() }.joinToString(" · ")
                if (about.isNotBlank()) Text(about, color = BQ.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val tags = listOfNotNull(
                    mark,
                    if (e.notWorking) "NOT WORKING IN MAME" else if (e.partly) "PARTLY WORKING IN MAME" else null,
                )
                if (tags.isNotEmpty()) Text(
                    tags.joinToString(" · "),
                    color = if (mark != null) BQ.A else BQ.Muted, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 10.sp,
                )
            }
            if (mark == null) {
                Column(horizontalAlignment = Alignment.End) {
                    SmallAction("+ BACKLOG", onBacklog)
                    SmallAction("+ WISH", onWish)
                }
            }
        }
    }
}

@Composable
private fun SmallAction(text: String, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 7.dp),
        color = BQ.B, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 11.sp,
    )
}

@Composable
private fun PlatformPicker(
    yours: List<Pair<String, String>>,
    others: List<Pair<String, String>>,
    count: (Pair<String, String>) -> Int,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var q by remember { mutableStateOf("") }
    fun ok(p: Pair<String, String>) = q.isBlank() || p.first.contains(q, true) || p.second.contains(q, true)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BQ.Shell2,
        title = { Text("Platform", color = BQ.Ink, fontSize = 17.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = q, onValueChange = { q = it }, label = { Text("Search") }, singleLine = true,
                    colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    val mine = yours.filter(::ok)
                    val rest = others.filter(::ok)
                    if (mine.isNotEmpty()) item { Hint("YOUR PLATFORMS") }
                    items(mine, key = { "y:" + it.first }) { p -> PickRow(p.first, count(p)) { onPick(p.first) } }
                    if (rest.isNotEmpty()) item { Hint("OTHER PLATFORMS", Modifier.padding(top = 10.dp)) }
                    items(rest, key = { "o:" + it.first }) { p -> PickRow(p.first, count(p)) { onPick(p.first) } }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("CANCEL", color = BQ.Muted) } },
    )
}

@Composable
private fun PickRow(name: String, count: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), color = BQ.B, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(if (count == 0) "no list" else "%,d".format(count), color = BQ.Muted, fontSize = 12.sp)
    }
}
