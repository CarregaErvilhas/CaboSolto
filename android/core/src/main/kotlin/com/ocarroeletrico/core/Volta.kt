package com.ocarroeletrico.core

import java.math.BigDecimal
import java.net.URLEncoder
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// The round trip over places that need a photo or an answer: volta.js in Kotlin. Both are tested on
// ../test/fixtures/trips.json, which has what volta.js answers: change the two together. Distances
// are straight lines times a margin and speeds are averages, so every figure is an estimate.
//
// The start never leaves the phone: it is in no link but the one to the maps app the person chooses.

/** [detour]: the road against the straight line. [stop]: minutes to park or walk up, look and take a photo. */
enum class Mode(val code: String, internal val detour: Double, internal val stop: Int, internal val kmh: (Double) -> Double, internal val travel: String) {
    Foot("foot", 1.3, 3, { 4.5 }, "walking"),
    /** A bicycle or a scooter: faster than walking, slower than traffic. */
    Micro("micro", 1.35, 4, { 14.0 }, "bicycling"),
    /** Short hops are town streets, long ones are mostly main roads. */
    Car("car", 1.4, 6, { km -> if (km < 3) 22.0 else if (km < 10) 35.0 else 60.0 }, "driving");

    internal fun road(a: Point, b: Point) = kmBetween(a, b) * detour
    internal fun minutes(km: Double) = km / kmh(km) * 60
    internal fun dwell(p: Place) = stop + if (p.asks.isEmpty()) 0 else ASK_MINUTES
}

private const val ASK_MINUTES = 2
private const val MAX_CANDIDATES = 400

val TRIP_MINUTES = 15..480
val TRIP_KM = 1.0..300.0
const val TRIP_STOPS = 24

/** A stop, and the way to it from the one before. The first one of a trip with no start has none. */
data class Stop(val place: Place, val legKm: Double?, val legMinutes: Double?, val stopMinutes: Int)

/** [km] and [minutes]: all of it, back to the start. Null without a start. [gone]: stops that need nothing any more. */
data class Volta(
    val mode: Mode, val stops: List<Stop>, val km: Double? = null, val minutes: Double? = null,
    val backKm: Double? = null, val backMinutes: Double? = null, val gone: Int = 0,
)

val Place.at get() = Point(lat, lon)

internal fun kmBetween(a: Point, b: Point): Double {
    fun rad(d: Double) = d * PI / 180
    val (x, y) = sin(rad(b.lat - a.lat) / 2) to sin(rad(b.lon - a.lon) / 2)
    return 2 * 6371 * asin(min(1.0, sqrt(x * x + cos(rad(a.lat)) * cos(rad(b.lat)) * (y * y))))
}

/** What a stop is worth against the time it costs. */
private fun worth(p: Place) = (if (p.photo) 3 else 0) + if (p.asks.isEmpty()) 0 else 2

private class Cost(val km: Double, val minutes: Double)

/**
 * A trip from [start] and back to it, over the places of [readMissions]. At least one of [minutes]
 * and [km] says how much of it. No stops when nothing fits.
 */
fun plan(places: List<Place>, start: Point, mode: Mode, minutes: Int? = null, km: Double? = null, stops: Int = TRIP_STOPS, skip: Set<String> = emptySet()): Volta {
    require(start.lat in -90.0..90.0 && start.lon in -180.0..180.0) { "start" }
    require(minutes == null || minutes in TRIP_MINUTES) { "minutes" }
    require(km == null || km in TRIP_KM) { "km" }
    require(minutes != null || km != null) { "minutes or km" }
    val maxMinutes = minutes?.toDouble() ?: Double.POSITIVE_INFINITY
    val maxKm = km ?: Double.POSITIVE_INFINITY
    val maxStops = stops.coerceIn(1, TRIP_STOPS)

    fun measure(route: List<Place>): Cost {
        var d = 0.0
        var t = 0.0
        var at = start
        for (p in route) {
            val leg = mode.road(at, p.at)
            d += leg
            t += mode.minutes(leg) + mode.dwell(p)
            at = p.at
        }
        val back = mode.road(at, start)
        return Cost(d + back, t + mode.minutes(back))
    }

    val left = places.filter { p -> p.id !in skip && worth(p) > 0 && measure(listOf(p)).let { it.km <= maxKm && it.minutes <= maxMinutes } }
        .map { it to kmBetween(start, it.at) }
        .sortedWith(compareBy({ it.second }, { it.first.id }))
        .take(MAX_CANDIDATES).mapTo(mutableListOf()) { it.first }

    // Adds, one at a time, the place that gives most for the time it adds, where it adds least;
    // then takes out crossings, which may make room for more.
    var route = emptyList<Place>()
    var now = measure(route)
    while (route.size < maxStops) {
        var best: Place? = null
        var where = 0
        var most = 0.0
        for (p in left) for (i in 0..route.size) {
            val before = if (i == 0) start else route[i - 1].at
            val after = if (i == route.size) start else route[i].at
            val (a, b, c) = Triple(mode.road(before, p.at), mode.road(p.at, after), mode.road(before, after))
            val addMinutes = mode.minutes(a) + mode.minutes(b) - mode.minutes(c) + mode.dwell(p)
            if (now.km + (a + b - c) > maxKm || now.minutes + addMinutes > maxMinutes) continue
            val score = worth(p) / max(addMinutes, 0.1)
            if (best == null || score > most) { best = p; where = i; most = score }
        }
        if (best == null) break
        left -= best
        route = uncross(route.subList(0, where) + best + route.subList(where, route.size), ::measure)
        now = measure(route)
    }

    var at = start
    val out = route.map { p ->
        val leg = mode.road(at, p.at)
        at = p.at
        Stop(p, leg, mode.minutes(leg), mode.dwell(p))
    }
    val back = if (out.isEmpty()) 0.0 else mode.road(at, start)
    return Volta(mode, out, now.km, now.minutes, back, if (out.isEmpty()) 0.0 else mode.minutes(back))
}

