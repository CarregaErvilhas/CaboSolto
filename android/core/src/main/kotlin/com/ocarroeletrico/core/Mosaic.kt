package com.ocarroeletrico.core

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** What the phone looks for in a photo. */
enum class Target { Face, Plate }

/** An area to blur. [auto]: what the phone took it for, until the person moves it. Null: the person's own. */
data class Zone(val box: Box, val on: Boolean = true, val auto: Target? = null)

/**
 * The areas with what a search for [kind] found. What it suggested before gives way; what the person
 * marked or moved stays, and what is already hidden under that is not suggested again.
 */
fun List<Zone>.suggest(kind: Target, found: List<Box>): List<Zone> {
    val kept = filter { it.auto != kind }
    fun Box.inside(z: Zone) = z.on && x >= z.box.x && y >= z.box.y && x + w <= z.box.x + z.box.w && y + h <= z.box.y + z.box.h
    return kept + found.filter { b -> kept.none { b.inside(it) } }.map { Zone(it, auto = kind) }
}

/** None gets smaller than this, as a fraction of the photo. */
const val MIN_ZONE = 0.02f

/** No block is smaller than this, in pixels: with finer ones, small areas side by side would leave text readable. */
private const val MIN_BLOCK = 8f

/** The area moved and resized, and still inside the photo. */
fun Box.changed(dx: Float = 0f, dy: Float = 0f, dw: Float = 0f, dh: Float = 0f): Box {
    val nw = (w + dw).coerceIn(MIN_ZONE, 1f)
    val nh = (h + dh).coerceIn(MIN_ZONE, 1f)
    return Box((x + dx).coerceIn(0f, 1 - nw), (y + dy).coerceIn(0f, 1 - nh), nw, nh)
}

/**
 * Hides the areas that are on, in a photo of [width] x [height]. Each is made from what [read] finds
 * after the ones before it were drawn, never from the photo as it was: where two overlap, no
 * shape or order brings back what one of them hid.
 */
fun cover(zones: List<Zone>, width: Int, height: Int, read: (Mosaic) -> IntArray, draw: (Mosaic, IntArray) -> Unit) {
    for (z in zones) if (z.on) Mosaic(z.box, width, height).let { draw(it, it.colours(read(it))) }
}

/**
 * How an area is hidden: a coarse mosaic, about 8 blocks across its longer side, as olh'o'posto's
 * `zones.js` makes it. A number plate ends up with roughly one block for each character.
 */
class Mosaic(z: Box, width: Int, height: Int) {
    // Outwards, so rounding never leaves an edge of the area uncovered.
    val left = floor(z.x * width).toInt().coerceIn(0, width - 1)
    val top = floor(z.y * height).toInt().coerceIn(0, height - 1)
    val w = ceil((z.x + z.w) * width).toInt().coerceIn(left + 1, width) - left
    val h = ceil((z.y + z.h) * height).toInt().coerceIn(top + 1, height) - top
    private val block = max(MIN_BLOCK, max(w, h) / 8f)
    // Whole blocks, so each is at least that large.
    val columns = blocks(w)
    val rows = blocks(h)

    private fun blocks(side: Int) = max(1, floor(side / block + 1e-4f).toInt())

    /** The colour of each block, the mean of what it covers, from the [w] x [h] pixels of the area. */
    fun colours(pixels: IntArray): IntArray = IntArray(columns * rows) { i ->
        val x0 = i % columns * w / columns
        val x1 = max(x0 + 1, min(w, (i % columns + 1) * w / columns))
        val y0 = i / columns * h / rows
        val y1 = max(y0 + 1, min(h, (i / columns + 1) * h / rows))
        var r = 0L; var g = 0L; var b = 0L
        for (y in y0 until y1) for (x in x0 until x1) {
            val p = pixels[y * w + x]
            r += p shr 16 and 0xff; g += p shr 8 and 0xff; b += p and 0xff
        }
        val n = (x1 - x0) * (y1 - y0)
        (0xff shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
    }
}
