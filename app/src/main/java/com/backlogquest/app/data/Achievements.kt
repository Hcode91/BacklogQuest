package com.backlogquest.app.data

import android.content.Context
import android.text.Html
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Finds a game's full achievement / trophy list.
 *
 * - Steam: Steam's public store search and community achievement pages.
 * - RetroAchievements: the official RA web API (needs your username + API key).
 * - PlayStation: PSNProfiles; Xbox: TrueAchievements. These two only work in a
 *   real browser, so they're read with an invisible one ([PageReader]).
 */
object Achievements {
    const val STEAM = "Steam"
    const val RA = "RetroAchievements"
    const val PSN = "PSNProfiles"
    const val XBOX = "TrueAchievements"
    /** PocketPlug's own achievements, read from the PocketPlug app on this phone. */
    const val POCKETPLUG = "PocketPlug"
    /** The Xbox 360 achievements you unlock in Bracken360, read from the app on this phone. */
    const val BRACKEN = "Bracken360"
    val SOURCES = listOf(STEAM, RA, PSN, XBOX, POCKETPLUG, BRACKEN)
    private const val BRACKEN_URI = "content://com.hcode91.bracken360.achievements"
    /** What a hidden achievement is called until you unlock it. */
    const val SECRET = "Secret achievement"
    private val PP_URI = android.net.Uri.parse("content://com.hcode91.pocketplug.achievements/achievements")

    /** The PocketPlug machine a game is on (from its platform or device), or null. */
    fun pocketPlugSet(g: Game, deviceName: String): String? =
        // DS and DSi games have RetroAchievements, in PocketPlug too
        (Platforms.pocketPlugSets[g.platform] ?: Platforms.pocketPlugSets[deviceName])?.takeIf { it != "nds" && it != "dsi" }

    /** XP of a PocketPlug achievement (kept in the trophy's kind as "25 XP"). */
    fun ppXp(t: Trophy): Int = t.kind.removeSuffix(" XP").toIntOrNull() ?: 0

    /** The machine's achievements and what you've unlocked, straight from PocketPlug. */
    fun pocketPlug(ctx: Context, set: String): List<Trophy> {
        val out = ArrayList<Trophy>()
        val uri = PP_URI.buildUpon().appendQueryParameter("machine", set).build()
        val cur = runCatching { ctx.contentResolver.query(uri, null, null, null, null) }.getOrNull()
            ?: throw AchError("PocketPlug isn't installed, or is too old to have achievements.")
        cur.use { c ->
            val ti = c.getColumnIndex("title"); val di = c.getColumnIndex("description")
            val xi = c.getColumnIndex("xp"); val ui = c.getColumnIndex("unlocked")
            while (c.moveToNext()) out += Trophy(c.getString(ti), c.getString(di), "${c.getInt(xi)} XP", c.getInt(ui) == 1)
        }
        if (out.isEmpty()) throw AchError("PocketPlug has no achievements for this machine yet.")
        return out
    }

    /** XP your earned achievements in [g] add, for the emulators whose unlocks are read from the phone. */
    fun gameXp(g: Game): Int = when (g.achSource) {
        POCKETPLUG -> g.achievements.filter { it.earned }.sumOf { ppXp(it) }
        // A whole 1000G game is worth 200, as much as the longest game's time to beat.
        BRACKEN -> g.achievements.filter { it.earned }.sumOf { maxOf(1, (it.kind.removeSuffix("G").toIntOrNull() ?: 0) / 5) }
        else -> 0
    }

    /** True when Bracken360 may keep this game's list up to date: never over a list you've ticked yourself. */
    fun brackenKeeps(g: Game): Boolean =
        g.launch?.emu == "bracken360" && (g.achSource == BRACKEN || g.achievements.none { it.earned })

    /** One row of Bracken360's list. */
    fun brackenTrophy(title: String, description: String, gamerscore: Int, unlocked: Boolean, secret: Boolean) =
        if (secret && !unlocked) Trophy(SECRET, "Unlock it to find out what it is.", "${gamerscore}G")
        else Trophy(title, description, "${gamerscore}G", unlocked)

