package com.backlogquest.app.data

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException

class BacklogViewModel(app: Application) : AndroidViewModel(app) {
    private val dir: File = app.filesDir
    private val saveLock = Mutex()

    var state by mutableStateOf(AppState())
        private set
    var ref by mutableStateOf(RefData.EMPTY)
        private set
    /** Your games as they are in the data file, for "replace my games". */
    var fileState by mutableStateOf<ImportedState?>(null)
        private set
    var loaded by mutableStateOf(false)
        private set
    var syncing by mutableStateOf(false)
        private set
    var syncMessage by mutableStateOf("")
        private set
    /** A message shown briefly at the top of the screen. */
    var toast by mutableStateOf<String?>(null)
    var priceBusy by mutableStateOf(false)
        private set
    var priceMessage by mutableStateOf("")
        private set

    /** Every wishlist title: your own wishlist games plus the data file's wishlist. */
    fun wishlistTitles(): List<String> =
        state.games.filter { it.status == "wishlist" }.map { it.title } +
            ref.wishlist.filter { it.id !in state.hiddenWish }.map { it.title }

    /** Fetches current prices for the given titles from IsThereAnyDeal and saves them. */
    /** [bulk]: titles with no price are remembered, so the next bulk fetch moves on to others. */
    fun updatePrices(titles: List<String>, bulk: Boolean = false) {
        if (priceBusy || titles.isEmpty()) return
        priceBusy = true
        priceMessage = "Getting prices…"
        viewModelScope.launch {
            try {
                val found = Prices.lookup(state.itadKey, titles) { m -> viewModelScope.launch { priceMessage = m } }
                val none = if (bulk) titles.map(::normTitle).filter { it.isNotEmpty() && it !in found }.map { "price:$it" } else emptyList()
                update { it.copy(prices = it.prices + found, notFound = it.notFound + none) }
                priceMessage = if (titles.size == 1) {
                    if (found.isEmpty()) "IsThereAnyDeal doesn't sell this game (it covers PC stores)." else ""
                } else "Prices found for ${found.size} of ${titles.distinct().size} games."
            } catch (e: Prices.PriceError) {
                priceMessage = e.message ?: "Couldn't get prices."
            } catch (e: Exception) {
                priceMessage = "Couldn't get prices. Check your connection and try again."
            } finally {
                priceBusy = false
            }
        }
    }

    fun priceFor(title: String): Price? = state.prices[normTitle(title)]

    // ---------------- GeForce NOW ----------------

    /** NVIDIA's list of GeForce NOW games, once loaded (null until then). */
    var gfnIndex by mutableStateOf<GeForceNow.Index?>(null)
        private set
    /** Why the list couldn't be loaded ("" if it's fine). */
    var gfnError by mutableStateOf("")
        private set
    private var gfnLoading = false
    /** The window that updates the list of GeForce NOW games from gg.deals. */
    var gfnListOpen by mutableStateOf(false)
    /** A tab to switch to, asked for from outside (e.g. a notification). Cleared once shown. */
    var requestedTab by mutableStateOf<String?>(null)

    /** Loads the GeForce NOW list (the phone's copy if under a day old) to see which games are on it. */
    fun loadGeForceNow(force: Boolean = false) {
        if (gfnLoading || (gfnIndex != null && !force)) return
        gfnLoading = true
        gfnError = ""
        viewModelScope.launch {
            try {
                gfnIndex = GeForceNow.index(getApplication())
            } catch (e: Exception) {
                gfnError = "Couldn't get the GeForce NOW game list. Check your connection."
            } finally {
                gfnLoading = false
            }
        }
    }

    // ---------------- Playing games ----------------

    /** A finished play session waiting for you to confirm the time. */
    class SessionResult(val gameId: String, val title: String, val minutes: Int, val measured: Boolean)

    var sessionResult by mutableStateOf<SessionResult?>(null)
    private var pendingPlay: String? = null
    private val sessionPrefs get() = getApplication<Application>().getSharedPreferences("sessions", 0)

    /** Starts a game and remembers the session so its play time can be added when you're back. */
    fun play(gameId: String) {
        if (!loaded) {
            pendingPlay = gameId
            return
        }
        val g = state.games.firstOrNull { it.id == gameId }
        val l = g?.launch
        if (g == null || l == null) {
            showToast("Set up how to start this game first")
            return
        }
        try {
            val pkg = Launcher.start(getApplication(), l)
            // Screenshots while you play (Setup → Screenshots), named after this game.
            Capture.begin(getApplication(), pkg, g.title)
            Shortcuts.played(getApplication(), gameId)
            update { it.copy(emuTurns = it.emuTurns.usedToday(l, today())) }
            updateIconMenu()
            sessionPrefs.edit()
                .putString("game", gameId).putString("pkg", pkg).putLong("start", System.currentTimeMillis())
                .apply()
        } catch (e: Launcher.LaunchError) {
            showToast(e.message ?: "Couldn't start the game")
        } catch (e: Exception) {
            showToast("Couldn't start the game")
        }
    }

    /** Called when the app comes back to the front: works out how long you played. */
    fun checkSession() {
        val gameId = sessionPrefs.getString("game", null) ?: return
        val pkg = sessionPrefs.getString("pkg", "").orEmpty()
        val start = sessionPrefs.getLong("start", 0L)
        val now = System.currentTimeMillis()
        if (now - start < 60_000) return // just bounced back; keep waiting
        sessionPrefs.edit().clear().apply()
        Capture.end(getApplication())
        val measuredMs = PlayTime.foregroundMs(getApplication(), pkg, start, now)
        val ms = measuredMs ?: (now - start)
        val minutes = (ms / 60_000).toInt()
        if (minutes < 1) return
        val title = state.games.firstOrNull { it.id == gameId }?.title ?: return
        sessionResult = SessionResult(gameId, title, minutes, measuredMs != null)
    }

    fun addPlayTime(gameId: String, minutes: Int) {
        update { s ->
            s.copy(games = s.games.map { g ->
                if (g.id == gameId) g.copy(hours = Math.round((g.hours + minutes / 60.0) * 10) / 10.0) else g
            })
        }
        sessionResult = null
    }

    /** Fills in hours from Steam for your games (keeps whichever is higher). */
    fun syncSteamHours() {
        viewModelScope.launch {
            try {
                val found = PlayTime.steamHours(state)
                var changed = 0
                update { s ->
                    s.copy(games = s.games.map { g ->
                        val h = found[normTitle(g.title)]
                        if (h != null && h > g.hours + 0.05) {
                            changed++
                            g.copy(hours = Math.round(h * 10) / 10.0)
                        } else g
                    })
                }
                showToast("STEAM PLAY TIME\nUpdated $changed game${if (changed == 1) "" else "s"}")
            } catch (e: PlayTime.PlayTimeError) {
                showToast(e.message ?: "Couldn't reach Steam")
            } catch (e: Exception) {
                showToast("Couldn't reach Steam")
            }
        }
    }

    // ---------------- Wishlist games imported from CSV lists ----------------

    /** What the data file gave, before imported CSV lists are added on top. */
    private var fileRef = RefData.EMPTY

    /** The CSV lists you've imported, one per platform. */
    var csvLists by mutableStateOf<List<CsvList>>(emptyList())
        private set

