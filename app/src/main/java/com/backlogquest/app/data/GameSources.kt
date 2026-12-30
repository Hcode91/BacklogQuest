package com.backlogquest.app.data

/** Where games came from: a list you imported to your wishlist (MobyGames, MAME...), a store (Steam) or one of your drives. */
class GameSource(val name: String, val playing: List<Game>, val backlog: List<Game>, val wishlist: List<WishItem>) {
    /** How many games there are to choose from. */
    val count: Int get() = backlog.size + wishlist.size
}

/**
 * The games on each of your drives ("4TB drive"), on the platforms that drive has them for. Ones in [library]
 * (your games and history) are left out: having the files doesn't make a finished game something to pick.
 */
fun driveGames(wishlist: List<WishItem>, hidden: Set<String>, library: Set<String>): List<WishItem> =
    wishlist.filter { it.onDrive.isNotBlank() && it.id !in hidden && normTitle(it.title) !in library }.flatMap { w ->
        w.onDrive.split(";").map { it.split("|") }.filter { it.size > 1 && it[1].isNotBlank() }
            .groupBy({ it[1].trim() }, { it[0].trim() })
            .map { (drive, on) ->
                w.copy(
                    platforms = on.filter { it.isNotBlank() }.distinct().ifEmpty { w.platforms },
                    source = if (drive.contains("drive", ignoreCase = true)) drive else "$drive drive",
                )
            }
    }

/** The games in your MEGA folders, the same way. They have their own list, so they don't fill your wishlist. */
fun megaGames(folders: List<MegaFolder>, hidden: Set<String>, library: Set<String>): List<WishItem> =
    folders.flatMap { it.games }.distinctBy { normTitle(it.title).ifEmpty { it.title } to it.platform }
        .map { WishItem("mega:${it.id}", it.title, listOf(it.platform), 0.0, 0.0, emptyList(), false, "", source = "MEGA") }
        .filter { it.id !in hidden && normTitle(it.title) !in library }

/** Every source you've added games from, and your drives, the ones with most to choose from first. */
fun gameSources(games: List<Game>, wishlist: List<WishItem>, hidden: Set<String>, library: Set<String> = emptySet(), mega: List<MegaFolder> = emptyList()): List<GameSource> {
    val wishes = (wishlist.filter { it.imported && it.source.isNotBlank() && it.id !in hidden } + driveGames(wishlist, hidden, library) + megaGames(mega, hidden, library))
        .groupBy { it.source.lowercase() }
    val mine = games.filter { it.source.isNotBlank() && (it.status == "playing" || it.status == "backlog") }.groupBy { it.source.lowercase() }
    return (wishes.keys + mine.keys).map { k ->
        val w = wishes[k].orEmpty()
        val g = mine[k].orEmpty()
        GameSource(
            w.firstOrNull()?.source ?: g.first().source,
            g.filter { it.status == "playing" }, g.filter { it.status == "backlog" }, w,
        )
    }.sortedWith(compareByDescending<GameSource> { it.count }.thenBy { it.name.lowercase() })
}