    /** Adds what's newly unlocked; an unlock you already had stays, even if the profile there was cleared. */
    fun mergeBracken(old: List<Trophy>, new: List<Trophy>): List<Trophy> =
        mergeEarned(old.filter { it.name != SECRET }, new)

    /** The title ID of the game called [title] among those played in Bracken360 (ID to name). */
    fun brackenMatch(title: String, played: List<Pair<String, String>>): String? {
        val q = normTitle(title)
        if (q.isEmpty()) return null
        // Only the same name: "Halo 3" must not get the unlocks of "Halo 3: ODST".
        return played.firstOrNull { normTitle(it.second) == q }?.first
    }

    /**
     * The game's achievements and what you've unlocked, straight from Bracken360: found by the file
     * its tile starts, or else by its name. Empty when you haven't played it there (or it has none).
     */
    fun bracken(ctx: Context, title: String, file: String): List<Trophy> {
        fun query(path: String, key: String? = null, value: String = ""): android.database.Cursor {
            val uri = android.net.Uri.parse("$BRACKEN_URI/$path").buildUpon().apply { if (key != null) appendQueryParameter(key, value) }.build()
            return runCatching { ctx.contentResolver.query(uri, null, null, null, null) }.getOrNull()
                ?: throw AchError("Bracken360 isn't installed, or is too old to share its achievements.")
        }
        fun list(key: String, value: String) = query("achievements", key, value).use { c ->
            val ti = c.getColumnIndexOrThrow("title"); val di = c.getColumnIndexOrThrow("description")
            val gi = c.getColumnIndexOrThrow("gamerscore"); val ui = c.getColumnIndexOrThrow("unlocked"); val si = c.getColumnIndexOrThrow("secret")
            buildList { while (c.moveToNext()) add(brackenTrophy(c.getString(ti).orEmpty(), c.getString(di).orEmpty(), c.getInt(gi), c.getInt(ui) == 1, c.getInt(si) == 1)) }
        }
        if (file.isNotBlank()) list("file", file).takeIf { it.isNotEmpty() }?.let { return it }
        val played = query("games").use { c ->
            val ii = c.getColumnIndexOrThrow("title_id"); val ni = c.getColumnIndexOrThrow("name")
            buildList { while (c.moveToNext()) add(c.getString(ii) to c.getString(ni).orEmpty()) }
        }
        return brackenMatch(title, played)?.let { list("title_id", it) }.orEmpty()
    }

    class Found(val title: String, val list: List<Trophy>)
    class AchError(message: String) : Exception(message)

    /** Picks where to look, from the game's platform (or device) and store. */
    fun pickSource(g: Game, deviceName: String): String? {
        val p = g.platform.ifBlank { deviceName }.lowercase()
        if (pocketPlugSet(g, deviceName) != null) return POCKETPLUG
        return when {
            g.source.equals("Steam", true) || p.contains("steam") -> STEAM
            Regex("ps3|ps4|ps5|vita|playstation ?[345]").containsMatchIn(p) -> PSN
            p.contains("xbox") -> XBOX
            raAlias(p) != null -> RA
            p == "pc" || p.contains("windows") || Regex("\\bpc\\b").containsMatchIn(p) -> STEAM
            else -> null
        }
    }

    suspend fun find(ctx: Context, source: String, title: String, platform: String, s: AppState, launch: Launch? = null): Found =
        when (source) {
            STEAM -> steam(ctx, title, s)
            RA -> retro(title, platform, s)
            PSN -> psnProfiles(ctx, title, platform)
            XBOX -> trueAchievements(ctx, title, TA_SITE)
            POCKETPLUG -> Found(title, Platforms.pocketPlugSets[platform]?.let { pocketPlug(ctx, it) }
                ?: throw AchError("Not a PocketPlug machine."))
            BRACKEN -> withContext(Dispatchers.IO) {
                Found(title, bracken(ctx, title, launch?.takeIf { it.emu == "bracken360" }?.uri.orEmpty()).ifEmpty {
                    throw AchError("Bracken360 has no achievements for this game. Play it there once first.")
                })
            }
            else -> throw AchError("Unknown source.")
        }

    /** Keeps your ticks when a list is refreshed. */
    fun mergeEarned(old: List<Trophy>, new: List<Trophy>): List<Trophy> {
        val earned = old.filter { it.earned }.map { it.name.lowercase() }.toSet()
        return new.map { if (it.earned || it.name.lowercase() in earned) it.copy(earned = true) else it }
    }

