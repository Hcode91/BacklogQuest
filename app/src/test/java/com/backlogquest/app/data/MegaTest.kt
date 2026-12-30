package com.backlogquest.app.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class MegaTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = ByteArray(16) { (it * 7 + 1).toByte() }
    private fun b64(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)

    /** Locks a name the way MEGA does. */
    private fun node(id: String, parent: String, type: Int, name: String): JSONObject {
        val k = ByteArray(if (type == 0) 32 else 16) { (it * 3 + id.hashCode()).toByte() }
        val use = if (type == 0) ByteArray(16) { (k[it].toInt() xor k[it + 16].toInt()).toByte() } else k
        val plain = ("MEGA" + JSONObject().put("n", name)).toByteArray().let { it.copyOf((it.size + 15) / 16 * 16) }
        val a = Cipher.getInstance("AES/CBC/NoPadding").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(use, "AES"), IvParameterSpec(ByteArray(16))); doFinal(plain) }
        val locked = Cipher.getInstance("AES/ECB/NoPadding").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES")); doFinal(k) }
        return JSONObject().put("h", id).put("p", parent).put("t", type).put("a", b64(a)).put("k", "rootrooT:" + b64(locked))
    }

    @Test fun `reads links`() {
        val k = "A".repeat(22)
        for (t in listOf("https://mega.nz/folder/abcd1234#$k", "look: mega.nz/folder/abcd1234#$k ", "https://mega.nz/#F!abcd1234!$k", "https://mega.co.nz/#F!abcd1234!$k")) {
            assertEquals(t, "https://mega.nz/folder/abcd1234#$k", Mega.link(t)!!.text)
        }
        assertEquals("sub_sub1", Mega.link("https://mega.nz/folder/abcd1234#$k/folder/sub_sub1")!!.sub)
        listOf("https://mega.nz/folder/abcd1234", "https://mega.nz/file/abcd1234#" + "A".repeat(43), "https://example.com", "").forEach { assertNull(it, Mega.link(it)) }
    }

    @Test fun `unlocks names`() {
        val body = JSONArray().put(JSONObject().put("f", JSONArray(listOf(node("root0001", "x", 1, "Stuff"), node("file0001", "root0001", 0, "Pokémon – Émeraude.gba"))))).toString()
        val n = Mega.nodes(body, key)
        assertEquals(listOf("Stuff", "Pokémon – Émeraude.gba"), n.map { it.name }); assertEquals(listOf(true, false), n.map { it.isFolder })
        assertTrue(Mega.nodes(body, ByteArray(16)).isEmpty())
        assertEquals(-9, Mega.errorOf("[-9]")); assertEquals(-2, Mega.errorOf("-2")); assertEquals(0, Mega.errorOf(body))
    }

    private fun wish(t: String, vararg p: String) = WishItem(t, t, p.toList(), 0.0, 0.0, emptyList(), false, "")
    private val sorter = MegaSorter(
        Platforms.Matcher(Platforms.defaultNames),
        listOf(wish("Okami", "PlayStation 2"), wish("Doom", "DOS", "SNES"), wish("Half-Life", "Windows PC"), wish("Music", "Browser"), wish("Portal", "Windows PC"), wish("Final Fantasy VII", "PlayStation")), listOf("Beaten Game"),
    )

    /** Sorts files given as paths. */
    private fun sort(vararg paths: String): Map<String, MegaSorter.Found> {
        val nodes = LinkedHashMap<String, Mega.Node>().apply { put("", Mega.Node("r", "", true, "Root")) }
        for (p in paths) {
            val parts = p.split("/")
            for (i in parts.indices) {
                val at = parts.take(i + 1).joinToString("/")
                nodes.getOrPut(at) { Mega.Node(at, if (i == 0) "r" else parts.take(i).joinToString("/"), i < parts.lastIndex, parts[i]) }
            }
        }
        return sorter.sort(nodes.values.toList(), "r").associateBy { it.title }
    }
    private fun show(f: MegaSorter.Found?) = f?.let { "${it.platform}|${it.sure}" }

    @Test fun `picks games out of a mixed folder`() {
        val r = sort(
            "Holiday/IMG_001.jpg", "CV.docx", "film.mkv", "song.mp3", "notes.txt", "README.md",
            "Metroid Fusion (Europe) (En,Fr).gba", "stuff/Okami (USA).iso", "Astro_Bot_[PS5].zip", "PS2 Games/Ico (Europe).7z", "random/taxes 2024.zip",
            "Zelda, The Legend of (USA).sfc", "Legend of Zelda, The - Majora's Mask (E) (V1.1).z64", "CUSA00207 Bloodborne.pkg", "WhatsApp.apk", "Doom.zip",
        )
        assertEquals("Game Boy Advance|true", show(r["Metroid Fusion"])); assertEquals("PlayStation 2|true", show(r["Okami"]))
        assertEquals("PlayStation 5|true", show(r["Astro Bot"])); assertEquals("PlayStation 2|true", show(r["Ico"]))
        assertEquals("|false", show(r["taxes 2024"])); assertEquals("Nintendo 64|true", show(r["The Legend of Zelda - Majora's Mask"]))
        assertEquals("PlayStation 4|true", show(r["Bloodborne"])); assertEquals("Android|false", show(r["WhatsApp"]))
        // On two systems, so it's for you to say.
        assertEquals("|false", show(r["Doom"]))
        listOf("CV", "film", "song", "notes", "IMG 001").forEach { assertNull(it, r[it]) }
    }

    @Test fun `counts discs, parts, updates and game folders once`() {
        val r = sort(
            "PSX/Final Fantasy VII (Disc 1).bin", "PSX/Final Fantasy VII (Disc 1).cue", "PSX/Final Fantasy VII (Disc 2).cue", "PSX/Final Fantasy VII (Disc 3).chd",
            "Big Game.part01.rar", "Big Game.part02.rar", "Big Game.part03.rar",
            "Celeste [01002B30028F6000][v0].nsp", "Celeste [01002B30028F6800][v65536].nsp", "Celeste [01002B30028F7001] [DLC].nsp",
            "PC/Half-Life/hl.exe", "PC/Half-Life/valve/pak0.zip", "PC/Half-Life/unins000.exe", "PC/Obscure Thing/setup.exe", "Music/a.mp3", "Music/b.mp3",
        )
        assertEquals("PlayStation|true", show(r["Final Fantasy VII"])); assertEquals("|false", show(r["Big Game"]))
        assertEquals("Nintendo Switch|true", show(r["Celeste"])); assertEquals("Windows PC|true", show(r["Half-Life"]))
        assertEquals("Windows PC|false", show(r["Obscure Thing"]))
        assertEquals(setOf("Final Fantasy VII", "Big Game", "Celeste", "Half-Life", "Obscure Thing"), r.keys)
    }

    @Test fun `is a source, without games you have`() {
        val f = MegaFolder("l", "Stuff", "2026-12-30", listOf(MegaGame("1", "Okami", "PlayStation 2"), MegaGame("2", "Ico", "PlayStation 2"), MegaGame("3", "Rez", "Dreamcast")), setOf("9"))
        val s = gameSources(emptyList(), emptyList(), setOf("mega:3"), setOf(normTitle("Ico")), listOf(f))
        assertEquals("MEGA", s.single().name); assertEquals(listOf("Okami"), s.single().wishlist.map { it.title })
        Mega.save(tmp.root, listOf(f)); assertEquals(listOf(f), Mega.load(tmp.root))
        assertTrue(Mega.load(java.io.File(tmp.root, "none")).isEmpty())
    }
}