/** 2-opt by time, never longer in km. */
private fun uncross(route: List<Place>, measure: (List<Place>) -> Cost): List<Place> {
    var best = route
    var cost = measure(best)
    var again = true
    while (again) {
        again = false
        for (i in 0 until best.size - 1) for (j in i + 1 until best.size) {
            val r = best.subList(0, i) + best.subList(i, j + 1).asReversed() + best.subList(j + 1, best.size)
            val c = measure(r)
            if (c.minutes < cost.minutes - 1e-6 && c.km <= cost.km + 1e-6) { best = r; cost = c; again = true }
        }
    }
    return best
}

/** A trip from its ids (a shared link, or the one kept on the phone): no start, so no first leg and no way back. */
fun resume(places: List<Place>, trip: TripIds): Volta {
    val byId = places.associateBy { it.id }
    val wanted = trip.ids.distinct()
    val found = wanted.mapNotNull(byId::get)
    return Volta(trip.mode, found.mapIndexed { i, p ->
        val leg = if (i == 0) null else trip.mode.road(found[i - 1].at, p.at)
        Stop(p, leg, leg?.let(trip.mode::minutes), trip.mode.dwell(p))
    }, gone = wanted.size - found.size)
}

// ---- Links

/** As JavaScript writes a number: 41, and not 41.0. */
private fun number(x: Double) = if (x == floor(x)) "${x.toLong()}" else BigDecimal(x.toString()).toPlainString()

/**
 * The whole trip in Google Maps, in as many links as its limit asks for: nine waypoints. The first
 * one leaves from where the person is, so the start is in none but the last (the way back). Without
 * a start it ends at the last stop.
 */
fun routeLinks(start: Point?, stops: List<Point>, mode: Mode, waypoints: Int = 9): List<String> {
    fun ll(p: Point) = "${number(p.lat)},${number(p.lon)}"
    val points = stops + listOfNotNull(start)
    return points.chunked(waypoints + 1).mapIndexed { i, part ->
        val q = buildList {
            add("api" to "1")
            add("destination" to ll(part.last()))
            add("travelmode" to mode.travel)
            if (i > 0) add("origin" to ll(points[i * (waypoints + 1) - 1]))
            if (part.size > 1) add("waypoints" to part.dropLast(1).joinToString("|", transform = ::ll))
        }
        "https://www.google.com/maps/dir/?" + q.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
    }
}

/** All that a link has of a trip: the stops and the way of travelling, never the start. */
data class TripIds(val mode: Mode, val ids: List<String>)

private val ID = Regex("[A-Za-z0-9_-]{3,64}")
private val TRIP = Regex("#?v1=(foot|micro|car);([A-Za-z0-9_,-]+)")
// A link in a message: some apps write the ";" and the "," in code.
private val SHARED = Regex("#v1=(?:foot|micro|car)(?:;|%3B)(?:[A-Za-z0-9_,-]|%2C)+", RegexOption.IGNORE_CASE)

fun encodeTrip(trip: TripIds): String {
    require(trip.ids.size in 1..TRIP_STOPS && trip.ids.all(ID::matches)) { "stops" }
    return "v1=${trip.mode.code};${trip.ids.joinToString(",")}"
}

fun decodeTrip(hash: String): TripIds? {
    val (mode, ids) = TRIP.matchEntire(hash)?.destructured ?: return null
    val list = ids.split(",").distinct().filter(ID::matches).take(TRIP_STOPS)
    return if (list.isEmpty()) null else TripIds(Mode.entries.first { it.code == mode }, list)
}

/** The trip of a link somewhere in a text, as another app shares it. */
fun sharedTrip(text: String): TripIds? = SHARED.find(text)?.value
    ?.replace("%3B", ";", ignoreCase = true)?.replace("%2C", ",", ignoreCase = true)?.let(::decodeTrip)

fun tripLink(trip: TripIds, english: Boolean) = "https://cabosolto.ocarroeletrico.com/${if (english) "en/" else ""}#${encodeTrip(trip)}"

/** Whether what was done on one trip counts for the other: the same stops, but for those that need nothing any more. */
fun sameTrip(a: TripIds, b: TripIds, places: List<Place>): Boolean {
    val still = places.mapTo(HashSet()) { it.id }
    fun left(t: TripIds) = t.ids.filterTo(HashSet()) { it in still }
    return a.mode == b.mode && left(a) == left(b)
}