    private fun clean(html: String): String =
        Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()

    // ---------------- Steam ----------------

    private const val STEAM_API = "https://api.steampowered.com"

    /**
     * Steam's official Web API with your own key: names, descriptions and how
     * many players have each one, plus your own unlocks if you've added your
     * Steam profile. Without a key (or if it fails), TrueSteamAchievements.
     */
    private suspend fun steam(ctx: Context, title: String, s: AppState): Found {
        if (s.steamKey.isBlank()) return trueAchievements(ctx, title, TSA_SITE)
        return try {
            steamApi(title, s)
        } catch (e: AchError) {
            if (e.message?.startsWith("Steam didn't accept") == true) throw e
            try {
                trueAchievements(ctx, title, TSA_SITE)
            } catch (e2: Exception) {
                throw e
            }
        }
    }

    private var steamIdCache: Pair<String, String>? = null

    /** Your SteamID64 from a number, a profile link or a custom URL name. */
    private fun steamId(s: AppState): String? {
        val raw = s.steamProfile.trim().trimEnd('/')
        if (raw.isEmpty()) return null
        steamIdCache?.let { (k, v) -> if (k == raw) return v }
        val last = raw.substringAfterLast("/")
        val id = if (last.matches(Regex("\\d{17}"))) last else {
            val j = Http.json("$STEAM_API/ISteamUser/ResolveVanityURL/v1/?key=${Http.enc(s.steamKey)}&vanityurl=${Http.enc(last)}")
            j.optJSONObject("response")?.optString("steamid")?.takeIf { it.isNotBlank() }
        }
        if (id != null) steamIdCache = raw to id
        return id
    }

    private suspend fun steamApi(title: String, s: AppState): Found = withContext(Dispatchers.IO) {
        val key = Http.enc(s.steamKey.trim())
        val search = Http.json(
            "https://store.steampowered.com/api/storesearch/?term=${Http.enc(title)}&l=english&cc=GB",
        ).optJSONArray("items") ?: JSONArray()
        val items = (0 until search.length()).mapNotNull { search.optJSONObject(it) }
        val q = normTitle(title)
        val app = items.firstOrNull { normTitle(it.optString("name")) == q } ?: items.firstOrNull()
            ?: throw AchError("Couldn't find this game on Steam.")
        val appId = app.optInt("id")
        val name = app.optString("name")

        val schema = Http.call("$STEAM_API/ISteamUserStats/GetSchemaForGame/v2/?key=$key&appid=$appId&l=english")
        if (schema.code == 401 || schema.code == 403) throw AchError("Steam didn't accept your Web API key. Check it in Setup.")
        if (schema.code !in 200..299) throw AchError("Steam couldn't load achievements for $name.")
        val achs = JSONObject(schema.body).optJSONObject("game")?.optJSONObject("availableGameStats")
            ?.optJSONArray("achievements")
        if (achs == null || achs.length() == 0) throw AchError("$name has no Steam achievements.")

        val percents = try {
            val arr = Http.json("$STEAM_API/ISteamUserStats/GetGlobalAchievementPercentagesForApp/v2/?gameid=$appId")
                .optJSONObject("achievementpercentages")?.optJSONArray("achievements") ?: JSONArray()
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .associate { it.optString("name") to it.optDouble("percent", -1.0) }
        } catch (e: Exception) {
            emptyMap()
        }

        val unlocked = try {
            steamId(s)?.let { sid ->
                val arr = Http.json("$STEAM_API/ISteamUserStats/GetPlayerAchievements/v1/?key=$key&steamid=$sid&appid=$appId")
                    .optJSONObject("playerstats")?.optJSONArray("achievements") ?: JSONArray()
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    .filter { it.optInt("achieved") == 1 }.map { it.optString("apiname") }.toSet()
            } ?: emptySet()
        } catch (e: Exception) {
            emptySet() // private profile or game not owned: just no ticks
        }

        val list = (0 until achs.length()).mapNotNull { achs.optJSONObject(it) }.map { a ->
            val api = a.optString("name")
            val pct = percents[api]?.takeIf { it >= 0 }
            Trophy(
                name = a.optString("displayName").ifBlank { api },
                desc = a.optString("description").ifBlank { if (a.optInt("hidden") == 1) "Hidden achievement" else "" },
                kind = pct?.let { String.format(java.util.Locale.UK, "%.1f%% of players", it) } ?: "",
                earned = api in unlocked,
            )
        }
        Found(name, list)
    }

