package com.ocarroeletrico.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlurTest {
    @Test fun `a mosaic has about 8 blocks across, covers the whole area and is one colour in each`() {
        val m = Mosaic(Box(0.101f, 0.2f, 0.2f, 0.05f), 2048, 1536)
        assertEquals(8, m.columns)
        assertTrue(m.left <= 0.101f * 2048 && m.left + m.w >= 0.301f * 2048)
        assertTrue(m.top <= 0.2f * 1536 && m.top + m.h >= 0.25f * 1536)
        // Black and white stripes, thinner than a block, come out as one grey.
        val stripes = IntArray(m.w * m.h) { if (it % m.w % 2 == 0) -1 else 0xff shl 24 }
        for (c in m.colours(stripes)) assertEquals(127.0, (c and 255).toDouble(), 6.0)
    }

    /** The same cases as olh'o'posto's `zones.test.ts`. */
    @Test fun `a mosaic has at most 8 blocks across, and none under 8 pixels`() {
        fun blocks(w: Int, h: Int) = Mosaic(Box(0f, 0f, w / 512f, h / 512f), 512, 512).let { assertEquals(w to h, it.w to it.h); it.columns to it.rows }
        assertEquals(8 to 2, blocks(400, 100))
        assertEquals(2 to 8, blocks(100, 300))
        // A far number plate, and the smallest area there is.
        assertEquals(5 to 1, blocks(41, 9))
        assertEquals(1 to 1, blocks(8, 8))
        for (w in 1 until 300) for (h in listOf(1, 9, 31, 150)) {
            val (across, down) = blocks(w, h)
            assertTrue(across in 1..8 && down in 1..8)
            assertTrue(across == 1 || w / across.toFloat() >= 8)
            assertTrue(down == 1 || h / down.toFloat() >= 8)
        }
    }

    @Test fun `overlapping areas never bring detail back, whatever their shape and order`() {
        val width = 320
        val height = 240
        fun hidden(photo: IntArray, zones: List<Zone>) = photo.clone().also { p ->
            cover(zones, width, height, { m -> IntArray(m.w * m.h) { p[(m.top + it / m.w) * width + m.left + it % m.w] } }) { m, colours ->
                for (y in 0 until m.h) for (x in 0 until m.w) p[(m.top + y) * width + m.left + x] = colours[y * m.rows / m.h * m.columns + x * m.columns / m.w]
            }
        }
        val random = java.util.Random(7)
        val photo = IntArray(width * height) { (0xff shl 24) or random.nextInt(0x1000000) }
        val face = Zone(Box(0.2f, 0.2f, 0.5f, 0.6f))
        // What is left once the face is hidden. Anything else drawn later can only come from this.
        val safe = hidden(photo, listOf(face))
        val wide = Zone(Box(0.1f, 0.45f, 0.8f, 0.05f))
        val small = Zone(Box(0.4f, 0.4f, 0.06f, 0.06f))
        for (later in listOf(listOf(wide), listOf(small), listOf(wide, small), listOf(small, wide))) {
            assertArrayEquals(hidden(safe, later), hidden(photo, listOf(face) + later))
        }
        assertArrayEquals(photo, hidden(photo, listOf(face.copy(on = false))))
    }

    @Test fun `an area at the edge stays inside the photo`() {
        for (z in listOf(Box(0.97f, 0.97f, 0.03f, 0.03f), Box(0f, 0f, 1f, 1f), Box(0.999f, 0.999f, 0.02f, 0.02f))) {
            val m = Mosaic(z, 100, 60)
            assertTrue(m.left >= 0 && m.top >= 0 && m.left + m.w <= 100 && m.top + m.h <= 60 && m.w > 0 && m.h > 0)
            assertEquals(m.columns * m.rows, m.colours(IntArray(m.w * m.h)).size)
        }
        assertEquals(Box(0.8f, 0f, 0.2f, 0.1f), Box(0.7f, 0.05f, 0.2f, 0.1f).changed(dx = 0.5f, dy = -0.5f))
        assertEquals(MIN_ZONE, Box(0.5f, 0.5f, 0.1f, 0.1f).changed(dw = -1f).w)
    }

    @Test fun `the parts of a photo cover it, and a small one becomes one face`() {
        val tiles = Faces.tiles(2048, 1536)
        assertEquals(10, tiles.size)
        assertEquals(2048, tiles.maxOf { it.x + it.w })
        assertEquals(1536, tiles.maxOf { it.y + it.h })
        val whole = Box(0.4f, 0.4f, 0.1f, 0.1f)
        val merged = Faces.merge(listOf(whole, Box(0.41f, 0.41f, 0.05f, 0.05f), Box(0.8f, 0.1f, 0.02f, 0.02f)))
        assertEquals(2, merged.size)
        assertEquals(0.375f, merged[0].x, 1e-4f)
        assertEquals(0.15f, merged[0].w, 1e-4f)
    }

    @Test fun `reads the model's answer for a part of the photo`() {
        val boxes = FloatArray(Faces.ANCHORS * Faces.COORDS)
        val scores = FloatArray(Faces.ANCHORS) { -9f }
        // The two anchors in the middle of the first grid agree on a face 32 of 128 wide.
        for (i in listOf((8 * 16 + 8) * 2, (8 * 16 + 8) * 2 + 1)) {
            scores[i] = 3f
            boxes[i * Faces.COORDS + 2] = 32f
            boxes[i * Faces.COORDS + 3] = 32f
        }
        val found = Faces.read(boxes, scores, Faces.Tile(1000, 0, 1000, 500), 2000, 1000)
        assertEquals(1, found.size)
        // Centred at 8.5 of 16 of the square, which the part fills across and half of down.
        assertEquals(0.5f + 0.5f * (8.5f / 16 - 0.125f), found[0].x, 1e-4f)
        assertEquals(0.125f, found[0].w, 1e-4f)
        assertEquals(0.25f, found[0].h, 1e-4f)
    }

    /** The same numbers as olh'o'posto's `test/detect.test.ts`. */
    @Test fun `reads the plates of a part of the photo`() {
        assertEquals(5, Plates.tiles(2048, 1536).size)
        val values = Array(5) { FloatArray(Plates.CANDIDATES) }
        listOf(floatArrayOf(320f, 320f, 64f, 16f, 0.9f), floatArrayOf(100f, 200f, 64f, 16f, 0.39f), floatArrayOf(10f, 10f, 9f, 9f, Float.NaN))
            .forEachIndexed { i, c -> c.forEachIndexed { k, v -> values[k][i * 100] = v } }
        // A part on the right half: its 1000 x 500 px take the 640 x 320 in the middle.
        val b = Plates.read(values, Faces.Tile(1000, 0, 1000, 500), 2000, 1000).single()
        assertEquals(0.725f, b.x, 1e-4f)
        assertEquals(0.2375f, b.y, 1e-4f)
        assertEquals(0.05f, b.w, 1e-4f)
        assertEquals(0.025f, b.h, 1e-4f)
        // Found in the black around the part, or with no size: nothing of it is in the photo. Half outside: only the half inside.
        fun one(vararg c: Float) = Plates.read(Array(5) { k -> FloatArray(Plates.CANDIDATES).also { it[0] = c[k] } }, Faces.Tile(1000, 0, 1000, 500), 2000, 1000)
        assertEquals(emptyList<Box>(), one(320f, 40f, 64f, 16f, 0.9f) + one(320f, 320f, 0f, 16f, 0.9f) + one(320f, 320f, -4f, 16f, 0.9f))
        val edge = one(640f, 320f, 64f, 16f, 0.9f).single()
        assertEquals(1f, edge.x + edge.w, 1e-4f)
        assertEquals(0.025f, edge.w, 1e-4f)
    }

    @Test fun `a new search replaces its own suggestions and nothing of the person`() {
        val mine = Zone(Box(0.5f, 0.5f, 0.2f, 0.2f))
        val face = Zone(Box(0.1f, 0.1f, 0.1f, 0.1f), on = false, auto = Target.Face)
        val found = Box(0.2f, 0.7f, 0.1f, 0.05f)
        val under = Box(0.55f, 0.55f, 0.1f, 0.05f)
        val zones = listOf(mine, face, Zone(Box(0.8f, 0.8f, 0.1f, 0.1f), auto = Target.Plate))
        assertEquals(listOf(mine, face, Zone(found, auto = Target.Plate)), zones.suggest(Target.Plate, listOf(found, under)))
        // Turned off, an area hides nothing: what is under it is suggested.
        assertEquals(2, listOf(mine.copy(on = false)).suggest(Target.Plate, listOf(under)).size)
    }
}
