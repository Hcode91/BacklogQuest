package com.backlogquest.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class HltbBrowseTest {
    @Test fun readsAPage() {
        val page = Hltb.parsePage(
            """{"count":2,"pageCurrent":1,"pageTotal":7,"data":[
              {"game_id":10270,"game_name":"The Witcher 3","game_image":"w3.jpg","comp_main":185400,"comp_plus":370800,"comp_100":626400},
              {"game_id":5,"game_name":"No Time Yet","game_image":null,"comp_main":0,"comp_plus":0,"comp_100":7200},
              {"game_id":6,"game_name":" "}]}""",
        )
        assertEquals(7, page.pageTotal)
        assertEquals(2, page.games.size)
        assertEquals(51.5, page.games[0].hours, 0.01)
        assertEquals("https://howlongtobeat.com/games/w3.jpg", page.games[0].cover)
        assertEquals(2.0, page.games[1].hours, 0.01)
        assertEquals("", page.games[1].cover)
    }
}
