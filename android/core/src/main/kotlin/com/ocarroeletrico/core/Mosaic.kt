package com.ocarroeletrico.core

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** An area to blur. [auto]: a face the phone found, not one the person marked. */
data class Zone(val box: Box, val on: Boolean = true, val auto: Boolean = false)

/** None gets smaller than this, as a fraction of the photo. */
const val MIN_ZONE = 0.02f

/** The area moved and resized, and still inside the photo. */
fun Box.changed(dx: Float = 0f, dy: Float = 0f, dw: Float = 0f, dh: Float = 0f): Box {
    val nw = (w + dw).coerceIn(MIN_ZONE, 1f)
    val nh = (h + dh).coerceIn(MIN_ZONE, 1f)
    return Box((x + dx).coerceIn(0f, 1 - nw), (y + dy).coerceIn(0f, 1 - nh), nw, nh)
}

/**
 * How to hide the areas that are on, in the order to draw them: the coarsest last. Each is made from
 * the photo as it was, so a small one over a large one would bring detail back.
 */
fun mosaics(zones: List<Zone>, width: Int, height: Int): List<Mosaic> =
    zones.filter { it.on }.map { Mosaic(it.box, width, height) }.sortedBy { it.block }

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
    val block = max(6, (max(w, h) / 8f).roundToInt())
    val columns = ceil(w / block.toFloat()).toInt()
    val rows = ceil(h / block.toFloat()).toInt()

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
