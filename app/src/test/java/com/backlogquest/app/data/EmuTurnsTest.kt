package com.backlogquest.app.data

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EmuTurnsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = "2026-12-29"
    private val dolphin = Launch("emulator", emu = "dolphin")
    private val s = AppState(
        devices = listOf(Device("phone", "Phone", false)), platforms = PLATFORMS_V1,
        emulators = listOf(EmuEntry("1", "Dolphin"), EmuEntry("2", "RPCS3", where = "Shadow PC"), EmuEntry("3", "My Thing", systems = "PS2, gba, nonsense")),
        games = listOf(
            Game("1", "Done", "phone", "beaten", beatenAt = "2026-11-01", launch = dolphin),
            Game("2", "Metroid Prime", "phone", "playing", platform = "GameCube", source = "MobyGames", launch = dolphin),
            Game("3", "Picked", "phone", "playing", platform = "Wii"),
        ),
    )
    private val emus = emulatorsForTurns(s.emulators, listOf("Dolphin Emulator" to "org.dolphinemu.dolphinemu", "PPSSPP" to "org.ppsspp.ppsspp"))
    private val sources = listOf(Device("mobygames", "MobyGames", false))

    @Test fun `an emulator in the tab and on the phone is one`() {
        assertEquals(1, emus.count { it.name.startsWith("Dolphin") })
        assertTrue(emus.any { it.name == "PPSSPP" }); assertEquals(emus.size, emus.map { it.id }.toSet().size)
    }

    @Test fun `every emulator that starts games has one name`() {
        Emulators.all.forEach { assertEquals(it.label, emuKey(it.label), emuKeyOf(Launch("emulator", emu = it.key))) }
        assertNull(emuKeyOf(null)); assertNull(emuKeyOf(Launch("app", pkg = "com.some.game")))
    }

    @Test fun `starts from beaten games, without Shadow`() {
        val t = setUpEmuTurns(s)
        assertEquals("2026-11-01", t.used[emuKey("Dolphin")]); assertEquals(setOf(emuKey("RPCS3")), t.out)
        assertEquals(emuKey("Dolphin"), t.order(emus).last().id)
    }

    @Test fun `knows what emulators play`() {
        val m = Platforms.Matcher(s.platforms)
        assertEquals(setOf("GameCube", "Wii"), platformsOf(s, emuKey("Dolphin"), m).toSet())
        assertEquals(setOf("PlayStation 2", "Game Boy Advance"), platformsOf(s, emuKey("My Thing"), m).toSet())
        assertTrue(platformsOf(s, emuKey("RetroArch"), m).size > 10)
        assertTrue(platformsOf(s, "unknown", m).isEmpty())
    }

    @Test fun `shows the picked game, else one set up for it`() {
        val k = emuKey("Dolphin"); val t = setUpEmuTurns(s)
        assertEquals("Metroid Prime", t.gameIn(s, k)!!.title)
        assertEquals("Picked", t.copy(games = mapOf(k to "3")).gameIn(s, k)!!.title)
        assertEquals("Metroid Prime", t.copy(games = mapOf(k to "1")).gameIn(s, k)!!.title)
    }

    @Test fun `one session can tick off all three`() {
        val k = emuKey("Dolphin")
        val a = s.copy(turns = DeviceTurns(out = emptySet()), sourceTurns = DeviceTurns(out = emptySet()), emuTurns = setUpEmuTurns(s).copy(chosen = k))
        for ((turn, id) in listOf(Turn.DEVICE to "phone", Turn.SOURCE to "mobygames", Turn.EMULATOR to k)) {
            val t = tick(a, turn, id, sources, emus, now)
            assertEquals("$turn", 2, t.also.size); assertFalse(turn in t.also)
            assertTrue(t.state.turns.isDone(s.devices, now) && t.state.sourceTurns.isDone(sources, now) && t.state.emuTurns.isDone(emus, now))
        }
        assertEquals("And this week's device and source too", tick(a, Turn.EMULATOR, k, sources, emus, now).text(Turn.EMULATOR))
        // Another emulator's week: only the other two.
        assertEquals(listOf(Turn.SOURCE), tick(a.copy(emuTurns = a.emuTurns.copy(chosen = emuKey("PPSSPP"))), Turn.DEVICE, "phone", sources, emus, now).also)
    }

    @Test fun `starting a game counts as using its emulator`() {
        val t = setUpEmuTurns(s)
        assertEquals(now, t.usedToday(dolphin, now).used[emuKey("Dolphin")])
        assertEquals(t, t.usedToday(null, now)); assertFalse(t.usedToday(dolphin, now).isDone(emus, now))
    }

    @Test fun `is saved`() {
        val a = s.copy(emuTurns = setUpEmuTurns(s).copy(games = mapOf("dolphin" to "3")))
        Store.saveState(tmp.root, a)
        assertEquals(a.emuTurns, Store.loadState(tmp.root)!!.emuTurns)
    }
}
