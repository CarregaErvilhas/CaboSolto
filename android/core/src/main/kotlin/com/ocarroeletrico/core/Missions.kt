package com.ocarroeletrico.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

const val MISSIONS_URL = "https://olhaoposto.ocarroeletrico.com/api/v1/missions"

/** The shape of the list this reads. */
private const val VERSION = 1

/** A text of the list, in both languages: the app never has one of its own. */
data class Words(val pt: String, val en: String) {
    fun of(language: String) = if (language == "pt") pt else en
}

/** Whose note a question is: show the name next to it. */
data class Credit(val name: String, val url: String)

/** An open question about a place. No [credit]: it comes from OpenStreetMap. */
data class Ask(val id: String, val text: List<String>, val hints: List<Words> = emptyList(), val credit: Credit? = null)

/** A place worth a visit. [photo]: one is wanted. [maybe]: there may be no charger there. */
data class Place(
    val id: String,
    val lat: Double,
    val lon: Double,
    val name: Words,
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

private fun JsonObject.value(key: String) = requireNotNull(get(key) as? JsonPrimitive) { key }
private fun JsonObject.text(key: String) = value(key).also { require(it.isString && it.content.isNotEmpty()) { key } }.content
private fun JsonObject.flag(key: String) = key in this && value(key).boolean
private fun JsonObject.list(key: String): JsonArray = get(key)?.let { requireNotNull(it as? JsonArray) { key } } ?: JsonArray(emptyList())

private fun words(e: JsonElement?): Words = when (e) {
    is JsonObject -> Words(e.text("pt"), e.text("en"))
    is JsonPrimitive -> e.content.let { require(e.isString && it.isNotEmpty()) { "name" }; Words(it, it) }
    else -> throw IllegalArgumentException("name")
}

/**
 * olh'o'posto's list, as `readMissions()` in volta.js reads it: every place in it, with its names
 * and texts as they come. Nothing is left out, joined or renamed here: a new rule goes in that list.
 *
 * Throws when the file is not what this reads: the caller may still have a good copy.
 */
fun readMissions(json: String): List<Place> {
    val file = requireNotNull(Json.parseToJsonElement(json) as? JsonObject) { "missions" }
    require(file.value("v").int == VERSION) { "v" }
    val credit = (file["credit"] as? JsonObject)?.let { Credit(it.text("name"), it.text("url")) }
    val hints = file.list("hints").map(::words)
    require("places" in file) { "places" }
    return file.list("places").map { e ->
        val p = requireNotNull(e as? JsonObject) { "place" }
        val lat = p.value("lat").double
        val lon = p.value("lon").double
        require(abs(lat) <= 90 && abs(lon) <= 180) { "place" }
        Place(
            p.text("id"), lat, lon, words(p["name"]), p.flag("photo"), p.flag("maybe"),
            p.list("asks").map { a ->
                val ask = requireNotNull(a as? JsonObject) { "ask" }
                val text = ask.list("text").map { q ->
                    (q as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotEmpty() }?.content ?: throw IllegalArgumentException("text")
                }
                require(text.isNotEmpty()) { "text" }
                Ask(
                    ask.text("id"), text,
                    ask.list("hints").map { requireNotNull((it as? JsonPrimitive)?.let { i -> hints.getOrNull(i.int) }) { "hint" } },
                    if (ask.flag("lead")) requireNotNull(credit) { "credit" } else null,
                )
            },
        )
    }
}

/** The same addresses as `sendLinks()` in volta.js. */
data class Links(val page: String, val photo: String)

/** Where each question is answered, by the [ids] of a place's asks: `answers` of `sendLinks()`. */
fun answerLinks(ids: List<String>, english: Boolean): List<String> = ids.map { linksFor(it, english).page + "#por-confirmar" }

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
