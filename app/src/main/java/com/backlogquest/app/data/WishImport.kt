package com.backlogquest.app.data

import android.content.Context
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter
import org.jsoup.Jsoup
import java.io.File

/** One game from an imported CSV list. */
data class CsvGame(val id: String, val title: String, val url: String, val genres: List<String>)

/**
 * One imported list: every game in it belongs to [platform], and the list is
 * shown under [source] (such as "MobyGames") in Discover and on the Spin wheel.
 */
data class CsvList(val platform: String, val file: String, val games: List<CsvGame>, val source: String = "")

/**
 * Wishlist games imported from CSV files, such as MobyGames platform lists.
 *
 * A file needs a header row. The columns used are the title (Title or Name),
 * the link (URL or Link), the genres (Genres, separated by commas) and, when
 * present, ID and Platform. Without a Platform column the platform comes from
 * the file's name: "All_Game_Boy_Games_April_2025.csv" is "Game Boy".
 */
object WishImport {
    class CsvError(message: String) : Exception(message)

    /** Stored instead of an image address when a game's page has no picture, so it isn't asked again. */
    const val NO_IMAGE = "-"

    // ---------------- Reading a CSV ----------------

    /** Splits CSV text into rows of cells, honouring quotes, doubled quotes and line breaks inside quotes. */
    fun rows(text: String): List<List<String>> {
        val out = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        val s = text.removePrefix("\uFEFF")
        fun endRow() {
            row.add(cell.toString())
            cell.setLength(0)
            if (row.any { it.isNotBlank() }) out.add(row)
            row = ArrayList()
        }
        while (i < s.length) {
            val c = s[i]
            when {
                quoted && c == '"' && i + 1 < s.length && s[i + 1] == '"' -> { cell.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == ',' -> { row.add(cell.toString()); cell.setLength(0) }
                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < s.length && s[i + 1] == '\n') i++
                    endRow()
                }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return out
    }

    /** "All_Game_Boy_Advance_Games_April_2025.csv" → "Game Boy Advance". */
    fun platformFromFileName(name: String): String {
        var base = name.substringAfterLast('/').substringBeforeLast('.')
        base = base.replace('_', ' ').replace(Regex("\\s+"), " ").trim()
        base = base.replace(Regex("^all ", RegexOption.IGNORE_CASE), "")
        base = base.replace(Regex(" games( .*)?$", RegexOption.IGNORE_CASE), "")
        return base.trim()
    }

    private const val MONTHS = "january|february|march|april|may|june|july|august|september|october|november|december"

    /**
     * The platform in a list's file name: "All_Nuon_Games_December_2026.json" → "Nuon". Null when the
     * name isn't written like that. A copy's number, "(1)" or " - Copy", is ignored.
     */
    fun platformInListName(name: String): String? {
        val base = name.substringAfterLast('/').replace(Regex("\\.json$", RegexOption.IGNORE_CASE), "")
            .replace('_', ' ').replace(Regex("\\s+"), " ").trim()
        return Regex("^all (.+) games(?: (?:$MONTHS))?(?: \\d{4})?(?: ?\\(\\d+\\)| ?- ?copy)?$", RegexOption.IGNORE_CASE)
            .find(base)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** The games in one CSV file. A Platform column, when there is one, wins over [platform]. */
    fun parse(text: String, platform: String, file: String): List<CsvList> {
        val rows = rows(text)
        if (rows.isEmpty()) throw CsvError("The file is empty.")
        val header = rows.first().map { it.trim().lowercase() }
        fun column(vararg names: String) = header.indexOfFirst { it in names }
        val title = column("title", "name", "game", "game title")
        if (title < 0) throw CsvError("No Title column found. The first row should name the columns.")
        val id = column("id", "game id", "moby id")
        val url = column("url", "link", "moby url")
        val genres = column("genres", "genre")
        val plat = column("platform", "platforms", "system", "console")

        val byPlatform = LinkedHashMap<String, ArrayList<CsvGame>>()
        for (r in rows.drop(1)) {
            val name = r.getOrNull(title)?.trim().orEmpty()
            if (name.isBlank()) continue
            val on = r.getOrNull(plat)?.trim().orEmpty().ifBlank { platform.trim() }
            val link = r.getOrNull(url)?.trim().orEmpty().takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()
            val number = r.getOrNull(id)?.trim().orEmpty()
            val key = when {
                number.isNotBlank() -> "csv:$number"
                else -> "csv:" + normTitle(name) + ":" + normTitle(on)
            }
            val list = r.getOrNull(genres).orEmpty().split(",").map { it.trim() }.filter { it.isNotBlank() }.distinct()
            byPlatform.getOrPut(on) { ArrayList() }.add(CsvGame(key, name, link, list))
        }
        if (byPlatform.isEmpty()) throw CsvError("No games found in the file.")
        return byPlatform.map { (p, games) -> CsvList(p, file, games.distinctBy { it.id }) }
    }

    /** Friendly names for sites lists are often taken from. */
    private val SITE_NAMES = mapOf(
        "mobygames.com" to "MobyGames",
        "archive.org" to "Internet Archive",
        "itch.io" to "itch.io",
        "gamebrew.org" to "GameBrew",
        "gbdev.io" to "Homebrew Hub",
        "rpgmaker.net" to "RPGMaker.net",
        "igdb.com" to "IGDB",
        "backloggd.com" to "Backloggd",
        "steampowered.com" to "Steam",
        "wikipedia.org" to "Wikipedia",
    )

    /** A source name to suggest for games from [url]: "MobyGames", or else the site's address. */
    fun suggestSource(url: String): String {
        val site = WebImport.siteOf(url)
        return SITE_NAMES[site] ?: site
    }

    /**
     * The source a list is shown under. Lists imported before sources had names
     * get one from their links (or, with no links, their platform).
     */
    fun sourceOf(list: CsvList): String = list.source.trim().ifBlank {
        list.games.firstOrNull { it.url.isNotBlank() }?.let { suggestSource(it.url) }.orEmpty().ifBlank { list.platform }
    }

    /** Imported games grouped by source, biggest first. Hidden games are left out. */
    fun sources(items: List<WishItem>, hidden: Set<String>): List<Pair<String, List<WishItem>>> =
        items.filter { it.imported && it.id !in hidden }.groupBy { it.source }.toList()
            .sortedWith(compareByDescending<Pair<String, List<WishItem>>> { it.second.size }.thenBy { it.first.lowercase() })

    /**
     * Wishlist entries for everything imported. A game that's in several lists
     * (the same ID on two platforms) becomes one entry with both platforms.
     */
    fun wishItems(lists: List<CsvList>): List<WishItem> {
        val out = LinkedHashMap<String, WishItem>()
        for (list in lists) for (g in list.games) {
            val seen = out[g.id]
            out[g.id] = if (seen == null) {
                WishItem(
                    g.id, g.title, listOfNotNull(list.platform.takeIf { it.isNotBlank() }), 0.0, 0.0,
                    tags = emptyList(), unmarked = false, onDrive = "",
                    url = g.url, genres = g.genres, imported = true, source = sourceOf(list),
                )
            } else {
                seen.copy(
                    platforms = (seen.platforms + list.platform).filter { it.isNotBlank() }.distinct(),
                    genres = (seen.genres + g.genres).distinct(),
                    url = seen.url.ifBlank { g.url },
                )
            }
        }
        return out.values.toList()
    }

    private fun key(list: CsvList) = sourceOf(list).lowercase() + "\u0000" + list.platform.lowercase()

    /** Adds [added] to what's already imported; a list for the same source and platform is replaced. */
    fun merge(existing: List<CsvList>, added: List<CsvList>): List<CsvList> {
        val replaced = added.map(::key).toSet()
        return existing.filter { key(it) !in replaced } + added
    }

    // ---------------- Saving on the phone ----------------

    private const val FILE = "wishlist-imports.json"
    private const val IMAGES_FILE = "wishlist-images.json"

    /**
     * Writes a file a bit at a time (big lists never sit in memory twice), to a
     * temporary name first so a crash part-way can't leave a broken file behind.
     */
    private fun writeAtomically(dir: File, name: String, body: (JsonWriter) -> Unit) {
        val tmp = File(dir, "$name.tmp")
        JsonWriter(tmp.bufferedWriter(Charsets.UTF_8)).use(body)
        val target = File(dir, name)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    fun saveLists(dir: File, lists: List<CsvList>) = writeAtomically(dir, FILE) { w ->
        w.beginObject()
        w.name("lists").beginArray()
        for (l in lists) {
            w.beginObject()
            w.name("platform").value(l.platform)
            w.name("file").value(l.file)
            w.name("source").value(l.source)
            w.name("games").beginArray()
            for (g in l.games) {
                w.beginArray().value(g.id).value(g.title).value(g.url).value(g.genres.joinToString("|")).endArray()
            }
            w.endArray()
            w.endObject()
        }
        w.endArray()
        w.endObject()
    }

    fun saveImages(dir: File, images: Map<String, String>) = writeAtomically(dir, IMAGES_FILE) { w ->
        w.beginObject()
        for ((id, address) in images) w.name(id).value(address)
        w.endObject()
    }

    fun save(dir: File, lists: List<CsvList>, images: Map<String, String>) {
        saveLists(dir, lists)
        saveImages(dir, images)
    }

    fun hasImagesFile(dir: File) = File(dir, IMAGES_FILE).exists()

    private fun readImages(r: JsonReader, into: MutableMap<String, String>) {
        r.beginObject()
        while (r.hasNext()) into[r.nextName()] = r.nextString()
        r.endObject()
    }

    private fun readList(r: JsonReader): CsvList {
        var platform = ""
        var file = ""
        var source = ""
        val games = ArrayList<CsvGame>()
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "platform" -> platform = r.nextString()
                "file" -> file = r.nextString()
                "source" -> source = r.nextString()
                "games" -> {
                    r.beginArray()
                    while (r.hasNext()) {
                        r.beginArray()
                        val id = r.nextString()
                        val title = r.nextString()
                        val url = r.nextString()
                        val genres = r.nextString()
                        while (r.hasNext()) r.skipValue()
                        r.endArray()
                        games += CsvGame(id, title, url, genres.split("|").filter { it.isNotBlank() })
                    }
                    r.endArray()
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return CsvList(platform, file, games, source)
    }

    /** Your imported lists and the pictures found for them. Whatever can be read is kept. */
    fun load(dir: File): Pair<List<CsvList>, Map<String, String>> {
        val lists = ArrayList<CsvList>()
        val images = HashMap<String, String>()
        val f = File(dir, FILE)
        if (f.exists()) {
            try {
                JsonReader(f.bufferedReader(Charsets.UTF_8)).use { r ->
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "lists" -> {
                                r.beginArray()
                                while (r.hasNext()) lists += readList(r)
                                r.endArray()
                            }
                            // Older versions kept the pictures in this file too.
                            "images" -> readImages(r, images)
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                }
            } catch (e: Exception) {
                // A damaged file: keep the lists that were read before the damage.
            }
        }
        val fi = File(dir, IMAGES_FILE)
        if (fi.exists()) {
            try {
                JsonReader(fi.bufferedReader(Charsets.UTF_8)).use { readImages(it, images) }
            } catch (e: Exception) {
            }
        }
        return lists to images
    }

    // ---------------- Pictures from a game's link ----------------

    private fun usable(address: String?): Boolean =
        !address.isNullOrBlank() && address.startsWith("http") &&
            !Regex("logo|favicon|placeholder|default[-_.]|/static/", RegexOption.IGNORE_CASE).containsMatchIn(address)

    /**
     * The main picture of a game's web page: the image the page offers for
     * link previews, or failing that its first cover, promo or screenshot.
     */
    fun imageFrom(html: String, pageUrl: String): String? {
        val doc = Jsoup.parse(html, pageUrl)
        val preview = doc.select("meta[property=og:image], meta[name=og:image], meta[name=twitter:image]")
            .map { it.absUrl("content").ifBlank { it.attr("content") } }.firstOrNull(::usable)
        if (preview != null) return preview
        return doc.select("img[src*=/covers/], img[src*=/promos/], img[src*=/screenshots/]")
            .map { it.absUrl("src") }.firstOrNull(::usable)
    }

    /** The same search as [imageFrom], run inside the hidden browser. "none" means the page has no picture. */
    private val IMAGE_SCRIPT = """
        (function(){ ${Achievements.READY}
          function ok(u){ return u && /^https?:/.test(u) && !/logo|favicon|placeholder|default[-_.]|\/static\//i.test(u); }
          var metas = document.querySelectorAll('meta[property="og:image"], meta[name="og:image"], meta[name="twitter:image"]');
          for (var i = 0; i < metas.length; i++) { if (ok(metas[i].content)) return metas[i].content; }
          var img = document.querySelector('img[src*="/covers/"], img[src*="/promos/"], img[src*="/screenshots/"]');
          if (img && ok(img.src)) return img.src;
          return 'none';
        })()
    """.trimIndent()

    sealed class Image {
        class Found(val address: String) : Image()
        object None : Image()
        /** The site didn't answer; worth trying again later. */
        object Failed : Image()
    }

    /**
     * Finds the picture for one game. A plain request is tried first because it's
     * quick; sites that only answer a real browser are read with the hidden one.
     * [plainWorks] is switched off by the caller once a site has refused a plain request.
     */
    suspend fun image(ctx: Context, url: String, plainWorks: Boolean, onRefused: () -> Unit): Image {
        if (plainWorks) {
            val r = try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Http.call(url) }
            } catch (e: Exception) {
                null
            }
            if (r != null && r.code in 200..299) {
                return imageFrom(r.body, url)?.let { Image.Found(it) } ?: Image.None
            }
            if (r != null && r.code == 404) return Image.None
            onRefused()
        }
        return when (val read = PageReader.read(ctx, url, IMAGE_SCRIPT, timeoutMs = 25_000)) {
            null -> Image.Failed
            "none" -> Image.None
            else -> Image.Found(read)
        }
    }
}
