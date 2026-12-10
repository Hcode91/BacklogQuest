package com.backlogquest.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class FreeGamesTest {
    private val gp = """
        [
          {"id":1,"title":"Moonrise Fall (Steam) Giveaway","worth":"${'$'}9.99","thumbnail":"https://x/t.jpg","image":"https://x/i.jpg",
           "description":"Download Moonrise Fall for free on Steam until June 2!","instructions":"1. Click","open_giveaway_url":"https://www.gamerpower.com/open/moonrise",
           "published_date":"2026-05-30 13:57:19","type":"Game","platforms":"PC, Steam","end_date":"2026-06-02 23:59:00","users":1,"status":"Active",
           "gamerpower_url":"https://www.gamerpower.com/moonrise"},
          {"id":2,"title":"Some Game (Prime Gaming) Giveaway","worth":"N/A","thumbnail":"t","image":"i","description":"Claim with Prime Gaming",
           "instructions":"","open_giveaway_url":"u","type":"Game","platforms":"PC","end_date":"N/A","status":"Active"},
          {"id":3,"title":"Loot thing","type":"DLC","platforms":"PC, Steam","status":"Active"},
          {"id":4,"title":"Mobile Fun (Android) Giveaway","worth":"${'$'}1.99","type":"Game","platforms":"Android","end_date":"N/A","status":"Active",
           "description":"","instructions":"","open_giveaway_url":"u"},
          {"id":5,"title":"Epic Thing (Epic Games) Giveaway","worth":"${'$'}20","type":"Game","platforms":"PC, Epic Games Store","end_date":"N/A",
           "status":"Active","description":"","instructions":"","open_giveaway_url":"u"}
        ]
    """.trimIndent()

    private val epic = """
        {"data":{"Catalog":{"searchStore":{"elements":[
          {"title":"Epic Thing","description":"A game","offerType":"BASE_GAME","productSlug":null,"urlSlug":"abc",
           "keyImages":[{"type":"OfferImageWide","url":"wide"},{"type":"OfferImageTall","url":"tall"}],
           "catalogNs":{"mappings":[{"pageSlug":"epic-thing-1a2b","pageType":"productHome"}]},
           "price":{"totalPrice":{"discountPrice":0,"originalPrice":1999,"fmtPrice":{"originalPrice":"${'$'}19.99"}}},
           "promotions":{"promotionalOffers":[{"promotionalOffers":[{"startDate":"2026-12-03T16:00:00.000Z","endDate":"2099-12-10T16:00:00.000Z","discountSetting":{"discountType":"PERCENTAGE","discountPercentage":0}}]}],"upcomingPromotionalOffers":[]}},
          {"title":"Next Week","description":"Next Week","offerType":"BASE_GAME","urlSlug":"nw",
           "keyImages":[{"type":"Thumbnail","url":"thumb"}],"catalogNs":{"mappings":[{"pageSlug":"next-week","pageType":"productHome"}]},
           "price":{"totalPrice":{"discountPrice":2999,"originalPrice":2999,"fmtPrice":{"originalPrice":"${'$'}29.99"}}},
           "promotions":{"promotionalOffers":[],"upcomingPromotionalOffers":[{"promotionalOffers":[{"startDate":"2099-12-10T16:00:00.000Z","endDate":"2099-12-17T16:00:00.000Z","discountSetting":{"discountType":"PERCENTAGE","discountPercentage":0}}]}]}},
          {"title":"Just On Sale","offerType":"BASE_GAME","price":{"totalPrice":{"discountPrice":500}},
           "promotions":{"promotionalOffers":[{"promotionalOffers":[{"startDate":"2026-12-03T16:00:00.000Z","endDate":"2099-12-10T16:00:00.000Z","discountSetting":{"discountPercentage":50}}]}]}},
          {"title":"No Promo","promotions":null}
        ]}}}}
    """.trimIndent()

    @Test fun gamerPowerGames() {
        val list = FreeGames.gamerPower(gp)
        assertEquals(listOf("Moonrise Fall", "Some Game", "Mobile Fun", "Epic Thing"), list.map { it.title })
        assertEquals(listOf("Steam", "Prime Gaming", "Google Play", "Epic Games Store"), list.map { it.store })
        assertEquals("Android", list[2].platform)
        assertEquals("Windows PC", list[0].platform)
        assertEquals("$9.99", list[0].worth)
        assertEquals("", list[1].worth)
        assertTrue(list[0].ends > 0)
        assertEquals(0L, list[1].ends)
    }

    @Test fun epicNowAndNext() {
        val list = FreeGames.epic(epic, now = 1_800_000_000)
        assertEquals(listOf("Epic Thing", "Next Week"), list.map { it.title })
        assertEquals(listOf(false, true), list.map { it.upcoming })
        assertEquals("tall", list[0].cover)
        assertEquals("https://store.epicgames.com/en-US/p/epic-thing-1a2b", list[0].url)
        assertEquals("$19.99", list[0].worth)
        assertEquals("", list[1].description)
    }

    @Test fun epicWinsOverItsCopy() {
        val merged = FreeGames.merge(FreeGames.epic(epic, now = 1_800_000_000), FreeGames.gamerPower(gp))
        assertEquals(1, merged.count { it.title == "Epic Thing" })
        assertEquals("https://store.epicgames.com/en-US/p/epic-thing-1a2b", merged.first { it.title == "Epic Thing" }.url)
        assertTrue(merged.last().upcoming)
    }

    @Test fun titles() {
        assertEquals("Moonrise Fall", FreeGames.cleanTitle("Moonrise Fall (Steam) Giveaway"))
        assertEquals("Game (2004)", FreeGames.cleanTitle("Game (2004)"))
        assertEquals("Thing", FreeGames.cleanTitle("Thing (GOG) (DRM-Free) Giveaway"))
        assertEquals("(Weird)", FreeGames.cleanTitle("(Weird)"))
    }

    @Test fun bookRoundTrip() {
        val dir = Files.createTempDirectory("fg").toFile()
        val b = FreeGames.Book()
        b.claimed += "Steam|moonrisefall"
        b.notify = true
        b.games = FreeGames.gamerPower(gp)
        FreeGames.save(dir, b)
        val back = FreeGames.load(dir)
        assertTrue(back.notify)
        assertEquals(setOf("Steam|moonrisefall"), back.claimed)
        assertEquals(b.games, back.games)
        // Claimed ones aren't announced.
        assertTrue(FreeGames.fresh(back, back.games).none { it.title == "Moonrise Fall" })
    }
}
