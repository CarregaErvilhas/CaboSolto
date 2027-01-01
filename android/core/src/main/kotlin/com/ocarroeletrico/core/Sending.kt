package com.ocarroeletrico.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.put
import java.net.URLEncoder
import java.util.Locale

// Sending photos to olh'o'posto: the same steps, limits and answers as its upload page (drafts.js,
// place.js and queue.js there). When one changes, change the other.

data class Point(val lat: Double, val lon: Double)

fun metresBetween(a: Point, b: Point) = metresBetween(a.lat, a.lon, b.lat, b.lon)

/** A station, or the place around it: a car park, a shopping centre, a service area. */
enum class Kind(val path: String) { Station("stations"), Location("locations") }

data class Socket(val n: Int, val code: String?, val evse: String?, val connector: String?, val kw: Double?, val photo: Boolean)

/** A published photo of the place. [thumb]: where a small copy is. */
data class Shot(val id: String, val thumb: String, val main: Boolean)

data class Neighbour(val id: String, val operator: String?, val photo: Boolean)

/** A location next to another: the whole it is part of, or one of its parts. */
data class Area(val id: String, val name: String?, val floor: String?, val photo: Boolean)

/** Where a photo goes, and what is already there. [carrier]: the station a location's photos are sent with. */
data class Spot(
    val kind: Kind, val id: String, val name: String?, val at: Point,
    val operator: String? = null, val municipality: String? = null, val hub: Boolean = false, val floor: String? = null,
    val sockets: List<Socket> = emptyList(), val shots: List<Shot> = emptyList(),
    val partOf: Area? = null, val areas: List<Area> = emptyList(), val stations: List<Neighbour> = emptyList(),
    val carrier: String? = null,
)

/** A result of a search. [metres]: from where the person or the photo is, when known. */
data class Found(
    val kind: Kind, val id: String, val name: String?, val detail: String, val hub: Boolean,
    val building: Boolean, val unconfirmed: Boolean, val at: Point, val nearest: Neighbour? = null, val metres: Double? = null,
)

