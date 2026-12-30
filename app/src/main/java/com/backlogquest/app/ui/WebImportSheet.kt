package com.backlogquest.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.backlogquest.app.data.BacklogViewModel
import com.backlogquest.app.data.Mega
import com.backlogquest.app.data.Paging
import com.backlogquest.app.data.WebFound
import com.backlogquest.app.data.WebGame
import com.backlogquest.app.data.Duplicates
import com.backlogquest.app.data.WebImport
import com.backlogquest.app.data.WebSite
import com.backlogquest.app.data.fmtDate
import com.backlogquest.app.data.WishImport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Add games to the wishlist from a web address: paste one, or share a page to
 * the app from your browser. Shows what was found so you can untick anything
 * that isn't a game before adding.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebImportSheet(vm: BacklogViewModel, startAddress: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(startAddress) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<WebFound?>(null) }
    // "list" adds the games found on the page; "page" adds the page itself as one game.
    var mode by remember { mutableStateOf("list") }
    var name by remember { mutableStateOf("") }
    var skipped by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Games without a picture on the list usually have one on their own page.
    var fetchAfter by remember { mutableStateOf(true) }
    var source by remember { mutableStateOf("") }
    var skipKnown by remember { mutableStateOf(true) }
    // Reading every page of a list split over several.
    var pageFrom by remember { mutableStateOf("1") }
    var pageTo by remember { mutableStateOf("") }
    var pagesJob by remember { mutableStateOf<Job?>(null) }
    var pagesNote by remember { mutableStateOf("") }
    // How far the list has been read this time, and whether that was the end of it.
    var reached by remember { mutableStateOf(0) }
    var ended by remember { mutableStateOf(false) }
    var known by remember { mutableStateOf(0) }
    var forgetting by remember { mutableStateOf<WebSite?>(null) }

    /** Unticks games you've unticked here before, or taken off your wishlist. */
    fun unwanted(games: List<WebGame>): Set<String> {
        val before = vm.state.webSites.firstOrNull { it.key == WebSite.keyOf(address) }?.skipped.orEmpty()
        val hidden = vm.state.hiddenWish
        return games.map { it.url }.filterTo(HashSet()) { it in before || WebImport.gameId(it) in hidden }
    }

    /** With [onlyNew], reading stops at the first page with nothing you don't already have. */
    fun readPages(result: WebFound, paging: Paging, onlyNew: Boolean = false) {
        if (pagesJob != null) return
        val from = pageFrom.trim().toIntOrNull()?.coerceAtLeast(1) ?: 1
        val to = pageTo.trim().toIntOrNull()?.takeIf { it >= from }
        problem = ""
        pagesNote = "Reading page $from…"
        var gathered = emptyList<WebGame>()
        var lastKnown = paging.last
        fun keep() {
            if (gathered.isNotEmpty()) {
                // The games already shown stay, with the new pages' games after them.
                val all = (result.games + gathered).distinctBy { it.url }
                found = WebFound(result.name, result.page, all, paging = paging.copy(last = lastKnown))
                skipped = skipped + unwanted(gathered)
            }
        }
        pagesJob = scope.launch {
            try {
                val have = if (onlyNew) haveAlready(vm, name.trim()) else null
                val end = WebImport.readPages(
                    context, paging, from, to,
                    stopAfter = { games -> have != null && games.all { have(it) || it.url in unwanted(games) } },
                ) { page, last, games ->
                    gathered = games
                    lastKnown = last
                    reached = maxOf(reached, page)
                    known = maxOf(known, last)
                    scope.launch { pagesNote = "Read page $page of ${to ?: last}${if (to == null) "+" else ""} · ${"%,d".format(games.size)} games" }
                }
                keep()
                if (end) ended = true
                pagesNote = when {
                    onlyNew && !end -> "Up to date: stopped at the first page with nothing new."
                    end -> "Reached the end: ${"%,d".format(gathered.size)} games from page $from on."
                    else -> "Done: ${"%,d".format(gathered.size)} games, up to page $reached."
                }
            } catch (e: CancellationException) {
                keep()
                pagesNote = "Stopped: ${"%,d".format(gathered.size)} games so far."
            } catch (e: WebImport.WebError) {
                keep()
                problem = e.message.orEmpty()
                pagesNote = ""
            } catch (e: Exception) {
                keep()
                problem = "A page couldn't be read. Check your connection and try again."
                pagesNote = ""
            } finally {
                pagesJob = null
            }
        }
    }

    /** Reads the address. For a saved [site], then goes on from where you were, or looks for new games from page 1. */
    fun read(site: WebSite? = null, onlyNew: Boolean = false) {
        if (site != null) address = site.address
        if (busy || address.isBlank()) return
        if (Mega.link(address) != null) { vm.megaImport = address; onDismiss(); return }
        val saved = site ?: vm.state.webSites.firstOrNull { it.key == WebSite.keyOf(address) }
        busy = true
        problem = ""
        found = null
        progress = "Reading…"
        scope.launch {
            try {
                val result = WebImport.read(context, address) { message -> scope.launch { progress = message } }
                found = result
                pageFrom = "1"
                pageTo = result.paging?.last?.toString().orEmpty()
                pagesNote = ""
                mode = if (result.games.isNotEmpty()) "list" else "page"
                name = if (result.games.isNotEmpty()) result.name else ""
                source = WishImport.suggestSource(result.games.firstOrNull()?.url ?: result.page?.url.orEmpty())
                skipped = unwanted(result.games)
                reached = result.paging?.current ?: 0
                known = result.paging?.last ?: 0
                ended = false
                if (saved != null && result.games.isNotEmpty()) {
                    source = saved.source
                    name = saved.platform
                    val paging = result.paging
                    if (paging != null) {
                        pageFrom = if (onlyNew) "1" else saved.from.toString()
                        pageTo = ""
                        pagesNote = saved.about() + "."
                        if (site != null) readPages(result, paging.copy(last = if (onlyNew) paging.last else maxOf(paging.last, saved.pages)), onlyNew)
                    } else if (site != null && saved.page > 0) {
                        problem = "The links to this site's other pages weren't there this time. Try again in a while."
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: WebImport.WebError) {
                problem = e.message.orEmpty()
            } catch (e: Exception) {
                problem = "The page couldn't be read. Check the address and your connection."
            } finally {
                busy = false
            }
        }
    }
    // A page shared from the browser is read straight away.
    LaunchedEffect(Unit) { if (startAddress.isNotBlank()) read() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BQ.Shell2,
        contentColor = BQ.Ink,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle("IMPORT FROM WEB")
            Hint(
                "Paste the address of a game's page or a list of games. Internet Archive collections and searches " +
                    "are read in full; on other sites the app looks for the games linked from the page, " +
                    "with or without pictures. " +
                    "You can also share a page here from your browser.",
            )
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text("Web address") },
                singleLine = true, colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PixelButton(if (busy) "READING…" else "READ PAGE", kind = BtnKind.B, enabled = !busy && address.isNotBlank()) { read() }
                if (busy) Hint(progress, Modifier.weight(1f))
            }
            if (found == null && !busy && vm.state.webSites.isNotEmpty()) {
                SectionTitle("YOUR WEBSITES")
                vm.state.webSites.forEach { site ->
                    SiteRow(site, onContinue = { read(site) }, onCheck = { read(site, onlyNew = true) }, onForget = { forgetting = site })
                }
                Hint(
                    "Continue goes on from the last page you read. Check for new starts at page 1 and stops at the first page " +
                        "with nothing new, so it suits sites that put their newest games first.",
                )
            }
            if (problem.isNotBlank()) Text(problem, color = BQ.CoolFg, fontSize = 13.sp)

            found?.let { result ->
                val page = result.page
                if (result.games.isNotEmpty() && page != null) {
                    ChipRow(
                        listOf("list" to "Games on this page ${"%,d".format(result.games.size)}", "page" to "Just this page"),
                        mode,
                    ) { mode = it }
                }
                val chosen: List<WebGame> =
                    if (mode == "list") result.games.filter { it.url !in skipped } else listOfNotNull(page)

                if (mode == "list") {
                    if (result.total > result.games.size) {
                        Hint("The site lists ${"%,d".format(result.total)}; the first ${"%,d".format(result.games.size)} were read.")
                    }
                    result.paging?.let { paging -> PagesPanel(paging, pageFrom, pageTo, pagesJob != null, pagesNote,
                        onFrom = { pageFrom = it }, onTo = { pageTo = it },
                        onRead = { readPages(result, paging) }, onStop = { pagesJob?.cancel() }) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitle("${"%,d".format(chosen.size)} SELECTED", Modifier.weight(1f))
                        TabChip("All", false) { skipped = emptySet() }
                        TabChip("None", false) { skipped = result.games.map { it.url }.toSet() }
                    }
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 300.dp).clip(RoundedCornerShape(10.dp)).background(BQ.Shell),
                    ) {
                        items(result.games, key = { it.url }) { g ->
                            FoundRow(g, ticked = g.url !in skipped) {
                                skipped = if (g.url in skipped) skipped - g.url else skipped + g.url
                            }
                        }
                    }
                } else if (page != null) {
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(BQ.Shell)) {
                        FoundRow(page, ticked = true, onClick = null)
                    }
                    if (page.image.isBlank()) Hint("No picture was found on the page.")
                }

                OutlinedTextField(
                    value = source,
                    onValueChange = { source = it },
                    label = { Text("Source") },
                    singleLine = true, colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Platform or list") },
                    singleLine = true, colors = bqFieldColors(), modifier = Modifier.fillMaxWidth(),
                )
                Hint(
                    "The source gets a tile in Discover and its own place on the Spin wheel. " +
                        "In your wishlist the games are filed under the platform or list.",
                )
                // Games you already have: in your wishlist on the same platform, or in your games.
                // Worked out in the background once typing pauses: with big lists it takes a moment.
                val checked by produceState<Set<String>?>(null, chosen, name, vm.ref, vm.state.hiddenWish, vm.state.games) {
                    value = null
                    delay(400)
                    val ref = vm.ref
                    val st = vm.state
                    val games = chosen
                    val platform = name.trim()
                    value = withContext(Dispatchers.Default) {
                        val index = Duplicates.Index(ref.wishlist, st.hiddenWish, Duplicates.libraryTitles(st, ref))
                        games.filter { index.known(it.title, platform) }.map { it.url }.toSet()
                    }
                }
                val had = checked.orEmpty()
                if (checked == null) Hint("Checking for games you already have…")
                if (had.isNotEmpty()) {
                    CheckRow(
                        "Skip ${"%,d".format(had.size)} already in your wishlist or games",
                        "Same title on the same platform, or a game in your games list or history.",
                        skipKnown,
                    ) { skipKnown = !skipKnown }
                }
                val toAdd = if (skipKnown) chosen.filter { it.url !in had } else chosen
                // Games without a picture on the list usually have one on their own page.
                val noPicture = toAdd.filter { it.image.isBlank() }
                if (noPicture.isNotEmpty()) {
                    CheckRow(
                        "Fetch pictures from each game's page",
                        "${"%,d".format(noPicture.size)} game${if (noPicture.size == 1) " has" else "s have"} no picture on this list. " +
                            "The app visits each one after adding, about a second apiece; you can stop it from the wishlist.",
                        fetchAfter,
                    ) { fetchAfter = !fetchAfter }
                }
                // Your place is kept once these are dealt with, so a list you didn't add isn't counted as read.
                fun keepPlace() {
                    if (mode != "list") return
                    vm.rememberSite(
                        WebSite(address.trim(), source.trim(), name.trim(), reached, known, ended, skipped = result.games.map { it.url }.filterTo(HashSet()) { it in skipped }),
                    )
                }
                val named = name.isNotBlank() && source.isNotBlank()
                if (mode == "list" && toAdd.isEmpty() && checked != null) {
                    PixelButton("NOTHING NEW · SAVE MY PLACE", kind = BtnKind.B, enabled = named && pagesJob == null) { keepPlace(); onDismiss() }
                } else PixelButton(
                    "ADD ${"%,d".format(toAdd.size)} TO WISHLIST", kind = BtnKind.A,
                    enabled = toAdd.isNotEmpty() && named && checked != null && pagesJob == null,
                ) {
                    vm.importWeb(source.trim(), name.trim(), toAdd)
                    keepPlace()
                    if (fetchAfter && noPicture.isNotEmpty()) {
                        vm.fetchWishImages(noPicture.map { WebImport.gameId(it.url) })
                    }
                    onDismiss()
                }
            }
            PixelButton("CLOSE", onClick = onDismiss)
        }
    }
    forgetting?.let { site ->
        AlertDialog(
            onDismissRequest = { forgetting = null },
            containerColor = BQ.Shell2,
            title = { Text("Forget your place on this site?", color = BQ.Ink, fontSize = 17.sp) },
            text = { Hint("${site.source} · ${site.platform}. The games you've added from it stay.") },
            confirmButton = { TextButton(onClick = { vm.forgetSite(site); forgetting = null }) { Text("FORGET", color = BQ.A) } },
            dismissButton = { TextButton(onClick = { forgetting = null }) { Text("CANCEL", color = BQ.Muted) } },
        )
    }
}

