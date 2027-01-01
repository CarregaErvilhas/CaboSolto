package com.ocarroeletrico.cabosolto

import android.content.Context
import androidx.core.content.edit
import com.ocarroeletrico.core.AlertSettings
import com.ocarroeletrico.core.TripIds
import com.ocarroeletrico.core.decodeTrip
import com.ocarroeletrico.core.encodeTrip
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/** What the person chose. [always]: trip mode stays on, and comes back after a restart. [mapMetres]: how far the map shows. [streets]: fetch them, close up. */
data class Settings(val alerts: AlertSettings = AlertSettings(), val car: Boolean = true, val always: Boolean = false, val mapMetres: Int = 5_000, val streets: Boolean = true)

/** An alert as it was given, kept for when the person stops. [asks]: the ids of its questions. */
data class Given(
    val id: String, val name: String, val text: String, val photo: Boolean, val asks: List<String>,
    val lat: Double, val lon: Double, val timeMs: Long,
)

/** What became of a stop. */
enum class Past { Done, Skipped }

/** A trip as it is kept: [marks] by the id of the stop. */
data class Kept(val trip: TripIds, val marks: Map<String, Past> = emptyMap())

/** Everything kept on the phone, and nothing about where the person has been but the alerts. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("cabosolto", Context.MODE_PRIVATE)

    private val drafts = context.getSharedPreferences("answers", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private val _given = MutableStateFlow(readGiven())
    val given: StateFlow<List<Given>> = _given.asStateFlow()

    fun change(f: (Settings) -> Settings) {
        val s = _settings.run { update(f); value }
        prefs.edit {
            putInt("lead", s.alerts.leadSeconds)
            putInt("perHour", s.alerts.maxPerHour ?: 0)
            putInt("repeat", s.alerts.repeatHours)
            putBoolean("photos", s.alerts.photos)
            putBoolean("questions", s.alerts.questions)
            putBoolean("maybes", s.alerts.maybes)
            putBoolean("car", s.car)
            putBoolean("always", s.always)
            putInt("mapMetres", s.mapMetres)
            putBoolean("streets", s.streets)
        }
    }

    fun add(g: Given) {
        _given.update { old -> (listOf(g) + old.filter { it.id != g.id }).take(MAX_GIVEN) }
        writeGiven()
    }

    private val _volta = MutableStateFlow(readVolta())
    /** The last trip, to go on with: its stops and what was done, and never where it starts. */
    val volta: StateFlow<Kept?> = _volta.asStateFlow()

    fun keep(volta: Kept?) {
        _volta.value = volta
        prefs.edit {
            if (volta == null) remove("volta") else putString("volta", JSONObject().put("trip", encodeTrip(volta.trip))
                .put("marks", JSONObject(volta.marks.mapValues { it.value.name })).toString())
        }
    }

    /** Null, too, for one that can't be read: it is only a trip, and the app has to open. */
    private fun readVolta(): Kept? = prefs.getString("volta", null)?.let {
        runCatching {
            val o = JSONObject(it)
            val marks = o.getJSONObject("marks")
            decodeTrip(o.getString("trip"))?.let { trip -> Kept(trip, marks.keys().asSequence().associateWith { id -> Past.valueOf(marks.getString(id)) }) }
        }.getOrNull()
    }

    /** An answer not sent yet, by its question: the phone may close the app while the person signs in. */
    fun draft(id: String): String = drafts.getString(id, "")!!
    fun draft(id: String, text: String) = drafts.edit { if (text.isBlank()) remove(id) else putString(id, text) }

    fun clearGiven() {
        _given.value = emptyList()
        writeGiven()
    }

    /** When each place last alerted. The old ones go: no setting looks that far back. */
    var alerted: Map<String, Long>
        get() = JSONObject(prefs.getString("alerted", "{}")!!).let { o -> o.keys().asSequence().associateWith { o.getLong(it) } }
        set(value) {
            val since = System.currentTimeMillis() - 31 * 24 * 3_600_000L
            prefs.edit { putString("alerted", JSONObject(value.filterValues { it > since }).toString()) }
        }

    private fun readSettings(): Settings {
        val d = AlertSettings()
        return Settings(
            AlertSettings(
                leadSeconds = prefs.getInt("lead", d.leadSeconds),
                maxPerHour = prefs.getInt("perHour", d.maxPerHour ?: 0).takeIf { it > 0 },
                repeatHours = prefs.getInt("repeat", d.repeatHours),
                photos = prefs.getBoolean("photos", d.photos),
                questions = prefs.getBoolean("questions", d.questions),
                maybes = prefs.getBoolean("maybes", d.maybes),
            ),
            car = prefs.getBoolean("car", true),
            always = prefs.getBoolean("always", false),
            // Before 0.6.0 it was kept in whole kilometres.
            mapMetres = prefs.getInt("mapMetres", prefs.getInt("mapKm", 5) * 1000),
            streets = prefs.getBoolean("streets", true),
        )
    }

    private fun readGiven(): List<Given> = JSONArray(prefs.getString("given", "[]")!!).let { a ->
        List(a.length()) { i ->
            a.getJSONObject(i).run {
                Given(getString("id"), getString("name"), getString("text"), getBoolean("photo"),
                    // Those kept by a version before 0.6.0 have none.
                    optJSONArray("asks")?.let { ids -> List(ids.length(), ids::getString) }.orEmpty(),
                    getDouble("lat"), getDouble("lon"), getLong("t"))
            }
        }
    }

    private fun writeGiven() = prefs.edit {
        putString("given", JSONArray(_given.value.map {
            JSONObject().put("id", it.id).put("name", it.name).put("text", it.text).put("photo", it.photo).put("asks", JSONArray(it.asks))
                .put("lat", it.lat).put("lon", it.lon).put("t", it.timeMs)
        }).toString())
    }

    private companion object { const val MAX_GIVEN = 50 }
}
