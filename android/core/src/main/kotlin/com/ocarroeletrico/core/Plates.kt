package com.ocarroeletrico.core

/**
 * What comes before and after the number plate model, the same one olh'o'posto runs in the browser
 * and with the same numbers, so both suggest the same areas: `public/detect.js` there. The model is
 * a file of its own, under GPL-3.0 (`app/src/main/res/raw/gpl_plates.txt`).
 */
object Plates {
    /** The model reads a square this wide, in pixels. */
    const val INPUT = 640
    /** How many places it looks at. For all of them, the centre x, then y, width, height and score. */
    const val CANDIDATES = 8400
    /** Below this it takes more signs and labels for plates than it finds plates. */
    private const val MIN_SCORE = 0.4f
    /** The whole photo, and then 2 x 2 parts: the square is larger than the faces' one. */
    private const val GRID = 2

    fun tiles(width: Int, height: Int) = Faces.tiles(width, height, GRID)

    /** Where a [tile] goes in the model's square. */
    fun fit(tile: Faces.Tile) = Faces.fit(tile, INPUT)

    /** The plates in a [tile] of a [width] x [height] photo, each many times over: [Faces.merge] leaves one. */
    fun read(values: Array<FloatArray>, tile: Faces.Tile, width: Int, height: Int): List<Box> {
        val at = fit(tile)
        return (0 until CANDIDATES).filter { values[4][it] >= MIN_SCORE }.mapNotNull { i ->
            fun across(v: Float) = ((tile.x + (v - at.x) / at.w * tile.w) / width).coerceIn(0f, 1f)
            fun down(v: Float) = ((tile.y + (v - at.y) / at.h * tile.h) / height).coerceIn(0f, 1f)
            val x = across(values[0][i] - values[2][i] / 2)
            val y = down(values[1][i] - values[3][i] / 2)
            val w = across(values[0][i] + values[2][i] / 2) - x
            val h = down(values[1][i] + values[3][i] / 2) - y
            // Nothing of it is in the photo: it was in the black around the tile.
            if (w > 0 && h > 0) Box(x, y, w, h) else null
        }
    }
}