    /** True while the Import CSV sheet is open (it can be opened from Games or Discover). */
    var csvImportOpen by mutableStateOf(false)

    /** Your imported sources, with their games, biggest first. */
    fun mySources(): List<Pair<String, List<WishItem>>> = WishImport.sources(ref.wishlist, state.hiddenWish)

    /** True while the Duplicates sheet is open. */
    var duplicatesOpen by mutableStateOf(false)

    /** For checking games about to be imported against your wishlist and games. */
    fun duplicateIndex(): Duplicates.Index =
        Duplicates.Index(ref.wishlist, state.hiddenWish, Duplicates.libraryTitles(state, ref))

    /** Deletes imported games (from every list they're in) along with their pictures. */
    fun removeImported(ids: Set<String>) {
        if (ids.isEmpty()) return
        csvLists = csvLists.map { l -> l.copy(games = l.games.filter { it.id !in ids }) }.filter { it.games.isNotEmpty() }
        ids.forEach { wishImages.remove(it) }
        rebuildRef()
        saveImports()
        pruneReleaseWatch()
    }

    /** Drops reminders for games no longer in any imported list. */
    private fun pruneReleaseWatch() {
        if (state.releaseWatch.isEmpty()) return
        val present = csvLists.flatMap { l -> l.games.map { it.id } }.toSet()
        if (state.releaseWatch.any { it.wishId !in present }) update { s -> s.copy(releaseWatch = s.releaseWatch.filter { it.wishId in present }) }
    }

    /** Turns release reminders on or off. */
    fun setReleaseReminders(on: Boolean) {
        update { it.copy(releaseReminders = on) }
        ReleaseReminders.schedule(getApplication(), on && state.releaseWatch.isNotEmpty())
    }

    /** Pictures found for imported games, by game id. */
    val wishImages = mutableStateMapOf<String, String>()

    var imageBusy by mutableStateOf(false)
        private set
    var imageMessage by mutableStateOf("")
        private set
    private var imageJob: Job? = null

    /** The picture for a wishlist game, or "" when there isn't one (yet). */
    fun wishImage(id: String): String = wishImages[id].orEmpty().takeIf { it != WishImport.NO_IMAGE }.orEmpty()

    private var refJob: Job? = null

    /**
     * Puts the wishlist back together after imported lists change. With big lists
     * that takes a moment, so it's done in the background; a newer change cancels
     * an older one that hasn't finished.
     */
    private fun rebuildRef() {
        val lists = csvLists
        val file = fileRef
        refJob?.cancel()
        refJob = viewModelScope.launch {
            val items = withContext(Dispatchers.Default) { WishImport.wishItems(lists) + file.wishlist }
            ref = RefData(file.history, items, file.exportedAt)
        }
    }

    /** Saves happen one at a time, in the order they were asked for. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val saver = Dispatchers.IO.limitedParallelism(1)

    private fun saveLists() {
        val lists = csvLists
        viewModelScope.launch(saver) { WishImport.saveLists(dir, lists) }
    }

    private fun saveImages() {
        val images = wishImages.toMap()
        viewModelScope.launch(saver) { WishImport.saveImages(dir, images) }
    }

    private fun saveImports() {
        saveLists()
        saveImages()
    }

    /** What went wrong the last time the app closed unexpectedly, if it did. */
    var lastCrash by mutableStateOf<String?>(null)
        private set

    fun dismissCrash() {
        lastCrash = null
        viewModelScope.launch(Dispatchers.IO) { CrashLog.clear(dir) }
    }

    fun importCsv(lists: List<CsvList>) {
        csvLists = WishImport.merge(csvLists, lists)
        rebuildRef()
        saveImports()
        val games = lists.sumOf { it.games.size }
        val where = lists.map { WishImport.sourceOf(it) }.distinct().joinToString(", ")
        showToast("IMPORTED ${"%,d".format(games)} GAME${if (games == 1) "" else "S"}\n$where")
    }

    /**
     * The address waiting in the Import from web sheet: null when the sheet is
     * closed, "" when it was opened by hand, or a page shared from a browser.
     */
    var webImport by mutableStateOf<String?>(null)

    /** Set to open the MEGA folder window, with a link or empty. */
    var megaImport by mutableStateOf<String?>(null)

    /** Your MEGA folders and the games in them. */
    var megaFolders by mutableStateOf<List<MegaFolder>>(emptyList())
        private set

    /** What a MEGA folder turned out to hold; [before] is the last time you added it. */
    class MegaRead(val link: String, val name: String, val files: Int, val found: List<MegaSorter.Found>, val before: MegaFolder?)

    /** Lists a MEGA folder and picks the games out of it. */
    suspend fun readMega(text: String): MegaRead {
        val link = Mega.link(text) ?: throw Mega.MegaError("That isn't a whole MEGA folder link.")
        val s = state
        val ref = ref
        return withContext(Dispatchers.IO) {
            val nodes = Mega.list(link)
            val ids = nodes.mapTo(HashSet()) { it.id }
            val root = nodes.firstOrNull { it.isFolder && if (link.sub.isEmpty()) it.parent !in ids else it.id == link.sub }
                ?: throw Mega.MegaError("That folder couldn't be found in the link.")
            val sorter = MegaSorter(Platforms.Matcher(s.platforms), ref.wishlist, ref.history.map { it.title } + s.games.map { it.title })
            MegaRead(link.text, root.name, nodes.count { !it.isFolder }, sorter.sort(nodes, root.id), megaFolders.firstOrNull { it.link == link.text })
        }
    }

    /** Keeps the chosen games (id, title, platform) as the folder's; ones without a platform wait for next time. */
    fun addMega(read: MegaRead, chosen: List<Triple<String, String, String>>) {
        val games = chosen.filter { it.third.isNotBlank() }.map { (id, title, platform) ->
            val to = resolvePlatform(platform)
            if (to.isNew) update { s -> if (to.name in s.platforms) s else s.copy(platforms = s.platforms + to.name) }
            MegaGame(id, title, to.name)
        }
        val picked = chosen.map { it.first }.toSet()
        // Only ones you were asked about and left, so new files still stand out.
        val folder = MegaFolder(read.link, read.name, today(), games, read.found.map { it.id }.filter { it !in picked }.toSet())
        megaFolders = listOf(folder) + megaFolders.filter { it.link != read.link }
        saveMega()
        showToast("ADDED ${"%,d".format(games.size)} GAME${if (games.size == 1) "" else "S"}\nMEGA · ${read.name}")
    }

    fun removeMega(folder: MegaFolder) {
        megaFolders = megaFolders.filter { it.link != folder.link }
        saveMega()
    }

    private fun saveMega() {
        val folders = megaFolders
        viewModelScope.launch(saver) { Mega.save(getApplication<Application>().noBackupFilesDir, folders) }
    }

    /** The page GOG sent your browser to after signing in, when you share it here. */
    var gogLink by mutableStateOf<String?>(null)

    /** Keeps your place on a website you've added games from. */
    fun rememberSite(site: WebSite) = update { it.copy(webSites = WebSite.remember(it.webSites, site.copy(at = today()))) }

    fun forgetSite(site: WebSite) = update { it.copy(webSites = it.webSites.filter { w -> w.key != site.key }) }

