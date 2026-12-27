package com.backlogquest.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import com.android.apksig.ApkSigner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * App-screen tiles. Android's app screen only lists installed apps, so each game gets a tiny app of
 * its own: the template in assets (source in tools/game-tile) with the game's name, cover and ID.
 */
object GameTile {
    const val PACKAGE_PREFIX = "com.hcode91.bqtile."

    /** Always the same for a game, so adding it again replaces its tile. */
    fun packageFor(gameId: String): String =
        PACKAGE_PREFIX + "g" + MessageDigest.getInstance("SHA-256").digest(gameId.toByteArray())
            .take(8).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    /** Makes the game's tile app, ready to hand to Android's installer. */
    suspend fun build(ctx: Context, g: Game): File {
        val cover = Shortcuts.coverBitmap(ctx, g.cover)
        return withContext(Dispatchers.IO) {
            val png = ByteArrayOutputStream().also { icon(cover, g.title).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            val unsigned = File(dir, "tile-unsigned.apk")
            val out = File(dir, "${packageFor(g.id)}.apk")
            try {
                unsigned.writeBytes(fill(ctx.assets.open("tile_template.apk"), g.id, g.title, png))
                sign(unsigned, out, ctx.assets.open("tile_key.der").use { it.readBytes() }, ctx.assets.open("tile_cert.der"))
            } finally {
                unsigned.delete()
            }
            out
        }
    }

    /** The template with this game's name, ID and icon in it. */
    fun fill(template: InputStream, gameId: String, title: String, png: ByteArray): ByteArray {
        val texts = mapOf(
            "com.hcode91.bqtile.template" to packageFor(gameId),
            "BQ_TILE_LABEL" to title.trim().take(60).ifBlank { "Game" },
            "BQ_TILE_GAME" to gameId,
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            ZipInputStream(template).use { input ->
                while (true) {
                    val e = input.nextEntry ?: break
                    val was = input.readBytes()
                    val data = when {
                        e.name == "AndroidManifest.xml" -> replaceTexts(was, texts)
                        e.name.endsWith("/tile_cover.png") -> png
                        else -> was
                    }
                    val entry = ZipEntry(e.name)
                    // Android won't install an app whose resource table is compressed.
                    if (e.name == "resources.arsc") {
                        entry.method = ZipEntry.STORED
                        entry.size = data.size.toLong()
                        entry.crc = CRC32().apply { update(data) }.value
                    }
                    zip.putNextEntry(entry)
                    zip.write(data)
                    zip.closeEntry()
                }
            }
        }
        return out.toByteArray()
    }

    fun sign(unsigned: File, out: File, key: ByteArray, cert: InputStream) {
        val privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(key))
        val x509 = cert.use { CertificateFactory.getInstance("X.509").generateCertificate(it) } as X509Certificate
        ApkSigner.Builder(listOf(ApkSigner.SignerConfig.Builder("tile", privateKey, listOf(x509)).build()))
            .setInputApk(unsigned)
            .setOutputApk(out)
            .setMinSdkVersion(26)
            .setV1SigningEnabled(false)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(false)
            .setV4SigningEnabled(false)
            .build()
            .sign()
    }

    /**
     * Swaps texts in a compiled Android manifest. The file is an 8-byte header, then the list of texts
     * (header, offsets, texts), then everything else, which refers to texts by their place in the list.
     */
    fun replaceTexts(xml: ByteArray, swaps: Map<String, String>): ByteArray {
        val b = ByteBuffer.wrap(xml).order(ByteOrder.LITTLE_ENDIAN)
        val pool = 8
        require(b.getShort(pool).toInt() == 1 && b.getInt(pool + 12) == 0) { "Unexpected manifest" }
        val poolSize = b.getInt(pool + 4)
        val count = b.getInt(pool + 8)
        val utf8 = b.getInt(pool + 16) and 0x100 != 0
        val start = pool + b.getInt(pool + 20)
        val found = mutableSetOf<String>()

        val body = ByteArrayOutputStream()
        val offsets = IntArray(count)
        for (n in 0 until count) {
            val was = text(b, start + b.getInt(pool + 28 + n * 4), utf8)
            val now = swaps[was]?.also { found += was } ?: was
            offsets[n] = body.size()
            // Written as UTF-16: length, characters, end mark.
            val chars = ByteBuffer.allocate(4 + now.length * 2).order(ByteOrder.LITTLE_ENDIAN)
            require(now.length < 0x8000)
            chars.putShort(now.length.toShort())
            now.forEach { chars.putChar(it) }
            chars.putShort(0)
            body.write(chars.array())
        }
        require(found == swaps.keys) { "Template is missing ${swaps.keys - found}" }
        while (body.size() % 4 != 0) body.write(0)

        val newPool = 28 + count * 4 + body.size()
        val rest = xml.size - pool - poolSize
        val out = ByteBuffer.allocate(8 + newPool + rest).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(b.getInt(0)).putInt(out.capacity())
        out.putInt(b.getInt(pool)).putInt(newPool).putInt(count).putInt(0).putInt(0).putInt(28 + count * 4).putInt(0)
        offsets.forEach { out.putInt(it) }
        out.put(body.toByteArray())
        out.put(xml, pool + poolSize, rest)
        return out.array()
    }

    private fun text(b: ByteBuffer, at: Int, utf8: Boolean): String {
        var p = at
        if (utf8) {
            fun length(): Int {
                val n = b.get(p++).toInt() and 0xff
                return if (n and 0x80 != 0) ((n and 0x7f) shl 8) or (b.get(p++).toInt() and 0xff) else n
            }
            length()
            val bytes = length()
            return String(b.array(), p, bytes, Charsets.UTF_8)
        }
        var n = b.getShort(p).toInt() and 0xffff
        p += 2
        if (n and 0x8000 != 0) {
            n = ((n and 0x7fff) shl 16) or (b.getShort(p).toInt() and 0xffff)
            p += 2
        }
        return String(b.array(), p, n * 2, Charsets.UTF_16LE)
    }

    /** The cover filling the part of an adaptive icon that shows (the middle two thirds, and a little over). */
    private fun icon(cover: Bitmap?, title: String): Bitmap {
        val size = 432
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (cover != null) {
            val side = minOf(cover.width, cover.height)
            val x = (cover.width - side) / 2
            val y = (cover.height - side) / 2
            canvas.drawBitmap(cover, Rect(x, y, x + side, y + side), Rect(64, 64, size - 64, size - 64), paint)
        } else {
            val letters = title.split(" ").filter { it.firstOrNull()?.isLetterOrDigit() == true }
                .take(2).joinToString("") { it.first().uppercase() }.ifBlank { "?" }
            paint.color = Color.rgb(0xE8, 0xB4, 0x57)
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textSize = 130f
            canvas.drawText(letters, size / 2f, size / 2f - (paint.ascent() + paint.descent()) / 2, paint)
        }
        return out
    }
}
