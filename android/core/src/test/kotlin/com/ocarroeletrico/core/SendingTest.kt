package com.ocarroeletrico.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SendingTest {
    private val station = Spot(Kind.Station, "EZC-AMD-00051", null, Point(38.7879, -9.2268))
    private val hub = Spot(Kind.Location, "HUB-w1", "Parque", Point(38.75, -9.18), stations = listOf(Neighbour("A-1", null, false), Neighbour("B-2", null, true)), carrier = "A-1")
    private val face = Zone(Box(0.1f, 0.1f, 0.1f, 0.1f), auto = Target.Face)

    @Test fun `reads a station with its sockets, photos and location`() {
        val s = readStation("""{"id":"X-1","name":null,"operator":{"id":"O","name":"Op"},"municipality":"Lisboa","lat":38.7,"lon":-9.1,
            "location":{"id":"HUB-w1","name":"Parque","photo":null},
            "photo":{"photoId":"p1","target":"X-1","sizes":{"thumb":{"url":"https://pictures/X-1.thumb.jpg"}}},
            "photos":[{"id":"p2","thumb":"https://pano/p2"},{"id":"p1","thumb":"https://pano/p1"}],
            "points":[{"evse":"PT*X*1","compact":"PTX1","connector":"T2","kw":22,"photo":{"photoId":"p1","sizes":{"thumb":{"url":"u"}}}},
                      {"evse":null,"compact":null,"connector":"CCS","kw":null,"photo":null}]}""")
        assertEquals("Op", s.operator)
        assertEquals(listOf(Socket(1, "PTX1", "PT*X*1", "T2", 22.0, true), Socket(2, null, null, "CCS", null, false)), s.sockets)
        assertEquals(listOf(Shot("p1", "https://pictures/X-1.thumb.jpg?v=p1", true), Shot("p2", "https://pano/p2", false)), s.shots)
        assertEquals(Area("HUB-w1", "Parque", null, false), s.partOf)
    }

    @Test fun `a location sends with the station nearest to the person, and takes no photo once gone`() {
        fun body(status: String, stations: String) = """{"id":"HUB-w1","level":"hub","name":null,"address":"Rua A","status":"$status","lat":1,"lon":2,"hub":null,
            "stationAreas":[{"id":"EST-w2","name":"Norte","floor":"-1","photo":{}}],"stations":[$stations]}"""
        val two = """{"id":"A-1","operator":"Op","status":"missing_from_nap","hasPhoto":true},{"id":"B-2","operator":null,"status":"active","hasPhoto":false}"""
        val l = readLocation(body("active", two))!!
        assertEquals("Rua A", l.name)
        assertTrue(l.hub)
        assertEquals("B-2", l.carrier)
        assertEquals(listOf(Area("EST-w2", "Norte", "-1", true)), l.areas)
        assertEquals("A-1", readLocation(body("active", two), near = "A-1")!!.carrier)
        assertEquals("B-2", readLocation(body("active", two), near = "C-3")!!.carrier)
        assertNull(readLocation(body("dissolved", two)))
        assertNull(readLocation(body("active", "")))
    }

    @Test fun `results come nearest first, a location by its nearest station`() {
        val json = """{"results":[
            {"id":"HUB-w1","level":"hub","name":"Longe","municipality":"Lisboa","lat":38.7,"lon":-9.1,"nearest":{"id":"A-1","lat":38.72,"lon":-9.1}},
            {"id":"EST-w2","level":"stationArea","name":null,"address":"Rua B","municipality":"Lisboa","hub":{"name":"Parque"},"lat":38.705,"lon":-9.1}]}"""
        val near = readFound(json, Kind.Location, Point(38.72, -9.1))
        assertEquals(listOf("HUB-w1", "EST-w2"), near.map { it.id })
        assertEquals(0.0, near[0].metres!!, 1.0)
        assertEquals("A-1", near[0].nearest!!.id)
        assertEquals("Rua B", near[1].name)
        assertEquals("Parque · Lisboa", near[1].detail)
        assertNull(readFound(json, Kind.Location, null)[0].metres)
        assertTrue(readFound("""{"results":[]}""", Kind.Station, null).isEmpty())
        val floors = """{"results":[{"id":"EST-w1","name":"Centro","lat":1,"lon":1},{"id":"EST-w2","name":"Centro","municipality":"Lisboa","lat":1,"lon":1}]}"""
        assertEquals(listOf("EST-w1", "Lisboa · EST-w2"), readFound(floors, Kind.Location, null).map { it.detail })
    }

    @Test fun `a search says about 100 m of a position, whatever the phone's language`() {
        java.util.Locale.setDefault(java.util.Locale.forLanguageTag("pt-PT"))
        assertEquals("lat=38.755&lon=-9.189&radius=500&limit=10", nearQuery(Point(38.7551234, -9.1889876)))
        assertEquals("q=S%C3%A3o+Jo%C3%A3o+%26+c&limit=10", textQuery("São João & c"))
    }

    @Test fun `a photo is asked for one thing at a time`() {
        assertEquals(Need.Open, missing(null))
        assertEquals(Need.Place, missing(Draft()))
        val placed = Draft().at(station)
        assertEquals(Need.Category, missing(placed))
        assertEquals(Need.Socket, missing(placed.copy(category = Category.Socket)))
        val shown = placed.copy(category = Category.Socket, socket = "PTX1")
        assertEquals(Need.Faces, missing(shown))
        assertEquals(Need.Privacy, missing(shown.copy(searched = true)))
        assertNull(missing(shown.copy(searched = true, noPeople = true)))
    }

    @Test fun `another place keeps what still holds`() {
        val socket = Draft().at(station).copy(category = Category.Socket, socket = "PTX1", noPeople = true)
        assertEquals("PTX1", socket.at(station).socket)
        val moved = socket.at(station.copy(id = "Y-2"))
        assertNull(moved.socket)
        assertEquals(Category.Socket, moved.category)
        assertTrue(moved.noPeople)
        assertEquals(Category.Location, socket.at(hub).category)
        assertNull(socket.at(hub).at(station).category)
    }

    @Test fun `no people is asked again when something shows again, and only then`() {
        val d = Draft(zones = listOf(face), noPeople = true)
        val more = face.copy(box = Box(0.5f, 0.5f, 0.1f, 0.1f), auto = null)
        assertTrue(d.with(d.zones + more).noPeople)
        assertFalse(d.with(listOf(face.copy(on = false))).noPeople)
        assertFalse(d.with(emptyList()).noPeople)
        assertFalse(d.with(listOf(face.copy(box = face.box.changed(dx = 0.1f)))).noPeople)
        // One already off hid nothing.
        assertTrue(Draft(zones = listOf(face.copy(on = false)), noPeople = true).with(emptyList()).noPeople)
    }

    @Test fun `the place of the photo before is kept only when the position says so`() {
        assertNull(previousPlace(null, station.at))
        assertEquals(Previous.Offer, previousPlace(station, null))
        assertEquals(Previous.Keep, previousPlace(station, Point(38.789, -9.2268)))
        assertNull(previousPlace(station, Point(38.8, -9.2268)))
        assertNull(tooFar(station, null))
        assertNull(tooFar(station, Point(38.7895, -9.2268)))
        assertNotNull(tooFar(station, Point(38.7915, -9.2268)))
        // A location is wider.
        assertNull(tooFar(hub, Point(38.7536, -9.18)))
    }

    @Test fun `what is sent with the photo is what the server takes`() {
        fun meta(d: Draft, photo: PhotoMeta = PhotoMeta(), carrier: String? = null) = Json.parseToJsonElement(metaFor(d, photo, true, carrier, null)).jsonObject.toString()
        assertEquals(
            """{"station":"EZC-AMD-00051","target":"PTX1","kind":"photo","location":null,"part":null,"license":true,"no_people":true,"taken_at":"2026-12-30T11:22:33","exif_lat":38.7,"exif_lon":-9.1,"large":null}""",
            meta(Draft(station, Category.Socket, "PTX1", noPeople = true), PhotoMeta(38.7, -9.1, "2026-12-30T11:22:33")))
        assertEquals(
            """{"station":"B-2","target":"B-2","kind":"photo","location":"HUB-w1","part":"signs","license":true,"no_people":false,"taken_at":null,"exif_lat":null,"exif_lon":null,"large":null}""",
            meta(Draft(hub, Category.Location, part = Part.Signs), carrier = "B-2"))
        // A socket chosen and then given up is not sent.
        assertTrue(""""target":"EZC-AMD-00051","kind":"plate"""" in meta(Draft(station, Category.Plate, "PTX1")))
        fun found(id: String) = Found(Kind.Station, id, null, "", false, false, false, station.at)
        assertEquals("B-2", carrierFor(hub, listOf(found("Z-9"), found("B-2"), found("A-1"))))
        assertEquals("A-1", carrierFor(hub, emptyList()))
    }

    @Test fun `the server failing is not the photo's fault`() {
        assertEquals(Refusal.Duplicate, refusal(409, "duplicate"))
        assertEquals(Refusal.BadTarget, refusal(400, "bad_target"))
        assertEquals(Refusal.Other, refusal(400, "bad_photo"))
        assertEquals(Refusal.SignIn, refusal(401, null))
        assertEquals(Refusal.SignIn, refusal(403, "missing_scope"))
        assertEquals(Refusal.DailyLimit, refusal(429, "daily_limit"))
        assertEquals(Refusal.TooFast, refusal(429, null))
        assertEquals(Refusal.Unavailable, refusal(503, "db_quota_exceeded"))
        assertEquals(Refusal.Closed, refusal(503, "uploads_closed"))
        assertEquals(Refusal.Failed, refusal(502, "duplicate"))
        assertTrue(Refusal.entries.filter { it.stops }.none { it in setOf(Refusal.Duplicate, Refusal.BadTarget, Refusal.Other, Refusal.Unreadable, Refusal.NotMade) })
        assertEquals("p1", answerField("""{"id":"p1"}""", "id"))
        assertNull(answerField("<html>", "id"))
    }
}
