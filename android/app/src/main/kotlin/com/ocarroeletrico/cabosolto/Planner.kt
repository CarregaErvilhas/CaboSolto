package com.ocarroeletrico.cabosolto

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ocarroeletrico.core.Mode
import com.ocarroeletrico.core.NOMINATIM_GAP_MS
import com.ocarroeletrico.core.Place
import com.ocarroeletrico.core.Point
import com.ocarroeletrico.core.TRIP_KM
import com.ocarroeletrico.core.TripIds
import com.ocarroeletrico.core.Typed
import com.ocarroeletrico.core.Volta
import com.ocarroeletrico.core.nominatimQuery
import com.ocarroeletrico.core.plan
import com.ocarroeletrico.core.readNominatim
import com.ocarroeletrico.core.readStart
import com.ocarroeletrico.core.resume
import com.ocarroeletrico.core.sameTrip
import com.ocarroeletrico.core.sharedTrip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Which part of the form a message is about. */
enum class Field { Start, Km, Form }

/**
 * The round trip, as volta-ui.js has it on the site: the form, then the stops and what was done at
 * each. It lives as long as the app. Where the trip starts is only ever here, in memory: it is not
 * kept, nor in a link, nor in anything Android saves for the screen. Only for the main thread.
 */
class Planner(private val app: App) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null
    private var locating: Job? = null
    /** Goes up when work starts or is stopped: what was stopped may still be ending when the next one runs. */
    private var turn = 0
    private var lastAsked = -NOMINATIM_GAP_MS

    var mode by mutableStateOf(Mode.Foot)
    var minutes by mutableStateOf(60)
    var km by mutableStateOf("")
        private set
    var typed by mutableStateOf("")
        private set

    var start by mutableStateOf<Point?>(null)
        private set
    /** [start] is where the phone is, and not what was typed. */
    var here by mutableStateOf(false)
        private set
    var looking by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<Pair<Field, Int>?>(null)
        private set
    /** Every stop of the trip asked for was already seen to. */
    var nothingLeft by mutableStateOf(false)
        private set

    var volta by mutableStateOf<Volta?>(null)
        private set
    var marks by mutableStateOf(emptyMap<String, Past>())
        private set
    /** Goes up with each trip, for the screen to go back to the top. */
    var trips by mutableStateOf(0)
        private set

    val next: Place? get() = volta?.stops?.firstOrNull { it.place.id !in marks }?.place
    val ids: TripIds? get() = volta?.let { v -> TripIds(v.mode, v.stops.map { it.place.id }) }

    // ---- The form

    fun type(text: String) {
        stop()
        typed = text
        here = false
        start = null
        if (problem?.first != Field.Km) problem = null
    }

    fun limit(text: String) {
        km = text
        if (problem?.first == Field.Km) problem = null
    }

    private fun stop() {
        turn++
        work?.cancel()
        locating?.cancel()
        looking = false
        busy = false
    }

    private fun work(what: suspend CoroutineScope.() -> Unit) {
        val mine = ++turn
        busy = true
        work = scope.launch {
            try { what() } finally { if (turn == mine) busy = false }
        }
    }

    /** Needs the location permission. */
    fun fromHere() {
        stop()
        problem = null
        nothingLeft = false
        looking = true
        start = null
        here = false
        locating = scope.launch {
            val found = locate(app)
            looking = false
            val fix = found.fix
            if (fix == null) problem = Field.Start to if (found.off) R.string.gps_off else R.string.volta_no_fix
            else {
                start = Point(fix.lat, fix.lon)
                here = true
                typed = ""
            }
        }
    }

    fun notAllowed() { problem = Field.Start to R.string.volta_no_fix }

    fun go() {
        // A trip that somebody sent, pasted here. Not when the location was asked for since.
        if (!looking) sharedTrip(typed)?.let { return open(it) }
        if (busy) return
        problem = null
        nothingLeft = false
        work {
            // Pressed before the location came: it is the start asked for.
            locating?.join()
            if (problem == null) {
                val why = make()
                // A request that was stopped can still fail: that is not about what is asked for now.
                ensureActive()
                problem = why
            }
        }
    }

    /** What went wrong, or null with a new trip. */
    private suspend fun make(): Pair<Field, Int>? {
        val most = km.trim().takeIf { it.isNotEmpty() }?.let { it.replace(',', '.').toDoubleOrNull()?.takeIf { n -> n in TRIP_KM } ?: return Field.Km to R.string.volta_bad_km }
        // The form stays open while this loads: plan what was asked for.
        val (mode, minutes) = mode to minutes
        val from = if (here) start else when (val t = readStart(typed)) {
            is Typed.At -> t.point
            is Typed.Ask -> try { look(t.query) } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null }
            Typed.Nothing -> null
        }
        if (from == null) return Field.Start to if (typed.isBlank()) R.string.volta_where else R.string.volta_not_found
        val places = places() ?: return Field.Form to R.string.data_error
        val made = withContext(Dispatchers.Default) { plan(places, from, mode, minutes, most) }
        if (made.stops.isEmpty()) return Field.Form to R.string.volta_none
        start = from
        show(made, emptyMap())
        return null
    }

    private suspend fun places(): List<Place>? {
        app.feed.refresh()
        return app.feed.state.value.list.takeIf { it.isNotEmpty() }
    }

    /** From OpenStreetMap, which gets what was typed and nothing else. At most one a second, as it asks. */
    private suspend fun look(query: String): Point? {
        delay(lastAsked + NOMINATIM_GAP_MS - SystemClock.elapsedRealtime())
        lastAsked = SystemClock.elapsedRealtime()
        val url = nominatimQuery(query, Alerts.english(app))
        return withContext(Dispatchers.IO) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15_000
                c.readTimeout = 20_000
                // Its policy asks each app to say which one it is.
                c.setRequestProperty("User-Agent", "CaboSolto-Android/${BuildConfig.VERSION_NAME} (https://cabosolto.ocarroeletrico.com/)")
                if (c.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${c.responseCode}")
                readNominatim(c.inputStream.use { String(it.readBytes()) })
            } finally {
                c.disconnect()
            }
        }
    }

    // ---- The trip

    private fun show(new: Volta, done: Map<String, Past>) {
        volta = new
        marks = done
        trips++
        keep()
    }

    private fun keep() = app.store.keep(ids?.let { Kept(it, marks) })

    /** The one kept on the phone, when Android has closed the app since: without its start. */
    fun comeBack() {
        val kept = app.store.volta.value
        if (volta == null && !busy && kept != null) open(kept.trip)
    }

    /** From a link, or kept. What was done stays done if it is the same trip. */
    fun open(trip: TripIds) {
        // Also when it is the one in view: another may still be opening.
        stop()
        if (trip == ids) return
        problem = null
        nothingLeft = false
        work {
            val places = places()
            ensureActive()
            if (places == null) {
                problem = Field.Form to R.string.data_error
                return@work
            }
            val opened = resume(places, trip)
            start = null
            here = false
            typed = ""
            if (opened.stops.isEmpty()) {
                clear()
                nothingLeft = true
                return@work
            }
            val kept = app.store.volta.value
            val still = opened.stops.map { it.place.id }.toSet()
            show(opened, if (kept != null && sameTrip(kept.trip, trip, places)) kept.marks.filterKeys { it in still } else emptyMap())
        }
    }

    fun mark(id: String, past: Past?) {
        marks = if (past == null) marks - id else marks + (id to past)
        keep()
    }

    /** Back to the form. */
    fun leave() {
        // A trip still opening would take the place of the form.
        stop()
        clear()
    }

    private fun clear() {
        volta = null
        marks = emptyMap()
        problem = null
        nothingLeft = false
        trips++
        keep()
    }
}
