package com.backlogquest.app.data

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Your trophies, straight from your PlayStation account. Connecting keeps a sign-in on this phone (not your
 * password or the code you paste), locked with a key only this app can use and left out of backups.
 */
object PsnAccount {
    enum class Status { NONE, CONNECTED, EXPIRED }
    class Expired : Exception("Your PlayStation sign-in has run out. Connect again in Setup → Achievements.")
    class PsnError(message: String) : Exception(message)
    class Tokens(val access: String, val refresh: String, val seconds: Long)

    private const val AUTH = "https://ca.account.sony.com/api/authz/v3/oauth"
    private const val REDIRECT = "com.scee.psxandroid.scecompcall://redirect"
    private const val SCOPE = "psn:mobile.v2.core psn:clientapp"
    private const val TROPHY = "https://m.np.playstation.com/api/trophy/v1"

    // ---------------- Signing in ----------------

    /** Trades the code from PlayStation's code page for a sign-in. Call off the main thread. */
    fun exchange(npsso: String): Tokens {
        val r = Http.call(
            "$AUTH/authorize?" + Http.form(
                "access_type" to "offline",
                "client_id" to "09515159-7237-4370-9b40-3806e67c0891",
                "redirect_uri" to REDIRECT,
                "response_type" to "code",
                "scope" to SCOPE,
            ),
            headers = mapOf("Cookie" to "npsso=$npsso"), follow = false,
        )
        val code = r.location?.let { Uri.parse(it.replace("redirect/?", "redirect?")).getQueryParameter("code") }
            ?: throw ImportError("PlayStation didn't accept that code (${r.code}). Open the code page again for a new one; if it shows an error, sign in again first.")
        val t = token("code" to code, "redirect_uri" to REDIRECT, "grant_type" to "authorization_code", "token_format" to "jwt")
        return tokens(t.body) ?: throw ImportError("PlayStation didn't send a sign-in token (${t.code}).")
    }

    private fun token(vararg form: Pair<String, String>) = Http.call(
        "$AUTH/token", method = "POST",
        headers = mapOf(
            "Content-Type" to "application/x-www-form-urlencoded",
            "Authorization" to "Basic MDk1MTUxNTktNzIzNy00MzcwLTliNDAtMzgwNmU2N2MwODkxOnVjUGprYTV0bnRCMktxc1A=",
        ),
        body = Http.form(*form),
    )

    fun tokens(body: String): Tokens? = try {
        val o = JSONObject(body)
        o.optString("access_token").takeIf { it.isNotBlank() }?.let { Tokens(it, o.optString("refresh_token"), o.optLong("expires_in", 3600)) }
    } catch (e: Exception) {
        null
    }

    private val lock = Mutex()
    private var access = ""
    private var accessUntil = 0L

    fun status(ctx: Context): Status = when {
        !file(ctx).exists() -> Status.NONE
        file(ctx).length() == 0L -> Status.EXPIRED
        else -> Status.CONNECTED
    }

    suspend fun connect(ctx: Context, npsso: String) = lock.withLock {
        withContext(Dispatchers.IO) {
            val t = exchange(npsso)
            if (t.refresh.isBlank()) throw ImportError("PlayStation didn't send a sign-in to keep. Try again.")
            keep(ctx, t)
            titles = null
        }
    }

    suspend fun disconnect(ctx: Context) = lock.withLock {
        withContext(Dispatchers.IO) { file(ctx).delete() }
        access = ""
        accessUntil = 0
        titles = null
    }

    private fun keep(ctx: Context, t: Tokens) {
        if (t.refresh.isNotBlank()) write(file(ctx), seal(t.refresh))
        access = t.access
        accessUntil = System.currentTimeMillis() + (t.seconds - 120).coerceAtLeast(0) * 1000
    }

    /** A token to read with, renewed when it has run out. */
    private suspend fun accessToken(ctx: Context): String = lock.withLock {
        if (access.isNotBlank() && System.currentTimeMillis() < accessUntil) return@withLock access
        val saved = try { open(file(ctx).readText()) } catch (e: Exception) { "" }
        if (saved.isBlank()) { expire(ctx); throw Expired() }
        val r = token("refresh_token" to saved, "grant_type" to "refresh_token", "token_format" to "jwt", "scope" to SCOPE)
        val t = tokens(r.body)
        if (t == null) {
            // Only a clear no ends the sign-in; anything else is tried again next time.
            if (refused(r.code, r.body)) { expire(ctx); throw Expired() }
            throw PsnError("PlayStation couldn't be reached (${r.code}).")
        }
        keep(ctx, t)
        access
    }

    fun refused(code: Int, body: String) = code == 400 && body.contains("invalid_grant") || code == 401

    private fun expire(ctx: Context) {
        write(file(ctx), "")
        access = ""
    }

    // ---------------- Keeping the sign-in ----------------

    private fun file(ctx: Context) = File(ctx.noBackupFilesDir, "psn-sign-in")

