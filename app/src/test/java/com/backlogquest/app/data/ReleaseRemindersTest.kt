package com.backlogquest.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

class ReleaseRemindersTest {
    // 2026-11-28 00:00 UTC, as IGDB gives dates.
    private val nov28 = LocalDate.of(2026, 11, 28).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()

    @Test fun remindsTheDayBeforeAndOnTheDay() {
        assertEquals("TOMORROW", ReleaseReminders.due(nov28, LocalDate.of(2026, 11, 27)))
        assertEquals("TODAY", ReleaseReminders.due(nov28, LocalDate.of(2026, 11, 28)))
        assertNull(ReleaseReminders.due(nov28, LocalDate.of(2026, 11, 25)))
        assertNull(ReleaseReminders.due(nov28, LocalDate.of(2026, 11, 29)))
    }

    @Test fun hiddenGamesAndRepeatsLeftOut() {
        val a = ReleaseWatch(1, "Star Game", "Windows PC", nov28)
        val s = AppState(
            releaseWatch = listOf(a, a, ReleaseWatch(2, "Gone", "Android", nov28)),
            hiddenWish = setOf("igdb:2"),
        )
        assertEquals(listOf(a), ReleaseReminders.watched(s))
    }

    @Test fun savedAndLoaded() {
        val dir = Files.createTempDirectory("bq").toFile()
        val w = listOf(ReleaseWatch(7, "Pocket Hero", "iOS", nov28))
        Store.saveState(dir, AppState(releaseReminders = false, releaseWatch = w))
        val back = Store.loadState(dir)!!
        assertEquals(w, back.releaseWatch)
        assertEquals(false, back.releaseReminders)
        // Older saves: reminders on, nothing watched.
        File(dir, "state.json").writeText("""{"games":[]}""")
        assertEquals(true, Store.loadState(dir)!!.releaseReminders)
    }

    @Test fun bookStartsEmptyAndReadsBack() {
        val dir = Files.createTempDirectory("bq").toFile()
        assertEquals(0, ReleaseReminders.loadBook(dir).announced.size)
        File(dir, "release-reminders.json").writeText("""{"announced":{"1|iOS":$nov28},"dates":{"1|iOS":${nov28 + 86400}}}""")
        val b = ReleaseReminders.loadBook(dir)
        assertEquals(nov28, b.announced["1|iOS"])
        assertEquals(nov28 + 86400, b.dates["1|iOS"])
    }

    private fun day(d: String) = LocalDate.parse(d).atStartOfDay(java.time.ZoneOffset.UTC).toEpochSecond()

    @Test fun onlyGamesThatAreOutCanBePicked() {
        fun wish(id: String, vararg on: String) = WishItem(id, id, on.toList(), 0.0, 0.0, emptyList(), false, "", imported = true, source = "IGDB")
        val list = listOf(wish("igdb:1", "PC"), wish("igdb:2", "PC", "Nintendo Switch 2"), wish("igdb:3", "PC"), wish("moby:1", "PC"), wish("igdb:4", "PC"))
        val watch = listOf(
            ReleaseWatch(1, "a", "PC", day("2027-01-10")), ReleaseWatch(2, "b", "Nintendo Switch 2", day("2027-03-01")),
            ReleaseWatch(3, "c", "PC", day("2027-01-05")), ReleaseWatch(4, "d", "PC", day("2027-01-05")),
        )
        // 4 was put back to June.
        fun at(d: String) = ReleaseReminders.outNow(list, watch, mapOf("4|PC" to day("2027-06-01")), LocalDate.parse(d)).associate { it.id to it.platforms }
        assertEquals(mapOf("igdb:2" to listOf("PC"), "igdb:3" to listOf("PC"), "moby:1" to listOf("PC")), at("2027-01-05"))
        assertEquals(setOf("igdb:1", "igdb:2", "igdb:3", "moby:1"), at("2027-01-10").keys)
        assertEquals(list, at("2027-06-01").let { ReleaseReminders.outNow(list, watch, emptyMap(), LocalDate.parse("2027-06-01")) })
        val s = gameSources(emptyList(), ReleaseReminders.outNow(list, watch, emptyMap(), LocalDate.parse("2027-01-04")), emptySet())
        assertEquals(listOf("igdb:2", "moby:1"), s.single().wishlist.map { it.id })
    }

    @Test fun busyDaysGetOneNotice() {
        fun w(id: Long, on: String = "PC") = ReleaseWatch(id, "Game $id", on, 0)
        val few = ReleaseReminders.notices(listOf(w(1) to "TODAY", w(1, "PS Vita") to "TODAY", w(2) to "TOMORROW"))
        assertEquals(listOf("Out today: Game 1", "Out tomorrow: Game 2"), few.map { it.title })
        assertEquals("On PC, PS Vita, from your wishlist", few[0].text)
        val many = ReleaseReminders.notices((1L..40L).map { w(it) to "TOMORROW" })
        assertEquals("40 games out tomorrow", many.single().title)
        assertEquals(40, many.single().lines.size)
    }
}
