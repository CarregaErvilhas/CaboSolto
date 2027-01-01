package com.ocarroeletrico.cabosolto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.ocarroeletrico.core.Box
import com.ocarroeletrico.core.Faces
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Looks for faces in a photo, on the phone. Only suggests: the person decides what is hidden. */
class FaceFinder(context: Context) : AutoCloseable {
    private val model = Interpreter(
        context.assets.open("blaze_face_short_range.tflite").use { it.readBytes() }.let {
            ByteBuffer.allocateDirect(it.size).order(ByteOrder.nativeOrder()).put(it).apply { rewind() }
        },
        Interpreter.Options().setNumThreads(2),
    )
    // The model's file does not promise which answer comes first.
    private val boxesAt = if (model.getOutputTensor(0).shape().last() == Faces.COORDS) 0 else 1

    fun find(photo: Bitmap): List<Box> {
        val square = Bitmap.createBitmap(Faces.INPUT, Faces.INPUT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(square)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val pixels = IntArray(Faces.INPUT * Faces.INPUT)
        val input = ByteBuffer.allocateDirect(pixels.size * 3 * 4).order(ByteOrder.nativeOrder())
        val boxes = Array(1) { Array(Faces.ANCHORS) { FloatArray(Faces.COORDS) } }
        val scores = Array(1) { Array(Faces.ANCHORS) { FloatArray(1) } }
        try {
            return Faces.merge(Faces.tiles(photo.width, photo.height).flatMap { t ->
                val at = Faces.fit(t)
                canvas.drawColor(Color.BLACK)
                canvas.drawBitmap(photo, Rect(t.x, t.y, t.x + t.w, t.y + t.h), RectF(at.x, at.y, at.x + at.w, at.y + at.h), paint)
                square.getPixels(pixels, 0, Faces.INPUT, 0, 0, Faces.INPUT, Faces.INPUT)
                input.rewind()
                for (p in pixels) for (shift in intArrayOf(16, 8, 0)) input.putFloat((p shr shift and 0xff) / 127.5f - 1)
                input.rewind()
                model.runForMultipleInputsOutputs(arrayOf(input), mapOf(boxesAt to boxes, 1 - boxesAt to scores))
                Faces.read(
                    FloatArray(Faces.ANCHORS * Faces.COORDS) { boxes[0][it / Faces.COORDS][it % Faces.COORDS] },
                    FloatArray(Faces.ANCHORS) { scores[0][it][0] },
                    t, photo.width, photo.height,
                )
            })
        } finally {
            square.recycle()
        }
    }

    override fun close() = model.close()
}
