package com.ocarroeletrico.cabosolto

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import com.ocarroeletrico.core.LATEST_URL
import com.ocarroeletrico.core.apkUrl
import com.ocarroeletrico.core.appVersionIn
import com.ocarroeletrico.core.isNewer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * [version]: newer than this one, or null. [later]: the person said not now.
 * [confirm]: Android's own question, to be shown when the app is on the screen.
 * [session]: the attempt in course. Null in a new process, which may still get the answer to an old one.
 */
data class Update(
    val version: String? = null, val later: Boolean = false,
    val busy: Boolean = false, val failed: Boolean = false, val confirm: Intent? = null, val session: Int? = null,
)

/**
 * There is no store to update the app, so it looks for a new version itself, once a day, and
 * asks. Nothing is downloaded before the person says yes, and Android asks again before it
 * installs. Android also refuses a file that isn't signed with this app's key.
 */
class Updates(private val context: Context) {
    // Only the released app: over any other build, the file would install as a second app.
    private val on = BuildConfig.BUILD_TYPE == "release"
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val checking = Mutex()
    private val _state = MutableStateFlow(Update().found(prefs.getString("latest", null)))
    val state: StateFlow<Update> = _state.asStateFlow()

    private fun Update.found(latest: String?) =
        if (on && latest != null && isNewer(latest, BuildConfig.VERSION_NAME)) copy(version = latest, later = prefs.getString("later", null) == latest)
        else copy(version = null)

    suspend fun check() {
        if (!on || System.currentTimeMillis() - prefs.getLong("checked", 0) in 0 until DAY_MS || !checking.tryLock()) return
        try {
            val latest = withContext(Dispatchers.IO) { latest() } ?: return
            prefs.edit { putString("latest", latest).putLong("checked", System.currentTimeMillis()) }
            _state.update { if (it.busy) it else it.found(latest) }
        } catch (_: IOException) {
            // No network: the next time will do.
        } finally {
            checking.unlock()
        }
    }

    fun later(yes: Boolean) {
        Alerts.hush(context)
        prefs.edit { putString("later", if (yes) _state.value.version else null) }
        _state.update { it.copy(later = yes, failed = false) }
    }

    /** The version to tell about outside the app: each one once, and none the person put off. */
    fun toAnnounce(): String? = _state.value.takeUnless { it.later }?.version?.takeIf { it != prefs.getString("announced", null) }

    fun announced(version: String) = prefs.edit { putString("announced", version) }

    /** Downloads the new version straight into Android's installer, which then asks the person. */
    suspend fun install() {
        val version = _state.value.version ?: return
        if (_state.getAndSetBusy()) return
        Alerts.hush(context)
        try {
            withContext(Dispatchers.IO) {
                val installer = context.packageManager.packageInstaller
                // What an earlier attempt left behind.
                installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
                val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(context.packageName)
                })
                _state.update { it.copy(session = id) }
                try {
                    installer.openSession(id).use { session ->
                        connect(apkUrl(version)) { c ->
                            if (c.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${c.responseCode}")
                            val size = c.contentLengthLong
                            session.openWrite("cabosolto.apk", 0, size).use { out ->
                                val copied = c.inputStream.use { it.copyTo(out) }
                                if (size >= 0 && copied != size) throw IOException("$copied of $size bytes")
                                session.fsync(out)
                            }
                        }
                        session.commit(PendingIntent.getBroadcast(
                            context, id, Intent(context, InstallReceiver::class.java),
                            // Mutable, for the installer to add its answer.
                            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
                        ).intentSender)
                    }
                } catch (e: Throwable) {
                    runCatching { installer.abandonSession(id) }
                    throw e
                }
            }
        } catch (e: CancellationException) {
            _state.update { it.copy(busy = false) }
            throw e
        } catch (_: Exception) {
            _state.update { it.copy(busy = false, failed = true) }
        }
    }

    private fun MutableStateFlow<Update>.getAndSetBusy(): Boolean {
        while (true) {
            val now = value
            if (now.busy) return true
            if (compareAndSet(now, now.copy(busy = true, failed = false, session = NONE_YET))) return false
        }
    }

    /** Android's question is on the screen. A yes closes the app; anything else leaves the offer as it was. */
    fun asked() = _state.update { it.idle() }

    private fun Update.idle(failed: Boolean = this.failed) = copy(busy = false, confirm = null, failed = failed)

    fun answer(intent: Intent) {
        val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, NONE_YET)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
        _state.update {
            when {
                // Giving up an earlier attempt gets an answer too, which says nothing about this one.
                it.session != null && it.session != session -> it
                status == PackageInstaller.STATUS_PENDING_USER_ACTION -> it.copy(confirm = question)
                status == PackageInstaller.STATUS_SUCCESS || status == PackageInstaller.STATUS_FAILURE_ABORTED -> it.idle()
                else -> it.idle(failed = true)
            }
        }
    }

    /** GitHub answers with the address of the newest release: no need to open it. */
    private fun latest(): String? = connect(LATEST_URL) { c ->
        c.instanceFollowRedirects = false
        c.requestMethod = "HEAD"
        c.getHeaderField("Location")?.let(::appVersionIn)
    }

    private fun <T> connect(url: String, use: (HttpURLConnection) -> T): T {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "CaboSolto-Android/${BuildConfig.VERSION_NAME}")
            return use(c)
        } finally {
            c.disconnect()
        }
    }

    private companion object {
        const val DAY_MS = 24 * Feed.HOUR_MS
        const val NONE_YET = -1
    }
}

/** What Android's installer has to say. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = context.app.updates.answer(intent)
}