    /** Adds games found on a web page. Unlike a CSV, they join a list of the same name rather than replacing it. */
    fun importWeb(source: String, name: String, games: List<WebGame>) {
        val added = games.map { CsvGame(WebImport.gameId(it.url), it.title, it.url, it.genres) }
        val same = csvLists.firstOrNull {
            WishImport.sourceOf(it).equals(source, ignoreCase = true) && it.platform.equals(name, ignoreCase = true)
        }
        val list = CsvList(
            same?.platform ?: name, same?.file ?: "web",
            (same?.games.orEmpty() + added).distinctBy { it.id }, source = same?.let(WishImport::sourceOf) ?: source,
        )
        csvLists = WishImport.merge(csvLists, listOf(list))
        games.forEach { g -> if (g.image.isNotBlank()) wishImages[WebImport.gameId(g.url)] = g.image }
        rebuildRef()
        saveImports()
        showToast("ADDED ${"%,d".format(added.size)} GAME${if (added.size == 1) "" else "S"}\n${list.source} · ${list.platform}")
    }

    /**
     * Adds a game from the Upcoming or New tab to your wishlist, on [platform]. It joins the "IGDB"
     * source's list for that platform (shown in Discover and on the Spin wheel) with its cover.
     */
    fun addReleaseToWishlist(r: Igdb.Release, platform: String) {
        val done = addReleases(listOf(r to listOf(platform)))
        showToast(if (done == 0) "ALREADY ON YOUR WISHLIST\n${r.title}" else "ADDED TO WISHLIST\n${r.title} · $platform")
    }

    /** Adds several at once, each on the platforms given with it. */
    fun addReleasesToWishlist(games: List<Pair<Igdb.Release, List<String>>>) {
        val done = addReleases(games)
        showToast("ADDED TO WISHLIST\n${"%,d".format(done)} game${if (done == 1) "" else "s"}")
    }

    /** Returns how many games were new. */
    private fun addReleases(games: List<Pair<Igdb.Release, List<String>>>): Int {
        val now = System.currentTimeMillis() / 1000
        val added = HashSet<String>()
        val watch = ArrayList<ReleaseWatch>()
        val lists = games.flatMap { (r, on) -> on.map { it to r } }.groupBy({ it.first }, { it.second }).mapNotNull { (platform, releases) ->
            val same = csvLists.firstOrNull { WishImport.sourceOf(it) == IGDB_SOURCE && it.platform.equals(platform, ignoreCase = true) }
            val have = same?.games.orEmpty().mapTo(HashSet()) { it.id }
            val new = releases.filter { have.add("igdb:${it.gameId}") }
            // One you'd hidden from the wishlist is still in the list, and comes back.
            releases.filter { r -> new.any { it === r } || "igdb:${r.gameId}" in state.hiddenWish }.forEach { r ->
                added += "igdb:${r.gameId}"
                if (r.cover.isNotBlank()) wishImages["igdb:${r.gameId}"] = r.cover
                if (r.date > now) watch += ReleaseWatch(r.gameId, r.title, platform, r.date)
            }
            if (new.isEmpty()) null else CsvList(
                same?.platform ?: platform, same?.file ?: "igdb",
                same?.games.orEmpty() + new.map { CsvGame("igdb:${it.gameId}", it.title, it.url, it.genres) }, source = IGDB_SOURCE,
            )
        }
        if (added.isEmpty()) return 0
        csvLists = WishImport.merge(csvLists, lists)
        val keys = watch.map { it.key }.toSet()
        update { s -> s.copy(hiddenWish = s.hiddenWish - added, releaseWatch = s.releaseWatch.filterNot { it.key in keys } + watch) }
        if (watch.isNotEmpty() && state.releaseReminders) ReleaseReminders.schedule(getApplication(), true)
        rebuildRef()
        saveImports()
        return added.size
    }

    /** The latest release dates the reminders have seen, and the day they were read. */
    private var releaseDates by mutableStateOf<Pair<Map<String, Long>, java.time.LocalDate>>(emptyMap<String, Long>() to java.time.LocalDate.now())
    private val releaseWatch by derivedStateOf { state.releaseWatch }

    /** Your wishlist without games that aren't out yet, for choosing something to play. */
    val outNow: List<WishItem> by derivedStateOf { ReleaseReminders.outNow(ref.wishlist, releaseWatch, releaseDates.first, releaseDates.second) }

    /** On opening the app: games may have come out, or been put back, since last time. */
    fun readReleaseDates() {
        viewModelScope.launch {
            releaseDates = withContext(Dispatchers.IO) { runCatching { ReleaseReminders.loadBook(dir).dates.toMap() }.getOrDefault(emptyMap()) } to java.time.LocalDate.now()
        }
    }

    /** Game lists you added from JSON files, by platform. */
    var gameLists by mutableStateOf<Map<String, GameLists.Info>>(emptyMap())
        private set
    var gameListBusy by mutableStateOf(false)
        private set

    private fun changeGameList(work: suspend () -> String) {
        if (gameListBusy) return
        gameListBusy = true
        viewModelScope.launch {
            try {
                val (message, lists) = withContext(Dispatchers.IO) { work() to GameLists.all(dir) }
                gameLists = lists
                showToast(message)
            } catch (e: GameLists.ListError) {
                showToast(e.message.orEmpty())
            } catch (e: Exception) {
                showToast("Couldn't read that file")
            } catch (e: OutOfMemoryError) {
                showToast("That file is too big for your phone to read")
            } finally {
                gameListBusy = false
            }
        }
    }

    /** A picked JSON file, and the platform its games are for. With [split], a Windows list's older games go to Windows 9x. */
    class ListFile(val uri: android.net.Uri, val name: String, val platform: String, val split: Boolean = false)

    /** Which platform a name means: one of yours, or a new one. */
    fun resolvePlatform(name: String): Platforms.Resolved = Platforms.resolve(
        name, state.platforms, runCatching { Catalogue.index(getApplication<Application>()).second.keys }.getOrDefault(emptySet()),
    )

    /** The files picked, with the platform in each one's name, or else [otherwise]. */
    suspend fun listFiles(uris: List<android.net.Uri>, otherwise: String): List<ListFile> = withContext(Dispatchers.IO) {
        uris.map { uri ->
            val name = GameLists.nameOf(getApplication(), uri)
            ListFile(uri, name.ifBlank { "Your file" }, WishImport.platformInListName(name)?.let { resolvePlatform(it).name } ?: otherwise)
        }
    }

