package com.backlogquest.app.data

import com.backlogquest.app.discover.CatalogueSnapshot
import com.backlogquest.app.discover.wishlistDue
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.backlogquest.app.discover.Game as DiscoverGame

class DiscoverWishesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val matcher = Platforms.Matcher(PLATFORMS_V1)
    private fun g(id: String, title: String, vararg on: String) =
        DiscoverGame(id, id.substringBefore(':'), id.substringAfter(':'), title, "", on.toList(), "https://example.org/$id", artwork = "https://example.org/$id.png")
    private fun pick(
        found: List<Pair<String, List<DiscoverGame>>>, lists: List<CsvList> = emptyList(), hidden: Set<String> = emptySet(),
        library: Set<String> = emptySet(), seen: Set<String> = emptySet(),
    ) = DiscoverWishes.pick(found, WishImport.wishItems(lists), hidden, library, seen, matcher)

    @Test fun `every console goes on one of the built-in platforms`() {
        listOf("SWITCH", "WIIU", "WII", "3DS", "DS", "GB", "GBC", "GBA", "VITA", "PSP", "PC").forEach {
            assertTrue(it, DiscoverWishes.platformOf(it, matcher) in PLATFORMS_V1)
        }
    }

    @Test fun `games go on by source and platform and show up in Now`() {
        val adds = pick(listOf("GameBrew" to listOf(g("gb:1", "Alpha", "GB", "GBC"), g("gb:2", "Beta", "GBC")), "Universal-DB" to listOf(g("udb:1", "Gamma", "3DS"))))
        val lists = DiscoverWishes.join(emptyList(), adds, matcher)
        assertEquals(3, lists.size)
        val wishes = WishImport.wishItems(lists)
        assertEquals(listOf("Game Boy", "Game Boy Color"), wishes.first { it.title == "Alpha" }.platforms)
        assertEquals(listOf("GameBrew" to 2, "Universal-DB" to 1), gameSources(emptyList(), wishes, emptySet()).map { it.name to it.count })
        assertTrue(adds.all { it.image.isNotEmpty() })
    }

    @Test fun `only new games are added`() {
        val found = listOf("GameBrew" to listOf(g("a:1", "Added before", "PSP"), g("a:2", "Hidden", "PSP"), g("a:3", "Beaten", "PSP"), g("a:4", "Listed", "PSP"), g("a:5", "New", "PSP")))
        val lists = listOf(CsvList("PlayStation Portable", "x.csv", listOf(CsvGame("csv:1", "Listed", "", emptyList())), "MobyGames"))
        val adds = pick(found, lists, setOf("discover:a:2"), setOf(normTitle("Beaten")), setOf("discover:a:1"))
        assertEquals(listOf("New"), adds.map { it.game.title })
        val after = DiscoverWishes.join(lists, adds, matcher)
        assertEquals(lists[0], after[0])
        assertTrue(pick(found, after, setOf("discover:a:2"), setOf(normTitle("Beaten")), setOf("discover:a:1")).isEmpty())
    }

    @Test fun `the same game from two sources goes on once`() {
        val adds = pick(listOf("GameBrew" to listOf(g("a:1", "Same", "3DS")), "Universal-DB" to listOf(g("u:1", "Same", "3DS"), g("u:2", "Same", "DS"))))
        assertEquals(listOf("discover:a:1", "discover:u:2"), adds.map { it.game.id })
    }

    @Test fun `joins a list you imported yourself, which then isn't only Discover's`() {
        val lists = listOf(CsvList("psp", "web", listOf(CsvGame("w:1", "Mine", "", emptyList())), "gamebrew"))
        val after = DiscoverWishes.join(lists, pick(listOf("GameBrew" to listOf(g("a:1", "New", "PSP")), "Homebrew Hub" to listOf(g("h:1", "Hub", "GBA"))), lists), matcher)
        assertEquals(listOf("Mine", "New"), after[0].games.map { it.title })
        assertEquals(setOf("homebrew hub"), DiscoverWishes.only(after))
    }

    @Test fun `what was added is remembered`() {
        assertTrue(DiscoverWishes.loadSeen(tmp.root).isEmpty())
        DiscoverWishes.saveSeen(tmp.root, setOf("discover:a:1", "discover:b:2"))
        assertEquals(setOf("discover:a:1", "discover:b:2"), DiscoverWishes.loadSeen(tmp.root))
        DiscoverWishes.saveSeen(tmp.root, emptySet())
        assertTrue(DiscoverWishes.loadSeen(tmp.root).isEmpty())
    }

    @Test fun `sources are fetched once, then weekly unless they come in pages`() {
        val day = 24 * 60 * 60 * 1000L
        assertTrue(wishlistDue(null, true, 0))
        assertFalse(wishlistDue(CatalogueSnapshot("a", 0), false, 6 * day))
        assertTrue(wishlistDue(CatalogueSnapshot("a", 0), false, 8 * day))
        assertFalse(wishlistDue(CatalogueSnapshot("a", 0, 2), true, 8 * day))
    }
}
