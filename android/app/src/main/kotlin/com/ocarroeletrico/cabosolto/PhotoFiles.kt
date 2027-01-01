package com.ocarroeletrico.cabosolto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.util.Base64
import com.ocarroeletrico.core.PhotoFile
import com.ocarroeletrico.core.PhotoMeta
import com.ocarroeletrico.core.Zone
import com.ocarroeletrico.core.cover
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The files olh'o'posto takes, made here from what the person sees: the areas blurred, and nothing in them but the picture. */
object PhotoFiles {
    /** The sides of the sizes the server takes, and of the larger one only Panoramax gets. */
    const val FULL = 2048
    private const val MAIN = 1024
    private const val THUMB = 400
    private const val LARGE = 4096
    private const val LARGE_BYTES = 6_000_000
    private const val MAX_BYTES = 40 * 1024 * 1024
    private val TYPES = setOf("image/jpeg", "image/png", "image/heic", "image/heif")

    /** [side]: the longest of the photo as it was picked. [print]: of its file, to know it again. */
    class Opened(val image: Bitmap, val meta: PhotoMeta, val side: Int, val print: String)

    /** Throws [IOException] for anything but a JPEG, PNG or HEIC of up to 40 MB. */
    fun open(context: Context, uri: Uri): Opened {
        val bytes = read(context, uri)
        val (image, side) = draw(bytes, FULL)
        return Opened(image, PhotoFile.read(bytes), side, print(bytes))
    }

    private fun print(bytes: ByteArray) = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes), Base64.NO_WRAP)

    private fun read(context: Context, uri: Uri): ByteArray = try {
        val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("gone")
        stream.use { s ->
            val out = ByteArrayOutputStream()
            val part = ByteArray(64 * 1024)
            while (true) {
                val n = s.read(part)
                if (n < 0) break
                out.write(part, 0, n)
                if (out.size() > MAX_BYTES) throw IOException("too big")
            }
            out.toByteArray()
        }
    } catch (e: SecurityException) {
        throw IOException(e)
    }

    /**
     * The photo upright, no larger than [side], on a new bitmap. Never the decoder's own: that one
     * brings along the brightness map of an Ultra HDR photo, which shows what gets blurred.
     */
    private fun draw(bytes: ByteArray, side: Int): Pair<Bitmap, Int> {
        var longest = 0
        val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            if (info.mimeType !in TYPES) throw IOException(info.mimeType)
            longest = max(info.size.width, info.size.height)
            val scale = side / longest.toFloat()
            if (scale < 1) decoder.setTargetSize(max(1, (info.size.width * scale).roundToInt()), max(1, (info.size.height * scale).roundToInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        val out = Bitmap.createBitmap(decoded.width, decoded.height, Bitmap.Config.ARGB_8888)
        // A PNG may be see-through, and a JPEG can't.
        Canvas(out).run { drawColor(Color.WHITE); drawBitmap(decoded, 0f, 0f, null) }
        decoded.recycle()
        return out to longest
    }

    /** A copy of [base] as it is shown and sent: with the areas that are on hidden. */
    fun hide(base: Bitmap, zones: List<Zone>): Bitmap = base.copy(Bitmap.Config.ARGB_8888, true).also { cover(it, base, zones) }

    /** The same blocks on the larger file as on [base]: it hides exactly what the person saw hidden. */
    private fun cover(on: Bitmap, base: Bitmap, zones: List<Zone>) {
        // No smoothing between the blocks.
        val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
        // What is hidden so far, in the size of [base], for the next area to be made from.
        val so = base.copy(Bitmap.Config.ARGB_8888, true)
        cover(zones, base.width, base.height, { m -> IntArray(m.w * m.h).also { so.getPixels(it, 0, m.w, m.left, m.top, m.w, m.h) } }) { m, colours ->
            val blocks = Bitmap.createBitmap(colours, m.columns, m.rows, Bitmap.Config.ARGB_8888)
            for (to in listOf(so, on)) {
                val kx = to.width / base.width.toFloat()
                val ky = to.height / base.height.toFloat()
                Canvas(to).drawBitmap(blocks, null, Rect(
                    floor(m.left * kx).toInt(), floor(m.top * ky).toInt(), ceil((m.left + m.w) * kx).toInt(), ceil((m.top + m.h) * ky).toInt()), paint)
            }
            blocks.recycle()
        }
        so.recycle()
    }

    private fun scaled(from: Bitmap, side: Int): Bitmap {
        var now = from
        while (max(now.width, now.height) > side) {
            // Half at a time: more at once skips pixels.
            val scale = max(0.5f, side / max(now.width, now.height).toFloat())
            val next = Bitmap.createScaledBitmap(now, max(1, (now.width * scale).roundToInt()), max(1, (now.height * scale).roundToInt()), true)
            if (now !== from) now.recycle()
            now = next
        }
        return now
    }

    /** Checked, not assumed: a file with anything but the picture never gets past this. */
    private fun jpeg(image: Bitmap, quality: Int): ByteArray {
        val raw = ByteArrayOutputStream().also { if (!image.compress(Bitmap.CompressFormat.JPEG, quality, it)) throw IOException("jpeg") }.toByteArray()
        return PhotoFile.strip(raw)?.takeIf(PhotoFile::isClean) ?: throw IOException("not clean")
    }

    fun thumb(image: Bitmap): Bitmap = scaled(image, 192).let { if (it === image) image.copy(Bitmap.Config.ARGB_8888, false) else it }

    /** The three sizes of the photo as [shown], by the names the server gives them. */
    fun sizes(shown: Bitmap): Map<String, ByteArray> {
        val full = jpeg(shown, 92)
        val main = scaled(shown, MAIN)
        try {
            val thumb = scaled(main, THUMB)
            try {
                return mapOf("full" to full, "main" to jpeg(main, 85), "thumb" to jpeg(thumb, 85))
            } finally {
                if (thumb !== main) thumb.recycle()
            }
        } finally {
            if (main !== shown) main.recycle()
        }
    }

    /** The photo up to 4096 px, hidden as in [base]. Null when the phone can't, or the file is no longer the one with this [print]: Panoramax then gets the 2048 px one. */
    fun large(context: Context, uri: Uri, print: String, base: Bitmap, zones: List<Zone>): ByteArray? = try {
        val bytes = read(context, uri)
        if (print(bytes) != print) throw IOException("changed")
        val (image, _) = draw(bytes, LARGE)
        try {
            cover(image, base, zones)
            listOf(92, 85, 75).firstNotNullOfOrNull { q -> jpeg(image, q).takeIf { it.size <= LARGE_BYTES } }
        } finally {
            image.recycle()
        }
    } catch (_: IOException) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}
