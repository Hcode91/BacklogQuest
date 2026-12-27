package com.backlogquest.app.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.system.Os

/** The text side of RetroArch's file addresses. */
object RetroArchPaths {
    /** "/storage/emulated/0/ROMs/a.zip" -> "primary:ROMs/a.zip" (Android's own ID for the file). */
    fun documentId(path: String): String? {
        val primary = "/storage/emulated/0/"
        if (path.startsWith(primary)) return "primary:" + path.removePrefix(primary)
        val m = Regex("^/storage/([^/]+)/(.+)$").find(path) ?: return null
        return if (m.groupValues[1] == "emulated") null else "${m.groupValues[1]}:${m.groupValues[2]}"
    }

    /** Where an open file really is, from the name the system gives it. Null if it isn't on shared storage. */
    fun storagePath(link: String): String? = when {
        link.startsWith("/storage/") -> link
        else -> Regex("^/mnt/(?:user|pass_through)/\\d+/(.+)$").find(link)?.let { "/storage/" + it.groupValues[1] }
    }

    /** The file's place inside a folder, or null if it isn't in that folder. */
    fun inside(treeId: String, docId: String): String? {
        val base = if (treeId.endsWith(":")) treeId else "$treeId/"
        return if (docId.startsWith(base) && docId.length > base.length) docId.removePrefix(base) else null
    }

    /** RetroArch's own address for a file in a folder it reaches through Android's folder picker. */
    fun saf(tree: String, inside: String): String =
        "saf://" + tree.replace("%", "%25").replace("/", "%2F") + "/" + inside
}

/** Hands RetroArch a game the way its own menu would, for both the website and Play Store versions. */
object RetroArchFiles {
    /** The Play Store version has no storage permission, so plain file paths don't open in it. */
    private fun readsPaths(ctx: Context, pkg: String): Boolean {
        val info = try {
            ctx.packageManager.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        } catch (e: PackageManager.NameNotFoundException) {
            return true
        }
        val names = info.requestedPermissions ?: return false
        if (Manifest.permission.MANAGE_EXTERNAL_STORAGE in names) return true
        val i = names.indexOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        val flags = info.requestedPermissionsFlags ?: return false
        return i >= 0 && flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
    }

    /** The picked file's real path. Files picked under Downloads or Recent don't carry it in their address. */
    private fun path(ctx: Context, uri: Uri): String? = Emulators.filePath(uri) ?: try {
        ctx.contentResolver.openFileDescriptor(uri, "r")?.use { RetroArchPaths.storagePath(Os.readlink("/proc/self/fd/${it.fd}")) }
    } catch (e: Exception) {
        null
    }

    /** An allowed folder that holds the file, with the file's place in it. */
    private fun folderFor(ctx: Context, path: String): Pair<Uri, String>? {
        val doc = RetroArchPaths.documentId(path) ?: return null
        return ctx.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission && it.uri.authority == "com.android.externalstorage.documents" && DocumentsContract.isTreeUri(it.uri) }
            .firstNotNullOfOrNull { p ->
                RetroArchPaths.inside(DocumentsContract.getTreeDocumentId(p.uri), doc)?.let { p.uri to it }
            }
    }

    /** True when this phone's RetroArch needs the game's folder allowed before it can open the game. */
    fun needsFolder(ctx: Context, uri: Uri): Boolean {
        val pkg = Emulators.byKey("retroarch")?.let { Emulators.installed(ctx, it) }?.packageName ?: return false
        if (readsPaths(ctx, pkg)) return false
        val path = path(ctx, uri) ?: return false
        return folderFor(ctx, path) == null
    }

    fun fill(ctx: Context, intent: Intent, pkg: String, uri: Uri) {
        val path = path(ctx, uri)
            ?: throw Launcher.LaunchError("RetroArch can't open that file. Pick it again from your phone's storage or SD card.")
        val plain = readsPaths(ctx, pkg)
        if (plain) {
            intent.putExtra("ROM", path)
        } else {
            val (tree, inside) = folderFor(ctx, path)
                ?: throw Launcher.LaunchError("RetroArch needs the game's folder. Open How to start it and tap ALLOW GAME FOLDER.")
            try {
                ctx.grantUriPermission(pkg, tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
            } catch (e: Exception) {
                // RetroArch still opens it if the same folder was added there.
            }
            intent.putExtra("ROM", RetroArchPaths.saf(tree.toString(), inside))
        }
        // The same folders RetroArch's own icon sends, so saves and settings match opening it by hand.
        val app = ctx.packageManager.getApplicationInfo(pkg, 0)
        val external = "/storage/emulated/0/Android/data/$pkg/files"
        intent.putExtra("DATADIR", app.dataDir)
        intent.putExtra("APK", app.sourceDir)
        intent.putExtra("SDCARD", if (plain) "/storage/emulated/0" else external)
        intent.putExtra("EXTERNAL", external)
    }
}