    // ---------------- RetroAchievements ----------------

    private val RA_ALIASES = mapOf(
        "NES/Famicom" to listOf("nes", "famicom", "nintendo entertainment system"),
        "SNES/Super Famicom" to listOf("snes", "super nintendo", "super famicom", "sfc"),
        "Nintendo 64" to listOf("n64", "nintendo 64"),
        "Game Boy" to listOf("gb", "game boy", "gameboy"),
        "Game Boy Color" to listOf("gbc", "game boy color", "gameboy color"),
        "Game Boy Advance" to listOf("gba", "game boy advance", "gameboy advance"),
        "Nintendo DS" to listOf("ds", "nds", "nintendo ds"),
        "Nintendo DSi" to listOf("dsi", "nintendo dsi"),
        "GameCube" to listOf("gc", "gcn", "gamecube", "nintendo gamecube"),
        "Wii" to listOf("wii"),
        "Virtual Boy" to listOf("virtual boy"),
        "PlayStation" to listOf("ps1", "psx", "psone", "playstation", "playstation 1"),
        "PlayStation 2" to listOf("ps2", "playstation 2"),
        "PlayStation Portable" to listOf("psp", "playstation portable"),
        "Genesis/Mega Drive" to listOf("genesis", "mega drive", "megadrive", "sega genesis", "sega mega drive", "md"),
        "Master System" to listOf("sms", "master system", "sega master system"),
        "Game Gear" to listOf("game gear", "gg", "sega game gear"),
        "Sega CD" to listOf("sega cd", "mega cd"),
        "32X" to listOf("32x", "sega 32x"),
        "Saturn" to listOf("saturn", "sega saturn"),
        "Dreamcast" to listOf("dreamcast", "dc", "sega dreamcast"),
        "PC Engine/TurboGrafx-16" to listOf("pc engine", "turbografx", "turbografx-16", "tg16", "pce"),
        "Atari 2600" to listOf("atari 2600", "2600"),
        "Atari 7800" to listOf("atari 7800", "7800"),
        "Atari Jaguar" to listOf("jaguar", "atari jaguar"),
        "Atari Lynx" to listOf("lynx", "atari lynx"),
        "Neo Geo Pocket" to listOf("neo geo pocket", "ngp", "ngpc"),
        "WonderSwan" to listOf("wonderswan", "ws", "wsc"),
        "3DO Interactive Multiplayer" to listOf("3do"),
        "Arcade" to listOf("arcade", "mame"),
        "MSX" to listOf("msx"),
    )

    /** The RetroAchievements console name for a platform like "PS2" or "Game Boy Advance". */
    fun raAlias(platform: String): String? {
        val p = platform.trim().lowercase()
        if (p.isEmpty()) return null
        return RA_ALIASES.entries.firstOrNull { (_, names) -> p in names }?.key
    }

    private var raConsoles: JSONArray? = null
    private val raGameLists = mutableMapOf<Int, JSONArray>()

    private fun raUrl(endpoint: String, s: AppState, params: String) =
        "https://retroachievements.org/API/$endpoint.php?y=${Http.enc(s.raKey)}" +
            (if (s.raUser.isNotBlank()) "&z=${Http.enc(s.raUser)}" else "") + "&$params"

    private fun raTitle(t: String) = normTitle(t.replace(Regex("\\bthe\\b", RegexOption.IGNORE_CASE), ""))

