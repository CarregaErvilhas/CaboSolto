package com.ocarroeletrico.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class StreetsTest {
    @Test fun `a street or two around, but always a whole block of the map`() {
        val tiles = Streets.tiles(38.7369, -9.1427, 1_000.0)
        assertTrue(tiles.size in 1..4)
        for (t in tiles) assertTrue(t in t.block.tiles)
        assertEquals(64, tiles.first().block.tiles.toSet().size)
    }

    @Test fun `a block's tiles are together in the file`() {
        // The first tile of zoom 14 comes after all those of zooms 0 to 13.
        assertEquals(89_478_485L, Streets.id(Tile(0, 0)))
        val ids = Streets.tiles(38.7369, -9.1427, 1_000.0).first().block.tiles.map(Streets::id).sorted()
        assertEquals(ids.first() + 63, ids.last())
    }

    /** With the real file, when STREETS_DIR says where to keep the blocks. */
    @Test fun `real streets`() {
        val dir = System.getenv("STREETS_DIR")
        assumeTrue(dir != null)
        val file = Regex(""""pmtiles":\s*"([^"]+)"""").find(URL("$STREETS_URL/current.json").readText())!!.groupValues[1]
        for ((lat, lon, name) in listOf(Triple(38.7369, -9.1427, "Avenida da República"), Triple(41.1579, -8.6291, "Rua da Boavista"))) {
            var requests = 0
            val tiles = Streets.tiles(lat, lon, 2_000.0)
            val roads = tiles.groupBy { it.block }.flatMap { (block, some) ->
                val bytes = Streets.download(block) { from, length ->
                    requests++
                    (URL("$STREETS_URL/$file").openConnection() as HttpURLConnection).run {
                        setRequestProperty("Range", "bytes=$from-${from + length - 1}")
                        assertEquals(206, responseCode)
                        inputStream.use { it.readBytes() }
                    }
                }
                File(dir, "${block.x}-${block.y}").writeBytes(bytes)
                println("$block ${bytes.size} bytes, $requests requests so far")
                val all = Streets.unpack(bytes)
                some.mapNotNull { t -> all[t]?.let { Streets.parse(t, it) } }.flatMap { it.roads }
            }
            assertFalse(roads.isEmpty())
            val c = Centre(lat, lon)
            assertTrue(roads.any { r -> r.name == name && r.line.indices.step(2).any { kotlin.math.hypot(c.east(r.line[it]), c.north(r.line[it + 1])) < 1_500 } })
        }
    }
}
