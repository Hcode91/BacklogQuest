package com.backlogquest.app.data

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SourceTurnsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = "2026-12-29"
    private fun src(vararg names: String) = names.map { GameSource(it, emptyList(), emptyList(), emptyList()) }.asTurns()
    private val sources = src("Steam", "MobyGames", "GameBrew")
    private val devices = listOf(Device("go", "Legion Go", false), Device("ps5", "PS5", false))
    private val base = AppState(devices = devices, games = listOf(
        Game("1", "Beaten", "go", "beaten", beatenAt = "2026-12-01", source = "steam"),
        Game("2", "First", "ps5", "playing", source = "GameBrew"), Game("3", "Second", "go", "playing", source = "GameBrew"),
    ))
    private val s = base.copy(turns = DeviceTurns(out = emptySet()), sourceTurns = setUpSourceTurns(base).copy(chosen = "gamebrew", games = mapOf("gamebrew" to "3")))

    @Test fun `least recently played goes first`() {
        assertEquals(listOf("mobygames", "gamebrew", "steam"), setUpSourceTurns(base).order(sources).map { it.id })
    }

    @Test fun `a new source or reordering doesn't swap this week's`() {
        val t = setUpSourceTurns(base).pinned(sources)
        assertEquals("mobygames", t.chosen)
        val later = src("Universal-DB", "GameBrew", "MobyGames", "Steam")
        assertEquals("mobygames", t.pinned(later).order(later).first().id)
        // Gone, or resting: the next one takes over.
        assertEquals("gamebrew", t.pinned(src("GameBrew", "Steam")).chosen)
        assertEquals("gamebrew", t.copy(out = setOf("mobygames")).pinned(sources).chosen)
        assertEquals(t, t.pinned(emptyList()))
    }

    @Test fun `every source gets a turn`() {
        var t = setUpSourceTurns(base).pinned(sources)
        val went = ArrayList<String>()
        repeat(6) { i -> val n = t.order(sources).first().id; went += n; t = t.done(n, java.time.LocalDate.parse(now).plusWeeks(i.toLong()).toString()).pinned(sources) }
        assertEquals(listOf("mobygames", "gamebrew", "steam"), went.take(3)); assertEquals(went.take(3), went.drop(3))
    }

    @Test fun `shows the game you picked`() {
        assertEquals("Second", s.sourceTurns.gameFrom(s, "gamebrew")!!.title)
        assertEquals("First", s.sourceTurns.copy(games = emptyMap()).gameFrom(s, "gamebrew")!!.title)
        assertNull(s.sourceTurns.gameFrom(s, "steam"))
    }

    @Test fun `one session ticks off both when it's the same game`() {
        val a = tick(s, Turn.SOURCE, "gamebrew", sources, emptyList(), now)
        assertEquals(1, a.also.size); assertTrue(a.state.turns.isDone(devices, now)); assertTrue(a.state.sourceTurns.isDone(sources, now))
        val b = tick(s, Turn.DEVICE, "go", sources, emptyList(), now)
        assertEquals(1, b.also.size); assertEquals("gamebrew", b.state.sourceTurns.doneDevice)
    }

    @Test fun `only one is ticked off otherwise`() {
        val other = s.copy(turns = s.turns.copy(chosen = "ps5"))
        assertTrue(tick(other, Turn.SOURCE, "gamebrew", sources, emptyList(), now).also.isEmpty())
        assertTrue(tick(other, Turn.DEVICE, "ps5", sources, emptyList(), now).also.isEmpty())
        assertFalse(tick(other, Turn.DEVICE, "ps5", sources, emptyList(), now).state.sourceTurns.isDone(sources, now))
        // Already done this week: left as it was.
        val done = s.copy(turns = s.turns.done("ps5", now))
        assertEquals(done.turns, tick(done, Turn.SOURCE, "gamebrew", sources, emptyList(), now).state.turns)
    }

    @Test fun `is saved`() {
        Store.saveState(tmp.root, s)
        assertEquals(s.sourceTurns, Store.loadState(tmp.root)!!.sourceTurns)
    }
}
