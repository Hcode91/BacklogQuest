package com.backlogquest.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Everything the app keeps, in one .zip: games, lists, covers, settings and store keys (in plain text), and the
 * Discover tab's database. [AppBackup] does the Android side; this part only works with folders.
 *
 * Bringing one back takes two steps, so nothing that's open is ever replaced:
 *  1. [stage] unpacks and checks the .zip in a folder of its own. Your data isn't touched.
 *  2. After [markReady] the app restarts, and [applyStaged] moves the files into place before anything reads them.
 */
object Backup {
    class BackupError(message: String) : Exception(message)

    /** Where the app keeps things. */
    class Dirs(val files: File, val prefs: File, val databases: File) {
        fun of(part: String): File? = when (part) {
            FILES -> files
            PREFS -> prefs
            DATABASES -> databases
            else -> null
        }
    }

    /** What a backup says about itself. */
    data class Info(val made: String, val games: Int)

    private const val FORMAT = 1
    private const val MANIFEST = "backlogquest-backup.json"
    private const val READY = "ready"
    const val FILES = "files"
    const val PREFS = "shared_prefs"
    const val DATABASES = "databases"
    const val DISCOVER_DB = "discover.db"
    private val PARTS = listOf(FILES, PREFS, DATABASES)

    /** Whether [rel] (a path inside [part]) is your data. Leaves out leftovers, and what belongs to this phone only. */
    fun included(part: String, rel: String): Boolean {
        val name = rel.substringAfterLast('/')
        return when (part) {
            FILES -> !name.endsWith(".tmp") && !name.endsWith(".part") && name != "last-crash.txt" &&
                !name.startsWith("profileInstalled") && !name.startsWith("profileinstaller_")
            // "sessions" is a game being played right now on this phone; the browser's settings are its own.
            PREFS -> name.endsWith(".xml") && name != "sessions.xml" && !name.startsWith("WebView") &&
                !name.startsWith("androidx.")
            DATABASES -> rel == DISCOVER_DB || rel == "$DISCOVER_DB-wal"
            else -> false
        }
    }

