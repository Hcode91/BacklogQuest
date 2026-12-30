package com.backlogquest.app.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WebSitesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val paging = Paging("https://x.org/list?page={n}", 1, 1, 1, 3)
    private fun g(i: Int) = WebGame("Game $i", "https://x.org/game/$i", "")

    /** A site with [pages] pages of three games that links two pages ahead. */
    private class Run(val ended: Boolean, val read: List<Int>, val games: List<WebGame>)
    private fun run(pages: Int, from: Int, to: Int? = null, p: Paging = paging, failAt: Int = 0, stop: (List<WebGame>) -> Boolean = { false }): Run = runBlocking {
        val read = ArrayList<Int>(); var games = emptyList<WebGame>()
        val end = WebImport.readPages(p, from, to, stop, { _, _, g -> games = g }, {}) { url ->
            val n = url.substringAfter("page=").toInt()
            if (n == failAt) throw WebImport.WebError("down")
            if (n > pages) throw WebImport.NoPage()
            read += n
            (1..3).map { g(n * 10 + it) } to p.copy(current = n, last = minOf(pages, n + 2))
        }
        Run(end, read, games)
    }

    @Test fun `reads to the end`() { val r = run(12, 1); assertTrue(r.ended); assertEquals((1..12).toList(), r.read); assertEquals(36, r.games.size) }
    @Test fun `goes on from far past the pages linked on page one`() { val r = run(60, 45); assertTrue(r.ended); assertEquals((45..60).toList(), r.read) }
    @Test fun `stopping at a page isn't the end`() { val r = run(12, 1, 5); assertFalse(r.ended); assertEquals(5, r.read.size) }
    @Test fun `a site that's down isn't the end of the list`() {
        try { run(12, 1, failAt = 4); fail() } catch (e: WebImport.WebError) { assertFalse(e is WebImport.NoPage) }
    }
    @Test fun `reads 500 at a time, from wherever it starts`() { val r = run(2000, 450); assertFalse(r.ended); assertEquals(500, r.read.size); assertEquals(949, r.read.last()) }
    @Test fun `looking for new games stops at a page you have`() {
        val r = run(12, 1, stop = { games -> games.all { it.url.substringAfterLast('/').toInt() > 30 } })
        assertFalse(r.ended); assertEquals(listOf(1, 2, 3), r.read)
    }

    @Test fun `keeps your place, and never moves it back`() {
        val a = WebSite("https://X.org/list/", "X", "DOS PC", 12, 40)
        val other = WebSite("https://y.org", "Y", "GBA")
        var all = WebSite.remember(listOf(other), a)
        // Checking for new games only reads the first pages.
        all = WebSite.remember(all, a.copy(address = "https://x.org/list#top", page = 2, pages = 3, skipped = setOf("u")))
        assertEquals(2, all.size); assertEquals(12, all[0].page); assertEquals(40, all[0].pages); assertEquals(setOf("u"), all[0].skipped)
        assertEquals("Read to page 12 of 40", all[0].about()); assertEquals(12, all[0].from)
        all = WebSite.remember(all, a.copy(page = 41, pages = 41, ended = true))
        assertTrue(all[0].ended); assertEquals("Read to the end (page 41)", all[0].about())
        assertTrue(WebSite.remember(all, a.copy(page = 1))[0].ended)
        // More pages since.
        assertFalse(WebSite.remember(all, a.copy(page = 44, pages = 60))[0].ended)
        assertEquals("All on one page", other.about())
    }

    @Test fun `is saved`() {
        val s = AppState(webSites = listOf(WebSite("https://x.org/list", "X", "DOS PC", 12, 40, false, "2026-12-30", setOf("a", "b")), WebSite("https://y.org", "Y", "GBA")))
        Store.saveState(tmp.root, s)
        assertEquals(s.webSites, Store.loadState(tmp.root)!!.webSites)
    }
}
