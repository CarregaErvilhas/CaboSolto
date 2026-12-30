package com.ocarroeletrico.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MissionsTest {
    private fun sites(photo: String) = """{"sites":[["AAA-0001",38.7,-9.1,1,$photo]]}"""

    @Test fun `a file that lost its list is refused, an empty list is not`() {
        for (bad in listOf("""{"sites":{"a":[]}}""", """{"error":"x"}""", "[]", """{"sites":[1,2]}""")) {
            assertThrows(bad, IllegalArgumentException::class.java) { missions(bad, null) }
        }
        assertThrows(IllegalArgumentException::class.java) { missions(sites("0"), """{"rows":{}}""") }
        assertEquals(0, missions("""{"sites":[]}""", """{"rows":[]}""").size)
    }

    @Test fun `the photo count means what it means in JavaScript`() {
        for (none in listOf("0", "0.0", "0e0", "false", "null", "\"\"")) assertEquals(none, 1, missions(sites(none), null).size)
        for (some in listOf("1", "2.0", "true")) assertEquals(some, 0, missions(sites(some), null).size)
    }

    private fun row(oop: String, lat: Int, more: String = "") = """{"oop":"$oop","lat":$lat,"lon":0,"raw":["x"]$more}"""

    // The same cases as in test/volta.test.mjs.
    @Test fun `what to tell whoever answers comes with the file`() {
        val rows = listOf(
            row("A", 0, ""","tasks":["model","card","qr"]"""),
            row("B", 5, ""","tasks":["model","odd"]"""),
            row("C", 10),
        ).joinToString()
        fun read(more: String) = missions("""{"sites":[]}""", """{"rows":[$rows]$more}""").map { it.asks[0].hints }
        val pay = """{"pt":"Diz","en":"Say"}"""
        assertEquals(
            listOf(listOf(Hint("Diz", "Say")), emptyList(), emptyList()),
            read(""","hints":{"card":$pay,"qr":$pay,"odd":{"pt":"so"}}"""),
        )
        // Trimmed, and two with the same Portuguese but another English are two.
        assertEquals(
            listOf(Hint("Diz", "Say"), Hint("Diz", "Tell")),
            read(""","hints":{"card":{"pt":" Diz\n","en":"Say "},"qr":{"pt":"Diz","en":"Tell"}}""")[0],
        )
        // An older file, or one with something else there, has none.
        for (old in listOf("", ""","hints":[1]""")) assertEquals(old, 0, read(old).sumOf { it.size })
    }

    @Test fun `nobody is sent to a charger only for customers, or a private one`() {
        val closed = listOf(
            row("EDP-PRT-00001", 10, ""","access":"customers""""),
            row("EDP-PRT-00002", 20, ""","access":"private""""),
            row("HUB-w1", 0, ""","access":"customers""""), // its question goes, its photo stays
        )
        val list = missions("""{"sites":[["HUB-w1",0,0,1,0]]}""", """{"rows":[${(closed + row("EDP-PRT-00004", 30)).joinToString()}]}""")
        assertEquals(listOf(Triple("HUB-w1", true, 0), Triple("EDP-PRT-00004", false, 1)), list.map { Triple(it.id, it.photo, it.asks.size) })
        // Found empty still counts: no photo to take there.
        val gone = row("CNF-1", 0, ""","access":"private","lead":{"found":"empty"}""")
        assertEquals(0, missions("""{"sites":[["CNF-1",0,0,1,0,null,"unconfirmed"]]}""", """{"rows":[$gone]}""").size)
        // A file with only those is a good file.
        assertEquals(0, missions("""{"sites":[]}""", """{"rows":[${closed[0]}]}""").size)
    }
}
