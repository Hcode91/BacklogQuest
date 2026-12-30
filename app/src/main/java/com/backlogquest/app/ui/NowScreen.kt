package com.backlogquest.app.ui

import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.backlogquest.app.data.Catalogue
import com.backlogquest.app.data.GameLists
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.backlogquest.app.data.Platforms
import com.backlogquest.app.data.newId
import com.backlogquest.app.data.today
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backlogquest.app.data.BacklogViewModel
import com.backlogquest.app.data.Game
import com.backlogquest.app.data.WishItem
import com.backlogquest.app.data.GameSource
import com.backlogquest.app.data.deviceName
import com.backlogquest.app.data.gameSources
import com.backlogquest.app.data.fmtNum
import com.backlogquest.app.data.playedOn
import com.backlogquest.app.data.sourceKey
import com.backlogquest.app.data.tick
import com.backlogquest.app.data.setUpSourceTurns
import com.backlogquest.app.data.setUpEmuTurns
import com.backlogquest.app.data.platformsOf
import com.backlogquest.app.data.gameIn
import com.backlogquest.app.data.gameFrom
import com.backlogquest.app.data.emulatorsForTurns
import com.backlogquest.app.data.asTurns
import com.backlogquest.app.data.Turn
import com.backlogquest.app.data.Device
import com.backlogquest.app.data.AppState

