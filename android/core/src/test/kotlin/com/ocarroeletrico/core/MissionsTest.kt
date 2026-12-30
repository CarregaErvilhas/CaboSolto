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
}
