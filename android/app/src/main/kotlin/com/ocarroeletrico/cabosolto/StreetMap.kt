package com.ocarroeletrico.cabosolto

import android.content.Context
import com.ocarroeletrico.core.Block
import com.ocarroeletrico.core.STREETS_URL
import com.ocarroeletrico.core.Streets
import com.ocarroeletrico.core.Tile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** [missing]: some could not be had, for want of a network. */
class Around(val streets: List<Streets>, val missing: Boolean)

/** The streets, a [Block] at a time, kept in the cache: Android empties it when it needs the space. */
class StreetMap(context: Context) {
    private val dir = File(context.cacheDir, "streets")
    private val lock = Mutex()

    // What was last drawn: moving along changes a tile or two at a time.
    private var tiles = emptyMap<Tile, Streets>()
    private var detailed = true

    /** Without [small], only the through roads: for a map too wide to show the others. */
    suspend fun around(wanted: Set<Tile>, small: Boolean = true): Around = lock.withLock {
        withContext(Dispatchers.IO) {
            var missing = false
            if (small != detailed) tiles = emptyMap()
            detailed = small
            val now = tiles.filterKeys { it in wanted }.toMutableMap()
            for ((block, some) in (wanted - now.keys).groupBy { it.block }) try {
                // The map may have moved on during the last one.
                ensureActive()
                val all = block(block)
                // One that the file does not have is all sea, or Spain.
                for (t in some) now[t] = all[t]?.let { parse(t, it, small) } ?: Streets(emptyList(), emptyList())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                missing = true
            }
            tiles = now
            Around(now.values.toList(), missing)
        }
    }

    /** A tile that can't be read takes its block out of the cache, to be fetched anew. */
    private fun parse(tile: Tile, bytes: ByteArray, small: Boolean) = try {
        Streets.parse(tile, bytes, small)
    } catch (e: Exception) {
        file(tile.block).delete()
        throw e
    }

    private fun file(block: Block) = File(dir, "${block.x}-${block.y}")

    private fun block(block: Block): Map<Tile, ByteArray> {
        val file = file(block)
        val old = runCatching { Streets.unpack(file.readBytes()) }.getOrNull()
        if (old != null && System.currentTimeMillis() - file.lastModified() in 0 until MAX_AGE_MS) return old
        return try {
            val name = JSONObject(String(get("current.json"))).getString("pmtiles")
            if (!NAME.matches(name)) throw IOException("current.json")
            val bytes = Streets.download(block) { from, length -> get(name, from, length) }
            dir.mkdirs()
            val new = File(dir, "${file.name}.new")
            new.writeBytes(bytes)
            new.renameTo(file)
            Streets.unpack(bytes)
        } catch (e: Exception) {
            // Whatever went wrong, streets change little.
            old ?: throw e
        }
    }

    private fun get(path: String, from: Long = 0, length: Int = 0): ByteArray {
        val c = URL("$STREETS_URL/$path").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "CaboSolto-Android/${BuildConfig.VERSION_NAME}")
            if (length > 0) c.setRequestProperty("Range", "bytes=$from-${from + length - 1}")
            // Anything but the part asked for could be the whole country.
            if (c.responseCode != if (length > 0) HttpURLConnection.HTTP_PARTIAL else HttpURLConnection.HTTP_OK) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }.also { if (length > 0 && it.size != length) throw IOException("Cut short") }
        } finally {
            c.disconnect()
        }
    }

    private companion object {
        const val MAX_AGE_MS = 60 * 24 * Feed.HOUR_MS
        val NAME = Regex("""[\w.-]+\.pmtiles""")
    }
}
