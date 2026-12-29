package com.backlogquest.app.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PsnAccountTest {
    @Test fun `adds up every grade`() {
        assertEquals(1210, PsnAccount.totalOf(JSONObject("""{"accountId":"1","trophyLevel":300,"earnedTrophies":{"bronze":900,"silver":200,"gold":90,"platinum":20}}""")))
        assertNull(PsnAccount.totalOf(JSONObject("""{"error":{"code":1}}""")))
    }

    @Test fun `reads tokens and knows a refusal`() {
        val t = PsnAccount.tokens("""{"access_token":"a","refresh_token":"r","expires_in":3599}""")!!
        assertEquals(listOf("a", "r", "3599"), listOf(t.access, t.refresh, t.seconds.toString()))
        assertNull(PsnAccount.tokens("""{"error":"invalid_grant"}""")); assertNull(PsnAccount.tokens("<html>"))
        assertTrue(PsnAccount.refused(400, """{"error":"invalid_grant"}"""))
        assertFalse(PsnAccount.refused(503, "")); assertFalse(PsnAccount.refused(400, "<html>")); assertFalse(PsnAccount.refused(429, ""))
    }

    private val all = PsnAccount.titlesOf(JSONObject("""{"totalItemCount":4,"trophyTitles":[
        {"npCommunicationId":"A","npServiceName":"trophy","trophyTitleName":"Journey™","trophyTitlePlatform":"PS3"},
        {"npCommunicationId":"B","npServiceName":"trophy","trophyTitleName":"Journey","trophyTitlePlatform":"PS4"},
        {"npCommunicationId":"C","npServiceName":"trophy2","trophyTitleName":"Astro Bot Trophies","trophyTitlePlatform":"PS5"},
        {"npCommunicationId":"D","npServiceName":"trophy","trophyTitleName":"Hotline Miami","trophyTitlePlatform":"PS3,PSVITA"}]}"""))

    @Test fun `finds a game on the right platform`() {
        fun id(t: String, p: String) = PsnAccount.match(all, t, p)?.id
        assertEquals("A", id("Journey", "PlayStation 3")); assertEquals("B", id("JOURNEY", "PS4"))
        assertEquals("A", id("Journey", "")); assertEquals("C", id("Astro Bot", "PS5"))
        assertEquals("D", id("Hotline Miami", "PS Vita")); assertEquals("trophy2", PsnAccount.match(all, "Astro Bot", "PS5")!!.service)
        assertNull(id("Journey 2", "PS4")); assertNull(id("", "PS4"))
    }

    @Test fun `ticks the ones you've earned`() {
        val list = PsnAccount.trophiesOf(
            JSONObject("""{"trophies":[{"trophyId":0,"trophyName":"All","trophyDetail":"Get all","trophyType":"platinum"},{"trophyId":1,"trophyName":"One","trophyDetail":"Do it","trophyType":"bronze"}]}"""),
            JSONObject("""{"trophies":[{"trophyId":1,"earned":true},{"trophyId":0,"earned":false}]}"""),
        )
        assertEquals(listOf(Trophy("All", "Get all", "Platinum", false), Trophy("One", "Do it", "Bronze", true)), list)
    }
}
