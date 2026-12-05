package com.backlogquest.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeForceNowTest {
    private val genshin = "64cc9e92-6ad6-49b9-a335-8a579ba7b434"

    private val list = GeForceNow.parseList(
        """
        [
          {"id": 100932911, "title": "41 Hours", "store": "Steam"},
          {"id": 100013311, "title": "Fortnite®", "store": "Epic"},
          {"id": 100100001, "title": "Cyberpunk 2077: Ultimate Edition", "store": "Steam"},
          {"id": 100100002, "title": "Assassin's Creed® Origins", "store": "Ubisoft Connect"},
          {"id": 100100003, "title": "Dying Light", "store": "Steam"},
          {"id": 100100004, "title": "Dying Light 2 Stay Human", "store": "Steam"},
          {"id": 100100005, "title": "Hades", "store": "Steam"},
          {"id": 0, "title": "No ID", "store": "Steam"}
        ]
        """.trimIndent(),
    )

    @Test fun readsTheList() {
        assertEquals(7, list.size)
        assertEquals(GeForceNow.Entry("41 Hours", 100932911, "Steam"), list.first())
    }

    @Test fun playLinkUsesGameIdOrCmsId() {
        assertEquals("nvidia://deeplink?action=play-game&game-id=$genshin", GeForceNow.playLink(genshin))
        assertEquals("nvidia://deeplink?action=play-game&cms-id=100013311", GeForceNow.playLink("100013311"))
    }

    @Test fun pastedAddressesAreCutToTheId() {
        assertEquals(genshin, GeForceNow.cleanId("https://play.geforcenow.com/games?game-id=$genshin&lang=en_US"))
        assertEquals(genshin, GeForceNow.cleanId("https://play.geforcenow.com/mall/#/deeplink?game-id=${genshin.uppercase()}"))
        assertEquals("100013311", GeForceNow.cleanId("nvidia://deeplink?action=play-game&cms-id=100013311"))
        assertEquals(genshin, GeForceNow.cleanId("  $genshin "))
    }

    @Test fun validIds() {
        assertTrue(GeForceNow.isValidId(genshin))
        assertTrue(GeForceNow.isValidId("100013311"))
        assertFalse(GeForceNow.isValidId("Genshin"))
        assertFalse(GeForceNow.isValidId(""))
    }

    @Test fun knownGamesOffTheList() {
        assertEquals(genshin, GeForceNow.match("Genshin Impact", list))
        assertEquals(genshin, GeForceNow.match("GENSHIN IMPACT™", list))
    }

    @Test fun matchesTitlesLoosely() {
        assertEquals("100013311", GeForceNow.match("Fortnite", list))
        assertEquals("100100002", GeForceNow.match("Assassins Creed Origins", list))
        assertEquals("100100002", GeForceNow.match("Assassin's Creed Origins - Gold Edition", list))
        assertEquals("100100001", GeForceNow.match("Cyberpunk 2077", list))
        assertEquals("100100005", GeForceNow.match("Hades", list))
    }

    @Test fun exactWinsOverLongerTitles() {
        assertEquals("100100003", GeForceNow.match("Dying Light", list))
    }

    @Test fun noGuessWhenItIsUnclear() {
        assertNull(GeForceNow.match("Some Game Not There", list))
        assertNull(GeForceNow.match("", list))
        // "Hades II" isn't "Hades"
        assertNull(GeForceNow.match("Hades II", list))
    }

    @Test fun editionsAreDropped() {
        assertEquals("cyberpunk 2077", GeForceNow.withoutEdition(GeForceNow.normalise("Cyberpunk 2077: Ultimate Edition")))
        assertEquals("death stranding", GeForceNow.withoutEdition(GeForceNow.normalise("Death Stranding Director's Cut")))
        assertEquals("hades", GeForceNow.withoutEdition("hades"))
    }

    @Test fun findGivesTheStore() {
        val index = GeForceNow.Index(list)
        assertEquals(GeForceNow.Hit("100013311", "Epic"), GeForceNow.find("Fortnite", index))
        assertEquals(GeForceNow.Hit("100100001", "Steam"), GeForceNow.find("Cyberpunk 2077", index))
        assertEquals(GeForceNow.Hit(genshin, ""), GeForceNow.find("Genshin Impact", index))
        assertNull(GeForceNow.find("Not On It", index))
        assertEquals(7, index.size)
    }

    @Test fun ggDealsTitlesAreFoundWithoutAnId() {
        val index = GeForceNow.Index(list, listOf("Honkai: Star Rail", "Zenless Zone Zero"))
        assertEquals(GeForceNow.Hit("", ""), GeForceNow.find("Honkai Star Rail", index))
        assertEquals(GeForceNow.Hit("", ""), GeForceNow.find("Zenless Zone Zero - Deluxe Edition", index))
        // The NVIDIA list (with an ID) still wins.
        assertEquals(GeForceNow.Hit("100013311", "Epic"), GeForceNow.find("Fortnite", GeForceNow.Index(list, listOf("Fortnite"))))
        assertNull(GeForceNow.find("Honkai Impact 3rd", index))
    }

    @Test fun mergingOnlyAddsNewTitles() {
        val (merged, added) = GeForceNow.mergeTitles(listOf("Hades", "Fortnite®"), listOf("hades", "FORTNITE", "Celeste", "Celeste", " "))
        assertEquals(listOf("Hades", "Fortnite®", "Celeste"), merged)
        assertEquals(1, added)
    }

    @Test fun readsAPageResult() {
        // evaluateJavascript hands back the script's string as a JSON string.
        val raw = "\"{\\\"challenge\\\":false,\\\"titles\\\":[\\\"Hades\\\",\\\" Celeste \\\",\\\"Hades\\\"],\\\"lastPage\\\":42}\""
        assertEquals(GeForceNow.PageResult(false, listOf("Hades", "Celeste"), 42), GeForceNow.parsePage(raw))
        assertEquals(GeForceNow.PageResult(true, emptyList(), 0), GeForceNow.parsePage("{\"challenge\":true,\"titles\":[],\"lastPage\":0}"))
        assertNull(GeForceNow.parsePage("null"))
        assertNull(GeForceNow.parsePage(null))
    }

    @Test fun savedListRoundTrips() {
        val e = GeForceNow.Extra(listOf("Hades", "Celeste"), resumePage = 7, updated = 123L)
        assertEquals(e, GeForceNow.parseExtra(GeForceNow.extraJson(e)))
        assertEquals("https://gg.deals/games/geforce-now-game-list/?page=3", GeForceNow.ggDealsPage(3))
    }
}
