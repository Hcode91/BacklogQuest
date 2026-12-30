package com.backlogquest.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GameSourcesTest {
    private fun wish(id: String, source: String, imported: Boolean = true) =
        WishItem(id, id, listOf("DOS"), 0.0, 0.0, emptyList(), false, "", imported = imported, source = source)
    private fun game(id: String, source: String, status: String) = Game(id, id, "phone", status, source = source)

    @Test fun groupsWhatYouAdded() {
        val s = gameSources(
            listOf(game("a", "Steam", "backlog"), game("b", "steam", "playing"), game("c", "", "backlog"), game("d", "GOG", "beaten"), game("e", "mobygames", "playing")),
            listOf(wish("1", "MobyGames"), wish("2", "MobyGames"), wish("3", "MobyGames"), wish("4", "", false), wish("5", "MAME")),
            setOf("3", "5"),
        )
        assertEquals(listOf("MobyGames", "Steam"), s.map { it.name })
        assertEquals(listOf("1", "2"), s[0].wishlist.map { it.id })
        assertEquals(listOf("e"), s[0].playing.map { it.id })
        assertEquals(1, s[1].count)
    }

    @Test fun eachDriveIsASource() {
        fun on(id: String, drive: String) = WishItem(id, id, listOf("PlayStation 3", "PC"), 0.0, 0.0, listOf("drive"), true, drive)
        val s = gameSources(
            listOf(game("Playing it", "4TB drive", "playing")),
            listOf(
                on("Both", "PlayStation 3|4TB;Nintendo 64|8TB"), on("Twice", "PlayStation 3|4TB;PlayStation 2|4TB"), on("Beaten", "PC|4TB"),
                on("Hidden", "PC|8TB"), on("Off", ""), on("Odd", "PC"), wish("csv", "MobyGames"),
            ),
            setOf("Hidden"), setOf(normTitle("Beaten")),
        )
        assertEquals(listOf("4TB drive", "8TB drive", "MobyGames"), s.map { it.name })
        assertEquals(listOf("Both", "Twice"), s[0].wishlist.map { it.id })
        assertEquals(listOf(listOf("PlayStation 3"), listOf("PlayStation 3", "PlayStation 2")), s[0].wishlist.map { it.platforms })
        assertEquals(listOf("Nintendo 64"), s[1].wishlist.single().platforms)
        assertEquals("Playing it", s[0].playing.single().title)
    }
}
