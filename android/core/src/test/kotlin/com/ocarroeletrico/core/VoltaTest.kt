package com.ocarroeletrico.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** On ../../test/fixtures/trips.json, with what the site answers to each: test/trips.test.mjs checks that it still does. */
class VoltaTest {
    private val file = Json.parseToJsonElement(File("../../test/fixtures/trips.json").readText()).jsonObject
    private val places = readMissions("""{"v":1,"places":${file["places"]}}""")

    private fun each(part: String, test: (ask: JsonElement, answer: JsonElement) -> Unit) =
        file[part]!!.jsonArray.also { assertTrue(part, it.size > 2) }.forEach { row -> row.jsonObject.let { test(it["ask"]!!, it["answer"]!!) } }

    private fun JsonObject.number(key: String) = this[key]?.jsonPrimitive?.doubleOrNull
    private fun JsonObject.mode() = Mode.entries.first { it.code == this["mode"]!!.jsonPrimitive.content }
    private fun JsonElement?.point() = (this as? JsonObject)?.let { Point(it.number("lat")!!, it.number("lon")!!) }
    private fun JsonElement?.texts() = (this as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()

    private fun same(what: String, expected: Double?, got: Double?) =
        if (expected == null) assertNull(what, got) else assertEquals(what, expected, got!!, 1e-5)

    private fun same(ask: JsonElement, answer: JsonObject, got: Volta) {
        val stops = answer["stops"]!!.jsonArray.map { it.jsonArray }
        assertEquals("$ask", stops.map { it[0].jsonPrimitive.content }, got.stops.map { it.place.id })
        for ((expected, stop) in stops.zip(got.stops)) {
            same("$ask ${stop.place.id}", expected[1].jsonPrimitive.doubleOrNull, stop.legKm)
            same("$ask ${stop.place.id}", expected[2].jsonPrimitive.doubleOrNull, stop.legMinutes)
            assertEquals(expected[3].jsonPrimitive.int, stop.stopMinutes)
        }
        same("$ask km", answer.number("km"), got.km)
        same("$ask minutes", answer.number("minutes"), got.minutes)
        same("$ask backKm", answer.number("backKm"), got.backKm)
        same("$ask backMinutes", answer.number("backMinutes"), got.backMinutes)
    }

    @Test fun `plans the same trips as volta js`() = each("plans") { ask, answer ->
        val o = ask.jsonObject
        same(ask, answer.jsonObject, plan(
            places, o["start"].point()!!, o.mode(), o.number("minutes")?.toInt(), o.number("km"), o.number("stops")?.toInt() ?: TRIP_STOPS, o["skip"].texts().toSet(),
        ))
    }

    @Test fun `opens the same trips as volta js`() = each("resumes") { ask, answer ->
        val got = resume(places, TripIds(ask.jsonObject.mode(), ask.jsonObject["ids"].texts()))
        same(ask, answer.jsonObject, got)
        assertEquals(answer.jsonObject["gone"]!!.jsonPrimitive.int, got.gone)
    }

    @Test fun `gives Google Maps the same links as volta js`() = each("routes") { ask, answer ->
        assertEquals(answer.texts(), routeLinks(ask.jsonObject["start"].point(), ask.jsonObject["stops"]!!.jsonArray.map { it.point()!! }, ask.jsonObject.mode()))
    }

    @Test fun `reads and writes the same shared links as volta js`() = each("hashes") { ask, answer ->
        val got = decodeTrip(ask.jsonPrimitive.content)
        if (answer is JsonNull) assertNull("$ask", got)
        else {
            val expected = answer.jsonObject
            assertEquals(TripIds(expected.mode(), expected["ids"].texts()), got)
            assertEquals(expected["link"]!!.jsonPrimitive.content, encodeTrip(got!!))
        }
    }

    @Test fun `reads a start as the site's form does`() = each("typed") { ask, answer ->
        val text = ask.jsonPrimitive.content
        val expected = answer.point()?.let(Typed::At) ?: if (answer.jsonPrimitive.contentOrNull == "ask") Typed.Ask(text.trim()) else Typed.Nothing
        assertEquals(text, expected, readStart(text))
    }

    @Test fun `refuses what it cannot plan, and links that it cannot write`() {
        val start = Point(41.0, -8.0)
        for (bad in listOf<() -> Unit>(
            { plan(places, start, Mode.Car) }, { plan(places, start, Mode.Car, minutes = 5) }, { plan(places, start, Mode.Car, km = 9999.0) },
            { plan(places, start, Mode.Car, km = Double.NaN) }, { plan(places, Point(Double.NaN, 0.0), Mode.Car, minutes = 60) },
            { encodeTrip(TripIds(Mode.Car, emptyList())) }, { encodeTrip(TripIds(Mode.Car, listOf("<b>"))) }, { encodeTrip(TripIds(Mode.Car, List(TRIP_STOPS + 1) { "OSM-n$it" })) },
        )) assertThrows(IllegalArgumentException::class.java) { bad() }
    }

    @Test fun `finds a shared trip in whatever text it comes in`() {
        val trip = TripIds(Mode.Foot, listOf("HUB-w1", "OSM-n2"))
        assertEquals("https://cabosolto.ocarroeletrico.com/en/#v1=foot;HUB-w1,OSM-n2", tripLink(trip, english = true))
        for (text in listOf(
            tripLink(trip, english = false), "Cabo Solto\n${tripLink(trip, english = true)}\nVens?",
            "https://cabosolto.ocarroeletrico.com/#v1=foot%3BHUB-w1%2COSM-n2", "(https://cabosolto.ocarroeletrico.com/#v1=foot;HUB-w1,OSM-n2).",
        )) assertEquals(text, trip, sharedTrip(text))
        for (text in listOf("", "https://cabosolto.ocarroeletrico.com/", "v1=foot;HUB-w1", "#v1=foot;")) assertNull(text, sharedTrip(text))
        // Any app can send a text, as long as it likes.
        for (comma in listOf(",", "%2C")) assertEquals(listOf("OSM-n1"), sharedTrip("#v1=foot;" + "OSM-n1$comma".repeat(50_000))?.ids)
    }

    @Test fun `what was done counts for the same stops, and not for a trip that shares some`() {
        val (a, b, c) = places.map { it.id }
        fun trip(vararg ids: String) = TripIds(Mode.Foot, ids.toList())
        assertTrue(sameTrip(trip(a, b), trip(b, a), places))
        assertTrue(sameTrip(trip(a, b, "GONE-1"), trip(a, b), places))
        assertTrue(!sameTrip(trip(a, b, c), trip(a, b), places))
        assertTrue(!sameTrip(trip(a, b), TripIds(Mode.Car, listOf(a, b)), places))
    }

    @Test fun `reads what Nominatim found`() {
        assertEquals(Point(41.1, -8.6), readNominatim("""[{"lat":"41.1","lon":"-8.6","display_name":"Porto"}]"""))
        for (none in listOf("[]", "{}", """[{"lat":"x","lon":"1"}]""")) assertNull(none, readNominatim(none))
        assertEquals("$NOMINATIM/search?format=jsonv2&limit=1&countrycodes=pt&accept-language=pt-PT&q=Rua+A%2C+1", nominatimQuery("Rua A, 1", english = false))
    }

    /** What the server learns must not depend on where in its blocks the trip is, nor on how wide it is. */
    @Test fun `asks for whole blocks that the trip touches, and for no others`() {
        fun blocks(vararg points: Point, metres: Double) = Streets.tiles(Bounds.of(points.toList()), metres).map { it.block }.toSet()
        val block = Streets.tiles(41.157, -8.579, 1.0).single().block
        val n = (1 shl 11).toDouble()
        val (west, east) = (block.x / n * 360 - 180) to ((block.x + 1) / n * 360 - 180)
        for (lon in listOf(west + 1e-4, (west + east) / 2, east - 1e-4)) for (metres in listOf(300.0, 3_000.0, 12_000.0)) {
            assertEquals(setOf(block), blocks(Point(41.157, lon), Point(41.158, lon), metres = metres))
        }
        assertEquals(setOf(block), blocks(Point(41.157, west + 1e-4), Point(41.157, east - 1e-4), metres = 9_000.0))
        assertEquals(setOf(block, Block(block.x + 1, block.y)), blocks(Point(41.157, east - 1e-4), Point(41.157, east + 1e-4), metres = 300.0))
        assertEquals(emptySet<Block>(), blocks(Point(41.157, -8.579), Point(40.6, -8.0), metres = 60_000.0))
    }
}