    /**
     * Adds the games in JSON files that each one's platform doesn't have yet; the ones already listed are left
     * alone. A platform you don't have is added to yours. With [wishlist], the files' games go on your wishlist
     * too, except ones you already have.
     */
    fun addGameLists(files: List<ListFile>, wishlist: Boolean) = changeGameList {
        val app = getApplication<Application>()
        val done = ArrayList<String>()
        val failed = ArrayList<String>()
        var total = 0
        var wished = 0
        var had = 0
        for (f in files) {
            try {
                val (name, all) = GameLists.open(app, f.uri)
                val parts = if (f.split && resolvePlatform(f.platform).name == GameLists.WINDOWS) {
                    val (old, rest) = GameLists.splitWindows(all)
                    listOf(GameLists.WINDOWS_9X to old, GameLists.WINDOWS to rest).filter { it.second.isNotEmpty() }
                } else listOf(f.platform to all)
                for ((wanted, games) in parts) {
                val to = resolvePlatform(wanted)
                val platform = to.name
                // Only once the file has turned out to be a list of games.
                if (to.isNew) withContext(Dispatchers.Main) {
                    update { s -> if (platform in s.platforms) s else s.copy(platforms = s.platforms + platform) }
                }
                val matcher = Platforms.Matcher(state.platforms)
                val builtIn = Catalogue.nameFor(platform, Catalogue.index(app).second.keys, matcher)
                    ?.let { Catalogue.games(app, it) }.orEmpty()
                val new = GameLists.add(dir, platform, name, games, builtIn, today())
                total += new
                had += games.size - new
                if (wishlist) {
                    // From the lists themselves: [ref] may not have the last file's games yet.
                    val now = WishImport.wishItems(csvLists) + fileRef.wishlist
                    val library = Duplicates.libraryTitles(state, ref)
                    var wish = GameLists.forWishlist(games, platform, now, state.hiddenWish, library, matcher)
                    // Ones already on the wishlist as plain Windows games are left as they are.
                    if (f.split && platform == GameLists.WINDOWS_9X) {
                        val open = GameLists.forWishlist(games, GameLists.WINDOWS, now, state.hiddenWish, library, matcher).mapTo(HashSet()) { it.title }
                        wish = wish.filter { it.title in open }
                    }
                    wished += wish.size
                    if (wish.isNotEmpty()) withContext(Dispatchers.Main) {
                        csvLists = GameLists.addToWishlist(csvLists, wish, platform, name, matcher)
                        rebuildRef()
                        saveLists()
                    }
                }
                done += platform + (if (parts.size > 1) " ${"%,d".format(new)}" else "") + if (to.isNew) " (new platform)" else ""
                }
            } catch (e: GameLists.ListError) {
                failed += "${f.name}: ${e.message}"
            }
        }
        fun n(i: Int) = "%,d".format(i)
        listOfNotNull(
            if (done.isEmpty()) null else (if (total == 0) "NOTHING NEW" else "ADDED ${n(total)} NEW GAME${if (total == 1) "" else "S"}") + "\n" +
                done.distinct().let { d -> d.take(4).joinToString(", ") + if (d.size > 4) " and ${d.size - 4} more" else "" } +
                if (had > 0) " · ${n(had)} already there, left alone" else "",
            if (wishlist && done.isNotEmpty()) "Wishlist: ${n(wished)} added" else null,
            failed.takeIf { it.isNotEmpty() }?.joinToString("\n"),
        ).joinToString("\n")
    }

    fun removeGameList(platform: String) = changeGameList {
        GameLists.remove(dir, platform)
        "LIST REMOVED\n$platform"
    }

    init {
        viewModelScope.launch { gameLists = withContext(Dispatchers.IO) { GameLists.all(dir) } }
    }

    /** Discover games that have been on the wishlist; null until they're read. */
    private var discoverSeen: Set<String>? = null

    /** Adds new games from Discover's sources (by source name) to your wishlist. Returns how many. */
    suspend fun addDiscover(found: List<Pair<String, List<com.backlogquest.app.discover.Game>>>): Int {
        val seen = discoverSeen ?: withContext(saver) { DiscoverWishes.loadSeen(dir) }.also { discoverSeen = it }
        val lists = csvLists
        val file = fileRef
        val s = state
        val matcher = Platforms.Matcher(s.platforms)
        val adds = withContext(Dispatchers.Default) {
            // From the lists themselves: [ref] may still be catching up with the last change.
            DiscoverWishes.pick(
                found, WishImport.wishItems(lists) + file.wishlist, s.hiddenWish, Duplicates.libraryTitles(s, file), seen, matcher,
            )
        }
        if (adds.isEmpty()) return 0
        csvLists = DiscoverWishes.join(csvLists, adds, matcher)
        wishImages.putAll(adds.filter { it.image.isNotBlank() && it.game.id !in wishImages }.associate { it.game.id to it.image })
        rebuildRef()
        saveImports()
        val all = (discoverSeen ?: seen) + adds.map { it.game.id }
        discoverSeen = all
        // After the lists, so a game is never noted as added without being saved.
        viewModelScope.launch(saver) { DiscoverWishes.saveSeen(dir, all) }
        return adds.distinctBy { it.game.id }.size
    }

    /** Lets Discover games you've removed from the wishlist be added again. */
    fun forgetDiscoverSeen() {
        discoverSeen = emptySet()
        viewModelScope.launch(saver) { DiscoverWishes.saveSeen(dir, emptySet()) }
    }

    /** The source games added from the All games tab are listed under. */
    val MAME_SOURCE = "MAME"

    /** Adds a game from the All games tab (MAME's lists) to your wishlist, on [platform]. */
    fun addCatalogueToWishlist(e: Catalogue.Entry, platform: String, url: String) {
        val id = "mame:${platform.lowercase()}:${e.set}"
        val same = csvLists.firstOrNull { WishImport.sourceOf(it) == MAME_SOURCE && it.platform.equals(platform, ignoreCase = true) }
        if (same?.games?.any { it.id == id } == true) {
            showToast("ALREADY ON YOUR WISHLIST\n${e.title}")
            return
        }
        val list = CsvList(
            same?.platform ?: platform, same?.file ?: "mame",
            same?.games.orEmpty() + CsvGame(id, e.title, url, emptyList()), source = MAME_SOURCE,
        )
        csvLists = WishImport.merge(csvLists, listOf(list))
        update { s -> s.copy(hiddenWish = s.hiddenWish - id) }
        rebuildRef()
        saveImports()
        showToast("ADDED TO WISHLIST\n${e.title} · $platform")
    }

    /** Adds a game from the All games tab to your backlog, on [platform], played on [device]. */
    fun addCatalogueToBacklog(e: Catalogue.Entry, platform: String, device: String) {
        val g = Game(
            id = newId(), title = e.title, device = device, status = "backlog", platform = platform, genre = e.genre,
            addedAt = today(), order = System.currentTimeMillis(),
        )
        update { s -> s.copy(games = s.games + g) }
        showToast("ADDED TO BACKLOG\n${e.title} · $platform")
    }

    fun removeCsvList(list: CsvList) {
        csvLists = csvLists.filter { it !== list }
        // Pictures of games only that list had; your other wishlist games keep theirs.
        val kept = csvLists.flatMap { l -> l.games.map { it.id } }.toSet()
        list.games.map { it.id }.filter { it !in kept }.forEach { wishImages.remove(it) }
        rebuildRef()
        saveImports()
        pruneReleaseWatch()
    }

