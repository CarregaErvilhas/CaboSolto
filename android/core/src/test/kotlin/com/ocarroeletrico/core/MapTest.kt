package com.ocarroeletrico.core

import org.junit.Assert.assertEquals
import org.junit.Test

class MapTest {
    private fun place(id: String, lat: Double, photo: Boolean = true, maybe: Boolean = false) =
        Place(id, lat, -8.0, Words(id, id), photo, maybe, if (photo) emptyList() else listOf(Ask(id, listOf("x"))))

    @Test fun `the closest first, only what the settings ask for, only within the radius`() {
        val engine = AlertEngine(listOf(place("far", 40.1), place("b", 40.02), place("a", 39.99), place("ask", 40.001, photo = false), place("maybe", 40.002, maybe = true)))
        assertEquals(listOf("a", "b"), engine.around(40.0, -8.0, AlertSettings(questions = false, maybes = false), 5_000.0).map { it.first.id })
        assertEquals(5, engine.around(40.0, -8.0, AlertSettings(), 20_000.0).size)
    }

    @Test fun `compass points`() {
        val c = Centre(40.0, -8.0)
        assertEquals(listOf(0, 1, 2, 4, 6, 7), listOf(1 to 0, 1 to 1, 0 to 1, -1 to 0, 0 to -1, 1 to -1).map { (n, e) -> c.compass(40 + n / 100.0, -8 + e / 76.6) })
    }

    @Test fun `roads that cross the map count, and only where they are precise enough`() {
        val map = BaseMap.parse("""{"places":[["Vila",-8.01,40.01,2],["Cidade",-8.02,40.0,0],["Longe",-7,40,0]],
            "roads":[[0,[-9,40,-7,40]],[2,[-8.01,40,-8.01,40.01]],[1,[-7,41,-7,42]],[2,[-8,40]]]}""")
        assertEquals(3, map.roads.size)
        assertEquals(listOf("Cidade", "Vila"), map.around(40.0, -8.0, 5_000.0).towns.map { it.name })
        assertEquals(listOf(0, 1, 2, 2, 1), listOf(1_000.0, 20_000.0, 5_000.0, 10_000.0, 50_000.0).map { map.around(40.0, -8.0, it).roads.size })
    }

    @Test fun `a pinch settles on the nearest radius, and a clear one always moves`() {
        val radii = listOf(200, 500, 1_000, 2_000, 5_000, 50_000)
        fun after(from: Int, zoom: Double) = radiusAfter(from, zoom, radii)
        assertEquals(5_000, after(5_000, 1.05))
        assertEquals(2_000, after(5_000, 1.3))
        assertEquals(50_000, after(5_000, 0.8))
        assertEquals(500, after(1_000, 1.3))
        assertEquals(200, after(1_000, 5.0))
        assertEquals(200, after(200, 3.0))
        assertEquals(50_000, after(50_000, 0.3))
    }
}
