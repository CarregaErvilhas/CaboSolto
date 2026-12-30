package com.ocarroeletrico.cabosolto

import android.content.Context
import com.ocarroeletrico.core.BASE_MAP_URL
import com.ocarroeletrico.core.BaseMap
import com.ocarroeletrico.core.MISSIONS_URL
import com.ocarroeletrico.core.Place
import com.ocarroeletrico.core.readMissions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Places(val list: List<Place> = emptyList(), val timeMs: Long = 0, val loading: Boolean = false, val failed: Boolean = false)

/**
 * The public list the site reads, whole: the servers never learn where the person is.
 * The last good copy stays on the phone, for where there is no network.
 */
class Feed(context: Context) {
    private val dir = File(context.filesDir, "feed").apply { mkdirs() }
    private val lock = Mutex()
    private val mapLock = Mutex()
    private val _state = MutableStateFlow(Places())
    val state: StateFlow<Places> = _state.asStateFlow()

    /** Downloads what is older than [maxAgeMs], or anything after a failure, which [state] shows. */
    suspend fun refresh(maxAgeMs: Long = HOUR_MS) = lock.withLock {
        withContext(Dispatchers.IO) {
            val file = File(dir, "missions.json")
            if (_state.value.timeMs == 0L && file.exists()) {
                runCatching { readMissions(file.readText()) }.onSuccess { _state.value = Places(it, file.lastModified()) }
            }
            val now = _state.value
            if (!now.failed && now.timeMs > 0 && System.currentTimeMillis() - now.timeMs in 0 until maxAgeMs) return@withContext
            _state.value = now.copy(loading = true, failed = false)
            try {
                val new = download(MISSIONS_URL, file)
                // Read before it replaces the good copy.
                val list = if (new || now.timeMs == 0L) readMissions(File(dir, if (new) "missions.json.new" else "missions.json").readText()) else now.list
                if (new) commit(file)
                val time = System.currentTimeMillis()
                file.setLastModified(time)
                _state.value = Places(list, time)
            } catch (e: CancellationException) {
                _state.value = now
                throw e
            } catch (_: Exception) {
                _state.value = now.copy(loading = false, failed = true)
            }
        }
    }

    /**
     * The roads and towns for the map, whole like the rest. They hardly change, so once a month
     * will do. Null when there is no copy yet and no network: the map works without them.
     */
    suspend fun baseMap(): BaseMap? = mapLock.withLock {
        withContext(Dispatchers.IO) {
            val file = File(dir, "basemap.json")
            if (System.currentTimeMillis() - file.lastModified() !in 0 until MONTH_MS) try {
                if (download(BASE_MAP_URL, file)) {
                    BaseMap.parse(File(dir, "basemap.json.new").readText())
                    commit(file)
                }
                file.setLastModified(System.currentTimeMillis())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The copy on the phone, if there is one, still does.
            }
            runCatching { BaseMap.parse(file.readText()) }.getOrNull()
        }
    }

    private fun tag(file: File) = File(dir, file.name + ".etag")

    private fun commit(file: File) {
        if (!File(dir, file.name + ".new").renameTo(file)) throw IOException(file.name)
        val etag = File(dir, file.name + ".etag.new")
        if (!etag.exists()) tag(file).delete() else if (!etag.renameTo(tag(file))) tag(file).delete()
    }

    /** False when the copy on the phone is still the current one. */
    private fun download(url: String, file: File): Boolean {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "CaboSolto-Android/${BuildConfig.VERSION_NAME}")
            if (file.exists() && tag(file).exists()) c.setRequestProperty("If-None-Match", tag(file).readText())
            if (c.responseCode == HttpURLConnection.HTTP_NOT_MODIFIED) return false
            if (c.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${c.responseCode}")
            c.inputStream.use { i -> File(dir, file.name + ".new").outputStream().use { i.copyTo(it) } }
            val etag = File(dir, file.name + ".etag.new")
            c.getHeaderField("ETag")?.let(etag::writeText) ?: etag.delete()
            return true
        } finally {
            c.disconnect()
        }
    }

    companion object {
        const val HOUR_MS = 3_600_000L
        private const val MONTH_MS = 30 * 24 * HOUR_MS
    }
}
