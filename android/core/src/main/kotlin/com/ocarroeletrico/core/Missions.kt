package com.ocarroeletrico.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

const val SITES_URL = "https://olhaoposto.ocarroeletrico.com/api/v1/sites"
const val CONFIRM_URL = "https://postos.ocarroeletrico.com/data/confirmar.json"

/** An open question about a place. [lead]: it comes from Alexandre Moleiro's uMap, credit it. */
data class Ask(val id: String, val text: List<String>, val lead: Boolean, val hints: List<Hint> = emptyList())

/** What to tell whoever answers. The text comes with the questions file, never from the app. */
data class Hint(val pt: String, val en: String)

/** A place worth a visit. [maybe]: there may be no charger there. */
data class Place(
    val id: String,
    val lat: Double,
    val lon: Double,
    val name: String?,
    val city: String?,
    val photo: Boolean,
    val maybe: Boolean,
    val asks: List<Ask>,
)

fun metresBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val h = sin(Math.toRadians(lat2 - lat1) / 2).let { it * it } +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
        sin(Math.toRadians(lon2 - lon1) / 2).let { it * it }
    return 2 * 6_371_000 * asin(min(1.0, sqrt(h)))
}

/** Nobody is sent to a charger only for customers, or a private one. */
private val CLOSED = setOf("customers", "private")

private val CODE = Regex("^(?:MOBI-)?[A-Z]{3}-\\d{4,5}$", RegexOption.IGNORE_CASE)
private val MARKS = Regex("[\\u0300-\\u036f]")
private val NOT_WORD = Regex("[^a-z0-9]+")

private fun norm(s: String?): String =
    if (s == null) "" else Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(MARKS, "").lowercase().replace(NOT_WORD, " ").trim()

