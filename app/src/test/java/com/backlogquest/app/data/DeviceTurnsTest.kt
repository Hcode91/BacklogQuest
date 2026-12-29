package com.backlogquest.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DeviceTurnsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val devices = listOf(
        Device("pc", "PC (Shadow)", false), Device("sw", "Switch 2", false), Device("ph", "Galaxy S23", true),
        Device("ps5", "PS5", false), Device("go", "Legion Go", false), Device("tab", "Legion Tablet", false), Device("portal", "PS Portal", false),
    )
    private val s = AppState(devices = devices, games = listOf(
        Game("1", "Old", "sw", "beaten", beatenAt = "2026-11-01"), Game("2", "New", "sw", "beaten", beatenAt = "2026-12-01"),
        Game("3", "Astro", "ps5", "playing"), Game("4", "Hades", "pc", "backlog"),
    ))

    @Test fun leavesOutThePhoneAndShadow() {
        val t = DeviceTurns.setUp(s)
        assertEquals(setOf("pc", "ph"), t.out)
        assertEquals(listOf("ps5", "go", "tab", "portal", "sw"), t.order(devices).map { it.id })
        assertEquals("2026-12-01", t.used["sw"])
    }

    @Test fun everyDeviceGetsATurn() {
        var t = DeviceTurns.setUp(s)
        val went = ArrayList<String>()
        var day = java.time.LocalDate.of(2026, 12, 29)
        repeat(10) {
            assertFalse(t.isDone(devices, day.toString()))
            val d = t.order(devices).first().id
            went += d
            t = t.done(d, day.toString())
            assertTrue(t.isDone(devices, day.toString()))
            day = day.plusWeeks(if (it == 3) 4 else 1) // a month off changes nothing
        }
        assertEquals(listOf("ps5", "go", "tab", "portal", "sw"), went.take(5))
        assertEquals(went.take(5), went.drop(5))
    }

    @Test fun weeksStartOnMonday() {
        val t = DeviceTurns.setUp(s).done("ps5", "2026-12-29")
        assertTrue(t.isDone(devices, "2027-01-03"))
        assertFalse(t.isDone(devices, "2027-01-04"))
    }

    @Test fun undoAndChoose() {
        val a = DeviceTurns.setUp(s)
        val t = a.done("sw", "2026-12-29").undo()
        assertEquals("2026-12-01", t.used["sw"]); assertEquals("sw", t.order(devices).first().id)
        assertNull(a.done("go", "2026-12-29").undo().used["go"])
        assertEquals("tab", a.copy(chosen = "tab").order(devices).first().id)
        assertEquals("go", a.done("ps5", "2026-12-29").another().order(devices).first().id)
    }

    @Test fun parksGames() {
        val a = s.copy(turns = DeviceTurns.setUp(s))
        assertEquals("Astro", a.turns.gameOn(a, "ps5")!!.title)
        assertNull(a.turns.gameOn(a, "go"))
        val b = parkGame(a, "go", a.games[3])
        val g = b.turns.gameOn(b, "go")!!
        assertEquals("Hades", g.title); assertEquals("PC (Shadow)", g.platform); assertEquals("playing", g.status)
    }

    @Test fun isSaved() {
        val t = DeviceTurns.setUp(s).copy(games = mapOf("go" to "4")).done("ps5", "2026-12-29")
        Store.saveState(tmp.root, s.copy(turns = t))
        assertEquals(t, Store.loadState(tmp.root)!!.turns)
        Store.saveState(tmp.root, s)
        assertNull(Store.loadState(tmp.root)!!.turns.out)
    }

    @Test fun saysHowLong() {
        assertEquals(listOf("not yet", "today", "yesterday", "13 days ago", "3 weeks ago", "2 months ago"),
            listOf("", "2026-12-29", "2026-12-28", "2026-12-16", "2026-12-06", "2026-10-28").map { sinceText(it, "2026-12-29") })
    }
}
