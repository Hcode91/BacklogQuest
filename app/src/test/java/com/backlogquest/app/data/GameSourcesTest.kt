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
}
