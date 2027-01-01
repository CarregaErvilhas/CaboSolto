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
import com.ocarroeletrico.core.Plates
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Looks for number plates in a photo, on the phone. Only suggests, as [FaceFinder]. */
class PlateFinder(context: Context) : AutoCloseable {
    private val model = Interpreter(
        context.assets.open("license_plates_yolov9t_640.tflite").use { it.readBytes() }.let {
            ByteBuffer.allocateDirect(it.size).order(ByteOrder.nativeOrder()).put(it).apply { rewind() }
        },
        Interpreter.Options().setNumThreads(4),
    )

    suspend fun find(photo: Bitmap): List<Box> {
        val square = Bitmap.createBitmap(Plates.INPUT, Plates.INPUT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(square)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val pixels = IntArray(Plates.INPUT * Plates.INPUT)
        val input = ByteBuffer.allocateDirect(pixels.size * 3 * 4).order(ByteOrder.nativeOrder())
        val values = Array(1) { Array(5) { FloatArray(Plates.CANDIDATES) } }
        try {
            return Faces.merge(Plates.tiles(photo.width, photo.height).flatMap { t ->
                // Each takes a moment: with another photo open, the rest is not needed.
                currentCoroutineContext().ensureActive()
                val at = Plates.fit(t)
                canvas.drawColor(Color.BLACK)
                canvas.drawBitmap(photo, Rect(t.x, t.y, t.x + t.w, t.y + t.h), RectF(at.x, at.y, at.x + at.w, at.y + at.h), paint)
                square.getPixels(pixels, 0, Plates.INPUT, 0, 0, Plates.INPUT, Plates.INPUT)
                input.rewind()
                for (p in pixels) {
                    input.putFloat((p shr 16 and 0xff) / 255f)
                    input.putFloat((p shr 8 and 0xff) / 255f)
                    input.putFloat((p and 0xff) / 255f)
                }
                input.rewind()
                model.run(input, values)
                Plates.read(values[0], t, photo.width, photo.height)
            })
        } finally {
            square.recycle()
        }
    }

    override fun close() = model.close()
}