    /** Looks up a picture for each of [ids] from that game's link, one at a time. */
    fun fetchWishImages(ids: List<String>, again: Boolean = false) {
        if (imageBusy || bulkBusy) return
        // Looked up in the lists themselves, which are up to date even while the wishlist is being rebuilt.
        val byId = HashMap<String, CsvGame>()
        csvLists.forEach { l -> l.games.forEach { byId.putIfAbsent(it.id, it) } }
        val todo = ids.distinct().mapNotNull { byId[it] }.filter { it.url.isNotBlank() && (again || it.id !in wishImages) }
        if (todo.isEmpty()) {
            imageMessage = "Nothing to fetch: these games already have a picture or have no link."
            return
        }
        imageBusy = true
        imageJob = viewModelScope.launch {
            var found = 0
            var failedInARow = 0
            var plainWorks = true
            var stoppedEarly = false
            try {
                for ((i, w) in todo.withIndex()) {
                    imageMessage = "Fetching pictures… ${i + 1} of ${todo.size}"
                    when (val r = WishImport.image(getApplication(), w.url, plainWorks) { plainWorks = false }) {
                        is WishImport.Image.Found -> { wishImages[w.id] = r.address; found++; failedInARow = 0 }
                        WishImport.Image.None -> { wishImages[w.id] = WishImport.NO_IMAGE; failedInARow = 0 }
                        WishImport.Image.Failed -> failedInARow++
                    }
                    if (failedInARow >= 3) {
                        stoppedEarly = true
                        break
                    }
                    if ((i + 1) % 25 == 0) saveImages()
                    // A short pause between pages, to go easy on the site.
                    delay(600)
                }
                imageMessage = "Found $found picture${if (found == 1) "" else "s"}." +
                    if (stoppedEarly) " The site stopped answering, so try again later for the rest." else ""
            } finally {
                saveImages()
                imageBusy = false
            }
        }
    }

    fun stopImages() {
        imageJob?.cancel()
        imageMessage = "Stopped."
    }

    // ---------------- Bulk fetching ----------------

    var bulkBusy by mutableStateOf(false)
        private set
    var bulkMessage by mutableStateOf("")
        private set
    private var bulkJob: Job? = null

    fun stopBulk() {
        bulkJob?.cancel()
        imageJob?.cancel()
        bulkMessage = "Stopped."
    }

    /** Lets games tried before without a result be tried again. */
    fun forgetNotFound(keys: Set<String>, wishIds: Set<String>) {
        update { it.copy(notFound = it.notFound - keys) }
        wishIds.forEach { if (wishImages[it] == WishImport.NO_IMAGE) wishImages.remove(it) }
        saveImages()
    }

    private suspend fun <T> withinLimit(ms: Long, block: suspend () -> T): T? = BulkFetch.withinLimit(viewModelScope, ms, block)

