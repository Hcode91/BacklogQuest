package com.backlogquest.app.data

import com.android.apksig.ApkVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GameTileTest {
    private val assets = File("src/main/assets")

    @Test
    fun makesASignedAppForAGame() {
        val dir = File("build/tile-test").apply { mkdirs() }
        listOf("g1" to "Pokémon Red & Blue: ポケモン", "42" to "A").forEach { (id, title) ->
            val raw = File(dir, "raw.apk")
            val out = File(dir, "tile-$id.apk")
            raw.writeBytes(GameTile.fill(File(assets, "tile_template.apk").inputStream(), id, title, File("../tools/game-tile/res/drawable-nodpi/tile_cover.png").readBytes()))
            GameTile.sign(raw, out, File(assets, "tile_key.der").readBytes(), File(assets, "tile_cert.der").inputStream())
            assertTrue(ApkVerifier.Builder(out).build().verify().isVerified)
        }
    }

    @Test
    fun eachGameKeepsItsOwnPackage() {
        assertEquals(GameTile.packageFor("a"), GameTile.packageFor("a"))
        assertNotEquals(GameTile.packageFor("a"), GameTile.packageFor("b"))
        assertTrue(GameTile.packageFor("x").matches(Regex("com\\.hcode91\\.bqtile\\.g[0-9a-f]{16}")))
    }

    @Test
    fun menuShowsRecentThenPlaying() {
        fun g(id: String, status: String, ready: Boolean = true) =
            Game(id, id, "Phone", status, launch = if (ready) Launch("app", "x") else null)
        val games = listOf(g("a", "backlog"), g("b", "playing"), g("c", "playing", false), g("d", "beaten"))
        assertEquals(listOf("d", "a", "b"), Shortcuts.menuGames(games, listOf("d", "gone", "a")).map { it.id })
    }
}
