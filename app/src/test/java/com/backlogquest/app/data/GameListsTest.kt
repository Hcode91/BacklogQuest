package com.backlogquest.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GameListsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val sample = """[
        {"id": 41732, "url": "https://www.mobygames.com/game/41732/the-100000-pyramid/", "title": "The $100,000 Pyramid",
         "genres": ["1st-person", "Game show / trivia / quiz", "Action"], "release_year": 1988, "moby_score": null},
        {"id": 62200, "url": "javascript:alert(1)", "title": "\u017bmija", "genres": [], "release_year": null},
        {"id": 62200, "title": "\u017bmija"},
        {"id": 7, "title": "  "}, {"id": 8, "title": "Alone"}, {"id": 9, "title": "Alone", "release_year": 1999}]"""

    @Test fun readsMobyGamesLists() {
        val g = GameLists.parse(sample)
        assertEquals(listOf("Alone", "Alone", "The $100,000 Pyramid", "\u017bmija"), g.map { it.title })
        val p = g[2]
        assertEquals("1988", p.year); assertEquals("Action", p.genre); assertTrue(p.url.contains("41732"))
        assertEquals("", g[3].url); assertEquals("", g[3].year)
        assertEquals(4, g.map { it.set }.toSet().size)
    }

    @Test fun readsOtherShapes() {
        assertEquals(listOf("A", "B"), GameLists.parse("""["B","A","B"]""").map { it.title })
        val o = GameLists.parse("\uFEFF" + """{"count":1,"results":[{"name":"Doom","released":"1993-12-10","genres":[{"name":"Shooter"}],"developers":[{"name":"id"}]}]}""")
        assertEquals("1993", o[0].year); assertEquals("id", o[0].maker); assertEquals("Shooter", o[0].genre)
        for (bad in listOf("", "hello", "{}", "[]", """[{"x":1}]""", "[1,2]")) {
            try { GameLists.parse(bad); fail(bad) } catch (e: GameLists.ListError) { }
        }
    }

    @Test fun savesAndReplacesPerPlatform() {
        val root = tmp.root
        GameLists.save(root, "DOS PC", "a.json", GameLists.parse(sample), "2026-12-29")
        GameLists.save(root, "M&D Monon Color", "b.json", GameLists.parse("""["X"]"""), "2026-12-29")
        assertEquals(setOf("DOS PC", "M&D Monon Color"), GameLists.all(root).keys)
        val back = GameLists.read(root, "DOS PC")
        assertEquals("Action", back[2].genre); assertTrue(back[2].url.endsWith("pyramid/")); assertTrue(!back[2].isVersion)
        GameLists.save(root, "DOS PC", "c.json", GameLists.parse("""["Y"]"""), "2026-12-29")
        assertEquals(1, GameLists.all(root)["DOS PC"]!!.count)
        GameLists.remove(root, "DOS PC")
        assertEquals(setOf("M&D Monon Color"), GameLists.all(root).keys)
        assertTrue(GameLists.read(root, "DOS PC").isEmpty())
    }

    @Test fun combinesWithTheBuiltInList() {
        fun e(t: String, s: String) = Catalogue.Entry(t, "", "", s, "", false, false)
        val both = GameLists.combine(listOf(e("Doom", "list:1"), e("東方", "list:2")), listOf(e("DOOM (USA)", "doom"), e("Quake", "q"), e("三国志", "s")))
        assertEquals(setOf("doom", "list:2", "q", "s"), both.map { it.set }.toSet())
    }

    @Test fun addsOnlyNewTitles() {
        val root = tmp.root
        val builtIn = listOf(Catalogue.Entry("Doom (USA)", "1993", "id", "doom", "", false, false))
        fun add(name: String, json: String) = GameLists.add(root, "DOS PC", name, GameLists.parse(json), builtIn, "2026-12-29")
        assertEquals(1, add("a.json", """[{"id":1,"title":"DOOM","release_year":2016},{"id":2,"title":"Quake","release_year":1996}]"""))
        // Quake is left as it was, and an ID used before under another title still gets in.
        assertEquals(1, add("b.json", """[{"id":9,"title":"Quake","release_year":2021},{"id":2,"title":"Hexen"}]"""))
        assertEquals(0, add("b.json", """["Doom","Hexen","QUAKE"]"""))
        val all = GameLists.combine(GameLists.read(root, "DOS PC"), builtIn)
        assertEquals(listOf("Doom (USA) 1993", "Hexen ", "Quake 1996"), all.map { "${it.title} ${it.year}" })
        assertEquals(3, all.map { it.set }.toSet().size)
        assertEquals("a.json, b.json", GameLists.all(root)["DOS PC"]!!.file)
        assertEquals(2, GameLists.all(root)["DOS PC"]!!.count)
    }

    @Test fun addsToTheWishlist() {
        val m = Platforms.Matcher(listOf("DOS PC", "Amiga"))
        fun moby(id: Int, t: String) = """{"id":$id,"title":"$t","genres":["Puzzle"],"url":"https://www.mobygames.com/game/$id/x/"}"""
        val games = GameLists.parse("[" + listOf(moby(1, "Doom"), moby(2, "Quake"), moby(3, "Hexen"), moby(4, "Lemmings"), moby(5, "Zork"), moby(6, "Myst")).joinToString() + "]")
        // Doom: there under the platform's other name. Lemmings: only on Amiga. Quake: beaten. Hexen: taken off before.
        val lists = listOf(
            CsvList("DOS", "old.csv", listOf(CsvGame("csv:1", "Doom", "https://www.mobygames.com/game/1/x/", emptyList())), "MobyGames"),
            CsvList("Amiga", "a.csv", listOf(CsvGame("csv:4", "Lemmings", "https://www.mobygames.com/game/4/x/", emptyList())), "MobyGames"),
        )
        val new = GameLists.forWishlist(games, "DOS PC", WishImport.wishItems(lists), setOf("csv:3"), setOf(normTitle("Quake")), m)
        assertEquals(listOf("Lemmings", "Myst", "Zork"), new.map { it.title })
        assertEquals(listOf("Puzzle"), new[0].genres)
        val after = GameLists.addToWishlist(lists, new, "DOS PC", "dos.json", m)
        assertEquals(2, after.size); assertEquals(4, after[0].games.size)
        val items = WishImport.wishItems(after)
        assertEquals(4, items.size)
        assertEquals(listOf("DOS", "Amiga"), items.first { it.id == "csv:4" }.platforms)
        // The same file again adds nothing.
        assertTrue(GameLists.forWishlist(games, "DOS PC", items, setOf("csv:3"), setOf(normTitle("Quake")), m).isEmpty())
        // Lists without web pages get their own source.
        val plain = GameLists.forWishlist(GameLists.parse("""["A","B"]"""), "Amiga", items, emptySet(), emptySet(), m)
        assertEquals("JSON list", GameLists.addToWishlist(after, plain, "Amiga", "x.json", m).last().source)
    }

    /** A real MobyGames list, when BQ_GAME_LIST names one. */
    @Test fun realFile() {
        val f = File(System.getenv("BQ_GAME_LIST") ?: return)
        val g = GameLists.parse(f.readText())
        val asset = listOf("src/main/assets/catalogue.dat", "app/src/main/assets/catalogue.dat").map(::File).first { it.exists() }
        val dos = Catalogue.readAll(asset.inputStream())["DOS PC"]!!
        println("REAL new " + GameLists.add(tmp.root, "DOS PC", "f", g, dos, ""))
        val w = System.nanoTime(); val wish = GameLists.forWishlist(g, "DOS PC", emptyList(), emptySet(), emptySet(), Platforms.Matcher(Platforms.defaultNames))
        println("REAL wishlist ${wish.size} in ${(System.nanoTime() - w) / 1000000} ms")
        val t = System.nanoTime(); val both = GameLists.combine(g, dos)
        println("REAL ${g.size} games, ${g.count { it.genre.isNotEmpty() }} genres, ${g.count { it.year.isNotEmpty() }} years, both ${both.size}, ${(System.nanoTime() - t) / 1000000} ms")
        println("REAL " + g.filterIndexed { i, _ -> i % 900 == 5 }.map { "${it.title} ${it.year} ${it.genre}" })
        assertEquals(both.size, both.map { it.set + "|" + it.title }.toSet().size)
    }

    @Test fun splitsWindowsByYear() {
        val (old, rest) = GameLists.splitWindows(GameLists.parse("""[{"title":"a","release_year":1994},{"title":"b","release_year":2001},{"title":"c","release_year":2002},{"title":"d","release_year":null}]"""))
        assertEquals(listOf("a", "b"), old.map { it.title }); assertEquals(listOf("c", "d"), rest.map { it.title })
        for (n in listOf(GameLists.WINDOWS, GameLists.WINDOWS_9X)) assertTrue(n in Platforms.defaultNames)
        assertEquals("Windows 3.x PC", Platforms.resolve("Windows 3.x", Platforms.defaultNames).name)
        assertEquals(GameLists.WINDOWS, Platforms.resolve("Windows", Platforms.defaultNames).name)
        val sixteen = Platforms.resolve(WishImport.platformInListName("All_Windows_16-bit_Games_December_2026.json")!!, Platforms.defaultNames)
        assertEquals("Windows 3.x PC", sixteen.name); assertTrue(!sixteen.isNew)
    }

    @Test fun rejectsAFileThatStopsHalfway() {
        try { GameLists.parse("""[{"title":"a"},{"title":"b" """); fail() } catch (e: GameLists.ListError) { }
    }

    @Test fun readsAHugeList() {
        // Set BIG_LIST to a real file to try it; otherwise one is made up.
        val f = System.getenv("BIG_LIST")?.let { File(it) } ?: File(tmp.root, "big.json").apply {
            bufferedWriter().use { w -> w.write("["); repeat(30_000) { i -> if (i > 0) w.write(","); w.write("""{"id":$i,"title":"Game $i","genres":["Action"],"release_year":${1995 + i % 30}}""") }; w.write("]") }
        }
        val all = f.bufferedReader().use { GameLists.parse(it) }
        val (old, rest) = GameLists.splitWindows(all)
        println("BIG ${all.size} ${old.size} ${rest.size}")
        val n = GameLists.add(tmp.root, GameLists.WINDOWS, "w.json", rest, emptyList(), "2026-12-30")
        assertEquals(rest.size, n)
        val back = GameLists.read(tmp.root, GameLists.WINDOWS)
        assertEquals(rest.map { it.title }, back.map { it.title }); assertEquals(rest.map { it.genre }, back.map { it.genre })
        assertEquals(0, GameLists.add(tmp.root, GameLists.WINDOWS, "w.json", rest, emptyList(), "2026-12-30"))
    }
}