    /**
     * Box art by title: HowLongToBeat first, then RAWG if you've added a key.
     * Returns the address, "" when neither has a picture, or null when neither could be reached.
     */
    private suspend fun coverByTitle(title: String): String? {
        var unreachable = false
        val h = try {
            Hltb.lookup(title)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            unreachable = true
            null
        }
        h?.cover?.takeIf { it.isNotBlank() }?.let { return it }
        if (state.rawgKey.isNotBlank()) {
            return try {
                Rawg.lookup(state.rawgKey, h?.title ?: title)?.cover.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        return if (unreachable) null else ""
    }

    /** Finds a picture for each of [targets], one at a time with a short pause between. */
    fun bulkPictures(targets: List<BulkFetch.Pic>) {
        if (bulkBusy || imageBusy || targets.isEmpty()) return
        bulkBusy = true
        bulkMessage = "Fetching pictures…"
        bulkJob = viewModelScope.launch {
            var found = 0
            var failedInARow = 0
            var stoppedEarly = false
            var plainWorks = true
            // Collected and saved in batches, rather than saving everything after every game.
            val covers = HashMap<String, String>()
            val hist = HashMap<String, String>()
            val none = HashSet<String>()
            fun flush() {
                if (covers.isEmpty() && hist.isEmpty() && none.isEmpty()) return
                val c = HashMap(covers)
                val h = HashMap(hist)
                val n = HashSet(none)
                covers.clear()
                hist.clear()
                none.clear()
                update { st ->
                    st.copy(
                        games = if (c.isEmpty()) st.games else st.games.map { g -> c[g.id]?.let { g.copy(cover = it) } ?: g },
                        histCovers = st.histCovers + h,
                        notFound = st.notFound + n,
                    )
                }
                saveImages()
            }
            try {
                for ((i, t) in targets.withIndex()) {
                    bulkMessage = "Fetching pictures… ${i + 1} of ${targets.size}"
                    val result: String? = if (t is BulkFetch.Pic.Wish && t.url.isNotBlank()) {
                        when (val r = withinLimit(40_000) { WishImport.image(getApplication(), t.url, plainWorks) { plainWorks = false } }) {
                            is WishImport.Image.Found -> r.address
                            WishImport.Image.None -> ""
                            WishImport.Image.Failed, null -> null
                        }
                    } else {
                        withinLimit(30_000) { coverByTitle(t.title) }
                    }
                    when {
                        result == null -> failedInARow++
                        result.isEmpty() -> {
                            failedInARow = 0
                            when (t) {
                                is BulkFetch.Pic.Wish -> wishImages[t.id] = WishImport.NO_IMAGE
                                else -> none += t.key
                            }
                        }
                        else -> {
                            failedInARow = 0
                            found++
                            when (t) {
                                is BulkFetch.Pic.Own -> covers[t.id] = result
                                is BulkFetch.Pic.Hist -> hist[t.histKey] = result
                                is BulkFetch.Pic.Wish -> wishImages[t.id] = result
                            }
                        }
                    }
                    if (failedInARow >= 3) {
                        stoppedEarly = true
                        break
                    }
                    if ((i + 1) % 10 == 0) flush()
                    delay(500)
                }
                bulkMessage = "Found $found picture${if (found == 1) "" else "s"} for ${targets.size} game${if (targets.size == 1) "" else "s"}." +
                    if (stoppedEarly) " The site stopped answering, so try again later for the rest." else ""
            } finally {
                flush()
                bulkBusy = false
            }
        }
    }

    /** Looks up achievements or trophies for each of the games in [ids], one at a time. */
    fun bulkAchievements(ids: List<String>) {
        if (bulkBusy || ids.isEmpty()) return
        bulkBusy = true
        bulkMessage = "Finding achievements…"
        bulkJob = viewModelScope.launch {
            var found = 0
            var failedInARow = 0
            var stoppedEarly = false
            try {
                for ((i, id) in ids.withIndex()) {
                    val g = state.games.firstOrNull { it.id == id } ?: continue
                    val device = deviceName(state, g.device)
                    val source = Achievements.pickSource(g, device)
                    bulkMessage = "Finding achievements… ${i + 1} of ${ids.size}" + if (source != null) " ($source)" else ""
                    if (source == null) {
                        update { it.copy(notFound = it.notFound + BulkFetch.achKey(id)) }
                        continue
                    }
                    try {
                        val list = withinLimit(45_000) {
                            Achievements.find(getApplication(), source, g.title, g.platform.ifBlank { device }, state).list
                        } ?: throw java.io.IOException("No answer in time")
                        failedInARow = 0
                        if (list.isEmpty()) {
                            update { it.copy(notFound = it.notFound + BulkFetch.achKey(id)) }
                        } else {
                            found++
                            update { st ->
                                st.copy(games = st.games.map {
                                    if (it.id == id) it.copy(achievements = Achievements.mergeEarned(it.achievements, list), achSource = source) else it
                                })
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Achievements.AchError) {
                        // The site answered but doesn't have this game.
                        failedInARow = 0
                        update { it.copy(notFound = it.notFound + BulkFetch.achKey(id)) }
                    } catch (e: Exception) {
                        failedInARow++
                        if (failedInARow >= 3) {
                            stoppedEarly = true
                            break
                        }
                    }
                    delay(800)
                }
                bulkMessage = "Found achievements for $found of ${ids.size} game${if (ids.size == 1) "" else "s"}." +
                    if (stoppedEarly) " The sites stopped answering, so try again later for the rest." else ""
            } finally {
                bulkBusy = false
            }
        }
    }

    // ---------------- Emulators ----------------

    var emuBusy by mutableStateOf(false)
        private set
    var emuMessage by mutableStateOf("")
    /** Releases found while the app is open, with their downloads, by emulator id. */
    val emuReleases = mutableStateMapOf<String, GitHubReleases.Release>()
    /** Update downloads in progress, 0–100, by emulator id. */
    val emuProgress = mutableStateMapOf<String, Int>()
    private val emuJobs = HashMap<String, Job>()

    /** The version you have: read from the app if it's on this phone, else the one you typed in. */
    fun installedVersion(e: EmuEntry): String? =
        if (e.pkg.isNotBlank()) EmuUpdates.installedVersion(getApplication(), e.pkg) else e.version

    fun saveEmulator(e: EmuEntry) = update { s ->
        s.copy(
            emulators = if (s.emulators.any { it.id == e.id }) s.emulators.map { if (it.id == e.id) e else it }
            else s.emulators + e,
        )
    }

    fun deleteEmulator(id: String) {
        emuJobs.remove(id)?.cancel()
        emuReleases.remove(id)
        update { s -> s.copy(emulators = s.emulators.filter { it.id != id }) }
    }

    /** Records a release found for an emulator. */
    fun noteRelease(id: String, r: GitHubReleases.Release) {
        emuReleases[id] = r
        update { s ->
            s.copy(
                emulators = s.emulators.map {
                    if (it.id == id) it.copy(
                        latest = r.version, latestName = r.name, latestUrl = r.page, latestAt = r.published,
                        checkedAt = today(), checkError = "",
                    ) else it
                },
            )
        }
    }

    /** Looks up the latest release of each emulator with a GitHub link (or just those in [ids]). */
    // ---------- Upcoming and just released (IGDB) ----------

    /** A loaded list of releases and when it was fetched (milliseconds). */
    class ReleaseList(val items: List<Igdb.Release>, val at: Long)

    /** Loaded lists, keyed by what was asked for (see [releaseKey]). */
    var releaseLists by mutableStateOf<Map<String, ReleaseList>>(emptyMap())
        private set
    /** The key being loaded, or null. */
    var releasesBusy by mutableStateOf<String?>(null)
        private set
    var releasesError by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** The source games added from the Upcoming and New tabs are listed under. */
    val IGDB_SOURCE = "IGDB"

    /** IGDB's platforms matched to yours, for the platform list it was worked out from. */
    private var igdbPlatforms: Pair<List<String>, Map<Long, String>>? = null

    fun releaseKey(upcoming: Boolean, days: Int, watchedOnly: Boolean) =
        "${if (upcoming) "up" else "new"}:$days:${if (watchedOnly) "w" else "all"}"

    /**
     * Loads upcoming releases (the next [days] days) or just-released games (the last [days] days)
     * on your platforms. A list loaded in the last six hours is kept unless [force] is set.
     */
    fun loadReleases(upcoming: Boolean, days: Int, watchedOnly: Boolean, force: Boolean = false) {
        val key = releaseKey(upcoming, days, watchedOnly)
        val have = releaseLists[key]
        if (!force && have != null && System.currentTimeMillis() - have.at < 6 * 3_600_000L) return
        if (releasesBusy != null) return
        val id = state.igdbClientId
        val secret = state.igdbSecret
        if (id.isBlank() || secret.isBlank()) {
            releasesError = releasesError + (key to "Add your Twitch client ID and secret in Setup → Releases.")
            return
        }
        releasesBusy = key
        releasesError = releasesError - key
        viewModelScope.launch {
            try {
                val list = withContext(Dispatchers.IO) { fetchReleases(id, secret, upcoming, days, watchedOnly) }
                releaseLists = releaseLists + (key to ReleaseList(list, System.currentTimeMillis()))
            } catch (e: Igdb.IgdbError) {
                releasesError = releasesError + (key to e.message.orEmpty())
            } catch (e: Exception) {
                releasesError = releasesError + (key to "Couldn't reach IGDB. Check your connection and try again.")
            } finally {
                releasesBusy = null
            }
        }
    }

    /** Runs on a background thread. A refused token is replaced once, then the request repeated. */
    private suspend fun fetchReleases(id: String, secret: String, upcoming: Boolean, days: Int, watchedOnly: Boolean): List<Igdb.Release> {
        suspend fun freshToken(): String {
            val t = Igdb.token(id, secret)
            withContext(Dispatchers.Main) { update { it.copy(igdbToken = t.value, igdbTokenExpires = t.expiresAt) } }
            return t.value
        }
        var token = state.igdbToken.takeIf { it.isNotBlank() && state.igdbTokenExpires > System.currentTimeMillis() } ?: freshToken()
        repeat(2) { attempt ->
            try {
                val mine = state.platforms
                val map = igdbPlatforms?.takeIf { it.first == mine }?.second
                    ?: Igdb.mapPlatforms(Igdb.platforms(id, token), mine).also { igdbPlatforms = mine to it }
                if (map.isEmpty()) throw Igdb.IgdbError("None of your platforms (Setup → Platforms) are on IGDB.")
                val now = System.currentTimeMillis() / 1000
                val from = if (upcoming) now else now - days * 86_400L
                val to = if (upcoming) now + days * 86_400L else now
                return Igdb.releases(id, token, map, from, to, newestFirst = !upcoming, watchedOnly = watchedOnly)
            } catch (e: Igdb.TokenExpired) {
                if (attempt == 1) throw Igdb.IgdbError("IGDB refused the access token. Check the client ID and secret in Setup → Releases.")
                token = freshToken()
            }
        }
        return emptyList()
    }

    fun checkEmulators(ids: Set<String>? = null, quiet: Boolean = false) {
        if (emuBusy) return
        val targets = state.emulators.filter { it.repo.isNotBlank() && (ids == null || it.id in ids) }
        if (targets.isEmpty()) {
            if (!quiet) emuMessage = "Add a GitHub link to an emulator to check it for updates."
            return
        }
        emuBusy = true
        if (!quiet) emuMessage = "Checking GitHub…"
        viewModelScope.launch {
            var failed = 0
            try {
                for ((i, e) in targets.withIndex()) {
                    if (!quiet) emuMessage = "Checking ${e.name}… ${i + 1} of ${targets.size}"
                    try {
                        noteRelease(e.id, GitHubReleases.latest(e.repo, e.prerelease))
                    } catch (err: GitHubReleases.ReleaseError) {
                        failed++
                        val why = err.message.orEmpty()
                        update { s -> s.copy(emulators = s.emulators.map { if (it.id == e.id) it.copy(checkError = why, checkedAt = today()) else it }) }
                        // Asking again won't help until GitHub's hourly limit resets.
                        if (why.contains("limiting")) {
                            emuMessage = why
                            return@launch
                        }
                    }
                }
                val updates = state.emulators.count { e ->
                    val have = installedVersion(e)
                    e.latest.isNotBlank() && have != null &&
                        GitHubReleases.compare(have, GitHubReleases.Release(e.latest, e.latestName, "", "", false, emptyList(), "")) ==
                        GitHubReleases.Status.UPDATE
                }
                emuMessage = listOfNotNull(
                    when (updates) {
                        0 -> "Everything is up to date, as far as can be told."
                        1 -> "1 update available."
                        else -> "$updates updates available."
                    },
                    if (failed > 0) "$failed couldn't be checked." else null,
                ).joinToString(" ")
            } finally {
                emuBusy = false
            }
        }
    }

    /**
     * Downloads [asset] and opens Android's installer for it. The first time, Android
     * asks you to allow Backlog Quest to install apps; after that, tap Update again.
     */
    fun installEmuUpdate(e: EmuEntry, asset: GitHubReleases.Asset) {
        val ctx = getApplication<Application>()
        if (!EmuUpdates.canInstall(ctx)) {
            emuMessage = "Allow Backlog Quest to install apps on the next screen, then come back and tap Update again."
            try {
                EmuUpdates.allowInstalls(ctx)
            } catch (err: Exception) {
                emuMessage = "Allow Backlog Quest to install apps in Android's settings (Apps → Special access → Install unknown apps)."
            }
            return
        }
        if (emuJobs[e.id]?.isActive == true) return
        emuProgress[e.id] = 0
        emuJobs[e.id] = viewModelScope.launch {
            try {
                val file = EmuUpdates.download(ctx, asset) { emuProgress[e.id] = it }
                EmuUpdates.install(ctx, file)
                emuMessage = "Confirm the update for ${e.name} in Android's installer."
            } catch (err: EmuUpdates.UpdateError) {
                emuMessage = "${e.name}: ${err.message}"
            } catch (err: kotlinx.coroutines.CancellationException) {
                throw err
            } catch (err: Exception) {
                emuMessage = "${e.name}: the update couldn't be opened."
            } finally {
                emuProgress.remove(e.id)
                emuJobs.remove(e.id)
            }
        }
    }

    fun cancelEmuUpdate(id: String) {
        emuJobs.remove(id)?.cancel()
        emuProgress.remove(id)
    }

    // ---------------- Achievement totals ----------------

    var achBusy by mutableStateOf(false)
        private set
    var achMessage by mutableStateOf("")
        private set

    /**
     * Reads how many achievements you've earned across your whole Steam,
     * RetroAchievements and PlayStation accounts. [quiet] is the once-a-day check when the app opens.
     */
    fun refreshAchievementTotals(quiet: Boolean = false) {
        if (achBusy) return
        val s = state
        val steam = AchievementTotals.canReadSteam(s)
        val retro = AchievementTotals.canReadRetro(s)
        val account = psnStatus
        val psn = account != PsnAccount.Status.NONE || AchievementTotals.canReadPsn(s)
        if (!steam && !retro && !psn) {
            if (!quiet) achMessage = "Add your Steam, RetroAchievements or PSN details in Setup → Achievements first."
            return
        }
        achBusy = true
        if (!quiet) achMessage = "Counting your achievements…"
        viewModelScope.launch {
            val found = mutableMapOf<String, Int>()
            val problems = mutableListOf<String>()
            if (retro) {
                try {
                    found[Achievements.RA] = AchievementTotals.retro(s)
                } catch (e: AchievementTotals.TotalsError) {
                    problems += e.message ?: "RetroAchievements couldn't be reached."
                } catch (e: Exception) {
                    problems += "RetroAchievements couldn't be reached."
                }
            }
            if (psn) {
                try {
                    found[Achievements.PSN] = when (account) {
                        PsnAccount.Status.CONNECTED -> PsnAccount.total(getApplication())
                        // Not PSNProfiles instead: the count would jump about.
                        PsnAccount.Status.EXPIRED -> throw PsnAccount.Expired()
                        PsnAccount.Status.NONE -> AchievementTotals.psn(getApplication(), s)
                    }
                    if (account == PsnAccount.Status.CONNECTED) tickPsn()
                } catch (e: PsnAccount.Expired) {
                    problems += e.message.orEmpty()
                } catch (e: PsnAccount.PsnError) {
                    problems += e.message.orEmpty()
                } catch (e: AchievementTotals.TotalsError) {
                    problems += e.message ?: "PlayStation trophies couldn't be read."
                } catch (e: Exception) {
                    problems += "PlayStation trophies couldn't be read."
                }
            }
            if (steam) {
                try {
                    found[Achievements.STEAM] = AchievementTotals.steam(s, File(dir, "steam-achievements.json")) { m ->
                        if (!quiet) viewModelScope.launch { achMessage = m }
                    }
                } catch (e: AchievementTotals.TotalsError) {
                    problems += e.message ?: "Steam couldn't be reached."
                } catch (e: Exception) {
                    problems += "Steam couldn't be reached."
                }
            }
            if (found.isNotEmpty()) update { it.copy(achTotals = it.achTotals + found, achTotalsAt = today()) }
            if (!quiet || found.isNotEmpty()) {
                achMessage = (listOfNotNull("Updated ${fmtDate(today())}.".takeIf { found.isNotEmpty() }) + problems)
                    .joinToString(" ")
            }
            achBusy = false
            psnStatus = PsnAccount.status(getApplication())
        }
    }

    /** Whether your PlayStation account is connected for trophies. */
    var psnStatus by mutableStateOf(PsnAccount.status(app))
        private set

    /** Brings the trophies of PlayStation games you're playing up to date. */
    private suspend fun tickPsn() {
        val playing = state.games.filter { it.status == "playing" && it.achSource == Achievements.PSN && it.achievements.isNotEmpty() }.take(20)
        for (g in playing) {
            val on = g.platform.ifBlank { deviceName(state, g.device) }
            // The count is what matters here; a game that can't be read is tried again tomorrow.
            val list = try { PsnAccount.trophies(getApplication(), g.title, on)?.list } catch (e: PsnAccount.PsnError) { return } ?: continue
            update { s -> s.copy(games = s.games.map { if (it.id == g.id) it.copy(achievements = Achievements.mergeEarned(it.achievements, list)) else it }) }
        }
    }

    /** Connects your PlayStation account with the code from its code page. Returns what went wrong, or null. */
    suspend fun connectPsn(code: String): String? = try {
        PsnAccount.connect(getApplication(), code)
        psnStatus = PsnAccount.status(getApplication())
        showToast("PLAYSTATION CONNECTED\nCounting your trophies")
        refreshAchievementTotals()
        null
    } catch (e: ImportError) {
        e.message
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        "Couldn't connect to PlayStation. Check your connection and try again."
    }

    fun disconnectPsn() {
        viewModelScope.launch {
            PsnAccount.disconnect(getApplication())
            psnStatus = PsnAccount.Status.NONE
        }
    }

    /** Adds a home-screen icon that starts the game straight away. */
    fun addHomeIcon(gameId: String) {
        val g = state.games.firstOrNull { it.id == gameId } ?: return
        viewModelScope.launch {
            val ok = Shortcuts.pin(getApplication(), g)
            if (!ok) showToast("Your home screen doesn't allow adding icons")
        }
    }

    /** Keeps the games in the hold-down menu of the app's icon up to date. */
    fun updateIconMenu() {
        if (!loaded) return
        val games = state.games
        viewModelScope.launch { Shortcuts.updateMenu(getApplication(), games) }
    }

    private var tileBusy = false

    /** Makes a tiny app for the game so it shows on the app screen; Android asks before installing it. */
    fun addAppTile(gameId: String) {
        val g = state.games.firstOrNull { it.id == gameId } ?: return
        val app = getApplication<Application>()
        if (!EmuUpdates.canInstall(app)) {
            showToast("Allow Backlog Quest to install apps, then tap APP ICON again")
            EmuUpdates.allowInstalls(app)
            return
        }
        if (tileBusy) return
        tileBusy = true
        viewModelScope.launch {
            try {
                EmuUpdates.install(app, GameTile.build(app, g))
            } catch (e: Exception) {
                showToast("Couldn't make the app icon")
            } finally {
                tileBusy = false
            }
        }
    }

    init {
        viewModelScope.launch {
            val (saved, file) = withContext(Dispatchers.IO) {
                Store.loadState(dir) to Store.loadDataFile(dir)
            }
            if (saved != null) state = saved
            // Keeps the release-reminder check scheduled (it survives restarts, but not an app update on every phone).
            ReleaseReminders.schedule(getApplication(), state.releaseReminders && state.releaseWatch.isNotEmpty())
            if (file != null) {
                fileRef = file.ref
                fileState = file.state
            }
            val (lists, images) = withContext(Dispatchers.IO) { WishImport.load(dir) }
            csvLists = lists
            wishImages.putAll(images)
            megaFolders = withContext(Dispatchers.IO) { Mega.load(getApplication<Application>().noBackupFilesDir) }
            // Pictures used to be saved inside the lists file; give them their own.
            if (images.isNotEmpty() && !WishImport.hasImagesFile(dir)) saveImages()
            val file0 = fileRef
            ref = withContext(Dispatchers.Default) { RefData(file0.history, WishImport.wishItems(lists) + file0.wishlist, file0.exportedAt) }
            lastCrash = withContext(Dispatchers.IO) { CrashLog.read(dir) }
            loaded = true
            updateIconMenu()
            pendingPlay?.let { pendingPlay = null; play(it) }
            // Once a day, quietly bring the account-wide achievement count up to date.
            if (state.achTotalsAt != today()) refreshAchievementTotals(quiet = true)
            syncPocketPlug()
            // First time on this phone: fetch your data straight away.
            if (file == null) sync()
        }
    }

    /** Brings PocketPlug games' achievements up to date (back from playing, or on start). Quiet: it's all on the phone. */
    fun syncPocketPlug() {
        if (!loaded) return
        viewModelScope.launch {
            val ctx = getApplication<android.app.Application>()
            val fresh = withContext(Dispatchers.IO) {
                state.games.mapNotNull { g ->
                    val set = Achievements.pocketPlugSet(g, deviceName(state, g.device)) ?: return@mapNotNull null
                    if (g.achSource != Achievements.POCKETPLUG && g.achievements.isNotEmpty()) return@mapNotNull null
                    runCatching { g.id to Achievements.pocketPlug(ctx, set) }.getOrNull()
                }.toMap()
            }
            val newly = fresh.entries.sumOf { (id, list) ->
                val had = state.games.firstOrNull { it.id == id }?.achievements.orEmpty().filter { it.earned }.map { it.name }.toSet()
                list.count { it.earned && it.name !in had }
            }
            if (fresh.isEmpty()) return@launch
            val changed = fresh.any { (id, list) -> state.games.firstOrNull { it.id == id }?.achievements != list }
            if (!changed) return@launch
            update { st -> st.copy(games = st.games.map { g -> fresh[g.id]?.let { g.copy(achievements = it, achSource = Achievements.POCKETPLUG) } ?: g }) }
            if (newly > 0) showToast("🏆 $newly NEW POCKETPLUG ACHIEVEMENT" + (if (newly > 1) "S" else ""))
        }
    }

    /** Change your state and save it on the phone. */
    fun update(change: (AppState) -> AppState) {
        state = change(state)
        viewModelScope.launch(Dispatchers.IO) {
            saveLock.withLock { Store.saveState(dir, state) }
        }
    }

    fun showToast(text: String) {
        toast = text
    }

    /** Downloads your data file and refreshes history, wishlist and catalog. */
    fun sync() {
        if (syncing) return
        syncing = true
        syncMessage = "Downloading your data…"
        val address = state.dataUrl
        viewModelScope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    val text = Net.get(address)
                    val p = Store.parseExport(text)
                    Store.saveDataFile(dir, text)
                    p
                }
                fileRef = parsed.ref
                rebuildRef()
                fileState = parsed.state
                val imported = parsed.state
                // On a fresh install, take your games and devices from the file too.
                val firstImport = state.games.isEmpty() && state.baseline == 0 && imported != null
                update { s ->
                    var n = s.copy(lastSync = today())
                    if (firstImport && imported != null) {
                        n = n.copy(
                            baseline = imported.baseline,
                            devices = imported.devices.ifEmpty { s.devices },
                            games = imported.games,
                        )
                    }
                    n
                }
                syncMessage = "Updated. ${"%,d".format(parsed.ref.history.size)} past completions, " +
                    "${"%,d".format(parsed.ref.wishlist.size)} wishlist and catalog games."
            } catch (e: FileNotFoundException) {
                syncMessage = "No data file at that address. Upload backlog-data.json to your repo, " +
                    "then tap Sync."
            } catch (e: Exception) {
                syncMessage = "Couldn't download your data. Check your connection and the address in Setup."
            } finally {
                syncing = false
            }
        }
    }

    /** Replaces your games, devices and extra count with the ones in the data file. */
    fun replaceGamesFromFile() {
        val f = fileState ?: return
        update { s ->
            s.copy(baseline = f.baseline, devices = f.devices.ifEmpty { s.devices }, games = f.games)
        }
        showToast("GAMES REPLACED\nfrom your data file")
    }

    /** Copies picked screenshots into the app. Returns the saved paths, in the order picked. */
    suspend fun importScreenshots(uris: List<Uri>): List<String> = withContext(Dispatchers.IO) {
        val folder = File(dir, "screenshots").apply { mkdirs() }
        uris.mapNotNull { uri ->
            try {
                val out = File(folder, "${newId()}.img")
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                    out.outputStream().use { input.copyTo(it) }
                } ?: return@mapNotNull null
                out.absolutePath
            } catch (e: Exception) {
                null
            }
        }
    }

    /** Copies a picked image into the app so it keeps working. Returns its path. */
    suspend fun importCover(uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val folder = File(dir, "covers").apply { mkdirs() }
            val out = File(folder, "${newId()}.img")
            getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                out.outputStream().use { input.copyTo(it) }
            } ?: return@withContext null
            out.absolutePath
        } catch (e: Exception) {
            null
        }
    }
}
