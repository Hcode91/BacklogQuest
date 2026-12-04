package com.backlogquest.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

/**
 * Starting games in the GeForce NOW app, and finding a game's GeForce NOW ID.
 *
 * The GeForce NOW app opens `nvidia://deeplink?…` links. With `action=play-game` it starts the
 * stream straight away (the same as pressing Play), given either the game's `game-id` (a UUID,
 * as seen in play.geforcenow.com addresses) or its `cms-id` (the number on NVIDIA's public list).
 */
object GeForceNow {
    const val PACKAGE = "com.nvidia.geforcenow"
    const val ACTIVITY = "com.nvidia.geforcenow.MallActivity"

    /** NVIDIA's public list of the games GeForce NOW supports, with each game's cms-id. */
    const val PUBLIC_LIST = "https://static.nvidiagrid.net/supported-public-game-list/locales/gfnpc-en-US.json"

    /** Where you can open a game and copy its ID from the address bar. */
    const val WEBSITE = "https://play.geforcenow.com/mall/"

    /**
     * Games that aren't on NVIDIA's public list (it leaves out some, like HoYoverse's), by
     * [normalise]d title. Their IDs are the ones play.geforcenow.com uses.
     */
    val KNOWN: Map<String, String> = mapOf(
        "genshin impact" to "64cc9e92-6ad6-49b9-a335-8a579ba7b434",
    )

    private val UUID = Regex("""^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$""")

    /**
     * Tidies what was typed or pasted: a game-id, a cms-id, or a whole GeForce NOW address
     * ("…/games?game-id=…" or "…#/deeplink?cms-id=…"), which is cut down to the ID.
     */
    fun cleanId(text: String): String {
        val t = text.trim()
        Regex("""[?&#/]game-id=([0-9a-fA-F-]{36})""").find(t)?.let { return it.groupValues[1].lowercase() }
        Regex("""[?&#/]cms-id=(\d+)""").find(t)?.let { return it.groupValues[1] }
        return if (UUID.matches(t)) t.lowercase() else t
    }

    fun isValidId(id: String): Boolean = UUID.matches(id.trim()) || id.trim().matches(Regex("""\d{4,12}"""))

    /** The link that starts the game: game-id for a UUID, cms-id for a number. */
    fun playLink(id: String): String {
        val clean = cleanId(id)
        val param = if (clean.all { it.isDigit() }) "cms-id" else "game-id"
        return "nvidia://deeplink?action=play-game&$param=$clean"
    }

    /** "Assassin's Creed® Origins – Gold Edition" → "assassins creed origins gold edition" */
    fun normalise(title: String): String {
        val noMarks = title.lowercase()
            .replace(Regex("[™®©]"), "")
            .replace("&", " and ")
            .replace(Regex("['’`]"), "")
        return noMarks.replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    private val EDITION = Regex(
        """\s+(?:(?:game of the year|goty|deluxe|gold|ultimate|complete|definitive|standard|enhanced|special|anniversary|digital deluxe|premium|legendary|remastered|directors)\s+)*(?:edition|cut)$""",
    )

    /** The title without a trailing "… Edition" / "Director's Cut". */
    fun withoutEdition(normalised: String): String = normalised.replace(EDITION, "").trim()

    /** A game on the public list: its title, cms-id and the store you need to own it on. */
    data class Entry(val title: String, val cmsId: Long, val store: String = "")

    /** Reads the public list's JSON (an array of {"id": 100932911, "title": "41 Hours", "store": "Steam", …}). */
    fun parseList(json: String): List<Entry> {
        val a = JSONArray(json)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optLong("id", 0L)
            val title = o.optString("title", "")
            if (id <= 0L || title.isBlank()) null else Entry(title, id, o.optString("store", ""))
        }
    }

    /** A game found on GeForce NOW: the ID to start it with, and its store ("" if unknown). */
    data class Hit(val id: String, val store: String)

    /** The list, ready for looking many titles up quickly. */
    class Index(list: List<Entry>) {
        val size = list.size
        private val named = list.map { normalise(it.title) to it }
        val byName: Map<String, Entry> = named.reversed().toMap()
        val byBare: Map<String, Entry> = named.reversed().associate { (n, e) -> withoutEdition(n) to e }
        val names: List<Pair<String, Entry>> = named
    }

    /**
     * The best GeForce NOW ID for a title: a [KNOWN] game, an exact match on the list, the
     * same title ignoring "… Edition", or else a single list game that starts with the title
     * (e.g. "Cyberpunk 2077" for "Cyberpunk 2077: Ultimate Edition"). Null if nothing fits.
     */
    fun match(title: String, list: List<Entry>): String? = find(title, Index(list))?.id

    /** As [match], with the store too, using a ready-made [Index]. */
    fun find(title: String, index: Index): Hit? {
        val want = normalise(title)
        if (want.isBlank()) return null
        val bare = withoutEdition(want)
        (KNOWN[want] ?: KNOWN[bare])?.let { return Hit(it, "") }
        fun hit(e: Entry) = Hit(e.cmsId.toString(), e.store)
        index.byName[want]?.let { return hit(it) }
        index.byBare[bare]?.let { return hit(it) }
        val starts = index.names.filter { (n, _) -> n.startsWith("$bare ") }.distinctBy { it.second.cmsId }
        return starts.singleOrNull()?.second?.let { hit(it) }
    }

    private const val CACHE_FILE = "geforcenow-games.json"
    private const val CACHE_HOURS = 24L

    /** The public list, read again once a day (and kept on the phone in between). */
    private fun list(ctx: Context): List<Entry> {
        val file = File(ctx.filesDir, CACHE_FILE)
        val fresh = file.exists() && System.currentTimeMillis() - file.lastModified() < CACHE_HOURS * 3_600_000
        if (!fresh) {
            try {
                val text = Net.get(PUBLIC_LIST)
                parseList(text) // only keep it if it reads
                file.writeText(text)
            } catch (e: Exception) {
                if (!file.exists()) throw e // offline with nothing saved yet
            }
        }
        return parseList(file.readText())
    }

    /** Looks a game's GeForce NOW ID up by its title. Null if it isn't found. */
    suspend fun lookup(ctx: Context, title: String): String? = withContext(Dispatchers.IO) {
        KNOWN[normalise(title)] ?: match(title, list(ctx))
    }

    /** The whole list as an [Index] (from the copy on the phone if it's under a day old). */
    suspend fun index(ctx: Context): Index = withContext(Dispatchers.IO) { Index(list(ctx)) }
}
