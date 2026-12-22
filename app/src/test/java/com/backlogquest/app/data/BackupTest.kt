package com.backlogquest.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var old: Backup.Dirs
    private lateinit var new: Backup.Dirs
    private lateinit var staging: File

    private fun phone(name: String): Backup.Dirs {
        val root = tmp.newFolder(name)
        return Backup.Dirs(File(root, "files"), File(root, "shared_prefs"), File(root, "databases")).also {
            it.files.mkdirs(); it.prefs.mkdirs(); it.databases.mkdirs()
        }
    }

    private fun db(d: Backup.Dirs, version: Int, tag: String) = File(d.databases, "discover.db").writeBytes(
        ByteArray(100).also { it[63] = version.toByte() } + tag.toByteArray(),
    )

    @Before fun setUp() {
        old = phone("old")
        new = phone("new")
        staging = File(tmp.root, "restore")
        val cover = File(old.files, "covers/a.img").apply { parentFile!!.mkdirs(); writeText("picture") }
        Store.saveState(
            old.files,
            AppState(
                games = listOf(Game(id = "1", title = "Wipeout", device = "psp", status = "backlog", cover = cover.absolutePath)),
                steamKey = "STEAM", igdbSecret = "SECRET", raKey = "RA",
            ),
        )
        File(old.prefs, "discover.xml").writeText("<map/>")
        File(old.prefs, "sessions.xml").writeText("playing")
        File(old.files, "last-crash.txt").writeText("crash")
        File(old.files, "state.json.tmp").writeText("half")
        db(old, 1, "old phone")
        File(old.databases, "discover.db-wal").writeText("wal")
    }

    private fun zip(d: Backup.Dirs = old) = ByteArrayOutputStream().also { Backup.write(d, it, "2026-12-22T01:00:00", 1) }.toByteArray()
    private fun stage(bytes: ByteArray, version: Int = 1) = Backup.stage(bytes.inputStream(), staging, new.files, version)

    private fun refused(bytes: ByteArray, version: Int = 1) {
        try {
            stage(bytes, version)
            fail("should have been refused")
        } catch (e: Backup.BackupError) {
            assertFalse(staging.exists())
        }
    }

    @Test fun `everything moves to a new phone`() {
        // What the new phone made on its first start goes, side files of its database included.
        File(new.files, "wishlist-imports.json").writeText("[]")
        db(new, 1, "new phone")
        File(new.databases, "discover.db-shm").writeText("stale")
        File(new.prefs, "WebViewChromiumPrefs.xml").writeText("browser")
        val bytes = zip()
        Backup.verify(bytes.inputStream())
        assertEquals(Backup.Info("2026-12-22T01:00:00", 1), stage(bytes))
        assertFalse("nothing goes in until it's confirmed", Backup.applyStaged(staging, new))
        Backup.markReady(staging)
        assertTrue(Backup.applyStaged(staging, new))

        val s = Store.loadState(new.files)!!
        assertEquals(listOf("STEAM", "SECRET", "RA"), listOf(s.steamKey, s.igdbSecret, s.raKey))
        assertEquals(File(new.files, "covers/a.img").absolutePath, s.games.single().cover)
        assertEquals("picture", File(s.games.single().cover).readText())
        assertTrue(File(new.databases, "discover.db").readText().endsWith("old phone"))
        assertEquals("wal", File(new.databases, "discover.db-wal").readText())
        assertFalse(File(new.databases, "discover.db-shm").exists())
        assertFalse(File(new.files, "wishlist-imports.json").exists())
        assertTrue(File(new.prefs, "discover.xml").exists())
        assertTrue(File(new.prefs, "WebViewChromiumPrefs.xml").exists())
        assertFalse(File(new.prefs, "sessions.xml").exists())
        assertFalse(File(new.files, "last-crash.txt").exists())
        assertFalse(File(new.files, "state.json.tmp").exists())
        assertFalse(staging.exists())
        assertFalse("only once", Backup.applyStaged(staging, new))
    }

    @Test fun `an old write-ahead file never joins the new database`() {
        File(old.databases, "discover.db-wal").delete()
        File(new.databases, "discover.db-wal").writeText("stale")
        stage(zip())
        Backup.markReady(staging)
        Backup.applyStaged(staging, new)
        assertFalse(File(new.databases, "discover.db-wal").exists())
    }

    @Test fun `an import cut off partway finishes next time`() {
        stage(zip())
        Backup.markReady(staging)
        // As if the phone died after the first file had moved.
        assertTrue(File(staging, "files/state.json").renameTo(File(new.files, "state.json")))
        assertTrue(Backup.applyStaged(staging, new))
        assertEquals("Wipeout", Store.loadState(new.files)!!.games.single().title)
        assertTrue(File(new.files, "covers/a.img").exists())
    }

    @Test fun `bad files are refused and change nothing`() {
        val good = zip()
        refused("not a zip".toByteArray())
        refused(good.copyOf(good.size / 2))
    }

    @Test fun `files outside the app's folders are refused`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use {
            it.putNextEntry(ZipEntry("backlogquest-backup.json"))
            it.write("""{"format":1,"files":["files/../../evil"]}""".toByteArray())
            it.putNextEntry(ZipEntry("files/../../evil"))
            it.write(1)
        }
        refused(out.toByteArray())
        assertFalse(File(tmp.root, "evil").exists())
    }

    @Test fun `a backup from a newer app is refused`() {
        db(old, 2, "newer")
        refused(zip(), version = 1)
    }
}
