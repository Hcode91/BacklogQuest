package com.backlogquest.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.StringReader
import java.security.MessageDigest

/**
 * Game lists you add to a platform from a JSON file. They're kept on the phone, one file per platform:
 * a line saying what it is, then the games in the same shape as the built-in lists ([Catalogue]).
 */
object GameLists {
    class Info(val platform: String, val file: String, val count: Int, val added: String)
    class ListError(message: String) : Exception(message)

    private const val MAX_BYTES = 60L * 1024 * 1024

    private fun dir(root: File) = File(root, "game_lists")
    private fun fileFor(root: File, platform: String) = File(
        dir(root),
        MessageDigest.getInstance("SHA-256").digest(platform.lowercase().toByteArray()).take(10).joinToString("") { "%02x".format(it) } + ".json",
    )

    /** The lists you've added, by platform. */
    fun all(root: File): Map<String, Info> =
        dir(root).listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
            try {
                val o = JSONObject(f.bufferedReader().use { it.readLine() })
                Info(o.getString("platform"), o.optString("file"), o.optInt("count"), o.optString("added"))
            } catch (e: Exception) {
                null
            }
        }.associateBy { it.platform }

    fun save(root: File, platform: String, name: String, games: List<Catalogue.Entry>, added: String): Info {
        dir(root).mkdirs()
        val head = JSONObject().put("platform", platform).put("file", name).put("count", games.size).put("added", added)
        val to = fileFor(root, platform)
        val tmp = File(to.path + ".tmp")
        // A game at a time: a list can have more than 100,000.
        tmp.bufferedWriter().use { w ->
            w.write("$head\n[")
            games.forEachIndexed { i, g ->
                if (i > 0) w.write(",")
                w.write(JSONArray(listOf(g.title, g.year, g.maker, g.set, "", "", g.url, g.genre)).toString())
            }
            w.write("]\n")
        }
        if (!tmp.renameTo(to)) throw ListError("Couldn't save the list on your phone.")
        return Info(platform, name, games.size, added)
    }

    fun remove(root: File, platform: String) {
        fileFor(root, platform).delete()
    }

    fun read(root: File, platform: String): List<Catalogue.Entry> {
        val f = fileFor(root, platform)
        if (!f.exists()) return emptyList()
        return f.bufferedReader().use { r ->
            r.readLine()
            val out = ArrayList<Catalogue.Entry>()
            val json = JsonReader(r)
            json.beginArray()
            while (json.hasNext()) {
                val g = element(json) as JSONArray
                out += Catalogue.Entry(g.optString(0), g.optString(1), g.optString(2), g.optString(3), g.optString(4), false, false, g.optString(6), g.optString(7))
            }
            json.endArray()
            out
        }
    }

    /** A picked file's name. */
    fun nameOf(ctx: Context, uri: Uri): String = try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }.orEmpty()
    } catch (e: Exception) {
        ""
    }

    /** Reads the picked file's games. */
    fun open(ctx: Context, uri: Uri): Pair<String, List<Catalogue.Entry>> {
        var name = ""
        var size = 0L
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    name = c.getString(0).orEmpty()
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        } catch (e: Exception) {
            // The name is only for show.
        }
        if (size > MAX_BYTES) throw ListError("That file is too big to be a game list.")
        val games = ctx.contentResolver.openInputStream(uri)?.use { parse(it.bufferedReader()) }
            ?: throw ListError("Couldn't open that file.")
        return name.ifBlank { "your file" } to games
    }

    /**
     * The games in a JSON file: a list of games, or an object with one inside ("games", "results"...).
     * A game is a name, or an object with a title, and if it has them an ID, year, maker, genres and web page.
     */
    fun parse(text: String): List<Catalogue.Entry> = parse(BufferedReader(StringReader(text)))

    /** Reads a plain list a game at a time, so a file with 100,000 games fits in the phone's memory. */
    fun parse(r: BufferedReader): List<Catalogue.Entry> {
        try {
            var c: Int
            do { r.mark(1); c = r.read() } while (c == 0xFEFF || c >= 0 && c.toChar().isWhitespace())
            if (c < 0) throw ListError("That file is empty.")
            r.reset()
            if (c == '['.code) {
                val json = JsonReader(r)
                json.beginArray()
                return entries(generateSequence { if (json.hasNext()) element(json) else { json.endArray(); null } })
            }
            val list = inside(JSONObject(r.readText())) ?: throw ListError("There's no list of games in that file.")
            return entries((0 until list.length()).asSequence().map { list.get(it) })
        } catch (e: ListError) {
            throw e
        } catch (e: Exception) {
            throw ListError("That isn't a JSON file BacklogQuest can read.")
        }
    }

    /** The next thing in [json], as org.json has it. */
    private fun element(json: JsonReader): Any = when (json.peek()) {
        JsonToken.BEGIN_OBJECT -> JSONObject().also { o ->
            json.beginObject()
            while (json.hasNext()) o.put(json.nextName(), element(json))
            json.endObject()
        }
        JsonToken.BEGIN_ARRAY -> JSONArray().also { a ->
            json.beginArray()
            while (json.hasNext()) a.put(element(json))
            json.endArray()
        }
        JsonToken.NUMBER -> json.nextString().let { it.toLongOrNull() ?: it.toDouble() }
        JsonToken.BOOLEAN -> json.nextBoolean()
        JsonToken.NULL -> { json.nextNull(); JSONObject.NULL }
        else -> json.nextString()
    }

    private fun entries(list: Sequence<Any>): List<Catalogue.Entry> {
        val out = ArrayList<Catalogue.Entry>()
        val used = HashSet<String>()
        val same = HashSet<String>()
        for (o in list) {
            val g = o as? JSONObject
            val title = (if (g == null) o as? String else text(g, "title", "name"))?.trim().orEmpty()
            if (title.isEmpty()) continue
            val year = g?.let { text(it, "release_year", "year", "release_date", "released", "first_release_date") }.orEmpty()
                .let { Regex("(?:19|20)\\d\\d(?!\\d)").find(it)?.value.orEmpty() }
            val id = g?.let { text(it, "id", "game_id", "slug") }.orEmpty()
            val url = g?.let { text(it, "url", "moby_url", "link") }.orEmpty().takeIf { it.startsWith("https://") || it.startsWith("http://") }.orEmpty()
            // The same game twice in the file.
            if (!same.add(if (id.isNotEmpty()) "id:$id" else "$title|$year".lowercase())) continue
            var set = "list:" + id.ifEmpty { normTitle(title).ifEmpty { title.lowercase() } + year }
            while (!used.add(set)) set += "+"
            out += Catalogue.Entry(
                title, year, g?.let { text(it, "developer", "developers", "publisher", "publishers", "maker") }.orEmpty(),
                set, "", notWorking = false, partly = false, url = url, genre = g?.let { genre(it) }.orEmpty(),
            )
        }
        if (out.isEmpty()) throw ListError("There are no game titles in that file.")
        return out.sortedBy { it.title.lowercase() }
    }

    const val WINDOWS = "Windows PC"
    const val WINDOWS_9X = "Windows 9x PC"
    /** The last year of games that go with Windows 95 to Me; XP came out at the end of it. */
    const val LAST_9X_YEAR = 2001

    /** One Windows list, as the games for Windows 9x and the rest. Ones with no year stay with the rest. */
    fun splitWindows(games: List<Catalogue.Entry>): Pair<List<Catalogue.Entry>, List<Catalogue.Entry>> =
        games.partition { g -> (g.year.toIntOrNull() ?: Int.MAX_VALUE) <= LAST_9X_YEAR }

    private fun inside(o: JSONObject): JSONArray? =
        listOf("games", "results", "items", "data", "titles").firstNotNullOfOrNull { o.optJSONArray(it) }
            ?: o.keys().asSequence().mapNotNull { o.optJSONArray(it) }.firstOrNull()

    /** The first of [keys] with something in it, as text; for a list, its first entry. */
    private fun text(o: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = o.opt(k)
            val s = value(if (v is JSONArray) v.opt(0) else v)
            if (s.isNotBlank()) return s
        }
        return ""
    }

    private fun value(v: Any?): String = when (v) {
        null, JSONObject.NULL -> ""
        is JSONObject -> v.optString("name")
        is JSONArray -> ""
        else -> v.toString()
    }

    /** MobyGames lists a game's viewpoint, setting and pace among its genres; these are the ones that say what it is. */
    private val KINDS = listOf(
        "Role-playing (RPG)", "Adventure", "Racing / Driving", "Sports", "Puzzle", "Strategy / tactics",
        "Simulation", "Educational", "Gambling", "Compilation", "Action",
    )

    private fun genre(o: JSONObject): String {
        val a = o.optJSONArray("genres") ?: return text(o, "genre", "genres")
        val names = (0 until a.length()).map { value(a.opt(it)) }.filter { it.isNotBlank() }
        return KINDS.firstOrNull { k -> names.any { it.equals(k, ignoreCase = true) } } ?: names.singleOrNull().orEmpty()
    }

    /** The games in [from] whose titles aren't in [have] yet. */
    fun newOnes(from: List<Catalogue.Entry>, have: List<Catalogue.Entry>): List<Catalogue.Entry> {
        val titles = have.mapTo(HashSet()) { Catalogue.key(it.title) }
        return from.filter { Catalogue.key(it.title) !in titles }
    }

    /** The built-in list as it is, plus the games you added that it doesn't have. */
    fun combine(mine: List<Catalogue.Entry>, builtIn: List<Catalogue.Entry>): List<Catalogue.Entry> =
        if (mine.isEmpty()) builtIn else (builtIn + newOnes(mine, builtIn)).sortedBy { it.title.lowercase() }

    /** Adds a file's new titles to the ones you've added to [platform] before. Returns how many were new. */
    fun add(root: File, platform: String, name: String, games: List<Catalogue.Entry>, builtIn: List<Catalogue.Entry>, added: String): Int {
        val before = read(root, platform)
        val new = newOnes(games, builtIn + before)
        if (new.isEmpty()) return 0
        // An ID can be in two files under different titles; each game needs its own here.
        val used = before.mapTo(HashSet()) { it.set }
        val own = new.map { g ->
            var set = g.set
            while (!used.add(set)) set += "+"
            if (set == g.set) g else Catalogue.Entry(g.title, g.year, g.maker, set, "", false, false, g.url, g.genre)
        }
        val files = (all(root)[platform]?.file.orEmpty().split(", ").filter { it.isNotBlank() } + name).distinct().joinToString(", ")
        save(root, platform, files, (before + own).sortedBy { it.title.lowercase() }, added)
        return own.size
    }

    /**
     * The games in a file that can go on your wishlist: not ones already there for [platform], ones in
     * your games or history ([library]), or ones you've taken off it ([hidden]).
     */
    fun forWishlist(
        games: List<Catalogue.Entry>, platform: String, wishlist: List<WishItem>, hidden: Set<String>,
        library: Set<String>, matcher: Platforms.Matcher,
    ): List<CsvGame> {
        // A platform can go by another name on the wishlist ("DOS" for "DOS PC").
        val named = wishlist.map { w -> w.copy(platforms = w.platforms.map { matcher.of(it) ?: it }) }
        val index = Duplicates.Index(named, hidden, library)
        val there = named.filter { w -> w.platforms.any { it == platform } }.mapTo(HashSet()) { it.id }
        return games.map { g -> g to wishId(g, platform) }
            .filter { (g, id) -> id !in hidden && id !in there && !index.known(g.title, platform) }
            .map { (g, id) -> CsvGame(id, g.title, g.url, listOf(g.genre).filter { it.isNotEmpty() }) }
            .distinctBy { it.id }
    }

    /** MobyGames numbers are shared with lists imported from its CSV files, so the same game stays one entry. */
    private fun wishId(g: Catalogue.Entry, platform: String): String {
        val id = g.set.removePrefix("list:")
        val moby = g.url.contains("mobygames.com/") && id.isNotEmpty() && id.all { it.isDigit() }
        return if (moby) "csv:$id" else "json:${platform.lowercase()}:$id"
    }

    /** Your imported wishlist lists with [games] added to the one for their source and [platform]. */
    fun addToWishlist(lists: List<CsvList>, games: List<CsvGame>, platform: String, file: String, matcher: Platforms.Matcher): List<CsvList> {
        if (games.isEmpty()) return lists
        val source = games.firstOrNull { it.url.isNotBlank() }?.let { WishImport.suggestSource(it.url) }.orEmpty().ifBlank { "JSON list" }
        val same = lists.firstOrNull {
            WishImport.sourceOf(it).equals(source, ignoreCase = true) && (it.platform == platform || matcher.of(it.platform) == platform)
        }
        val list = if (same == null) CsvList(platform, file, games, source)
        else same.copy(games = (same.games + games).distinctBy { it.id }, source = WishImport.sourceOf(same))
        return if (same == null) lists + list else lists.map { if (it === same) list else it }
    }

    /** Every game for [platform]: the list you added and the built-in one, called [builtIn]. */
    fun games(ctx: Context, platform: String, builtIn: String?): List<Catalogue.Entry> = combine(
        try { read(ctx.filesDir, platform) } catch (e: Exception) { emptyList() },
        if (builtIn == null) emptyList() else try { Catalogue.games(ctx, builtIn) } catch (e: Exception) { emptyList() },
    )
}
