package com.ocarroeletrico.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertEngineTest {
    private fun place(id: String, lat: Double, lon: Double, photo: Boolean = true, maybe: Boolean = false, asks: Int = 0) =
        Place(id, lat, lon, id, null, photo, maybe, List(asks) { Ask("$id$it", listOf("?"), false) })

    private fun fix(lat: Double, lon: Double, kmh: Double, bearing: Double?, t: Long = 0) =
        Fix(lat, lon, kmh / 3.6, bearing, 5.0, t)

    private val m = 1 / 111_195.0 // one metre of latitude
    private val s = AlertSettings()

    @Test fun `a drive alerts about a minute before the place, once`() {
        val p = place("A", 38.7, -9.1)
        for (lead in listOf(15, 60, 180)) for (kmh in listOf(30.0, 50.0, 120.0)) {
            val engine = AlertEngine(listOf(p))
            val alerts = simulatedDrive(p, lead, kmh).mapNotNull { engine.evaluate(it, s.copy(leadSeconds = lead)) }
            assertEquals("lead $lead at $kmh", 1, alerts.size)
            val floor = (AlertEngine.NEAR_M / (kmh / 3.6)).toInt()
            assertTrue("${alerts[0].seconds}", alerts[0].seconds!! in lead - 2..maxOf(lead, floor))
        }
    }

    @Test fun `behind, to the side or too late stays quiet`() {
        val at = 38.7
        fun quiet(p: Place) = assertNull(AlertEngine(listOf(p)).evaluate(fix(at, -9.1, 50.0, 0.0), s))
        quiet(place("behind", at - 300 * m, -9.1))
        quiet(place("side", at + 100 * m, -9.1 + 400 * m / 0.78))
        quiet(place("late", at + 30 * m, -9.1))
        quiet(place("far", at + 2000 * m, -9.1))
    }

    @Test fun `standing next to a place alerts in any direction, without a time`() {
        val a = AlertEngine(listOf(place("A", 38.7 - 100 * m, -9.1))).evaluate(fix(38.7, -9.1, 0.0, null), s)
        assertNotNull(a)
        assertNull(a!!.seconds)
    }

    @Test fun `the hourly limit holds, and lifts after an hour`() {
        val ps = (0..4).map { place("P$it", 38.0 + it * 0.1, -9.0) }
        val e = AlertEngine(ps)
        val two = s.copy(maxPerHour = 2)
        fun visit(i: Int, t: Long) = e.evaluate(fix(38.0 + i * 0.1, -9.0, 0.0, null, t), two)
        assertNotNull(visit(0, 0)); assertNotNull(visit(1, 1)); assertNull(visit(2, 2))
        val reloaded = AlertEngine(ps, e.alerted())
        assertNull(reloaded.evaluate(fix(38.2, -9.0, 0.0, null, 3), two))
        assertNotNull(visit(2, AlertEngine.HOUR_MS))
        val free = AlertEngine(ps)
        assertEquals(5, ps.indices.count { free.evaluate(fix(38.0 + it * 0.1, -9.0, 0.0, null), s.copy(maxPerHour = null)) != null })
    }

    @Test fun `the same place waits, also in a new trip`() {
        val p = listOf(place("A", 38.7, -9.1))
        val e = AlertEngine(p)
        assertNotNull(e.evaluate(fix(38.7, -9.1, 0.0, null, 0), s))
        val next = AlertEngine(p, e.alerted())
        assertNull(next.evaluate(fix(38.7, -9.1, 0.0, null, 23 * AlertEngine.HOUR_MS), s))
        assertNotNull(next.evaluate(fix(38.7, -9.1, 0.0, null, 24 * AlertEngine.HOUR_MS), s))
    }

    @Test fun `a hub is one alert`() {
        val e = AlertEngine((0..3).map { place("H$it", 38.7 + it * 10 * m, -9.1) })
        assertEquals(3, e.evaluate(fix(38.7, -9.1, 0.0, null), s)!!.others)
        assertNull(e.evaluate(fix(38.7, -9.1, 0.0, null, 5), s))
    }

    @Test fun `two alerts at the same spot still count as two after a restart`() {
        val ask = place("Q", 38.7, -9.1, photo = false, asks = 1)
        val photo = place("P", 38.7 + 10 * m, -9.1)
        val places = listOf(ask, photo, place("X", 39.0, -9.0))
        val e = AlertEngine(places)
        val two = s.copy(maxPerHour = 2)
        assertNotNull(e.evaluate(fix(38.7, -9.1, 0.0, null, 1), two.copy(photos = false)))
        assertNotNull(e.evaluate(fix(38.7, -9.1, 0.0, null, 2), two))
        assertNull(AlertEngine(places, e.alerted()).evaluate(fix(39.0, -9.0, 0.0, null, 3), two))
    }

    @Test fun `filters and bad fixes`() {
        val here = fix(38.7, -9.1, 0.0, null)
        fun alerts(p: Place, s: AlertSettings, f: Fix = here) = AlertEngine(listOf(p)).evaluate(f, s) != null
        val ask = place("Q", 38.7, -9.1, photo = false, asks = 1)
        assertTrue(alerts(ask, s))
        assertTrue(!alerts(ask, s.copy(questions = false)))
        assertTrue(!alerts(place("M", 38.7, -9.1, maybe = true), s.copy(maybes = false)))
        assertTrue(!alerts(ask, s, here.copy(accuracy = 500.0)))
    }
}
