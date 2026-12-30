package com.backlogquest.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

class CatalogueTest {
    private val asset = listOf("src/main/assets/catalogue.dat", "app/src/main/assets/catalogue.dat").map(::File).first { it.exists() }

    @Test fun indexListsTheObscureOnes() {
        val line = BufferedReader(InputStreamReader(GZIPInputStream(asset.inputStream()))).use { it.readLine() }
        val (_, idx) = Catalogue.parseIndex(line)
        for (p in listOf("Sega NAOMI", "Sega NAOMI 2", "Atomiswave", "Interton VC 4000", "Sega Advanced Pico Beena", "Mattel HyperScan")) {
            assertTrue("$p missing", (idx[p]?.count ?: 0) > 0)
        }
    }

    @Test fun readsOnePlatform() {
        val naomi = BufferedReader(InputStreamReader(GZIPInputStream(asset.inputStream()))).use { Catalogue.read(it, "Sega NAOMI") }
        assertTrue(naomi.size > 100)
        assertTrue(naomi.any { it.title.startsWith("Ikaruga") })
        // every line parses
        val all = Catalogue.readAll(asset.inputStream())
        assertEquals(naomi.size, all["Sega NAOMI"]!!.size)
    }

    @Test fun gamesBuiltIntoMachines() {
        val all = Catalogue.readAll(asset.inputStream())
        val line = BufferedReader(InputStreamReader(GZIPInputStream(asset.inputStream()))).use { it.readLine() }
        val built = Catalogue.parseIndex(line).second.values.filter { it.from == "the machine's own menu" }
        assertTrue(built.size > 30)
        for (i in built) {
            assertTrue(i.platform, i.platform in Platforms.defaultNames)
            val games = all[i.platform]!!
            assertTrue(i.platform, games.isNotEmpty() && games.all { it.set.isNotBlank() && it.title.isNotBlank() })
            assertEquals(i.platform, games.size, games.map { it.set }.toSet().size)
        }
        assertTrue(all["BaoBaoLong 339 in 1"]!!.any { it.title == "Devil World" })
    }

    /** Random picks in Now need a list for every obscure platform. */
    @Test fun obscurePlatformsHaveGames() {
        val all = Catalogue.readAll(asset.inputStream())
        val m = Platforms.Matcher(Platforms.defaultNames)
        val none = Platforms.defaultNames.filter { it !in Platforms.withoutGames && Catalogue.nameFor(it, all.keys, m) == null }
        // Mostly mainstream systems (add a JSON list for those) and machines whose one game is the machine itself.
        assertTrue("no list: $none", none.size < 50)
        for (p in listOf("Zeebo", "Ouya", "Nokia N-Gage", "Gizmondo", "GP2X Wiz", "LeapFrog Didj", "M&D Monon Color", "Casio Loopy",
            "VTech V.Smile", "Fujitsu FM TOWNS", "NEC PC-9801", "Bandai Playdia", "ScummVM", "Java phone games", "Coleco Pac-Man",
            "Windows Phone", "Xbox Live Indie Games", "VideoNow discs", "Flash games", "Doom engine", "Quake", "RPG Maker", "DOS PC", "Nintendo DSi")) {
            val games = all[Catalogue.nameFor(p, all.keys, m)].orEmpty()
            assertTrue(p, games.any { !it.isVersion })
            assertEquals(p, games.size, games.map { it.set + "|" + it.title }.toSet().size)
        }
        val pc98 = all["NEC PC-9801"]!!.map { it.title }
        assertTrue(pc98.none { it.startsWith("MS-DOS") || it.startsWith("Windows") || it.startsWith("Ichitaro") })
    }

    @Test fun plainTitles() {
        assertEquals("Spider-Man", Catalogue.plainTitle("Spider-Man (USA)"))
        assertEquals("Beach Spikers", Catalogue.plainTitle("Beach Spikers (GDS-0014)"))
        assertEquals("Club Kart for Cycraft", Catalogue.plainTitle("Club Kart for Cycraft (Rev A) (GDS-0029A)"))
        assertEquals("(Untitled)", Catalogue.plainTitle("(Untitled)"))
    }

    @Test fun yourPlatformNames() {
        val m = Platforms.Matcher(listOf("Sega NAOMI", "Mega Drive / Genesis"))
        assertEquals("Sega NAOMI", Catalogue.nameFor("Sega NAOMI", listOf("Sega NAOMI", "NES"), m))
        assertEquals(null, Catalogue.nameFor("Mega Drive / Genesis", listOf("NES"), m))
    }
}
