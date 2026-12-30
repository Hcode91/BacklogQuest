package com.backlogquest.app.data

import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A game found in one of your MEGA folders. */
data class MegaGame(val id: String, val title: String, val platform: String)

/** A MEGA folder link you added, its games, and the files you said weren't games. */
data class MegaFolder(
    val link: String, val name: String, val at: String, val games: List<MegaGame>, val rejected: Set<String> = emptySet(),
)

/**
 * Lists a MEGA folder from its link. Only names are read, nothing is downloaded, and no account is needed: the
 * key to unlock the names is the part of the link after the #, which never leaves the phone.
 */
object Mega {
    class MegaError(message: String) : Exception(message)
    class Link(val folder: String, val key: String, val sub: String) {
        val text get() = "https://mega.nz/folder/$folder#$key" + if (sub.isEmpty()) "" else "/folder/$sub"
    }
    /** A file or folder; [parent] is another node's id. */
    class Node(val id: String, val parent: String, val isFolder: Boolean, val name: String)

    fun link(text: String): Link? {
        Regex("mega(?:\\.co)?\\.nz/folder/([\\w-]{8})#([\\w-]{22})(?:/folder/([\\w-]{8}))?").find(text)?.let {
            return Link(it.groupValues[1], it.groupValues[2], it.groupValues[3])
        }
        return Regex("mega(?:\\.co)?\\.nz/#F!([\\w-]{8})!([\\w-]{22})(?:[!?]([\\w-]{8}))?").find(text)?.let {
            Link(it.groupValues[1], it.groupValues[2], it.groupValues[3])
        }
    }

    /** Everything in the folder. Call off the main thread. */
    suspend fun list(link: Link): List<Node> {
        val key = bytes(link.key)
        var wait = 1000L
        repeat(5) {
            val r = Http.call(
                "https://g.api.mega.co.nz/cs?id=${(1..999_999_999).random()}&n=${link.folder}", method = "POST",
                headers = mapOf("Content-Type" to "application/json"), body = """[{"a":"f","c":1,"ca":1,"r":1}]""",
            )
            if (r.code !in 200..299) throw MegaError("MEGA answered ${r.code}. Try again in a while.")
            when (val error = errorOf(r.body)) {
                0 -> return nodes(r.body, key).ifEmpty { throw MegaError("That folder is empty, or the end of the link is missing.") }
                -3, -4, -6 -> { delay(wait); wait *= 2 } // Busy: asks to try again.
                -2, -9, -11, -14, -16 -> throw MegaError("MEGA doesn't have a folder at that link. Check it's the whole link, and that it's still shared.")
                else -> throw MegaError("MEGA couldn't list that folder ($error).")
            }
        }
        throw MegaError("MEGA is busy. Try again in a few minutes.")
    }

    /** MEGA answers with a bare number when something's wrong; 0 means it's a listing. */
    fun errorOf(body: String): Int = body.trim().removeSurrounding("[", "]").trim().toIntOrNull() ?: 0

    fun nodes(body: String, folderKey: ByteArray): List<Node> {
        val list = try { JSONArray(body).getJSONObject(0).getJSONArray("f") } catch (e: Exception) { throw MegaError("MEGA's answer couldn't be read.") }
        val ecb = Cipher.getInstance("AES/ECB/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(folderKey, "AES")) }
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }.mapNotNull { o ->
            val type = o.optInt("t", -1)
            if (type != 0 && type != 1) return@mapNotNull null
            val name = o.optString("k").split("/").firstNotNullOfOrNull { k ->
                try { name(bytes(o.optString("a")), ecb.doFinal(bytes(k.substringAfter(':')))) } catch (e: Exception) { null }
            } ?: return@mapNotNull null
            Node(o.optString("h"), o.optString("p"), type == 1, name)
        }
    }

    /** A node's name, unlocked with its key; a file's key is folded in half first. */
    private fun name(attributes: ByteArray, key: ByteArray): String? {
        val k = if (key.size == 32) ByteArray(16) { (key[it].toInt() xor key[it + 16].toInt()).toByte() } else key
        val text = Cipher.getInstance("AES/CBC/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), IvParameterSpec(ByteArray(16)))
            String(doFinal(attributes), Charsets.UTF_8).trimEnd('\u0000')
        }
        return if (text.startsWith("MEGA{")) JSONObject(text.substring(4)).optString("n").takeIf { it.isNotBlank() } else null
    }