    private fun walk(part: String, root: File): List<String> =
        root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath }
            .filter { included(part, it) }.sorted().toList()

    // ---------- Making one ----------

    /** Writes everything in [dirs] to [out] as a .zip. */
    fun write(dirs: Dirs, out: OutputStream, made: String, games: Int) {
        val entries = PARTS.flatMap { part -> walk(part, dirs.of(part)!!).map { part to it } }
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(
                JSONObject().put("format", FORMAT).put("made", made).put("games", games)
                    .put("root", dirs.files.absolutePath)
                    .put("files", JSONArray().apply { entries.forEach { (part, rel) -> put("$part/$rel") } })
                    .toString().toByteArray(),
            )
            zip.closeEntry()
            for ((part, rel) in entries) {
                zip.putNextEntry(ZipEntry("$part/$rel"))
                File(dirs.of(part)!!, rel).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** Reads a finished backup to the end, to be sure all of it was saved. */
    fun verify(input: InputStream) {
        try {
            var expected: Set<String>? = null
            val found = mutableSetOf<String>()
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.name == MANIFEST) expected = fileList(JSONObject(String(zip.readBytes()))).toSet()
                    else {
                        val buf = ByteArray(64 * 1024)
                        while (zip.read(buf) >= 0) Unit // the .zip's own checksums are checked as it's read
                        found += e.name
                    }
                }
            }
            if (expected == null || expected != found) throw BackupError("The backup didn't save properly. Try again.")
        } catch (e: BackupError) {
            throw e
        } catch (e: Exception) {
            throw BackupError("The backup didn't save properly. Try again.")
        }
    }

    // ---------- Bringing one back ----------

    /**
     * Unpacks a backup into [staging] and checks it. [filesNow] is this phone's files folder: pictures are
     * remembered by their full path, so those are changed to match if the backup's folder was somewhere else.
     */
    fun stage(input: InputStream, staging: File, filesNow: File, dbVersionNow: Int): Info {
        staging.deleteRecursively()
        if (!staging.mkdirs()) throw BackupError("Couldn't make room for the backup on this phone.")
        try {
            var manifest: JSONObject? = null
            val found = mutableSetOf<String>()
            try {
                ZipInputStream(input.buffered()).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        if (e.isDirectory) continue
                        if (e.name == MANIFEST) {
                            manifest = JSONObject(String(zip.readBytes()))
                            continue
                        }
                        // Ours always starts with the manifest, so anything else isn't one.
                        if (manifest == null) throw BackupError("That isn't a Backlog Quest backup.")
                        val part = e.name.substringBefore('/')
                        val rel = e.name.substringAfter('/', "")
                        if (rel.isEmpty() || rel.split('/').any { it.isEmpty() || it == "." || it == ".." } || !included(part, rel)) {
                            throw BackupError("That backup has files in it that aren't Backlog Quest's, so it wasn't used.")
                        }
                        val out = File(File(staging, part), rel)
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                        found += e.name
                    }
                }
            } catch (e: ZipException) {
                throw BackupError("That file is damaged or isn't a Backlog Quest backup.")
            } catch (e: java.io.EOFException) {
                throw BackupError("That backup is incomplete. Copy it to this phone again.")
            }
            val m = manifest ?: throw BackupError("That isn't a Backlog Quest backup.")
            if (m.optInt("format") > FORMAT) throw BackupError("That backup is from a newer Backlog Quest. Update the app first.")
            if (fileList(m).toSet() != found) throw BackupError("That backup is incomplete. Copy it to this phone again.")

            val db = File(File(staging, DATABASES), DISCOVER_DB)
            if (db.exists() && dbVersionNow > 0 && dbVersion(db) > dbVersionNow) {
                throw BackupError("That backup is from a newer Backlog Quest. Update the app first.")
            }
            val files = File(staging, FILES)
            val from = m.optString("root")
            val to = filesNow.absolutePath
            if (from.isNotBlank() && from != to) {
                files.listFiles { f -> f.isFile && f.name.endsWith(".json") }?.forEach { moveRoot(it, from, to) }
            }
            val state = Store.loadState(files) ?: throw BackupError("The games list in that backup can't be read.")
            File(staging, MANIFEST).writeText(m.toString())
            return Info(m.optString("made"), state.games.size)
        } catch (e: Throwable) {
            staging.deleteRecursively()
            throw e
        }
    }

    /** Changes full paths in a saved .json. Android writes them as \/data\/user, so both spellings are covered. */
    private fun moveRoot(f: File, from: String, to: String) {
        val text = f.readText()
        val esc = { s: String -> s.replace("/", "\\/") }
        val changed = text.replace("$from/", "$to/").replace(esc("$from/"), esc("$to/"))
        if (changed != text) f.writeText(changed)
    }

    /** The staged backup goes in the next time the app starts. */
    fun markReady(staging: File) {
        File(staging, READY).writeText("1")
    }

    /**
     * Puts a staged backup in place of what's here. Call before anything has opened the app's files. If the phone
     * dies partway, the next start carries on: files already moved are on the backup's list, so they're kept.
     * Returns whether there was one.
     */
    fun applyStaged(staging: File, dirs: Dirs): Boolean {
        if (!File(staging, READY).exists()) return false
        val listed = fileList(JSONObject(File(staging, MANIFEST).readText())).toSet()
        // The database's side files belong to the old database, and would damage the new one.
        for (side in listOf("-wal", "-shm", "-journal")) {
            val rel = "$DISCOVER_DB$side"
            if ("$DATABASES/$rel" !in listed) File(dirs.databases, rel).delete()
        }
        File(dirs.databases, "$DISCOVER_DB-shm").delete()
        for (part in PARTS) {
            val live = dirs.of(part)!!
            walk(part, live).filter { "$part/$it" !in listed }.forEach { File(live, it).delete() }
            val from = File(staging, part)
            walk(part, from).forEach { rel ->
                val source = File(from, rel)
                val target = File(live, rel)
                target.parentFile?.mkdirs()
                if (!source.renameTo(target)) {
                    source.copyTo(target, overwrite = true)
                    source.delete()
                }
            }
        }
        // The marker goes first: without it, whatever is left is only rubbish to clear.
        if (!File(staging, READY).delete()) throw IOException("couldn't finish")
        staging.deleteRecursively()
        return true
    }

    private fun fileList(manifest: JSONObject): List<String> =
        manifest.optJSONArray("files")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()

    /** The version number in a database file's header (0 if it hasn't one). */
    fun dbVersion(db: File): Int = runCatching {
        java.io.RandomAccessFile(db, "r").use { it.seek(60); it.readInt() }
    }.getOrDefault(0)
}
