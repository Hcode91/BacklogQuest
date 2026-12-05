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

    /**
     * The list, ready for looking many titles up quickly. [extra] is more game titles known to
     * be on GeForce NOW but without an ID (from the gg.deals list): they're found, but can't be
     * started straight from BacklogQuest.
     */
    class Index(list: List<Entry>, extra: Collection<String> = emptyList()) {
        val size = list.size
        private val named = list.map { normalise(it.title) to it }
        val byName: Map<String, Entry> = named.reversed().toMap()
        val byBare: Map<String, Entry> = named.reversed().associate { (n, e) -> withoutEdition(n) to e }
        val names: List<Pair<String, Entry>> = named
        val extra: Set<String> = extra.map { normalise(it) }.flatMap { listOf(it, withoutEdition(it)) }.filter { it.isNotBlank() }.toSet()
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
        starts.singleOrNull()?.second?.let { return hit(it) }
        // On the gg.deals list: playable on GeForce NOW, but no ID to start it with.
        if (want in index.extra || bare in index.extra) return Hit("", "")
        return null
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

    /**
     * The whole list as an [Index] (from the copy on the phone if it's under a day old), plus
     * the saved gg.deals titles. Works offline with just the gg.deals titles if there are some.
     */
    suspend fun index(ctx: Context): Index = withContext(Dispatchers.IO) {
        val extra = loadExtra(ctx)
        val list = try {
            list(ctx)
        } catch (e: Exception) {
            if (extra.titles.isEmpty()) throw e
            emptyList()
        }
        Index(list, extra.titles)
    }

    // ---------------- The gg.deals list ----------------

    /** gg.deals' list of GeForce NOW games, read page by page in the app's browser. */
    const val GGDEALS_LIST = "https://gg.deals/games/geforce-now-game-list/"
    fun ggDealsPage(n: Int) = "$GGDEALS_LIST?page=$n"

    /** The saved gg.deals titles; [resumePage] is where an unfinished update carries on (0 = none). */
    data class Extra(val titles: List<String>, val resumePage: Int = 0, val updated: Long = 0L)

    private const val EXTRA_FILE = "geforcenow-ggdeals.json"

    fun loadExtra(ctx: Context): Extra = try {
        val f = File(ctx.filesDir, EXTRA_FILE)
        if (!f.exists()) Extra(emptyList()) else parseExtra(f.readText())
    } catch (e: Exception) {
        Extra(emptyList())
    }

    fun saveExtra(ctx: Context, extra: Extra) {
        val f = File(ctx.filesDir, EXTRA_FILE)
        val tmp = File(ctx.filesDir, "$EXTRA_FILE.tmp")
        tmp.writeText(extraJson(extra))
        tmp.renameTo(f)
    }

    fun parseExtra(json: String): Extra {
        val o = org.json.JSONObject(json)
        val a = o.optJSONArray("titles") ?: JSONArray()
        return Extra((0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }, o.optInt("resumePage", 0), o.optLong("updated", 0L))
    }

    fun extraJson(extra: Extra): String = org.json.JSONObject()
        .put("titles", JSONArray(extra.titles))
        .put("resumePage", extra.resumePage)
        .put("updated", extra.updated)
        .toString()

    /** Adds [found] to [saved], skipping titles already there (by [normalise]d title). Returns the list and how many were new. */
    fun mergeTitles(saved: List<String>, found: List<String>): Pair<List<String>, Int> {
        val have = saved.map { normalise(it) }.toMutableSet()
        val added = found.map { it.trim() }.filter { it.isNotBlank() && have.add(normalise(it)) }
        return (saved + added) to added.size
    }

    /** What one gg.deals page showed. */
    data class PageResult(val challenge: Boolean, val titles: List<String>, val lastPage: Int)

    /** Reads the result of [PAGE_SCRIPT] (as evaluateJavascript gives it back). */
    fun parsePage(raw: String?): PageResult? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return try {
            val text = org.json.JSONTokener(raw).nextValue().let { if (it is String) it else raw }
            val o = org.json.JSONObject(text)
            val a = o.optJSONArray("titles") ?: JSONArray()
            PageResult(
                o.optBoolean("challenge", false),
                (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotBlank() }.distinct(),
                o.optInt("lastPage", 0),
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Run on a gg.deals list page: the game titles on it (from links to /game/…/), the highest
     * page number in its page links, and whether it's Cloudflare's "are you human" check.
     */
    val PAGE_SCRIPT = """
        (function(){
          var title = document.title || '';
          var head = ((document.body && document.body.innerText) || '').slice(0, 600);
          var challenge = /just a moment|verify you are human|checking your browser|attention required/i.test(title + ' ' + head);
          var scope = document.querySelectorAll('[class*="game-list"], [class*="list-items"], [class*="game-item"]');
          var links = [];
          if (scope.length) { for (var i = 0; i < scope.length; i++) { var l = scope[i].querySelectorAll('a[href*="/game/"]'); for (var j = 0; j < l.length; j++) links.push(l[j]); } }
          if (!links.length) links = Array.prototype.slice.call(document.querySelectorAll('a[href*="/game/"]'));
          var bySlug = {}, order = [];
          links.forEach(function(a){
            var m = (a.getAttribute('href') || '').match(/\/game\/([^\/?#]+)\/?(?:[?#].*)?$/);
            if (!m) return;
            var slug = m[1];
            var name = (a.getAttribute('title') || a.getAttribute('aria-label') || a.textContent || '').replace(/\s+/g, ' ').trim();
            if (!name || name.length > 150 || /^(buy|view|show|more|compare|deal|deals|price|prices)/i.test(name)) name = '';
            var titled = /title/i.test(a.className || '') || /title/i.test((a.parentElement && a.parentElement.className) || '');
            if (!(slug in bySlug)) { bySlug[slug] = { t: name, titled: titled }; order.push(slug); }
            else if (name && (!bySlug[slug].t || (titled && !bySlug[slug].titled))) bySlug[slug] = { t: name, titled: titled };
          });
          var titles = order.map(function(s){ return bySlug[s].t || s.replace(/-/g, ' '); });
          var last = 0;
          document.querySelectorAll('a[href*="page="]').forEach(function(a){
            var m = (a.getAttribute('href') || '').match(/[?&]page=(\d+)/); if (m) last = Math.max(last, parseInt(m[1], 10));
          });
          return JSON.stringify({ challenge: challenge, titles: challenge ? [] : titles, lastPage: last });
        })();
    """.trimIndent()
}