/** The first tab: only the games you're playing right now, and how long you've put into each. */
@Composable
fun NowScreen(
    vm: BacklogViewModel,
    onEdit: (String) -> Unit,
    onBeaten: (String) -> Unit,
    onSpin: () -> Unit,
) {
    val s = vm.state
    val playing = s.games.filter { it.status == "playing" }
    // Every platform, and what you're playing on each.
    val matcher = remember(s.platforms) { Platforms.Matcher(s.platforms) }
    val onPlatform = remember(playing, matcher, s.devices) {
        playing.mapNotNull { g -> matcher.of(g, s)?.let { it to g } }.groupBy({ it.first }, { it.second })
    }
    // Not the clocks, calculators and terminals with no games to play, unless you've put one on it.
    val platforms = remember(s.platforms, onPlatform) {
        s.platforms.filter { it !in Platforms.withoutGames || it in onPlatform }
    }
    var show by rememberSaveable { mutableStateOf("all") }
    var search by rememberSaveable { mutableStateOf("") }
    var picking by remember { mutableStateOf<String?>(null) }
    val sources = remember(s.games, vm.ref, vm.outNow, s.hiddenWish, vm.megaFolders) {
        gameSources(s.games, vm.outNow, s.hiddenWish, com.backlogquest.app.data.Duplicates.libraryTitles(s, vm.ref), vm.megaFolders)
    }
    var pickingSource by remember { mutableStateOf<String?>(null) }
    val sourceTurns = remember(sources) { sources.asTurns() }
    // Emulators, once the phone's have been looked up: until then the card waits, so its pick doesn't jump about.
    val ctx = LocalContext.current
    var onPhone by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    LaunchedEffect(Unit) {
        onPhone = withContext(Dispatchers.IO) { runCatching { foundOnPhone(ctx).map { it.name to it.pkg } }.getOrDefault(emptyList()) }
    }
    val emulators = remember(s.emulators, onPhone) { onPhone?.let { emulatorsForTurns(s.emulators, it) } }
    var pickingEmu by remember { mutableStateOf<Device?>(null) }
    fun tickOff(turn: Turn, id: String) {
        val t = tick(vm.state, turn, id, sourceTurns, emulators.orEmpty(), today())
        val name = (if (turn == Turn.SOURCE) sourceTurns else emulators.orEmpty()).firstOrNull { it.id == id }?.name.orEmpty()
        vm.update { t.state }
        vm.showToast("${name.uppercase()} DONE\n${t.text(turn)}")
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { StatusPanel(vm) }
        item(key = "turns") { DeviceTurnsCard(vm, sourceTurns, emulators.orEmpty(), onEdit) }
        item(key = "sourceTurns") {
            TurnsCard(
                vm, Turn.SOURCE, sourceTurns, setUp = ::setUpSourceTurns, game = { st, id -> gameFrom(st, id) },
                about = { id -> (sources.firstOrNull { sourceKey(it.name) == id }?.count ?: 0).let { n -> "${"%,d".format(n)} game${if (n == 1) "" else "s"} to choose from. " } },
                tick = { tickOff(Turn.SOURCE, it) }, onPick = { pickingSource = it.name }, onEdit = onEdit,
            )
        }
        emulators?.let { all ->
            item(key = "emuTurns") {
                TurnsCard(
                    vm, Turn.EMULATOR, all, setUp = ::setUpEmuTurns, game = { st, id -> gameIn(st, id) },
                    about = { id ->
                        val on = platformsOf(s, id, matcher)
                        when (on.size) { 0 -> ""; in 1..3 -> "Plays ${on.joinToString(", ")}. "; else -> "Plays ${on.size} of your systems. " }
                    },
                    tick = { tickOff(Turn.EMULATOR, it) }, onPick = { pickingEmu = it }, onEdit = onEdit,
                )
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("NOW PLAYING", Modifier.weight(1f))
                if (playing.isNotEmpty()) Hint("${playing.size} game${if (playing.size == 1) "" else "s"}")
            }
        }
        if (playing.isEmpty() && vm.loaded) {
            item {
                Tile(Modifier.fillMaxWidth()) {
                    Text("Nothing on the go", color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Hint("Spin for your next game, or set one to Playing in Games and it will show up here.")
                    PixelButton("SPIN FOR A GAME", kind = BtnKind.A, onClick = onSpin)
                }
            }
        }
        items(playing, key = { it.id }) { g ->
            NowTile(
                g,
                device = playedOn(s, g).ifBlank { deviceName(s, g.device) },
                label = g.genre.ifBlank { deviceName(s, g.device) },
                onOpen = { onEdit(g.id) },
                onResume = { if (g.launch != null) vm.play(g.id) else onEdit(g.id) },
                onBeaten = { onBeaten(g.id) },
            )
        }
        if (playing.isNotEmpty()) {
            item {
                val shape = RoundedCornerShape(10.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .border(1.dp, BQ.Edge, shape)
                        .clickable(onClick = onSpin)
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Ready for something else?", Modifier.weight(1f), color = BQ.Ink, fontSize = 14.sp)
                    Text("SPIN ›", color = BQ.B, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }

        // ---------- By source ----------
        if (sources.isNotEmpty()) {
            item {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("BY SOURCE", Modifier.weight(1f))
                        Hint("${sources.size} source${if (sources.size == 1) "" else "s"}")
                    }
                    Hint("Choose a game from your drives, MEGA, and the lists and stores you've added.")
                }
            }
            items(sources, key = { "source:" + it.name.lowercase() }) { src ->
                PlatformRow(
                    src.name, src.playing,
                    onOpen = { g -> onEdit(g.id) },
                    onAdd = { pickingSource = src.name },
                    empty = "%,d".format(src.count) + if (src.count == 1) " game" else " games",
                    add = "CHOOSE",
                )
            }
        }

        // ---------- Every platform ----------
        item {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("EVERY PLATFORM", Modifier.weight(1f))
                    Hint("${onPlatform.size} of ${platforms.size} on the go")
                }
                Hint("One entry for each of your platforms with games to play (Setup → Platforms has them all). Add a game from your backlog or wishlist to any that's empty.")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("all" to "All", "empty" to "Empty", "playing" to "Playing").forEach { (k, label) ->
                        TabChip(label, show == k) { show = k }
                    }
                }
                AddJsonLists(vm, "", Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = search, onValueChange = { search = it },
                    label = { Text("Find a platform") }, singleLine = true,
                    colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        val shown = platforms.filter { p ->
            (search.isBlank() || p.contains(search.trim(), ignoreCase = true)) && when (show) {
                "empty" -> p !in onPlatform
                "playing" -> p in onPlatform
                else -> true
            }
        }
        val byFamily = shown.groupBy { Platforms.familyOf(it) }
        Platforms.families.forEach { family ->
            val list = byFamily[family] ?: return@forEach
            item(key = "fam:$family") { Hint(family.uppercase(), Modifier.padding(top = 4.dp)) }
            items(list, key = { "plat:$it" }) { p ->
                PlatformRow(
                    p, onPlatform[p].orEmpty(),
                    onOpen = { g -> onEdit(g.id) },
                    onAdd = { picking = p },
                )
            }
        }
        if (shown.isEmpty()) item { Hint("No platforms match.") }
    }
    picking?.let { p -> PlatformPickSheet(vm, p, matcher) { picking = null } }
    pickingEmu?.let { e -> EmuPickSheet(vm, e, matcher) { pickingEmu = null } }
    pickingSource?.let { name ->
        val src = sources.firstOrNull { it.name.equals(name, ignoreCase = true) }
        if (src != null) SourcePickSheet(vm, src, matcher) { pickingSource = null }
    }
}

/** One platform or source: what you're playing on it, or [empty], with a way to add a game. */
@Composable
private fun PlatformRow(
    platform: String, games: List<Game>, onOpen: (Game) -> Unit, onAdd: () -> Unit,
    empty: String = "Nothing playing", add: String? = null,
) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).border(1.dp, if (games.isEmpty()) BQ.Edge else BQ.B, shape)
            .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(platform, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (games.isEmpty()) {
                Text(empty, color = BQ.Muted, fontSize = 12.sp)
            } else {
                games.forEach { g ->
                    Text(
                        "▶ ${g.title} · ${fmtNum(g.hours)}h",
                        Modifier.clickable { onOpen(g) },
                        color = BQ.B, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Text(
            add ?: if (games.isEmpty()) "+ ADD" else "+",
            Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onAdd).padding(horizontal = 10.dp, vertical = 8.dp),
            color = BQ.B, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 13.sp,
        )
    }
}

/**
 * Choose a game to play on [platform]: from your backlog or wishlist. Games for that platform
 * are listed first; "Everything" lists the rest too, and picking one of those files it under this platform.
 * Then every other game for the platform (the All games list), for platforms that have one.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PlatformPickSheet(vm: BacklogViewModel, platform: String, matcher: Platforms.Matcher, onPicked: (String) -> Unit = {}, onDismiss: () -> Unit) {
    val s = vm.state
    var everything by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    // The device: one named like the platform (PC, Switch 2), else the phone, where the emulators are.
    var device by remember {
        mutableStateOf(
            s.devices.firstOrNull { matcher.of(it.name) == platform }?.id
                ?: s.devices.firstOrNull { it.name.contains("phone", ignoreCase = true) }?.id
                ?: s.devices.first().id,
        )
    }
    val q = search.trim()
    fun hit(title: String) = q.isEmpty() || title.contains(q, ignoreCase = true)
    val backlog = remember(s.games, everything, q) {
        s.games.filter { it.status == "backlog" && hit(it.title) && (everything || matcher.of(it, s) == platform) }
            .sortedBy { it.title.lowercase() }
    }
    val wishlist = remember(vm.outNow, s.hiddenWish, everything, q) {
        vm.outNow.filter { it.id !in s.hiddenWish && hit(it.title) && (everything || matcher.has(it, platform)) }
            .sortedBy { it.title.lowercase() }
    }
    // Every game for the platform (All games tab), less the ones already in your backlog,
    // wishlist or games, and other versions of the same game.
    val ctx = LocalContext.current
    val catName = remember(platform) {
        runCatching { Catalogue.nameFor(platform, Catalogue.index(ctx).second.keys, matcher) }.getOrNull()
    }
    var catalogue by remember { mutableStateOf<List<Catalogue.Entry>?>(null) }
    val myList = vm.gameLists[platform]
    LaunchedEffect(catName, myList) {
        catalogue = null
        catalogue = withContext(Dispatchers.IO) { GameLists.games(ctx, platform, catName) }
    }
    val haveTitles = remember(s.games, vm.ref.wishlist, s.hiddenWish) {
        (s.games.map { it.title } + vm.ref.wishlist.filter { it.id !in s.hiddenWish }.map { it.title })
            .map { Catalogue.key(it) }.toSet()
    }
    // Kept apart from the search, so typing doesn't compare thousands of titles again.
    val notMine = remember(catalogue, haveTitles) {
        catalogue.orEmpty().filter { !it.isVersion && Catalogue.key(it.title) !in haveTitles }
    }
    val others = remember(notMine, q) {
        notMine.filter {
            (q.isEmpty() || it.title.contains(q, ignoreCase = true) || it.maker.contains(q, ignoreCase = true))
        }
    }

    fun done(id: String, title: String) {
        onPicked(id)
        vm.showToast("NOW PLAYING\n$title")
        onDismiss()
    }
    fun playBacklog(g: Game) {
        val keep = matcher.of(g, s) == platform
        vm.update { st ->
            st.copy(games = st.games.map { if (it.id == g.id) it.copy(status = "playing", platform = if (keep) it.platform else platform) else it })
        }
        done(g.id, g.title)
    }
    fun playWish(w: WishItem) {
        val g = Game(
            id = newId(), title = w.title, device = device, status = "playing",
            platform = w.platforms.firstOrNull { matcher.of(it) == platform } ?: platform,
            genre = w.genres.firstOrNull().orEmpty(), cover = vm.wishImage(w.id),
            est = if (w.hours > 0) w.hours else 0.0,
            estSource = if (w.hours > 0) "hltb" else "",
            addedAt = today(), order = System.currentTimeMillis(),
        )
        vm.update { st -> st.copy(hiddenWish = st.hiddenWish + w.id, games = st.games + g) }
        done(g.id, w.title)
    }

    fun playOther(e: Catalogue.Entry) {
        val g = Game(
            id = newId(), title = e.title, device = device, status = "playing", platform = platform, genre = e.genre,
            addedAt = today(), order = System.currentTimeMillis(),
        )
        vm.update { st -> st.copy(games = st.games + g) }
        done(g.id, e.title)
    }

    // Random pick: from the backlog games showing (this platform, or everything / search),
    // else from the wishlist ones; or, with RANDOM FROM ALL GAMES, from every other game for the
    // platform. Shown as a suggestion first, so you can roll again.
    var rolled by remember { mutableStateOf<Any?>(null) }
    var rolledAll by remember { mutableStateOf(false) }
    fun pool(): List<Any> = if (rolledAll) others else backlog.ifEmpty { wishlist }
    fun roll() {
        val pool = pool()
        val choices = if (pool.size > 1) pool.filter { it != rolled } else pool
        rolled = choices.randomOrNull()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BQ.Shell2,
        contentColor = BQ.Ink,
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("PLAY ON ${platform.uppercase()}")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TabChip("For this platform", !everything) { everything = false }
                        TabChip("Everything", everything) { everything = true }
                    }
                    if (everything) Hint("A game that isn't for $platform yet is filed under it when you pick it.")
                    OutlinedTextField(
                        value = search, onValueChange = { search = it },
                        label = { Text("Search") }, singleLine = true,
                        colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
                    )
                    if (backlog.isNotEmpty() || wishlist.isNotEmpty()) {
                        PixelButton("RANDOM GAME", Modifier.fillMaxWidth(), kind = BtnKind.B) { rolledAll = false; roll() }
                    }
                    if (others.isNotEmpty()) {
                        PixelButton("RANDOM FROM ALL GAMES", Modifier.fillMaxWidth(), kind = BtnKind.B) { rolledAll = true; roll() }
                    }
                    GameListButtons(vm, platform)
                    rolled?.let { r ->
                        val title = when (r) { is Game -> r.title; is WishItem -> r.title; else -> (r as Catalogue.Entry).title }
                        val about = when (r) {
                            is Game -> "From your backlog · " + r.platform.ifBlank { deviceName(s, r.device) }
                            is WishItem -> "From your wishlist · " + r.platforms.joinToString(", ")
                            else -> "From all $platform games" + (r as Catalogue.Entry).let { e ->
                                listOf(e.year, e.maker, e.genre).filter { it.isNotBlank() }.joinToString(" · ").let { if (it.isBlank()) "" else " · $it" }
                            }
                        }
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(1.dp, BQ.B, RoundedCornerShape(10.dp))
                                .background(BQ.Shell).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("HOW ABOUT…", color = BQ.Muted, fontFamily = BQ.Mono, fontSize = 11.sp)
                            Text(title, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(about, color = BQ.Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (r !is Game) Hint("It'll be played on ${s.devices.firstOrNull { it.id == device }?.name ?: "your device"} (change it under From your wishlist).")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PixelButton("PLAY IT", Modifier.weight(1f), kind = BtnKind.A) {
                                    when (r) {
                                        is Game -> playBacklog(r)
                                        is WishItem -> playWish(r)
                                        else -> playOther(r as Catalogue.Entry)
                                    }
                                }
                                PixelButton(
                                    "ANOTHER", Modifier.weight(1f),
                                    enabled = pool().size > 1,
                                ) { roll() }
                            }
                        }
                    }
                }
            }
            item { SectionTitle("FROM YOUR BACKLOG · ${backlog.size}", Modifier.padding(top = 6.dp)) }
            if (backlog.isEmpty()) item { Hint(if (everything) "Nothing in your backlog matches." else "No backlog games for $platform.") }
            items(backlog.take(LIST_MAX), key = { "g:" + it.id }) { g ->
                PickRow(g.title, g.platform.ifBlank { deviceName(s, g.device) }) { playBacklog(g) }
            }
            if (backlog.size > LIST_MAX) item { Hint("Showing $LIST_MAX of ${backlog.size}. Search to narrow it down.") }

            item {
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionTitle("FROM YOUR WISHLIST · ${wishlist.size}")
                    if (wishlist.isNotEmpty()) {
                        Text("Play it on", color = BQ.Muted, fontSize = 12.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            s.devices.forEach { d -> TabChip(d.name, device == d.id) { device = d.id } }
                        }
                    }
                }
            }
            if (wishlist.isEmpty()) item { Hint(if (everything) "Nothing in your wishlist matches." else "No wishlist games for $platform.") }
            items(wishlist.take(LIST_MAX), key = { "w:" + it.id }) { w ->
                PickRow(w.title, w.platforms.joinToString(", ")) { playWish(w) }
            }
            if (wishlist.size > LIST_MAX) item { Hint("Showing $LIST_MAX of ${wishlist.size}. Search to narrow it down.") }

            if (catName != null || myList != null) {
                item {
                    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionTitle("ALL $platform GAMES · ${if (catalogue == null) "…" else "%,d".format(others.size)}".uppercase())
                        Hint("Every other game for $platform (the All games tab). Picking one adds it to your games, played on ${s.devices.firstOrNull { it.id == device }?.name ?: "your device"}.")
                    }
                }
                if (catalogue == null) item { Hint("Loading…") }
                else if (others.isEmpty()) item { Hint(if (q.isEmpty()) "You have them all." else "Nothing matches.") }
                items(others.take(LIST_MAX), key = { "c:" + it.set + "|" + it.title }) { e ->
                    PickRow(e.title, listOf(e.year, e.maker, e.genre).filter { it.isNotBlank() }.joinToString(" · ")) { playOther(e) }
                }
                if (others.size > LIST_MAX) item { Hint("Showing $LIST_MAX of ${"%,d".format(others.size)}. Search to narrow it down, or roll a random one.") }
            }
            item { PixelButton("CLOSE", Modifier.padding(top = 8.dp), onClick = onDismiss) }
        }
    }
}

/** Choose a game to play from one source: your backlog games from it, then the wishlist ones, on any platform or just one. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SourcePickSheet(vm: BacklogViewModel, source: GameSource, matcher: Platforms.Matcher, onDismiss: () -> Unit) {
    val s = vm.state
    var search by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf("") }
    var choosing by remember { mutableStateOf(false) }
    // The device you tapped; until then it goes by the game's platform.
    var device by remember { mutableStateOf("") }
    val q = search.trim()

    // Your name for a platform when it's one of yours, else the source's.
    fun names(w: WishItem) = w.platforms.map { matcher.of(it) ?: it }.distinct()
    fun nameOf(g: Game) = matcher.of(g, s) ?: g.platform.ifBlank { deviceName(s, g.device) }
    val counts = remember(source, matcher, s.devices) {
        val n = java.util.TreeMap<String, Int>(String.CASE_INSENSITIVE_ORDER)
        source.backlog.forEach { n.merge(nameOf(it), 1, Int::plus) }
        source.wishlist.forEach { w -> names(w).forEach { n.merge(it, 1, Int::plus) } }
        n.filterKeys { it.isNotBlank() }.toList()
    }
    val onPlatform = remember(source, platform, matcher, s.devices) {
        if (platform.isEmpty()) source.backlog to source.wishlist
        else source.backlog.filter { nameOf(it).equals(platform, ignoreCase = true) } to
            source.wishlist.filter { w -> names(w).any { it.equals(platform, ignoreCase = true) } }
    }
    val backlog = remember(onPlatform, q) {
        onPlatform.first.filter { q.isEmpty() || it.title.contains(q, ignoreCase = true) }.sortedBy { it.title.lowercase() }
    }
    val wishlist = remember(onPlatform, q) {
        onPlatform.second.filter { q.isEmpty() || it.title.contains(q, ignoreCase = true) }.sortedBy { it.title.lowercase() }
    }

    fun platformOf(w: WishItem) = platform.ifEmpty { matcher.of(w) ?: w.platforms.firstOrNull().orEmpty() }
    fun deviceFor(w: WishItem): String = device.ifEmpty {
        val p = platformOf(w)
        s.devices.firstOrNull { matcher.of(it.name) == p }?.id
            ?: s.devices.firstOrNull { it.name.contains("phone", ignoreCase = true) }?.id
            ?: s.devices.first().id
    }
    // The game the THIS WEEK'S SOURCE card shows for this source.
    fun picked(st: AppState, id: String) =
        st.copy(sourceTurns = st.sourceTurns.copy(games = st.sourceTurns.games + (sourceKey(source.name) to id)))
    fun done(title: String) {
        vm.showToast("NOW PLAYING\n$title")
        onDismiss()
    }
    fun play(g: Game) {
        vm.update { st -> picked(st.copy(games = st.games.map { if (it.id == g.id) it.copy(status = "playing") else it }), g.id) }
        done(g.title)
    }
    fun play(w: WishItem) {
        val g = Game(
            id = newId(), title = w.title, device = deviceFor(w), status = "playing",
            platform = platformOf(w), genre = w.genres.firstOrNull().orEmpty(), cover = vm.wishImage(w.id),
            est = if (w.hours > 0) w.hours else 0.0, estSource = if (w.hours > 0) "hltb" else "",
            addedAt = today(), order = System.currentTimeMillis(), source = source.name,
        )
        vm.update { st -> picked(st.copy(hiddenWish = st.hiddenWish + w.id, games = st.games + g), g.id) }
        done(w.title)
    }

    var rolled by remember(platform, q) { mutableStateOf<Any?>(null) }
    fun roll() {
        val pool: List<Any> = backlog + wishlist
        rolled = (if (pool.size > 1) pool.filter { it != rolled } else pool).randomOrNull()
    }

    if (choosing) SourcePlatforms(source, counts, onPick = { platform = it; choosing = false }) { choosing = false }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BQ.Shell2,
        contentColor = BQ.Ink,
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("PLAY FROM ${source.name.uppercase()}")
                    if (counts.size > 1) Tile(Modifier.fillMaxWidth(), onClick = { choosing = true }, padding = 10.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(platform.ifEmpty { "Any platform" }, Modifier.weight(1f), color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("CHANGE", color = BQ.B, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                    OutlinedTextField(
                        value = search, onValueChange = { search = it },
                        label = { Text("Search") }, singleLine = true,
                        colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
                    )
                    if (backlog.isNotEmpty() || wishlist.isNotEmpty()) {
                        PixelButton("RANDOM GAME", Modifier.fillMaxWidth(), kind = BtnKind.B) { roll() }
                    }
                    rolled?.let { r ->
                        val title = if (r is Game) r.title else (r as WishItem).title
                        val about = if (r is Game) "From your backlog · " + nameOf(r)
                        else (r as WishItem).let { w -> (names(w) + w.genres.take(1)).filter { it.isNotBlank() }.joinToString(" · ") }
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(1.dp, BQ.B, RoundedCornerShape(10.dp))
                                .background(BQ.Shell).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("HOW ABOUT…", color = BQ.Muted, fontFamily = BQ.Mono, fontSize = 11.sp)
                            Text(title, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            if (about.isNotBlank()) Text(about, color = BQ.Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (r is WishItem) Hint("It'll be played on ${deviceName(s, deviceFor(r))}.")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PixelButton("PLAY IT", Modifier.weight(1f), kind = BtnKind.A) { if (r is Game) play(r) else play(r as WishItem) }
                                PixelButton("ANOTHER", Modifier.weight(1f), enabled = backlog.size + wishlist.size > 1) { roll() }
                            }
                        }
                    }
                }
            }
            if (backlog.isNotEmpty()) {
                item { SectionTitle("FROM YOUR BACKLOG · ${"%,d".format(backlog.size)}", Modifier.padding(top = 6.dp)) }
                items(backlog.take(LIST_MAX), key = { "g:" + it.id }) { g -> PickRow(g.title, nameOf(g)) { play(g) } }
                if (backlog.size > LIST_MAX) item { Hint("Showing $LIST_MAX of ${"%,d".format(backlog.size)}. Search to narrow it down.") }
            }
            if (wishlist.isNotEmpty()) {
                item {
                    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionTitle("FROM YOUR WISHLIST · ${"%,d".format(wishlist.size)}")
                        Text("Play it on", color = BQ.Muted, fontSize = 12.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TabChip("Best match", device.isEmpty()) { device = "" }
                            s.devices.forEach { d -> TabChip(d.name, device == d.id) { device = d.id } }
                        }
                    }
                }
                items(wishlist.take(LIST_MAX), key = { "w:" + it.id }) { w -> PickRow(w.title, names(w).joinToString(", ")) { play(w) } }
                if (wishlist.size > LIST_MAX) item { Hint("Showing $LIST_MAX of ${"%,d".format(wishlist.size)}. Search to narrow it down, or roll a random one.") }
            }
            if (backlog.isEmpty() && wishlist.isEmpty()) item { Hint("Nothing matches.") }
            item { PixelButton("CLOSE", Modifier.padding(top = 8.dp), onClick = onDismiss) }
        }
    }
}

/** The platforms a source has games for, to narrow it to one. */
@Composable
private fun SourcePlatforms(source: GameSource, counts: List<Pair<String, Int>>, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    @Composable
    fun choice(label: String, count: Int, value: String) {
        Row(Modifier.fillMaxWidth().clickable { onPick(value) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = BQ.B, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text("%,d".format(count), color = BQ.Muted, fontSize = 12.sp)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BQ.Shell2,
        title = { Text("${source.name} games for", color = BQ.Ink, fontSize = 17.sp) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item { choice("Any platform", source.count, "") }
                items(counts, key = { it.first }) { (p, n) -> choice(p, n, p) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("CANCEL", color = BQ.Muted) } },
    )
}

/** The most games listed at once in the pick sheet; search finds the rest. */
private const val LIST_MAX = 100

@Composable
private fun PickRow(title: String, about: String, onPick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(BQ.Shell).clickable(onClick = onPick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (about.isNotBlank()) Text(about, color = BQ.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("PLAY ›", color = BQ.B, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

@Composable
private fun NowTile(
    g: Game,
    device: String,
    label: String,
    onOpen: () -> Unit,
    onResume: () -> Unit,
    onBeaten: () -> Unit,
) {
    Tile(Modifier.fillMaxWidth(), onClick = onOpen) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Cover(g.title, label, g.cover, Modifier.width(84.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    g.title, color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                StatusLabel(device.uppercase())
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${fmtNum(g.hours)}h",
                        color = BQ.B, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 26.sp,
                    )
                    Text("played so far", Modifier.padding(bottom = 4.dp), color = BQ.Muted, fontSize = 12.sp, maxLines = 1)
                }
                if (g.est > 0) {
                    Text("About ${estText(g)} to beat", color = BQ.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (g.achievements.isNotEmpty()) {
                    Text(
                        "${g.achievements.count { it.earned }} of ${g.achievements.size} achievements" +
                            if (g.achSource.isBlank()) "" else " · ${com.backlogquest.app.data.Achievements.label(g.achSource)}",
                        color = BQ.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelButton(
                if (g.launch != null) "RESUME" else "SET UP START",
                Modifier.weight(1f), kind = BtnKind.B, onClick = onResume,
            )
            PixelButton("BEATEN IT", Modifier.weight(1f), onClick = onBeaten)
        }
    }
}

/** Choose the game to play in an emulator: one you're already playing, or a new one from a system it plays. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmuPickSheet(vm: BacklogViewModel, emulator: Device, matcher: Platforms.Matcher, onDismiss: () -> Unit) {
    val s = vm.state
    val known = remember(emulator, s.platforms, s.emulators) { platformsOf(s, emulator.id, matcher) }
    val platforms = known.ifEmpty { s.platforms }
    val playing = remember(s.games, known) { s.games.filter { it.status == "playing" && matcher.of(it, s) in known } }
    var platform by remember { mutableStateOf(platforms.singleOrNull().takeIf { playing.isEmpty() }) }
    fun use(id: String) = vm.update { it.copy(emuTurns = it.emuTurns.copy(games = it.emuTurns.games + (emulator.id to id))) }

    platform?.let { p ->
        PlatformPickSheet(vm, p, matcher, onPicked = ::use, onDismiss = onDismiss)
        return
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BQ.Shell2, contentColor = BQ.Ink,
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { SectionTitle("GAME FOR ${emulator.name.uppercase()}") }
            if (playing.isNotEmpty()) {
                item { Hint("Already playing") }
                items(playing, key = { "g:" + it.id }) { g ->
                    PickRow(g.title, g.platform.ifBlank { deviceName(s, g.device) }) { use(g.id); onDismiss() }
                }
            }
            item {
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Hint(
                        if (known.isEmpty()) "I don't know what this one plays, so here are all your systems. You can type its own in the Emulators tab."
                        else "Or choose a system, then a game",
                    )
                    if (platforms.size > 1) PixelButton("RANDOM SYSTEM", Modifier.fillMaxWidth(), kind = BtnKind.B) { platform = platforms.random() }
                }
            }
            items(platforms, key = { "p:$it" }) { p ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(BQ.Shell).clickable { platform = p }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    Text(p, Modifier.weight(1f), color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("GAMES ›", color = BQ.B, fontFamily = BQ.Mono, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
            item { PixelButton("CLOSE", onClick = onDismiss) }
        }
    }
}
