package com.backlogquest.app.data

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.system.exitProcess

/** Setup → Your data → Backup: makes and brings back [Backup]s of this app. */
object AppBackup {
    /** Set when this start of the app put a backup in place (true), or couldn't (false). */
    var restored: Boolean? = null
        private set

    private fun dirs(ctx: Context) =
        Backup.Dirs(ctx.filesDir, File(ctx.dataDir, "shared_prefs"), ctx.getDatabasePath(Backup.DISCOVER_DB).parentFile!!)

    // Kept outside the files folder, so it's never part of a backup itself.
    private fun staging(ctx: Context) = File(ctx.noBackupFilesDir, "restore")
    private fun previous(ctx: Context) = File(ctx.noBackupFilesDir, "before-import.zip")

    fun hasPrevious(ctx: Context) = previous(ctx).exists()

    fun fileName(): String =
        "BacklogQuest backup ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HHmm", Locale.UK))}.zip"

    private fun write(ctx: Context, games: Int, out: OutputStream) {
        val d = dirs(ctx)
        // Settings are written in the background: wait until they're on disk.
        d.prefs.listFiles()?.map { it.name }?.filter { Backup.included(Backup.PREFS, it) }?.forEach {
            ctx.getSharedPreferences(it.removeSuffix(".xml"), Context.MODE_PRIVATE).edit().commit()
        }
        val made = LocalDateTime.now().withNano(0).toString()
        val dbFile = File(d.databases, Backup.DISCOVER_DB)
        if (!dbFile.exists()) return Backup.write(d, out, made, games)
        // Hold the database still while it's copied (other parts of the app can go on reading it).
        val db = SQLiteDatabase.openDatabase(
            dbFile.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING,
        )
        try {
            db.beginTransactionNonExclusive()
            try {
                Backup.write(d, out, made, games)
            } finally {
                db.endTransaction()
            }
        } finally {
            db.close()
        }
    }

    /** Saves a backup to [target], then reads it back to check it. */
    fun export(ctx: Context, games: Int, target: Uri) {
        val resolver = ctx.contentResolver
        (resolver.openOutputStream(target, "wt") ?: throw Backup.BackupError("Couldn't save there.")).use { write(ctx, games, it) }
        (resolver.openInputStream(target) ?: throw Backup.BackupError("Couldn't check the saved backup.")).use(Backup::verify)
    }

    /** Unpacks and checks a backup, changing nothing yet. [from] is null for the copy kept before the last import. */
    fun check(ctx: Context, from: Uri?): Backup.Info {
        val input = if (from == null) previous(ctx).inputStream()
        else ctx.contentResolver.openInputStream(from) ?: throw Backup.BackupError("Couldn't open that file.")
        val now = Backup.dbVersion(ctx.getDatabasePath(Backup.DISCOVER_DB))
        return input.use { Backup.stage(it, staging(ctx), ctx.filesDir, now) }
    }

    fun cancel(ctx: Context) {
        staging(ctx).deleteRecursively()
    }

    /** Keeps a copy of what's here now, for undo, and lines the checked backup up for the next start. */
    fun commit(ctx: Context, games: Int) {
        val kept = previous(ctx)
        val tmp = File(kept.path + ".tmp")
        try {
            tmp.outputStream().use { write(ctx, games, it) }
            tmp.inputStream().use(Backup::verify)
            if (!tmp.renameTo(kept)) throw Backup.BackupError("Couldn't keep a copy of what's here now.")
        } finally {
            tmp.delete()
        }
        Backup.markReady(staging(ctx))
    }

    /** Closes the app and opens it again, so it starts from the files now in place. */
    fun restart(ctx: Context) {
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.component
        if (launch != null) ctx.startActivity(Intent.makeRestartActivityTask(launch))
        exitProcess(0)
    }

    /** Runs first thing when the app starts, before anything has opened its files. */
    fun applyPending(ctx: Context) {
        try {
            if (Backup.applyStaged(staging(ctx), dirs(ctx))) restored = true
        } catch (e: Exception) {
            Log.e("BacklogQuest", "Couldn't put the backup in place", e)
            restored = false
        }
    }
}
