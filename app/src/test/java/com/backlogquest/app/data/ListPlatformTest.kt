package com.backlogquest.app.data

import org.junit.Assert.*
import org.junit.Test

class ListPlatformTest {
    private val mine = Platforms.defaultNames
    private fun inFile(n: String) = WishImport.platformInListName(n)

    @Test fun `takes the platform out of the file name`() {
        assertEquals("Nuon", inFile("All_Nuon_Games_December_2026.json"))
        assertEquals("DOS", inFile("All_DOS_Games_December_2026.json"))
        assertEquals("Game Boy Color", inFile("All_Game_Boy_Color_Games_May_2027.json"))
        assertEquals("Game.Com", inFile("All_Game.Com_Games_January_2026.json"))
        assertEquals("3DO", inFile("All_3DO_Games_December_2026 (1).json"))
        assertEquals("TV Games Console", inFile("All_TV_Games_Console_Games_December_2026.json"))
        assertNull(inFile("my list.json")); assertNull(inFile("")); assertNull(inFile("All_Games_December_2026.json"))
    }

    @Test fun `finds platforms you have, whatever they're called`() {
        val expected = mapOf(
            "DOS" to "DOS PC", "Windows" to "Windows PC", "Genesis" to "Mega Drive / Genesis", "SEGA 32X" to "32X", "SEGA CD" to "Mega-CD",
            "SEGA Saturn" to "Saturn", "SEGA Master System" to "Master System", "TurboGrafx-16" to "PC Engine / TurboGrafx-16", "TurboGrafx 16" to "PC Engine / TurboGrafx-16",
            "TurboGrafx CD" to "PC Engine CD", "Neo Geo Pocket" to "Neo Geo Pocket", "PC-98" to "NEC PC-9801", "FM Towns" to "Fujitsu FM TOWNS", "Playdia" to "Bandai Playdia",
            "Arcadia 2001" to "Emerson Arcadia 2001", "HyperScan" to "Mattel HyperScan", "Game Wave" to "ZAPiT Game Wave", "Zodiac" to "Tapwave Zodiac", "Loopy" to "Casio Loopy",
            "Casio Loopy" to "Casio Loopy", "N-Gage" to "Nokia N-Gage", "Symbian" to "Symbian phones", "J2ME" to "Java phone games", "BBC Micro" to "BBC Micro (Model A / B / B+)",
            "1292 Advanced Programmable Video System" to "Radofin 1292 / 1392 APVS", "iPhone" to "iOS", "Amiga" to "Commodore Amiga", "VIC-20" to "Commodore VIC-20",
            "Supervision" to "Watara Supervision", "Zeebo" to "Zeebo", "PS Vita" to "PS Vita", "GP2X Wiz" to "GP2X Wiz", "Atari 8-bit" to "Atari 8-bit computers (400 / 800 / XL / XE)",
            "V.Smile" to "VTech V.Smile", "Didj" to "LeapFrog Didj", "Atari 2600" to "Atari 2600", "ZX Spectrum" to "ZX Spectrum",
        )
        val wrong = expected.mapNotNull { (n, e) -> Platforms.resolve(n, mine).let { if (it.name == e && !it.isNew) null else "$n -> ${it.name} new=${it.isNew}" } }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun `anything else is new, and doesn't land on a lookalike`() {
        listOf("Nuon", "BREW", "Atari Jaguar CD", "Super Vision 8000", "Commodore 16", "Windows 3.x", "Playdate", "Browser", "GameStick", "Linux", "MSX 3").forEach { n ->
            val r = Platforms.resolve(n, mine.filter { it != n })
            if (n !in mine) { assertEquals(n, r.name); assertTrue(n, r.isNew) }
        }
    }

    @Test fun `one you removed comes back under its own name, and known lists share theirs`() {
        val r = Platforms.resolve("Genesis", mine - "Mega Drive / Genesis")
        assertEquals("Mega Drive / Genesis", r.name); assertTrue(r.isNew)
        val k = Platforms.resolve("nuon", mine - "Nuon", listOf("NUON"))
        assertTrue(k.isNew); assertTrue(k.name.equals("nuon", true) && k.name != "nuon")
        assertFalse(Platforms.resolve("Nuon", mine + "NUON").isNew)
    }
}