private fun JsonElement?.text(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.ifEmpty { null }

private fun JsonElement?.number(): Double? =
    (this as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

/** What `!!x` says in JavaScript. */
private fun truthy(e: JsonElement?): Boolean = when {
    e == null || e is JsonNull -> false
    e !is JsonPrimitive -> true
    e.isString -> e.content.isNotEmpty()
    else -> e.booleanOrNull ?: (e.doubleOrNull != 0.0)
}

/** A file without its list is not what it was: better the last good copy than an empty one. */
private fun listIn(json: JsonElement, name: String): JsonArray =
    requireNotNull((json as? JsonObject)?.get(name) as? JsonArray) { name }

private fun isPoint(lat: Double?, lon: Double?) =
    lat != null && lon != null && abs(lat) <= 90 && abs(lon) <= 180

/**
 * The same merge as `missions()` in CaboSolto's volta.js, which stays the reference:
 * ParityTest compares the two. It leaves out only what old shared links need.
 *
 * Throws when a file has rows and none can be read: the caller may still have a good copy.
 */
fun missions(sitesJson: String, confirmJson: String?): List<Place> {
    class Draft(
        val id: String, val lat: Double, val lon: Double, var name: String?, var city: String?,
        val photo: Boolean, val maybe: Boolean, var rank: Int, val asks: MutableList<Ask> = mutableListOf(),
    )

    val all = mutableListOf<Draft>()
    val byId = HashMap<String, Draft>()
    val grid = HashMap<Pair<Int, Int>, MutableList<Draft>>()
    fun cell(lat: Double, lon: Double) = floor(lat * 1000).toInt() to floor(lon * 1000).toInt()
    fun put(d: Draft) = d.also {
        all += it
        byId[it.id] = it
        grid.getOrPut(cell(it.lat, it.lon)) { mutableListOf() } += it
    }

    // A question this close to a station is asked there, unless another is nearly as close.
    fun nearest(lat: Double, lon: Double): Draft? {
        val (y, x) = cell(lat, lon)
        val near = (-1..1).flatMap { i -> (-1..1).flatMap { j -> grid[y + i to x + j].orEmpty() } }
            .map { metresBetween(lat, lon, it.lat, it.lon) to it }
            .filter { it.first <= 60 }
            .sortedWith(compareBy({ it.first }, { it.second.id }))
        return when {
            near.isEmpty() || near[0].first > 20 -> null
            near.size > 1 && near[1].first < near[0].first * 2 -> null
            else -> near[0].second
        }
    }

    val confirm = confirmJson?.let(Json::parseToJsonElement)
    val asked = confirm?.let { listIn(it, "rows") } ?: JsonArray(emptyList())
    val told = (confirm as? JsonObject)?.get("hints") as? JsonObject
    fun hintsOf(tasks: JsonElement?) = (tasks as? JsonArray).orEmpty().mapNotNull { k ->
        val h = k.text()?.let { told?.get(it) } as? JsonObject
        Hint(h?.get("pt").text() ?: return@mapNotNull null, h?.get("en").text() ?: return@mapNotNull null)
    }.distinct()
    val readable = asked.filterIsInstance<JsonObject>()
        .filter { isPoint(it["lat"].number(), it["lon"].number()) && it["raw"] is JsonArray }
    require(asked.isEmpty() || readable.isNotEmpty()) { "rows" }
    val rows = readable.filter { (it["access"] as? JsonPrimitive)?.content !in CLOSED }
    // Someone has been there and found nothing.
    fun isEmpty(r: JsonObject) = (r["lead"] as? JsonObject)?.get("found").text() == "empty"
    val empty = readable.filter(::isEmpty).mapNotNull { it["oop"].text() }.toSet()

    val list = listIn(Json.parseToJsonElement(sitesJson), "sites")
    var read = 0
    for (s in list) {
        if (s !is JsonArray) continue
        val id = s.getOrNull(0).text() ?: continue
        val lat = s.getOrNull(1).number()
        val lon = s.getOrNull(2).number()
        if (!isPoint(lat, lon)) continue
        read++
        val hasPhoto = truthy(s.getOrNull(4))
        val maybe = s.getOrNull(6).text() == "unconfirmed"
        if (maybe && id in empty) continue
        val name = s.getOrNull(5).text()
        put(Draft(id, lat!!, lon!!, name, null, !hasPhoto, maybe, if (name != null && !CODE.matches(name)) 3 else 0))
    }
    require(list.isEmpty() || read > 0) { "sites" }

    for (r in rows) {
        val oop = r["oop"].text() ?: continue
        val text = (r["raw"] as JsonArray).mapNotNull { it.text() }
        if (text.isEmpty() || isEmpty(r)) continue
        val lat = r["lat"].number()!!
        val lon = r["lon"].number()!!
        val lead = r["lead"] as? JsonObject
        val place = byId[oop] ?: nearest(lat, lon) ?: put(Draft(oop, lat, lon, null, null, false, lead != null, 0))

        if (place.city == null) place.city = r["city"].text()
        val nCity = norm(place.city)
        fun notCity(s: String?) = s != null && (nCity.isEmpty() || norm(s) != nCity)
        if (place.name != null && nCity.isNotEmpty() && norm(place.name) == nCity) {
            place.name = null
            place.rank = 0
        }
        val rowName = r["name"].text()?.takeIf { !CODE.matches(it) && notCity(it) }
        val leadPlace = lead?.get("place").text()?.takeIf(::notCity)
        val address = r["address"].text()
        val operator = r["op"].text()
        val (candidate, rank) = when {
            rowName != null || leadPlace != null -> (rowName ?: leadPlace) to 3
            address != null && notCity(address) ->
                (if (place.city != null && !(nCity.isNotEmpty() && " ${norm(address)} ".contains(" $nCity ")))
                    "$address, ${place.city}" else address) to 2
            operator != null -> listOfNotNull(operator, place.city).joinToString(", ") to 1
            else -> null to 0
        }
        if (candidate != null && rank > place.rank) {
            place.name = candidate
            place.rank = rank
        }
        place.asks += Ask(oop, text, lead != null, hintsOf(r["tasks"]))
    }
    return all.filter { it.photo || it.asks.isNotEmpty() }
        .map { Place(it.id, it.lat, it.lon, it.name, it.city, it.photo, it.maybe, it.asks.toList()) }
}

/** The same addresses as `sendLinks()` in volta.js. */
data class Links(val page: String, val photo: String)

fun linksFor(id: String, english: Boolean): Links {
    val base = "https://olhaoposto.ocarroeletrico.com" + if (english) "/en" else ""
    val location = id.startsWith("HUB-") || id.startsWith("EST-")
    val safe = java.net.URLEncoder.encode(id, "UTF-8")
    val folder = when {
        location -> if (english) "locations" else "locais"
        else -> if (english) "stations" else "postos"
    }
    return Links(
        page = "$base/$folder/$safe",
        photo = "$base/${if (english) "upload" else "enviar"}?${if (location) "local" else "posto"}=$safe",
    )
}