    private suspend fun retro(title: String, platform: String, s: AppState): Found = withContext(Dispatchers.IO) {
        if (s.raKey.isBlank()) throw AchError("Add your RetroAchievements username and API key in Setup first.")
        val consoleName = raAlias(platform) ?: throw AchError("Set the game's platform (e.g. PS2 or SNES) so RetroAchievements knows where to look.")

        val consoles = raConsoles ?: run {
            val r = Http.call(raUrl("API_GetConsoleIDs", s, "a=1&g=1"))
            if (r.code == 401 || r.code == 403) throw AchError("RetroAchievements didn't accept your API key.")
            JSONArray(r.body).also { raConsoles = it }
        }
        val console = (0 until consoles.length()).mapNotNull { consoles.optJSONObject(it) }
            .firstOrNull { it.optString("Name").equals(consoleName, true) }
            ?: (0 until consoles.length()).mapNotNull { consoles.optJSONObject(it) }
                .firstOrNull { normTitle(it.optString("Name")).contains(normTitle(consoleName)) }
            ?: throw AchError("RetroAchievements doesn't support $consoleName.")
        val consoleId = console.optInt("ID")

        val games = raGameLists[consoleId] ?: JSONArray(Http.call(raUrl("API_GetGameList", s, "i=$consoleId&f=1")).body)
            .also { raGameLists[consoleId] = it }
        val q = raTitle(title)
        val candidates = (0 until games.length()).mapNotNull { games.optJSONObject(it) }
            .filter { !it.optString("Title").startsWith("~") } // skip hacks, homebrew and subsets
        val game = candidates.firstOrNull { raTitle(it.optString("Title")) == q }
            ?: candidates.firstOrNull { raTitle(it.optString("Title")).let { t -> t.startsWith(q) || q.startsWith(t) } }
            ?: throw AchError("Couldn't find this game on RetroAchievements for ${console.optString("Name")}.")
        val gameId = game.optInt("ID")

        // With your username we also get which ones you've already earned.
        val info = JSONObject(
            Http.call(
                if (s.raUser.isNotBlank()) raUrl("API_GetGameInfoAndUserProgress", s, "g=$gameId&u=${Http.enc(s.raUser)}")
                else raUrl("API_GetGameExtended", s, "i=$gameId"),
            ).body,
        )
        val achs = info.optJSONObject("Achievements") ?: JSONObject()
        val list = achs.keys().asSequence().mapNotNull { achs.optJSONObject(it) }
            .sortedBy { it.optInt("DisplayOrder", 0) }
            .map { a ->
                val earned = listOf("DateEarned", "DateEarnedHardcore").any { k -> !a.isNull(k) && a.optString(k).isNotBlank() }
                Trophy(a.optString("Title"), a.optString("Description"), "${a.optInt("Points")} pts", earned)
            }.toList()
        if (list.isEmpty()) throw AchError("This game has no RetroAchievements yet.")
        Found(game.optString("Title"), list)
    }

    // ---------------- PSNProfiles / TrueAchievements ----------------

    /** Waits for a real page (not a "checking your browser" one) before reading. */
    internal const val READY =
        "if (document.readyState !== 'complete' || /just a moment|attention required|checking your browser/i.test(document.title)) return '';"

    private suspend fun psnProfiles(ctx: Context, title: String, platform: String): Found {
        val search = PageReader.read(
            ctx, "https://psnprofiles.com/search/games?q=${Http.enc(title)}",
            """
            (function(){ $READY
              var out = [], seen = {};
              document.querySelectorAll('a[href^="/trophies/"]').forEach(function(a){
                var t = (a.innerText || '').trim(), h = a.getAttribute('href');
                if (!t || seen[h]) return; seen[h] = 1;
                var row = a.closest('tr'); out.push({t: t, h: h, r: row ? row.innerText : ''});
              });
              return out.length ? JSON.stringify(out) : '';
            })()
            """.trimIndent(),
        ) ?: throw AchError("Couldn't reach PSNProfiles. Try again in a moment.")
        val results = JSONArray(search).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
        val q = normTitle(title)
        val plat = Regex("ps3|ps4|ps5|vita", RegexOption.IGNORE_CASE).find(platform)?.value?.uppercase()
        val exact = results.filter { normTitle(it.optString("t")) == q }
        val pick = exact.firstOrNull { plat != null && it.optString("r").uppercase().contains(plat) }
            ?: exact.firstOrNull() ?: results.firstOrNull()
            ?: throw AchError("Couldn't find this game on PSNProfiles.")

        val page = PageReader.read(
            ctx, "https://psnprofiles.com" + pick.optString("h"),
            """
            (function(){ $READY
              var out = [], seen = {};
              document.querySelectorAll('a[href*="/trophy/"]').forEach(function(a){
                var n = (a.innerText || '').trim();
                if (!n || seen[n]) return; seen[n] = 1;
                var row = a.closest('tr') || a.parentElement;
                var cell = a.closest('td') || a.parentElement;
                var d = (cell.innerText || '').replace(n, '').trim().split('\n')[0] || '';
                var k = '', html = row.innerHTML.toLowerCase();
                ['Platinum','Gold','Silver','Bronze'].forEach(function(x){
                  if (html.indexOf('title="' + x.toLowerCase() + '"') >= 0 || html.indexOf(x.toLowerCase() + '.png') >= 0) k = x;
                });
                var img = row.querySelector('img[title]');
                if (!k && img && /platinum|gold|silver|bronze/i.test(img.title)) k = img.title;
                out.push({n: n, d: d, k: k});
              });
              return out.length ? JSON.stringify(out) : '';
            })()
            """.trimIndent(),
            timeoutMs = 30_000,
        ) ?: throw AchError("Couldn't load the trophy list from PSNProfiles.")
        val arr = JSONArray(page)
        val list = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .map { Trophy(it.optString("n"), it.optString("d"), it.optString("k")) }
        if (list.isEmpty()) throw AchError("PSNProfiles didn't list any trophies for this game.")
        return Found(pick.optString("t"), list)
    }

