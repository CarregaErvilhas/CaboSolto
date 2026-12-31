package com.ocarroeletrico.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt

/** Postos PT's main roads and towns, from OpenStreetMap: one file for the whole country. */
const val BASE_MAP_URL = "https://postos.ocarroeletrico.com/data/basemap.json"

/** [rank]: 0 city, 1 town, 2 village, 3 suburb. */
class Town(val name: String, val lat: Double, val lon: Double, val rank: Int)

/** [rank]: 0 motorway, 1 trunk, 2 primary, 3 other through roads, 4 streets. [line]: longitude, latitude, longitude, latitude... */
class Road(val rank: Int, val line: DoubleArray, val name: String? = null) {
    private val lons = span(0)
    private val lats = span(1)

    private fun span(first: Int): ClosedRange<Double> {
        var (min, max) = line[first] to line[first]
        for (i in first until line.size step 2) { min = minOf(min, line[i]); max = maxOf(max, line[i]) }
        return min..max
    }

    internal fun touches(lats: ClosedRange<Double>, lons: ClosedRange<Double>) =
        this.lats.start <= lats.endInclusive && this.lats.endInclusive >= lats.start &&
            this.lons.start <= lons.endInclusive && this.lons.endInclusive >= lons.start
}

class BaseMap(val towns: List<Town>, val roads: List<Road>) {
    /**
     * What to draw [metres] around a point. The lines are simplified to about 250 m, so close
     * up they would be beside the real road: better none. Far out, the smaller ones are clutter.
     */
    fun around(lat: Double, lon: Double, metres: Double): BaseMap {
        val dLat = metres / METRES_PER_DEGREE
        val dLon = dLat / cos(Math.toRadians(lat))
        val lats = lat - dLat..lat + dLat
        val lons = lon - dLon..lon + dLon
        val upTo = if (metres < 5_000) -1 else if (metres < 20_000) 2 else 1
        return BaseMap(
            towns.filter { it.lat in lats && it.lon in lons }
                .sortedWith(compareBy({ it.rank }, { metresBetween(lat, lon, it.lat, it.lon) })),
            roads.filter { it.rank <= upTo && it.touches(lats, lons) },
        )
    }

    companion object {
        fun parse(json: String): BaseMap {
            val o = Json.parseToJsonElement(json) as JsonObject
            return BaseMap(
                (o.getValue("places") as JsonArray).map {
                    val (name, lon, lat, rank) = (it as JsonArray).map { v -> v as JsonPrimitive }
                    Town(name.content, lat.double, lon.double, rank.int)
                },
                (o.getValue("roads") as JsonArray).mapNotNull {
                    val (rank, line) = it as JsonArray
                    val points = (line as JsonArray).map { v -> (v as JsonPrimitive).double }.toDoubleArray()
                    if (points.size < 4 || points.size % 2 != 0) null else Road((rank as JsonPrimitive).int, points)
                },
            )
        }
    }
}

/** Metres east and north of a point. Flat, which is near enough as far as the map shows. */
class Centre(val lat: Double, val lon: Double) {
    private val perLon = METRES_PER_DEGREE * cos(Math.toRadians(lat))
    fun east(lon: Double) = (lon - this.lon) * perLon
    fun north(lat: Double) = (lat - this.lat) * METRES_PER_DEGREE

    /** 0 north, 1 north-east, 2 east... 7 north-west. */
    fun compass(lat: Double, lon: Double) = (Math.toDegrees(atan2(east(lon), north(lat))) / 45).roundToInt().mod(8)
}

/**
 * The radius to settle on when the fingers let go, [zoom] times closer than [from]: the nearest
 * of [radii] by proportion. A clear pinch always moves at least one step, however far the next is.
 */
fun radiusAfter(from: Int, zoom: Double, radii: List<Int>): Int {
    val nearest = radii.minBy { abs(ln(it * zoom / from)) }
    if (nearest != from) return nearest
    return when {
        zoom >= CLEAR_PINCH -> radii.lastOrNull { it < from }
        zoom <= 1 / CLEAR_PINCH -> radii.firstOrNull { it > from }
        else -> null
    } ?: from
}

private const val CLEAR_PINCH = 1.2
