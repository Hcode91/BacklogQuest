package com.backlogquest.app.data

/** Where games came from: a list you imported to your wishlist (MobyGames, MAME...) or a store (Steam). */
class GameSource(val name: String, val playing: List<Game>, val backlog: List<Game>, val wishlist: List<WishItem>) {
    /** How many games there are to choose from. */
    val count: Int get() = backlog.size + wishlist.size
}

/** Every source you've added games from, the ones with most to choose from first. */
fun gameSources(games: List<Game>, wishlist: List<WishItem>, hidden: Set<String>): List<GameSource> {
    val wishes = wishlist.filter { it.imported && it.source.isNotBlank() && it.id !in hidden }.groupBy { it.source.lowercase() }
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
