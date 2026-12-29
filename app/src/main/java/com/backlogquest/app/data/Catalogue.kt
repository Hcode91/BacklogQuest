package com.backlogquest.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

/**
 * Every game for a platform, from MAME: the games on each arcade board (NAOMI, NAOMI 2,
 * Atomiswave, System SP, Neo Geo, the whole arcade) and the software lists of consoles,
 * computers and PocketPlug machines; and other lists for what MAME doesn't cover (tools/more_lists.py).
 * Built by tools/mame_catalogue.py into assets/catalogue.dat:
 * a first line saying what's there, then one line per platform, so only the platform shown is read.
 */
object Catalogue {
    class Entry(
        val title: String,
        val year: String,
        val maker: String,
        /** MAME's short name for the set or software. */
        val set: String,
        /** The main version's short name when this is another version of it, else empty. */
        val parent: String,
        val notWorking: Boolean,
        val partly: Boolean,
        /** The game's page and genre, for lists you added that have them. */
        val url: String = "",
        val genre: String = "",
    ) {
        val isVersion: Boolean get() = parent.isNotEmpty()
    }

    class Info(val platform: String, val from: String, val count: Int)

    /**
     * Gzipped, but not named .gz: the Android build unpacks assets ending in .gz and drops the
     * extension, so the app would look for a file that isn't there.
     */
    const val ASSET = "catalogue.dat"

    private var index: Pair<String, Map<String, Info>>? = null

    private fun open(ctx: Context): BufferedReader {
        // Read gzipped or, if the build ever unpacked it, plain.
        val raw = java.io.BufferedInputStream(ctx.assets.open(ASSET), 1 shl 16)
        raw.mark(2)
        val gz = raw.read() == 0x1f && raw.read() == 0x8b
        raw.reset()
        return BufferedReader(InputStreamReader(if (gz) GZIPInputStream(raw, 1 shl 16) else raw, Charsets.UTF_8), 1 shl 16)
    }

    /** Which platforms have a list, and the MAME version's date. */
    @Synchronized
    fun index(ctx: Context): Pair<String, Map<String, Info>> =
        index ?: open(ctx).use { r -> parseIndex(r.readLine().orEmpty()) }.also { index = it }

    fun parseIndex(line: String): Pair<String, Map<String, Info>> {
        val o = JSONObject(line)
        val p = o.optJSONObject("platforms") ?: JSONObject()
        val map = LinkedHashMap<String, Info>()
        p.keys().forEach { k ->
            val v = p.getJSONObject(k)
            map[k] = Info(k, v.optString("from"), v.optInt("count"))
        }
        return o.optString("mame") to map
    }

    /** The games for [platform] (a catalogue name, see [index]), sorted by title. */
    fun games(ctx: Context, platform: String): List<Entry> = open(ctx).use { r -> read(r, platform) }

    fun read(r: BufferedReader, platform: String): List<Entry> {
        r.readLine() ?: return emptyList()
        val prefix = "$platform\t"
        while (true) {
            val line = r.readLine() ?: return emptyList()
            if (line.startsWith(prefix)) return parseGames(line.substring(prefix.length))
        }
    }

    fun parseGames(json: String): List<Entry> {
        val a = JSONArray(json)
        return List(a.length()) { i ->
            val g = a.getJSONArray(i)
            val flags = g.optString(5)
            Entry(g.optString(0), g.optString(1), g.optString(2), g.optString(3), g.optString(4), 'n' in flags, 'p' in flags, g.optString(6), g.optString(7))
        }
    }

    /** Reads a whole catalogue (tests). */
    fun readAll(input: InputStream): Map<String, List<Entry>> {
        val r = BufferedReader(InputStreamReader(GZIPInputStream(input), Charsets.UTF_8))
        val out = LinkedHashMap<String, List<Entry>>()
        r.readLine()
        while (true) {
            val line = r.readLine() ?: break
            val tab = line.indexOf('\t')
            if (tab > 0) out[line.substring(0, tab)] = parseGames(line.substring(tab + 1))
        }
        return out
    }

    /**
     * The catalogue's name for one of your platforms: the same name, or the one your platform
     * matches (by name or alias). Null when there's no list for it.
     */
    fun nameFor(mine: String, available: Collection<String>, matcher: Platforms.Matcher): String? =
        available.firstOrNull { it == mine } ?: available.firstOrNull { matcher.of(it) == mine }

    /**
     * A title as you'd write it, for spotting games you already have: MAME's notes in brackets
     * ("(USA)", "(Rev A)", "(GDS-0014)") and a "The" moved to the end are dropped.
     */
    fun plainTitle(title: String): String {
        var t = title
        while (true) {
            val m = Regex("\\s*[(\\[][^()\\[\\]]*[)\\]]\\s*$").find(t) ?: break
            if (m.range.first == 0) break
            t = t.substring(0, m.range.first)
        }
        t = t.replace(Regex(",\\s*The$", RegexOption.IGNORE_CASE), "")
        return t.trim()
    }

    /** What two lists' titles for the same game have in common. Titles with no English letters are kept as they are. */
    fun key(title: String): String {
        val t = plainTitle(title)
        return normTitle(t).ifEmpty { t.lowercase() }
    }

    /** A page about the game: the one in your list, Arcade Database for arcade sets, else a web search. */
    fun url(platform: String, e: Entry, arcade: Boolean): String =
        if (e.url.isNotEmpty()) e.url
        else if (arcade) "https://adb.arcadeitalia.net/?mame=${e.set}"
        else "https://www.google.com/search?q=" + java.net.URLEncoder.encode("${plainTitle(e.title)} $platform", "UTF-8")

    val ARCADE = setOf("Sega NAOMI", "Sega NAOMI 2", "Atomiswave", "Sega System SP", "Neo Geo", "Arcade (MAME / FinalBurn Neo)")
}