/** Tells whether a game is already on your wishlist (for [platform]) or in your games. */
private suspend fun haveAlready(vm: BacklogViewModel, platform: String): (WebGame) -> Boolean {
    val ref = vm.ref
    val st = vm.state
    return withContext(Dispatchers.Default) {
        val ids = ref.wishlist.mapTo(HashSet()) { it.id }
        val index = Duplicates.Index(ref.wishlist, st.hiddenWish, Duplicates.libraryTitles(st, ref));
        { g: WebGame -> WebImport.gameId(g.url) in ids || index.known(g.title, platform) }
    }
}

@Composable
private fun SiteRow(site: WebSite, onContinue: () -> Unit, onCheck: () -> Unit, onForget: () -> Unit) {
    Tile(Modifier.fillMaxWidth()) {
        Text("${site.source} · ${site.platform}", color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(site.address.substringAfter("://"), color = BQ.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Hint(site.about() + if (site.at.isBlank()) "" else " · ${fmtDate(site.at)}")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (site.page > 0) LinkText("CONTINUE", onContinue)
            LinkText("CHECK FOR NEW", onCheck)
            LinkText("FORGET", onForget)
        }
    }
}

/** The list is split over pages: choose which to read, and follow along as they're read. */
@Composable
private fun PagesPanel(
    paging: Paging,
    from: String,
    to: String,
    running: Boolean,
    note: String,
    onFrom: (String) -> Unit,
    onTo: (String) -> Unit,
    onRead: () -> Unit,
    onStop: () -> Unit,
) {
    Panel {
        Text("This list has more pages", color = BQ.Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Hint(
            "This is page ${paging.current}; pages up to ${paging.last} are linked, and there may be more. " +
                "Pages are read one after another with a short pause, and reading stops when a page has no new games.",
        )
        Hint("Address pattern: " + paging.template.replace("{n}", if (paging.step == 1) "(page)" else "(item ${paging.step}×page)"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = from, onValueChange = { v -> onFrom(v.filter(Char::isDigit).take(4)) },
                label = { Text("From page") }, singleLine = true, enabled = !running,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = bqFieldColors(), modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = to, onValueChange = { v -> onTo(v.filter(Char::isDigit).take(4)) },
                label = { Text("To page") }, placeholder = { Text("to the end") }, singleLine = true, enabled = !running,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = bqFieldColors(), modifier = Modifier.weight(1f),
            )
        }
        Hint("Leave To page empty to keep going until the pages run out (at most ${WebImport.MAX_PAGES} in one go).")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (running) PixelButton("STOP", onClick = onStop)
            else PixelButton(
                if (to.isBlank()) "READ ALL PAGES" else "READ PAGES ${from.ifBlank { "1" }}–$to",
                kind = BtnKind.B, onClick = onRead,
            )
            if (note.isNotBlank()) Hint(note, Modifier.weight(1f))
        }
    }
}

@Composable
private fun FoundRow(g: WebGame, ticked: Boolean, onClick: (() -> Unit)?) {
    val base = Modifier.fillMaxWidth()
    Row(
        (if (onClick != null) base.clickable(onClick = onClick) else base).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onClick != null) {
            Text(
                if (ticked) "☑" else "☐",
                color = if (ticked) BQ.B else BQ.Muted, fontSize = 20.sp,
            )
        }
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(5.dp)).background(BQ.Edge)) {
            if (g.image.isNotBlank()) {
                AsyncImage(
                    model = g.image, contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize(),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                g.title, color = if (ticked) BQ.Ink else BQ.Muted, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (g.genres.isNotEmpty()) {
                Text(g.genres.joinToString(", "), color = BQ.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