private fun JsonObject.str(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
private fun JsonObject.num(key: String) = (get(key) as? JsonPrimitive)?.doubleOrNull
private fun JsonObject.obj(key: String) = get(key) as? JsonObject
private fun JsonObject.objs(key: String) = (get(key) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
private fun JsonObject.point() = Point(requireNotNull(num("lat")) { "lat" }, requireNotNull(num("lon")) { "lon" })
private fun JsonObject.id() = requireNotNull(str("id")) { "id" }
private fun parse(json: String) = requireNotNull(Json.parseToJsonElement(json) as? JsonObject) { "answer" }
private fun JsonObject.area() = Area(id(), str("name"), str("floor"), obj("photo") != null)

/** The main ones first, each once: a socket's main photo is often the station's too. */
private fun shots(body: JsonObject): List<Shot> {
    val mains = (listOf(body.obj("photo")) + body.objs("points").map { it.obj("photo") }).mapNotNull { m ->
        val id = m?.run { str("photoId") ?: str("target") } ?: return@mapNotNull null
        val url = m.obj("sizes")?.obj("thumb")?.str("url") ?: return@mapNotNull null
        Shot(id, url + m.str("photoId")?.let { "?v=" + URLEncoder.encode(it, "UTF-8") }.orEmpty(), true)
    }
    val others = body.objs("photos").mapNotNull { p -> p.str("thumb")?.let { Shot(p.id(), it, false) } }
    return (mains + others).distinctBy { it.id }
}

fun readStation(json: String): Spot = parse(json).let { b ->
    Spot(
        Kind.Station, b.id(), b.str("name"), b.point(), b.obj("operator")?.str("name"), b.str("municipality"),
        // Numbered as on the station's page, where every socket counts.
        sockets = b.objs("points").mapIndexed { i, p ->
            Socket(i + 1, p.str("compact"), p.str("evse"), p.str("connector"), p.num("kw"), p.obj("photo") != null)
        },
        shots = shots(b), partOf = b.obj("location")?.area(),
    )
}

/** Null when no photo can go there: it is gone, or has no stations. [near]: its station to send with, when known. */
fun readLocation(json: String, near: String? = null): Spot? {
    val b = parse(json)
    val stations = b.objs("stations")
    if (b.str("status") != "active" || stations.isEmpty()) return null
    val carrier = stations.find { it.str("id") == near } ?: stations.find { it.str("status") == "active" } ?: stations[0]
    return Spot(
        Kind.Location, b.id(), b.str("name") ?: b.str("address"), b.point(), municipality = b.str("municipality"),
        hub = b.str("level") == "hub", floor = b.str("floor"), shots = shots(b), partOf = b.obj("hub")?.area(),
        areas = b.objs("stationAreas").map { it.area() },
        stations = stations.map { Neighbour(it.id(), it.str("operator"), (it["hasPhoto"] as? JsonPrimitive)?.booleanOrNull == true) },
        carrier = carrier.id(),
    )
}

/** The answer to a search, nearest to [from] first; without it, in the order it came. */
fun readFound(json: String, kind: Kind, from: Point?): List<Found> {
    val rows = parse(json).objs("results").map { r ->
        val near = r.obj("nearest")
        val detail = if (kind == Kind.Station) listOf(r.str("name"), r.obj("operator")?.str("name"), r.str("municipality"))
        else listOf(r.obj("hub")?.str("name"), r.str("address").takeIf { r.str("name") != null }, r.str("municipality"))
        Found(
            kind, r.id(), r.str("name") ?: r.str("address").takeIf { kind == Kind.Location }, detail.filterNotNull().joinToString(" · "),
            r.str("level") == "hub", r.str("lifecycle") == "construction", r.str("lifecycle") == "unconfirmed",
            r.point(), near?.let { Neighbour(it.id(), null, false) },
            // A location is as far as its nearest station.
            from?.let { metresBetween(it, (near ?: r).point()) },
        )
    }
    // A shopping centre has a location on each floor, all with its name.
    val named = rows.map { r ->
        if (kind == Kind.Station || rows.count { it.name == r.name } < 2) r else r.copy(detail = listOf(r.detail, r.id).filter { it.isNotEmpty() }.joinToString(" · "))
    }
    return if (from == null) named else named.sortedBy { it.metres }
}

const val NEAR_METRES = 500
/** Farther than this from its station, a photo was most likely taken somewhere else. */
const val FAR_METRES = 300

/** About 100 m: all that a search near a [point] says of it. */
fun nearQuery(point: Point, limit: Int = 10) =
    String.format(Locale.ROOT, "lat=%.3f&lon=%.3f&radius=%d&limit=%d", point.lat, point.lon, NEAR_METRES, limit)

fun textQuery(q: String) = "q=${URLEncoder.encode(q, "UTF-8")}&limit=10"

enum class Category { Station, Socket, Plate, Location }
enum class Part(val code: String) { Overview("overview"), Entrance("entrance"), Signs("signs") }

/** What a photo still needs, in the order it is asked. */
enum class Need { Open, Place, Category, Socket, Faces, Privacy }

/** What the person has done to one photo. */
data class Draft(
    val spot: Spot? = null, val category: Category? = null, val socket: String? = null, val part: Part = Part.Overview,
    val zones: List<Zone> = emptyList(), val searched: Boolean = false, val noPeople: Boolean = false,
) {
    /** With another place. A location is a category of its own, and a socket belongs to its station. */
    fun at(spot: Spot?) = if (spot == this.spot) this else copy(
        spot = spot, socket = null,
        category = if (spot?.kind == Kind.Location) Category.Location else category.takeIf { it != Category.Location },
    )

    /** With other areas. Anything that shows again asks for "no people" again. */
    fun with(zones: List<Zone>): Draft {
        val hidden = zones.filter { it.on }.map { it.box }
        return copy(zones = zones, noPeople = noPeople && this.zones.filter { it.on }.all { it.box in hidden })
    }
}

fun missing(d: Draft?): Need? = when {
    d == null -> Need.Open // Nobody has looked at it.
    d.spot == null -> Need.Place
    d.category == null -> Need.Category
    d.category == Category.Socket && d.socket == null -> Need.Socket
    !d.searched -> Need.Faces
    else -> if (d.noPeople) null else Need.Privacy
}

enum class Previous { Keep, Offer }

/**
 * What a new photo does with the place of the one before. Its position says it was taken there:
 * the place comes chosen. No position: nothing says where, so it is only offered. Elsewhere: neither.
 */
fun previousPlace(last: Spot?, photo: Point?): Previous? = when {
    last == null -> null
    photo == null -> Previous.Offer
    metresBetween(photo, last.at) < NEAR_METRES -> Previous.Keep
    else -> null
}

/** How far the photo was taken from its place, when that is too far to be right. */
fun tooFar(spot: Spot?, photo: Point?): Double? =
    if (spot == null || photo == null) null
    else metresBetween(photo, spot.at).takeIf { it > if (spot.kind == Kind.Location) NEAR_METRES else FAR_METRES }

/** The station a location's photo is sent with: its nearest to the photo, of those [near] it, else its own choice. */
fun carrierFor(spot: Spot, near: List<Found>): String? =
    near.firstOrNull { f -> spot.stations.any { it.id == f.id } }?.id ?: spot.carrier

/** The `meta` of `POST /photos`. [large]: what the server answered to the larger file. */
fun metaFor(d: Draft, photo: PhotoMeta, licence: Boolean, carrier: String?, large: String?): String {
    val spot = requireNotNull(d.spot)
    val local = spot.kind == Kind.Location
    val station = if (local) carrier else spot.id
    return buildJsonObject {
        put("station", station)
        put("target", if (d.category == Category.Socket) d.socket else station)
        put("kind", if (d.category == Category.Plate) "plate" else "photo")
        put("location", if (local) spot.id else null)
        put("part", if (local) d.part.code else null)
        put("license", licence)
        put("no_people", d.noPeople)
        put("taken_at", photo.takenAt)
        put("exif_lat", photo.lat?.let(::JsonPrimitive) ?: JsonNull)
        put("exif_lon", photo.lon?.let(::JsonPrimitive) ?: JsonNull)
        put("large", large)
    }.toString()
}

/** Why a photo did not go. [stops]: the next one would get the same answer, so the rest wait. */
enum class Refusal(val stops: Boolean = false) {
    Closed(true), SignIn(true), DailyLimit(true), TooFast(true), Unavailable(true), Failed(true),
    Duplicate, BadTarget, Other, Unreadable, NotMade,
}

/** The server failing is never the photo's fault, whatever the answer says. */
fun refusal(status: Int, code: String?): Refusal = when (code) {
    "uploads_closed" -> Refusal.Closed
    "sign_in_required", "missing_scope" -> Refusal.SignIn
    "daily_limit" -> Refusal.DailyLimit
    "too_fast" -> Refusal.TooFast
    "unavailable" -> Refusal.Unavailable
    "upload_failed", "bad_large" -> Refusal.Failed
    else -> when {
        status == 401 -> Refusal.SignIn
        status == 429 -> Refusal.TooFast
        status == 503 -> Refusal.Unavailable
        status >= 500 -> Refusal.Failed
        code == "duplicate" -> Refusal.Duplicate
        code == "bad_target" -> Refusal.BadTarget
        else -> Refusal.Other
    }
}

/** A field of a JSON answer, or null for anything else. */
fun answerField(json: String, key: String): String? = runCatching { parse(json).str(key) }.getOrNull()