    private fun bytes(s: String): ByteArray = Base64.getUrlDecoder().decode(s.trimEnd('=').replace('+', '-').replace('/', '_'))

    // ---------------- Keeping them ----------------

    /** Kept out of backups, as anyone with a folder's link can open it. */
    fun save(dir: File, folders: List<MegaFolder>) {
        val a = JSONArray(folders.map { f ->
            JSONObject().put("link", f.link).put("name", f.name).put("at", f.at).put("rejected", JSONArray(f.rejected.toList()))
                .put("games", JSONArray(f.games.map { JSONArray(listOf(it.id, it.title, it.platform)) }))
        })
        val file = File(dir, "mega.json")
        val tmp = File(dir, "mega.json.tmp")
        tmp.writeText(a.toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    fun load(dir: File): List<MegaFolder> = try {
        val a = JSONArray(File(dir, "mega.json").readText())
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            val g = o.getJSONArray("games")
            val r = o.getJSONArray("rejected")
            MegaFolder(
                o.getString("link"), o.getString("name"), o.getString("at"),
                (0 until g.length()).map { g.getJSONArray(it) }.map { MegaGame(it.getString(0), it.getString(1), it.getString(2)) },
                (0 until r.length()).map { r.getString(it) }.toSet(),
            )
        }
    } catch (e: Exception) {
        emptyList()
    }
}

/** Picks the games out of a folder that has all sorts in it. */
class MegaSorter(private val matcher: Platforms.Matcher, wishlist: List<WishItem>, history: List<String>) {
    /** [sure] when the file is plainly a game for [platform]; otherwise it's for you to say. */
    class Found(val id: String, val title: String, val platform: String, val sure: Boolean, val path: String)

    // Titles you have on your lists, with the platforms they're on.
    private val known = HashMap<String, MutableSet<String>>().apply {
        wishlist.forEach { w -> getOrPut(normTitle(w.title)) { HashSet(2) }.addAll(w.platforms.mapNotNull { matcher.of(it) }) }
        history.forEach { getOrPut(normTitle(it)) { HashSet(1) } }
        remove("")
    }

    fun sort(nodes: List<Mega.Node>, root: String): List<Found> {
        val children = nodes.groupBy { it.parent }
        val out = ArrayList<Found>()
        val seen = HashSet<String>()
        fun hasGameFile(id: String): Boolean = children[id].orEmpty().any { if (it.isFolder) it.id != id && hasGameFile(it.id) else ext(it.name).let { e -> e in GAME_EXT || e in OPEN_EXT } }

        fun walk(id: String, path: List<String>) {
            if (!seen.add(id)) return
            for (n in children[id].orEmpty().sortedBy { it.name.lowercase() }) {
                if (!n.isFolder) { file(n, path)?.let(out::add); continue }
                val title = clean(n.name)
                val inside = children[n.id].orEmpty()
                // A folder named after a game is that game, unless it has others in it.
                val isGame = folderPlatform(n.name) == null && normTitle(title) in known && hasGameFile(n.id) &&
                    inside.none { normTitle(clean(it.name)).let { t -> t in known && t != normTitle(title) } }
                if (isGame) {
                    val p = platformOf(n.name, path, "") ?: inside.firstNotNullOfOrNull { GAME_EXT[ext(it.name)]?.let(::place) } ?: only(title)
                    out += Found(n.id, title, p.orEmpty(), p != null, (path + n.name).joinToString(" / "))
                } else walk(n.id, path + n.name)
            }
        }
        walk(root, emptyList())
        // One entry a game, however many discs, parts or versions there are; the surest one stays.
        val once = out.sortedByDescending { it.sure }.distinctBy { normTitle(it.title).ifEmpty { it.title } to it.platform }
        val placed = once.filter { it.platform.isNotEmpty() }.map { normTitle(it.title) }.toSet()
        return once.filter { it.platform.isNotEmpty() || normTitle(it.title) !in placed }.sortedBy { it.title.lowercase() }
    }

