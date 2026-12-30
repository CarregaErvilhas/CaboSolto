package com.ocarroeletrico.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

data class AlertSettings(
    /** How long before reaching a place the alert should come. */
    val leadSeconds: Int = 60,
    /** Alerts in any 60 minutes; null for no limit. */
    val maxPerHour: Int? = 10,
    /** Hours before the same place may alert again. */
    val repeatHours: Int = 24,
    val photos: Boolean = true,
    val questions: Boolean = true,
    /** Places where there may be no charger at all. */
    val maybes: Boolean = true,
)

data class Fix(
    val lat: Double,
    val lon: Double,
    val speed: Double?,
    val bearing: Double?,
    val accuracy: Double,
    val timeMs: Long,
)

/** [seconds] is null when the person is slow or stopped: the place is simply near. */
data class Alert(val place: Place, val metres: Double, val seconds: Int?, val others: Int)

/** Decides when a place deserves an alert. Everything happens on the phone. */
class AlertEngine(places: List<Place>, alerted: Map<String, Long> = emptyMap()) {
    private val places = places.sortedBy { it.lat }
    private val lats = DoubleArray(this.places.size) { this.places[it].lat }
    private val last = HashMap(alerted)
    // A hub's stations share one time, so each distinct time is one alert.
    private val recent = ArrayDeque(alerted.values.distinct().sorted())

    /** When each place last alerted, to survive between trips. */
    fun alerted(): Map<String, Long> = HashMap(last)

    fun evaluate(fix: Fix, s: AlertSettings): Alert? {
        if (fix.accuracy > MAX_ACCURACY_M) return null
        while (recent.isNotEmpty() && fix.timeMs - recent.first() >= HOUR_MS) recent.removeFirst()
        if (s.maxPerHour != null && recent.size >= s.maxPerHour) return null

        val speed = fix.speed ?: 0.0
        val moving = speed >= MOVING_MPS
        if (moving && fix.bearing == null) return null
        val reach = if (moving) (speed * s.leadSeconds).coerceIn(NEAR_M, MAX_REACH_M) else NEAR_M

        val hit = within(fix.lat, fix.lon, reach)
            .filter { (p, _) -> wanted(p, s) && !cooling(p, fix.timeMs, s) }
            .filter { (p, _) -> !moving || ahead(fix, p, speed) }
            .minByOrNull { it.second } ?: return null

        // A hub has several stations side by side: one alert for all of them.
        val same = within(hit.first.lat, hit.first.lon, SAME_SPOT_M).map { it.first }.filter { wanted(it, s) }
        // The ones still waiting keep their time: the hourly limit is counted from these.
        same.filter { !cooling(it, fix.timeMs, s) }.forEach { last[it.id] = fix.timeMs }
        last[hit.first.id] = fix.timeMs
        recent += fix.timeMs
        return Alert(
            place = hit.first,
            metres = hit.second,
            seconds = if (moving) (hit.second / speed).toInt() else null,
            others = same.count { it.id != hit.first.id },
        )
    }

    /** The places the settings ask for, up to [maxMetres] away, and how far each is: the closest first. */
    fun around(lat: Double, lon: Double, s: AlertSettings, maxMetres: Double): List<Pair<Place, Double>> =
        within(lat, lon, maxMetres).filter { wanted(it.first, s) }.sortedBy { it.second }

    private fun wanted(p: Place, s: AlertSettings) =
        (s.maybes || !p.maybe) && ((s.photos && p.photo) || (s.questions && p.asks.isNotEmpty()))

    private fun cooling(p: Place, now: Long, s: AlertSettings) =
        last[p.id]?.let { now - it < s.repeatHours * HOUR_MS } ?: false

    // In front, and near the line of travel. The further away, the more room for the
    // road to bend; what is a few seconds away is already too late to stop for.
    private fun ahead(fix: Fix, p: Place, speed: Double): Boolean {
        val north = (p.lat - fix.lat) * METRES_PER_DEGREE
        val east = (p.lon - fix.lon) * METRES_PER_DEGREE * cos(Math.toRadians(fix.lat))
        val b = Math.toRadians(fix.bearing!!)
        val along = north * cos(b) + east * sin(b)
        val aside = abs(east * cos(b) - north * sin(b))
        return along >= speed * TOO_LATE_S && aside <= 60 + 0.3 * along
    }

    private fun within(lat: Double, lon: Double, metres: Double): List<Pair<Place, Double>> {
        val dLat = metres / METRES_PER_DEGREE * 1.01
        var i = lats.binarySearch(lat - dLat).let { if (it < 0) -it - 1 else it }
        while (i > 0 && lats[i - 1] >= lat - dLat) i--
        val out = mutableListOf<Pair<Place, Double>>()
        while (i < lats.size && lats[i] <= lat + dLat) {
            val d = metresBetween(lat, lon, places[i].lat, places[i].lon)
            if (d <= metres) out += places[i] to d
            i++
        }
        return out
    }

    companion object {
        const val HOUR_MS = 3_600_000L
        const val MOVING_MPS = 2.5
        const val NEAR_M = 150.0
        private const val MAX_REACH_M = 8_000.0
        private const val MAX_ACCURACY_M = 100.0
        const val SAME_SPOT_M = 100.0
        private const val TOO_LATE_S = 5
    }
}

internal const val METRES_PER_DEGREE = 111_195.0

/** A made-up drive that passes by [target], one fix per second, to try the app at home. */
fun simulatedDrive(target: Place, leadSeconds: Int, kmh: Double = 50.0): List<Fix> {
    val speed = kmh / 3.6
    return (-(leadSeconds + 8)..6).map { t ->
        // Due north, passing 15 m west of the place.
        Fix(
            lat = target.lat + t * speed / METRES_PER_DEGREE,
            lon = target.lon - 15 / (METRES_PER_DEGREE * cos(Math.toRadians(target.lat))),
            speed = speed, bearing = 0.0, accuracy = 5.0,
            timeMs = (t + leadSeconds + 8) * 1000L,
        )
    }
}
