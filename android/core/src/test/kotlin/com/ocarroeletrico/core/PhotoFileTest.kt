package com.ocarroeletrico.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class PhotoFileTest {
    private fun bytes(vararg parts: Any) = ByteArrayOutputStream().apply {
        for (p in parts) when (p) {
            is Int -> write(p)
            is String -> write(p.toByteArray(Charsets.ISO_8859_1))
            is ByteArray -> write(p)
        }
    }.toByteArray()

    private fun segment(marker: Int, vararg body: Any) = bytes(*body).let { bytes(0xff, marker, (it.size + 2) shr 8, (it.size + 2) and 255, it) }
    private val soi = bytes(0xff, 0xd8)
    private val eoi = bytes(0xff, 0xd9)
    private val jfif = segment(0xe0, "JFIF\u0000", 1, 1, 0, 0, 1, 0, 1, 0, 0)
    private val table = segment(0xdb, 0, 1, 2, 3)
    // Scan data with a stuffed 0xFF and a restart, neither of them a marker.
    private val scan = bytes(segment(0xda, 1, 1, 0, 0, 63, 0), 1, 2, 0xff, 0, 3, 0xff, 0xd3, 4)

    private fun u16(v: Int) = bytes(v shr 8, v and 255)
    private fun u32(v: Int) = bytes(v ushr 24, v shr 16 and 255, v shr 8 and 255, v and 255)

    /** Big-endian TIFF with a date and a position, or the zeros Android leaves in its place. */
    private fun tiff(lat: IntArray = intArrayOf(38, 1, 42, 1, 36, 1), west: String = "W", wiped: Boolean = false): ByteArray {
        val lon = intArrayOf(9, 1, 8, 1, 24, 1)
        fun entry(tag: Int, type: Int, count: Int, value: ByteArray) = bytes(u16(tag), u16(type), u32(count), value.copyOf(4))
        val exifAt = 8 + 2 + 2 * 12 + 4
        val dateAt = exifAt + 2 + 12 + 4
        val gpsAt = dateAt + 20
        val valuesAt = gpsAt + 2 + 4 * 12 + 4
        fun ref(s: String) = if (wiped) ByteArray(4) else s.toByteArray()
        fun values(v: IntArray) = if (wiped) ByteArray(24) else bytes(*v.map(::u32).toTypedArray())
        return bytes(
            "MM", u16(42), u32(8),
            u16(2), entry(0x8769, 4, 1, u32(exifAt)), entry(0x8825, 4, 1, u32(gpsAt)), u32(0),
            u16(1), entry(0x9003, 2, 20, u32(dateAt)), u32(0),
            "2026:12:30 11:22:33\u0000",
            u16(4), entry(1, 2, 2, ref("N")), entry(2, 5, 3, u32(valuesAt)), entry(3, 2, 2, ref(west)), entry(4, 5, 3, u32(valuesAt + 24)), u32(0),
            values(lat), values(lon),
        )
    }

    private fun jpeg(tiff: ByteArray) = bytes(soi, segment(0xe1, "Exif\u0000\u0000", tiff), table, scan, eoi)

    @Test fun `reads the position and the date`() {
        val m = PhotoFile.read(jpeg(tiff()))
        assertEquals(38.71, m.lat!!, 1e-6)
        assertEquals(-9.14, m.lon!!, 1e-6)
        assertEquals("2026-12-30T11:22:33", m.takenAt)
        assertFalse(m.gpsLeftOut)
    }

    @Test fun `tells a position left out by Android from none, and from nowhere`() {
        val wiped = PhotoFile.read(jpeg(tiff(wiped = true)))
        assertNull(wiped.at)
        assertTrue(wiped.gpsLeftOut)
        assertEquals("2026-12-30T11:22:33", wiped.takenAt)
        assertEquals(PhotoMeta(), PhotoFile.read(bytes(soi, table, scan, eoi)))
        assertNull(PhotoFile.read(jpeg(tiff(lat = intArrayOf(99, 1, 0, 1, 0, 1)))).at)
        // A denominator of zero, in one of them, is not Android's doing.
        assertFalse(PhotoFile.read(jpeg(tiff(lat = intArrayOf(38, 0, 42, 1, 36, 1)))).gpsLeftOut)
    }

    @Test fun `never throws on a bad file`() {
        val good = jpeg(tiff())
        for (n in good.indices) PhotoFile.read(good.copyOf(n))
        for (i in 2 until good.size) PhotoFile.read(good.clone().also { it[i] = -1 })
        // A segment that ends before the name it seems to have.
        assertEquals(PhotoMeta(), PhotoFile.read(bytes(soi, 0xff, 0xe1, 0, 2, "Exif\u0000\u0000", eoi)))
        val heic = heic(tiff())
        for (n in heic.indices) PhotoFile.read(heic.copyOf(n))
        for (i in heic.indices) PhotoFile.read(heic.clone().also { it[i] = -1 })
    }

    private fun box(type: String, vararg body: Any) = bytes(*body).let { bytes(u32(it.size + 8), type, it) }

    private fun heic(tiff: ByteArray, extent: ByteArray? = null): ByteArray {
        val item = bytes(u32(6), "Exif\u0000\u0000", tiff)
        val ftyp = box("ftyp", "heic", u32(0), "mif1")
        fun meta(at: Int) = box("meta", u32(0),
            box("iinf", u32(0), u16(1), box("infe", bytes(2, 0, 0, 0), u16(7), u16(0), "Exif", 0)),
            box("iloc", u32(0), bytes(if (extent == null) 0x44 else 0x88, 0), u16(1), u16(7), u16(0), u16(1), extent ?: bytes(u32(at), u32(item.size))))
        return bytes(ftyp, meta(ftyp.size + meta(0).size + 8), box("mdat", item))
    }

    @Test fun `reads a HEIC too`() {
        val m = PhotoFile.read(heic(tiff(west = "E")))
        assertEquals(9.14, m.lon!!, 1e-6)
        assertEquals("2026-12-30T11:22:33", m.takenAt)
    }

    @Test fun `a HEIC that says its position is nowhere in the file has none`() {
        val max = bytes(0x7f, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff)
        for (extent in listOf(bytes(max, max), bytes(u32(0), u32(20), max), bytes(max, u32(0), u32(20)), bytes(bytes(0xff), max.copyOf(7), u32(0), u32(20)))) {
            assertEquals(PhotoMeta(), PhotoFile.read(heic(tiff(), extent)))
        }
    }

    @Test fun `only the picture leaves`() {
        val icc = segment(0xe2, "ICC_PROFILE\u0000", 1, 1, 9)
        val picture = bytes(soi, jfif, icc, table, scan, eoi)
        val ultraHdr = bytes(
            soi, jfif, segment(0xe1, "Exif\u0000\u0000", tiff()), segment(0xe1, "http://ns.adobe.com/xap/1.0/\u0000<x/>"),
            segment(0xe2, "MPF\u0000", 1), icc, segment(0xed, "Photoshop 3.0\u0000"), segment(0xfe, "comment"), table, scan, eoi,
            // The second image: brightness, of the whole photo, also of what was blurred.
            soi, table, scan, eoi,
        )
        assertFalse(PhotoFile.isClean(ultraHdr))
        assertArrayEquals(picture, PhotoFile.strip(ultraHdr))
        assertTrue(PhotoFile.isClean(picture))
        assertFalse(PhotoFile.isClean(bytes(picture, 0)))
        assertFalse(PhotoFile.isClean(jpeg(tiff())))
        assertNull(PhotoFile.strip(picture.copyOf(picture.size - 1)))
        assertNull(PhotoFile.strip("GIF89a".toByteArray()))
    }
}