    private fun file(n: Mega.Node, path: List<String>): Found? {
        val ext = ext(n.name)
        val rom = GAME_EXT[ext]
        if (rom == null && ext !in OPEN_EXT) return null
        val base = n.name.dropLast(ext.length + 1)
        // Later parts of a split file, updates and add-ons aren't games of their own.
        if (Regex("\\.part0*(\\d+)$", RegexOption.IGNORE_CASE).find(base)?.let { it.groupValues[1].toInt() > 1 } == true) return null
        val tags = Regex("[\\[(]([^\\])]*)[\\])]").findAll(base).map { it.groupValues[1].trim() }.toList()
        if (tags.any { EXTRA.matches(it) } || tags.any { TITLE_ID.matches(it) && !it.endsWith("000") }) return null

        var title = clean(base)
        if (normTitle(title) in GENERIC || title.length < 2) {
            // "setup.exe" and the like go by their folder.
            val folder = path.lastOrNull()?.takeIf { folderPlatform(it) == null } ?: return null
            title = clean(folder)
            if (title.length < 2) return null
        }
        val isKnown = normTitle(title) in known
        val told = platformOf(base, path, ext)
        val platform = told ?: only(title)
        val sure = platform != null && when {
            ext in MAYBE_EXT -> isKnown
            rom != null -> true
            else -> isKnown || (told != null && ext !in setOf("exe", "msi"))
        }
        return Found(n.id, title, platform.orEmpty(), sure, (path + n.name).joinToString(" / "))
    }

    /** From tags and codes in the name, then the kind of file, then the folders it's in, nearest first. */
    private fun platformOf(name: String, path: List<String>, ext: String): String? {
        Regex("[\\[(]([^\\])]*)[\\])]").findAll(name).forEach { m ->
            if (TITLE_ID.matches(m.groupValues[1].trim())) return place("Nintendo Switch")
            named(m.groupValues[1])?.let { return it }
        }
        SERIAL.find(name.uppercase())?.let { m -> SERIALS.firstOrNull { (codes, _) -> m.groupValues[1].let { c -> codes.any { c.startsWith(it) } } }?.let { return place(it.second) } }
        GAME_EXT[ext]?.takeIf { it.isNotEmpty() }?.let { return place(it) }
        return path.asReversed().firstNotNullOfOrNull { folderPlatform(it) }
    }

    /** Your name for a platform, or its usual one when you don't have it; it's added along with the games. */
    private fun place(name: String): String =
        matcher.of(name) ?: SHORT.entries.firstNotNullOfOrNull { (k, v) -> if (v == name) matcher.of(k) else null } ?: name

    /** The platform [text] names, if it is one. */
    private fun named(text: String): String? = matcher.of(text) ?: SHORT[Platforms.norm(text)]?.let(::place)

    private fun folderPlatform(name: String): String? = named(name)
        ?: name.replace(Regex("[_.-]+"), " ").replace(Regex("\\b(games?|roms?|isos?|my|collection|backups?|full ?set|set)\\b", RegexOption.IGNORE_CASE), " ")
            .trim().takeIf { it.isNotEmpty() }?.let { named(it) }

    /** The platform of a title on your lists, when it's only on one. */
    private fun only(title: String): String? = known[normTitle(title)]?.singleOrNull()

