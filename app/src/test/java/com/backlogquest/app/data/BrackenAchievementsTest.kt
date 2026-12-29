package com.backlogquest.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrackenAchievementsTest {
    private val first = Achievements.brackenTrophy("First Steps", "Done.", 20, unlocked = true, secret = false)
    private val secret = Achievements.brackenTrophy("", "", 50, unlocked = false, secret = true)
    private fun game(emu: String, source: String = "", list: List<Trophy> = emptyList()) =
        Game("1", "Test", "S26", "playing", achievements = list, achSource = source, launch = Launch("emu", emu = emu))

    @Test fun `unlocks give XP by Gamerscore`() {
        assertEquals(4, Achievements.gameXp(game("bracken360", Achievements.BRACKEN, listOf(first, secret))))
        assertEquals("a zero-point one still counts", 1, Achievements.gameXp(game("bracken360", Achievements.BRACKEN,
            listOf(Achievements.brackenTrophy("A", "", 0, unlocked = true, secret = false)))))
        assertEquals("PocketPlug's as before", 25, Achievements.gameXp(game("pocketplug", Achievements.POCKETPLUG, listOf(Trophy("A", "", "25 XP", true), Trophy("B", "", "10 XP")))))
        assertEquals("others give none", 0, Achievements.gameXp(game("", Achievements.XBOX, listOf(Trophy("A", "", "20G", true)))))
    }

    @Test fun `never takes over a list you ticked yourself`() {
        val ticked = listOf(Trophy("A", "", "20G", true))
        assertFalse(Achievements.brackenKeeps(game("bracken360", Achievements.XBOX, ticked)))
        assertTrue(Achievements.brackenKeeps(game("bracken360", Achievements.XBOX, listOf(Trophy("A", "", "20G")))))
        assertTrue(Achievements.brackenKeeps(game("bracken360", Achievements.BRACKEN, ticked)))
        assertFalse(Achievements.brackenKeeps(game("xendroid")))
    }

    @Test fun `keeps earlier unlocks and doesn't tick secrets by name`() {
        val old = listOf(first, secret.copy(earned = true))
        val now = listOf(first.copy(earned = false), secret)
        assertEquals(listOf(true, false), Achievements.mergeBracken(old, now).map { it.earned })
    }

    @Test fun `finds the game by name`() {
        val played = listOf("415607E6" to "Call of Duty 4", "4D5307E6" to "Halo 3", "4D530877" to "Halo 3: ODST", "4D53085B" to "Halo: Reach")
        assertEquals("4D5307E6", Achievements.brackenMatch("HALO 3", played))
        assertNull("not a sequel or a longer name", Achievements.brackenMatch("Halo 3", listOf("4D530877" to "Halo 3: ODST")))
        assertNull(Achievements.brackenMatch("Braid", played))
        assertNull(Achievements.brackenMatch("", played))
    }
}
