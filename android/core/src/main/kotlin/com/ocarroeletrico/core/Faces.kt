package com.ocarroeletrico.core

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Part of a photo, as fractions of it. */
data class Box(val x: Float, val y: Float, val w: Float, val h: Float)

/**
 * What comes before and after the face model, the same one olh'o'posto runs in the browser
 * (BlazeFace, short range), so both suggest the same areas: `public/detect.js` there, and inside it
 * MediaPipe's face detector, whose numbers these are.
 */
object Faces {
    /** The model reads a square this wide, in pixels. */
    const val INPUT = 128
    const val ANCHORS = 896
    /** Numbers the model gives for each anchor: the box, then six points of the face. */
    const val COORDS = 16
    private const val MIN_SCORE = 0.5f
    /** Two boxes that overlap more than this are the same face. */
    private const val SAME = 0.3f
    private const val GRID = 3
    private const val OVERLAP = 0.25f
    /** Each box grows by this much on every side: hair, ears, a turned head, the last character of a plate at an angle. */
    private const val PAD = 0.25f

    data class Tile(val x: Int, val y: Int, val w: Int, val h: Int)

    /** The whole photo, then a grid of overlapping parts: whole, a face a few metres away is too small for the model. */
    fun tiles(width: Int, height: Int, grid: Int = GRID): List<Tile> = buildList {
        add(Tile(0, 0, width, height))
        val w = width / (grid - (grid - 1) * OVERLAP)
        val h = height / (grid - (grid - 1) * OVERLAP)
        for (i in 0 until grid) for (j in 0 until grid) {
            val x = (i * w * (1 - OVERLAP)).roundToInt()
            val y = (j * h * (1 - OVERLAP)).roundToInt()
            add(Tile(x, y, min(w.roundToInt(), width - x), min(h.roundToInt(), height - y)))
        }
    }

    /** Where a [tile] goes in the model's square: as large as it fits, in the middle, black around it. */
    fun fit(tile: Tile, side: Int = INPUT): Box {
        val scale = side / max(tile.w, tile.h).toFloat()
        val w = tile.w * scale
        val h = tile.h * scale
        return Box((side - w) / 2, (side - h) / 2, w, h)
    }

    private val centres: FloatArray = FloatArray(ANCHORS * 2).also { out ->
        var i = 0
        // A 16 x 16 grid with two anchors in each cell, then 8 x 8 with six.
        for ((cells, each) in listOf(16 to 2, 8 to 6)) for (y in 0 until cells) for (x in 0 until cells) repeat(each) {
            out[i++] = (x + 0.5f) / cells
            out[i++] = (y + 0.5f) / cells
        }
    }

    private class Scored(val box: Box, val score: Float)

    /** The faces in a [tile] of a [width] x [height] photo, from what the model answered for it. */
    fun read(boxes: FloatArray, scores: FloatArray, tile: Tile, width: Int, height: Int): List<Box> {
        val found = (0 until ANCHORS).mapNotNull { i ->
            val score = 1 / (1 + exp(-scores[i].coerceIn(-100f, 100f)))
            if (score < MIN_SCORE) return@mapNotNull null
            val w = boxes[i * COORDS + 2] / INPUT
            val h = boxes[i * COORDS + 3] / INPUT
            Scored(Box(boxes[i * COORDS] / INPUT + centres[i * 2] - w / 2, boxes[i * COORDS + 1] / INPUT + centres[i * 2 + 1] - h / 2, w, h), score)
        }
        val at = fit(tile)
        return oneEach(found).map { b ->
            Box(
                (tile.x + (b.x * INPUT - at.x) / at.w * tile.w) / width,
                (tile.y + (b.y * INPUT - at.y) / at.h * tile.h) / height,
                b.w * INPUT / at.w * tile.w / width,
                b.h * INPUT / at.h * tile.h / height,
            )
        }
    }

    /** One box for each face: the mean of those that overlap, the surer ones counting more. */
    private fun oneEach(found: List<Scored>): List<Box> {
        var left = found.sortedByDescending { it.score }
        return buildList {
            while (left.isNotEmpty()) {
                val (same, others) = left.partition { it === left[0] || iou(it.box, left[0].box) > SAME }
                val sum = same.sumOf { it.score.toDouble() }.toFloat()
                fun mean(f: (Box) -> Float) = same.sumOf { (f(it.box) * it.score).toDouble() }.toFloat() / sum
                val x = mean { it.x }
                val y = mean { it.y }
                add(Box(x, y, mean { it.x + it.w } - x, mean { it.y + it.h } - y))
                left = others
            }
        }
    }

    private fun shared(a: Box, b: Box) =
        max(0f, min(a.x + a.w, b.x + b.w) - max(a.x, b.x)) * max(0f, min(a.y + a.h, b.y + b.h) - max(a.y, b.y))

    private fun iou(a: Box, b: Box): Float = shared(a, b).let { it / (a.w * a.h + b.w * b.h - it) }

    /** What was found in all the tiles, each thing once however many of them have it, with room around it. */
    fun merge(boxes: List<Box>): List<Box> {
        val out = mutableListOf<Box>()
        for (b in boxes.sortedByDescending { it.w * it.h }) {
            // Over the smaller of the two: found whole and in part, it is still one face.
            val i = out.indexOfFirst { shared(it, b) / min(it.w * it.h, b.w * b.h) > 0.4f }
            if (i < 0) out += b
            else out[i] = out[i].let { a ->
                val x = min(a.x, b.x)
                val y = min(a.y, b.y)
                Box(x, y, max(a.x + a.w, b.x + b.w) - x, max(a.y + a.h, b.y + b.h) - y)
            }
        }
        return out.map { b ->
            val x = max(0f, b.x - b.w * PAD)
            val y = max(0f, b.y - b.h * PAD)
            Box(x, y, min(1f, b.x + b.w * (1 + PAD)) - x, min(1f, b.y + b.h * (1 + PAD)) - y)
        }
    }
}