    private fun write(f: File, text: String) {
        val tmp = File(f.path + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    private const val KEY = "psn-sign-in"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
        }.generateKey()
    }

    private fun seal(text: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.doFinal(text.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + "." + Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun open(text: String): String {
        val (iv, body) = text.split(".", limit = 2).map { Base64.decode(it, Base64.NO_WRAP) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        return String(c.doFinal(body), Charsets.UTF_8)
    }

    // ---------------- Trophies ----------------

    /** A game you've got trophies set up for on your account. */
    class Title(val id: String, val service: String, val name: String, val platforms: List<String>)

    private var titles: List<Title>? = null
    private var titlesAt = 0L

    private suspend fun read(ctx: Context, path: String): JSONObject {
        val token = accessToken(ctx)
        val r = Http.call(
            TROPHY + path,
            headers = mapOf("Authorization" to "Bearer $token", "Content-Type" to "application/json", "Accept-Language" to "en-GB"),
        )
        if (r.code == 401) access = "" // Renewed on the next try.
        if (r.code == 429) throw PsnError("PlayStation is busy. Try again in a few minutes.")
        if (r.code !in 200..299) throw PsnError("PlayStation answered ${r.code}.")
        return JSONObject(r.body)
    }

    /** Every trophy on your account: platinum, gold, silver and bronze. */
    suspend fun total(ctx: Context): Int = withContext(Dispatchers.IO) {
        totalOf(read(ctx, "/users/me/trophySummary")) ?: throw PsnError("PlayStation didn't send your trophy count.")
    }

    fun totalOf(o: JSONObject): Int? = o.optJSONObject("earnedTrophies")?.let { t ->
        listOf("platinum", "gold", "silver", "bronze").sumOf { t.optInt(it) }
    }

    private suspend fun titles(ctx: Context): List<Title> {
        titles?.takeIf { System.currentTimeMillis() - titlesAt < 10 * 60_000 }?.let { return it }
        val out = ArrayList<Title>()
        while (true) {
            val o = read(ctx, "/users/me/trophyTitles?limit=800&offset=${out.size}")
            val page = titlesOf(o)
            out += page
            if (page.isEmpty() || out.size >= o.optInt("totalItemCount")) break
        }
        titles = out
        titlesAt = System.currentTimeMillis()
        return out
    }

    fun titlesOf(o: JSONObject): List<Title> = objects(o.optJSONArray("trophyTitles")).map {
        Title(
            it.optString("npCommunicationId"), it.optString("npServiceName", "trophy"), it.optString("trophyTitleName"),
            it.optString("trophyTitlePlatform").uppercase().split(",").map { p -> p.trim() },
        )
    }

    /** The title a game goes by on your account, or null. The one for [platform] first, when it's there more than once. */
    fun match(all: List<Title>, title: String, platform: String): Title? {
        fun plain(s: String) = normTitle(s.replace(Regex("\\s+(trophies|trophy set|trophy pack)\\s*$", RegexOption.IGNORE_CASE), ""))
        val want = plain(title)
        if (want.isEmpty()) return null
        val same = all.filter { plain(it.name) == want }
        val on = Regex("ps ?vita|vita|(?:ps|playstation) ?([345])", RegexOption.IGNORE_CASE).find(platform)?.let {
            if (it.groupValues[1].isEmpty()) "PSVITA" else "PS" + it.groupValues[1]
        }
        return same.firstOrNull { on in it.platforms } ?: same.firstOrNull()
    }

    private val gate = Mutex()

    /** A game's trophies with yours ticked, or null when it isn't on your account (you haven't started it). */
    suspend fun trophies(ctx: Context, title: String, platform: String): Achievements.Found? = withContext(Dispatchers.IO) {
        // One game at a time with a pause, so filling in lots of them doesn't hammer Sony.
        gate.withLock {
            val t = match(titles(ctx), title, platform) ?: return@withLock null
            delay(300)
            val q = "npCommunicationIds/${t.id}/trophyGroups/all/trophies?npServiceName=${t.service}"
            val list = trophiesOf(read(ctx, "/$q"), read(ctx, "/users/me/$q"))
            if (list.isEmpty()) null else Achievements.Found(t.name, list)
        }
    }

    fun trophiesOf(names: JSONObject, mine: JSONObject): List<Trophy> {
        val earned = objects(mine.optJSONArray("trophies")).filter { it.optBoolean("earned") }.map { it.optInt("trophyId") }.toSet()
        return objects(names.optJSONArray("trophies")).filter { it.optString("trophyName").isNotBlank() }.map {
            Trophy(
                it.optString("trophyName"), it.optString("trophyDetail"),
                it.optString("trophyType").replaceFirstChar { c -> c.uppercase() }, it.optInt("trophyId") in earned,
            )
        }
    }

    private fun objects(a: JSONArray?): List<JSONObject> = a?.let { (0 until it.length()).mapNotNull { i -> it.optJSONObject(i) } }.orEmpty()
}