    companion object {
        fun ext(name: String): String = name.substringAfterLast('.', "").lowercase().let { if (it.length in 1..4 && ' ' !in it) it else "" }

        /** Consoles that aren't built in, by the names people give their folders. */
        private val SHORT = mapOf(
            "ps5" to "PlayStation 5", "playstation5" to "PlayStation 5", "xbox" to "Xbox", "ogxbox" to "Xbox", "originalxbox" to "Xbox",
            "xboxone" to "Xbox One", "xbone" to "Xbox One", "xboxseries" to "Xbox Series X|S", "xboxseriesx" to "Xbox Series X|S",
        )

        /** Files that are only ever for one system. */
        private val GAME_EXT = mapOf(
            "nes" to "NES", "fds" to "Famicom Disk System", "sfc" to "SNES", "smc" to "SNES", "n64" to "Nintendo 64", "z64" to "Nintendo 64", "v64" to "Nintendo 64",
            "gb" to "Game Boy", "gbc" to "Game Boy Color", "gba" to "Game Boy Advance", "nds" to "Nintendo DS", "dsi" to "Nintendo DS",
            "3ds" to "Nintendo 3DS", "cia" to "Nintendo 3DS", "cci" to "Nintendo 3DS", "gcm" to "GameCube", "wbfs" to "Wii", "wux" to "Wii U", "wud" to "Wii U", "wua" to "Wii U",
            "nsp" to "Nintendo Switch", "xci" to "Nintendo Switch", "nsz" to "Nintendo Switch", "xcz" to "Nintendo Switch",
            "sms" to "Master System", "gg" to "Game Gear", "gen" to "Mega Drive / Genesis", "smd" to "Mega Drive / Genesis", "32x" to "32X", "gdi" to "Dreamcast",
            "pce" to "PC Engine / TurboGrafx-16", "ngp" to "Neo Geo Pocket", "ngc" to "Neo Geo Pocket", "ws" to "WonderSwan", "wsc" to "WonderSwan",
            "lnx" to "Atari Lynx", "a26" to "Atari 2600", "a78" to "Atari 7800", "cso" to "PSP", "vpk" to "PS Vita", "xex" to "Xbox 360", "xbe" to "Xbox",
            "d64" to "Commodore 64", "t64" to "Commodore 64", "adf" to "Commodore Amiga", "tzx" to "ZX Spectrum", "ipa" to "iOS", "jad" to "Java phone games",
            "apk" to "Android", "xapk" to "Android", "jar" to "Java phone games",
        )
        /** For one system, but as likely to be an app as a game. */
        private val MAYBE_EXT = setOf("apk", "xapk", "jar", "ipa")
        /** Files a game could be in, for any system, or that could be something else altogether. */
        private val OPEN_EXT = setOf("zip", "7z", "rar", "iso", "chd", "cue", "bin", "img", "pbp", "rvz", "gcz", "wad", "pkg", "ccd", "mdf", "cdi", "exe", "msi", "001", "md", "dsk", "hdf", "lha")
        private val GENERIC = setOf("setup", "install", "installer", "game", "launcher", "start", "play", "data", "disc", "disk", "image", "track", "uninstall", "unins000", "readme", "autorun", "update", "patch")
        private val EXTRA = Regex("(?:upd|update|dlc|patch|v[1-9]\\d*)(?: .*)?", RegexOption.IGNORE_CASE)
        private val TITLE_ID = Regex("01[0-9A-Fa-f]{14}")
        private val SERIAL = Regex("(?<![A-Z])([A-Z]{4})[-_ ]?\\d{3}[._]?\\d{2}(?!\\d)")
        private val SERIALS = listOf(
            listOf("CUSA", "PLAS", "PCJS") to "PlayStation 4", listOf("PPSA") to "PlayStation 5",
            listOf("BLES", "BLUS", "BCES", "BCUS", "BLJ", "BCJ", "BLAS", "BCAS", "NPE", "NPU", "NPJ", "NPH", "NPA") to "PlayStation 3",
            listOf("PCSE", "PCSB", "PCSF", "PCSA", "PCSG", "PCSH", "PCSC", "PCSD") to "PS Vita",
            listOf("ULES", "ULUS", "UCES", "UCUS", "ULJ", "UCJ", "ULKS") to "PSP",
        )

        /** A file or folder's name as a title: no tags, codes, versions, disc numbers or underscores. */
        fun clean(name: String): String {
            var t = name.replace(Regex("[\\[(][^\\])]*[\\])]"), " ").replace('_', ' ')
            if (' ' !in t.trim()) t = t.replace('.', ' ')
            t = t.replace(SERIAL, " ").replace(Regex("\\bv\\d+(?:[. ]\\d+)+\\w*", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("\\bpart ?0*\\d+$", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("[ .-]*\\b(?:disc|disk|cd|dvd) ?(?:\\d+|[a-d])\\b(?: of \\d+)?", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("\\s+"), " ").trim(' ', '-', '.', ',')
            // "Legend of Zelda, The - Majora's Mask"
            Regex("^(.+?), (The|A|An)( - .+)?$", RegexOption.IGNORE_CASE).find(t)?.let { t = "${it.groupValues[2]} ${it.groupValues[1]}${it.groupValues[3]}" }
            return t
        }
    }
}