    private const val TA_SITE = "https://www.trueachievements.com"
    private const val TSA_SITE = "https://www.truesteamachievements.com"

    /** TrueAchievements (Xbox) and its Steam twin TrueSteamAchievements share one layout. */
    private suspend fun trueAchievements(ctx: Context, title: String, site: String): Found {
        val siteName = if (site == TSA_SITE) "TrueSteamAchievements" else "TrueAchievements"
        val search = PageReader.read(
            ctx, "$site/searchresults.aspx?search=${Http.enc(title)}",
            """
            (function(){ $READY
              if (/^\/game\/[^\/]+\/?$/.test(location.pathname)) {
                var h1 = document.querySelector('h1');
                return JSON.stringify([{t: h1 ? h1.innerText.trim() : '', h: location.pathname.replace(/\/$/, '')}]);
              }
              var out = [], seen = {};
              document.querySelectorAll('a[href*="/game/"]').forEach(function(a){
                var h = (a.pathname || '').replace(/\/$/, '');
                var t = (a.innerText || '').trim();
                if (!/^\/game\/[^\/]+$/.test(h) || !t || seen[h]) return; seen[h] = 1;
                out.push({t: t, h: h});
              });
              return out.length ? JSON.stringify(out) : '';
            })()
            """.trimIndent(),
        ) ?: throw AchError("Couldn't reach $siteName. Try again in a moment.")
        val results = JSONArray(search).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
        val q = normTitle(title)
        val pick = results.firstOrNull { normTitle(it.optString("t")) == q } ?: results.firstOrNull()
            ?: throw AchError("Couldn't find this game on $siteName.")

        val page = PageReader.read(
            ctx, site + pick.optString("h") + "/achievements",
            """
            (function(){ $READY
              var out = [], seen = {};
              document.querySelectorAll('a[href]').forEach(function(a){
                if (!/^\/a\d+\//.test(a.pathname || '')) return;
                var n = (a.innerText || '').trim();
                if (!n || seen[n]) return; seen[n] = 1;
                var box = a.closest('li') || a.closest('div') || a.parentElement;
                var dp = box ? box.querySelector('p') : null;
                var d = dp ? dp.innerText.trim() : '';
                var g = '', m = (box ? box.innerText : '').match(/(\d+)\s*G\b/);
                if (m) g = m[1] + 'G';
                out.push({n: n, d: d, k: g});
              });
              return out.length ? JSON.stringify(out) : '';
            })()
            """.trimIndent(),
            timeoutMs = 30_000,
        ) ?: throw AchError("Couldn't load the achievement list from $siteName.")
        val arr = JSONArray(page)
        val list = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .map { Trophy(it.optString("n"), it.optString("d"), it.optString("k")) }
        if (list.isEmpty()) throw AchError("$siteName didn't list any achievements for this game.")
        return Found(pick.optString("t").ifBlank { title }, list)
    }
}
