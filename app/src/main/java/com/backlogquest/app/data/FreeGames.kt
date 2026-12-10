package com.backlogquest.app.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.backlogquest.app.MainActivity
import com.backlogquest.app.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * A game that's free to keep for a while: from the Epic Games Store's own giveaway list (which
 * also says what's free next), or from GamerPower's giveaway tracker (Steam, GOG, Prime Gaming,
 * itch.io, Ubisoft, EA, Battle.net, IndieGala, Google Play, consoles and more).
 *
 * [starts] and [ends] are epoch seconds, 0 when not known. [upcoming] means not free yet.
 */
data class FreeGame(
    val title: String,
    val store: String,
    val cover: String,
    val url: String,
    val worth: String,
    val description: String,
    val starts: Long,
    val ends: Long,
    val upcoming: Boolean,
    /** The system it's for (e.g. "Windows PC", "Android"), for adding it to your games. */
    val platform: String,
) {
    val key: String get() = "$store|${normTitle(title)}"
}

/**
 * Free games to claim, and what you've done with them. Claiming itself happens on the store's own
 * page (BacklogQuest opens it); nothing here signs in to a store or clicks anything for you.
 *
 * Your marks (claimed, hidden), the notification setting, the games already announced and the last
 * list fetched are kept in their own file, so they don't touch the main save.
 */
object FreeGames {
    private const val FILE = "free-games.json"
    private const val WORK = "free-games"
    private const val CHANNEL = "free-games"

    const val EPIC_API = "https://store-site-backend-static-ipv4.ak.epicgames.com/freeGamesPromotions?locale=en-US"
    const val GAMERPOWER_API = "https://www.gamerpower.com/api/giveaways?type=game&sort-by=date"

    class Book(
        val claimed: MutableSet<String> = HashSet(),
        val hidden: MutableSet<String> = HashSet(),
        val announced: MutableSet<String> = HashSet(),
        var notify: Boolean = false,
        var fetchedAt: Long = 0,
        var games: List<FreeGame> = emptyList(),
    )

    /** What one fetch found, and the sources that didn't answer. */
    class Result(val games: List<FreeGame>, val failed: List<String>)

    // ---- Fetching ----

    /** Fetches both sources; one failing still gives the other's games. */
    fun fetch(): Result {
        val failed = ArrayList<String>()
        val epic = runCatching { epic(Http.call(EPIC_API).also { check(it.code in 200..299) }.body) }
            .getOrElse { failed += "Epic Games Store"; emptyList() }
        val gp = runCatching {
            val r = Http.call(GAMERPOWER_API)
            // 201: no giveaways live at the moment.
            if (r.code == 201) emptyList() else { check(r.code in 200..299); gamerPower(r.body) }
        }.getOrElse { failed += "GamerPower"; emptyList() }
        return Result(merge(epic, gp), failed)
    }

    /** Epic's own list wins over GamerPower's copy of the same Epic game (it has exact times). */
    fun merge(epic: List<FreeGame>, gp: List<FreeGame>): List<FreeGame> {
        val epicKeys = epic.map { it.key }.toSet()
        return (epic + gp.filter { it.key !in epicKeys }).distinctBy { it.key + it.upcoming }
            .sortedWith(compareBy<FreeGame> { it.upcoming }.thenBy { if (it.ends > 0) it.ends else Long.MAX_VALUE }.thenBy { it.title.lowercase() })
    }

    private fun iso(s: String?): Long =
        if (s.isNullOrBlank()) 0 else runCatching { Instant.parse(s).epochSecond }.getOrDefault(0)

    /** Epic's giveaway list: what's free now (100% off) and what's free next. */
    fun epic(body: String, now: Long = System.currentTimeMillis() / 1000): List<FreeGame> {
        val elements = JSONObject(body).optJSONObject("data")?.optJSONObject("Catalog")
            ?.optJSONObject("searchStore")?.optJSONArray("elements") ?: return emptyList()
        val out = ArrayList<FreeGame>()
        for (i in 0 until elements.length()) {
            val e = elements.optJSONObject(i) ?: continue
            val promos = e.optJSONObject("promotions") ?: continue
            fun freeWindow(name: String): Pair<Long, Long>? {
                val groups = promos.optJSONArray(name) ?: return null
                for (g in 0 until groups.length()) {
                    val offers = groups.optJSONObject(g)?.optJSONArray("promotionalOffers") ?: continue
                    for (o in 0 until offers.length()) {
                        val offer = offers.optJSONObject(o) ?: continue
                        val pct = offer.optJSONObject("discountSetting")?.optInt("discountPercentage", -1) ?: -1
                        if (pct == 0) return iso(offer.optString("startDate")) to iso(offer.optString("endDate"))
                    }
                }
                return null
            }
            val nowWin = freeWindow("promotionalOffers")
            val nextWin = freeWindow("upcomingPromotionalOffers")
            val discounted = e.optJSONObject("price")?.optJSONObject("totalPrice")?.optInt("discountPrice", -1)
            val (win, upcoming) = when {
                // A current 100% promotion with the price actually at 0 (Epic sometimes lists ended ones).
                nowWin != null && (discounted == 0 || discounted == null || discounted == -1) &&
                    (nowWin.second == 0L || nowWin.second > now) -> nowWin to false
                nextWin != null -> nextWin to true
                else -> continue
            }
            val title = e.optString("title").trim()
            if (title.isBlank()) continue
            out += FreeGame(
                title = title,
                store = "Epic Games Store",
                cover = epicImage(e),
                url = epicUrl(e),
                worth = e.optJSONObject("price")?.optJSONObject("totalPrice")?.optJSONObject("fmtPrice")
                    ?.optString("originalPrice").orEmpty().takeIf { it != "0" && it != "FREE" }.orEmpty(),
                description = e.optString("description").takeIf { it != title }.orEmpty(),
                starts = win.first, ends = win.second, upcoming = upcoming,
                platform = "Windows PC",
            )
        }
        return out
    }

    private fun epicImage(e: JSONObject): String {
        val imgs = e.optJSONArray("keyImages") ?: return ""
        val byType = HashMap<String, String>()
        for (i in 0 until imgs.length()) {
            val o = imgs.optJSONObject(i) ?: continue
            byType.putIfAbsent(o.optString("type"), o.optString("url"))
        }
        // Portrait art first, since the covers are drawn 3:4.
        return listOf("OfferImageTall", "DieselStoreFrontTall", "Thumbnail", "OfferImageWide", "DieselStoreFrontWide")
            .firstNotNullOfOrNull { byType[it]?.takeIf { u -> u.isNotBlank() } } ?: byType.values.firstOrNull().orEmpty()
    }

    private fun epicUrl(e: JSONObject): String {
        fun slugs(arr: JSONArray?): List<Pair<String, String>> =
            if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { it.optString("pageType") to it.optString("pageSlug") }
            }
        val mappings = slugs(e.optJSONObject("catalogNs")?.optJSONArray("mappings")) + slugs(e.optJSONArray("offerMappings"))
        val slug = mappings.firstOrNull { it.first == "productHome" && it.second.isNotBlank() }?.second
            ?: mappings.firstOrNull { it.second.isNotBlank() }?.second
            ?: e.optString("productSlug").removeSuffix("/home").takeIf { it.isNotBlank() && it != "null" }
            ?: e.optString("urlSlug").takeIf { it.isNotBlank() && it != "null" && !it.matches(Regex("[0-9a-f]{32}")) }
            ?: return "https://store.epicgames.com/en-US/free-games"
        val kind = if (e.optString("offerType") == "BUNDLE") "bundles" else "p"
        return "https://store.epicgames.com/en-US/$kind/$slug"
    }

    private val GP_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /** GamerPower's live game giveaways. */
    fun gamerPower(body: String): List<FreeGame> {
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        val out = ArrayList<FreeGame>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (!o.optString("type").equals("Game", true)) continue
            if (o.optString("status").equals("Expired", true)) continue
            val raw = o.optString("title")
            val platforms = o.optString("platforms")
            val about = o.optString("description") + " " + o.optString("instructions")
            val store = storeOf(raw, platforms, about)
            val end = o.optString("end_date").let { d ->
                if (d.isBlank() || d.equals("N/A", true)) 0
                else runCatching { LocalDateTime.parse(d, GP_TIME).toEpochSecond(ZoneOffset.UTC) }.getOrDefault(0)
            }
            out += FreeGame(
                title = cleanTitle(raw),
                store = store,
                cover = o.optString("thumbnail").ifBlank { o.optString("image") },
                url = o.optString("open_giveaway_url").ifBlank { o.optString("gamerpower_url") },
                worth = o.optString("worth").takeIf { it.isNotBlank() && !it.equals("N/A", true) }.orEmpty(),
                description = o.optString("description"),
                starts = 0, ends = end, upcoming = false,
                platform = platformOf(store, platforms),
            )
        }
        return out
    }

    private val STORE_NOTE = Regex(
        """\b(steam|epic|gog|prime|amazon|luna|itch|ubisoft|origin|ea|battle\.?net|drm|android|ios|ps\d|playstation|xbox|switch|pc|""" +
            """indiegala|fanatical|humble|mobile|vr|key|windows|mac|microsoft|google play|app store|game)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** "Moonrise Fall (Steam) Giveaway" → "Moonrise Fall". */
    fun cleanTitle(t: String): String {
        var s = t.trim()
        s = s.replace(Regex("""\s*(Giveaway|Key Giveaway|Free Game)$""", RegexOption.IGNORE_CASE), "")
        // Trailing store or platform notes in brackets, as many as there are ("(2004)" stays).
        while (true) {
            val m = Regex("""\s*\(([^()]*)\)\s*$""").find(s) ?: break
            if (m.range.first == 0 || !STORE_NOTE.containsMatchIn(m.groupValues[1])) break
            s = s.substring(0, m.range.first)
        }
        s = s.replace(Regex("""\s*[-–:]\s*(Free|Free to keep)$""", RegexOption.IGNORE_CASE), "")
        return s.trim().ifBlank { t.trim() }
    }

    /** Which store a GamerPower giveaway is claimed on. */
    fun storeOf(title: String, platforms: String, about: String): String {
        val all = "$title $about".lowercase()
        val p = platforms.lowercase()
        return when {
            "prime gaming" in all || "amazon games" in all || Regex("""\bluna\b""").containsMatchIn(all) -> "Prime Gaming"
            "indiegala" in all -> "IndieGala"
            "fanatical" in all -> "Fanatical"
            "humble" in all -> "Humble"
            "epic games" in p -> "Epic Games Store"
            "steam" in p -> "Steam"
            "gog" in p -> "GOG"
            "itch.io" in p || "itchio" in p -> "itch.io"
            "ubisoft" in p -> "Ubisoft Connect"
            "battle.net" in p -> "Battle.net"
            "origin" in p || "ea app" in p -> "EA app"
            "android" in p -> "Google Play"
            "ios" in p -> "App Store"
            "playstation" in p || "ps4" in p || "ps5" in p -> "PlayStation"
            "xbox" in p -> "Xbox"
            "switch" in p -> "Nintendo Switch"
            "drm-free" in p -> "DRM-free"
            Regex("""\bvr\b""").containsMatchIn(p) -> "VR"
            "microsoft" in all -> "Microsoft Store"
            else -> platforms.split(",").map { it.trim() }.lastOrNull { it.isNotBlank() && !it.equals("PC", true) } ?: "PC"
        }
    }

    /** The system a giveaway is for, as one of BacklogQuest's platform names. */
    fun platformOf(store: String, platforms: String): String {
        val p = platforms.lowercase()
        return when {
            store == "Google Play" -> "Android"
            store == "App Store" -> "iOS"
            "ps5" in p -> "PlayStation 5"
            "ps4" in p -> "PlayStation 4"
            "xbox series" in p -> "Xbox Series X|S"
            "xbox one" in p -> "Xbox One"
            "xbox 360" in p -> "Xbox 360"
            "switch" in p -> "Nintendo Switch"
            else -> "Windows PC"
        }
    }

    // ---- Your marks and the cached list ----

    fun load(dir: File): Book {
        val o = runCatching { JSONObject(File(dir, FILE).readText()) }.getOrNull() ?: return Book()
        fun set(name: String) = HashSet<String>().apply {
            o.optJSONArray(name)?.let { a -> for (i in 0 until a.length()) add(a.optString(i)) }
        }
        val games = o.optJSONArray("games")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                a.optJSONObject(i)?.let { g ->
                    FreeGame(
                        g.optString("title"), g.optString("store"), g.optString("cover"), g.optString("url"),
                        g.optString("worth"), g.optString("description"), g.optLong("starts"), g.optLong("ends"),
                        g.optBoolean("upcoming"), g.optString("platform"),
                    )
                }
            }
        }.orEmpty()
        return Book(set("claimed"), set("hidden"), set("announced"), o.optBoolean("notify"), o.optLong("fetchedAt"), games)
    }

    @Synchronized
    fun save(dir: File, b: Book) {
        val games = JSONArray().apply {
            b.games.forEach { g ->
                put(
                    JSONObject().put("title", g.title).put("store", g.store).put("cover", g.cover).put("url", g.url)
                        .put("worth", g.worth).put("description", g.description.take(600)).put("starts", g.starts)
                        .put("ends", g.ends).put("upcoming", g.upcoming).put("platform", g.platform),
                )
            }
        }
        val o = JSONObject()
            .put("claimed", JSONArray(b.claimed.toList())).put("hidden", JSONArray(b.hidden.toList()))
            .put("announced", JSONArray(b.announced.toList())).put("notify", b.notify)
            .put("fetchedAt", b.fetchedAt).put("games", games)
        val tmp = File(dir, "$FILE.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(File(dir, FILE))
    }

    /** Games still on offer (or coming), dropping ones whose time has passed. */
    fun live(games: List<FreeGame>, now: Long = System.currentTimeMillis() / 1000): List<FreeGame> =
        games.filter { it.ends == 0L || it.ends > now }

    // ---- New-game notifications ----

    /** Starts the check every 6 hours, or stops it. */
    fun schedule(ctx: Context, on: Boolean) {
        val wm = WorkManager.getInstance(ctx)
        if (!on) {
            wm.cancelUniqueWork(WORK)
            return
        }
        val req = PeriodicWorkRequestBuilder<Worker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** The games free now that you haven't been told about, claimed or hidden. */
    fun fresh(b: Book, games: List<FreeGame>): List<FreeGame> =
        games.filter { !it.upcoming && it.key !in b.announced && it.key !in b.claimed && it.key !in b.hidden }

    class Worker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
        override suspend fun doWork(): androidx.work.ListenableWorker.Result {
            val dir = applicationContext.filesDir
            val b = load(dir)
            if (!b.notify) return androidx.work.ListenableWorker.Result.success()
            val r = fetch()
            if (r.games.isEmpty() && r.failed.isNotEmpty()) return androidx.work.ListenableWorker.Result.retry()
            val fresh = fresh(b, r.games)
            if (fresh.isNotEmpty() && ReleaseReminders.canNotify(applicationContext)) notify(applicationContext, fresh)
            b.announced += fresh.map { it.key }
            b.games = r.games
            b.fetchedAt = System.currentTimeMillis()
            save(dir, b)
            return androidx.work.ListenableWorker.Result.success()
        }
    }

    private fun notify(ctx: Context, games: List<FreeGame>) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Free games", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "When a store starts giving a game away"
                },
            )
        }
        val open = PendingIntent.getActivity(
            ctx, 1,
            Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "FREE")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = if (games.size == 1) "Free now: ${games[0].title}" else "${games.size} new free games"
        val text = if (games.size == 1) "On ${games[0].store}" else games.joinToString(", ") { "${it.title} (${it.store})" }
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(CHANNEL.hashCode(), n)
        } catch (_: SecurityException) {
            // Notifications were turned off for the app in the meantime.
        }
    }
}
