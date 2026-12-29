package com.backlogquest.app.data

import com.backlogquest.app.discover.Consoles
import java.io.File
import com.backlogquest.app.discover.Game as DiscoverGame

/** Puts the games from Discover's sources (GameBrew, Universal-DB...) on your wishlist. */
object DiscoverWishes {
    /** What a list made here says it came from, where a CSV list has its file's name. */
    const val FILE = "Discover"

    /** One game to add, to [source]'s list for [platform]. */
    class Add(val source: String, val platform: String, val game: CsvGame, val image: String)

    /** A Discover game's id on the wishlist. */
    fun wishId(g: DiscoverGame) = "discover:${g.id}"

    /** Your name for a Discover console, or else a plain one. */
    fun platformOf(console: String, matcher: Platforms.Matcher): String {
        val name = Consoles.all.firstOrNull { it.id == console }?.name ?: console
        val other = when (console) {
            "PC" -> "Windows PC"
            "WII" -> "Wii"
            "WIIU" -> "Wii U"
            else -> name
        }
        return matcher.of(name) ?: matcher.of(other) ?: matcher.of(console) ?: other
    }

    /**
     * The games in [found] (by source name) to add: not ones added before ([seen]), ones you've taken off the
     * wishlist ([hidden]), or ones already on it for that platform or in your games or history ([library]).
     */
    fun pick(
        found: List<Pair<String, List<DiscoverGame>>>, wishlist: List<WishItem>, hidden: Set<String>,
        library: Set<String>, seen: Set<String>, matcher: Platforms.Matcher,
    ): List<Add> {
        val fresh = found.map { (source, games) ->
            source to games.filter { g -> g.title.isNotBlank() && wishId(g).let { it !in seen && it !in hidden } }
        }
        if (fresh.all { it.second.isEmpty() }) return emptyList()
        // A platform can go by another name on the wishlist.
        val index = Duplicates.Index(wishlist.map { w -> w.copy(platforms = w.platforms.map { matcher.of(it) ?: it }) }, hidden, library)
        val there = wishlist.mapTo(HashSet()) { it.id }
        // The same game from two sources goes on once.
        val adding = HashSet<Pair<String, String>>()
        val out = ArrayList<Add>()
        for ((source, games) in fresh) for (g in games) {
            val id = wishId(g)
            if (id in there) continue
            for (platform in g.consoles.map { platformOf(it, matcher) }.distinct()) {
                if (index.known(g.title, platform)) continue
                val title = normTitle(g.title).ifEmpty { g.title.trim().lowercase() }
                if (!adding.add(title to platform)) continue
                out += Add(source, platform, CsvGame(id, g.title.trim(), g.sourceUrl, g.genres), g.artwork.orEmpty())
            }
        }
        return out
    }

    /** Your imported lists with [adds] joined to the ones for their source and platform. */
    fun join(lists: List<CsvList>, adds: List<Add>, matcher: Platforms.Matcher): List<CsvList> {
        val out = lists.toMutableList()
        adds.groupBy { it.source to it.platform }.forEach { (key, group) ->
            val (source, platform) = key
            val games = group.map { it.game }
            val at = out.indexOfFirst {
                WishImport.sourceOf(it).equals(source, ignoreCase = true) && (it.platform == platform || matcher.of(it.platform) == platform)
            }
            if (at < 0) out += CsvList(platform, FILE, games.distinctBy { it.id }, source)
            else out[at] = out[at].let { it.copy(games = (it.games + games).distinctBy { g -> g.id }, source = WishImport.sourceOf(it)) }
        }
        return out
    }

    /** Sources (lower case) whose games all came from Discover, which shows them itself. */
    fun only(lists: List<CsvList>): Set<String> =
        lists.groupBy { WishImport.sourceOf(it).lowercase() }.filterValues { l -> l.all { it.file == FILE } }.keys

    // The games added so far, so one you remove isn't added again.
    private fun seenFile(dir: File) = File(dir, "discover-wishlist.txt")

    fun loadSeen(dir: File): Set<String> =
        try { seenFile(dir).takeIf { it.exists() }?.readLines()?.filterTo(HashSet()) { it.isNotBlank() }.orEmpty() } catch (e: Exception) { emptySet() }

    fun saveSeen(dir: File, seen: Set<String>) {
        val tmp = File(seenFile(dir).path + ".tmp")
        tmp.writeText(seen.joinToString("\n"))
        if (!tmp.renameTo(seenFile(dir))) { seenFile(dir).delete(); tmp.renameTo(seenFile(dir)) }
    }
}
