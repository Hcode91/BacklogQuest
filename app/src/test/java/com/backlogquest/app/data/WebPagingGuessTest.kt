package com.backlogquest.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPagingGuessTest {
    @Test fun itchBrowsePages() {
        val p = WebImport.guessPaging("https://itch.io/games/nsfw")!!
        assertTrue(p.open)
        assertEquals("https://itch.io/games/nsfw", p.url(1))
        assertEquals("https://itch.io/games/nsfw?page=3", p.url(3))
        val q = WebImport.guessPaging("https://itch.io/games/platform-android/tag-horror?sort=new")!!
        assertEquals("https://itch.io/games/platform-android/tag-horror?sort=new&page=2", q.url(2))
    }

    @Test fun pageNumberInTheAddress() {
        val p = WebImport.guessPaging("https://example.com/list?page=4&sort=a")!!
        assertEquals(4, p.current)
        assertEquals("https://example.com/list?page=5&sort=a", p.url(5))
        val r = WebImport.guessPaging("https://example.com/games/page/2/")!!
        assertEquals("https://example.com/games/page/7/", r.url(7))
    }

    @Test fun nothingToGoOn() {
        assertNull(WebImport.guessPaging("https://example.com/games"))
        assertNull(WebImport.guessPaging("https://itch.io/profile/someone"))
    }
}
