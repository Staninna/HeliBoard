// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ocr

import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Fork: finds the lines of text in a photo with PaddleOCR's DB detector. The model marks every pixel
 * with how likely it is to be text; the marked areas become boxes. The model comes in a few fixed
 * shapes (signatures "h960w1920" and so on, in one file, the weights stored once); the photo goes into
 * the one closest to its proportions, letterboxed, so its short side keeps about 960 pixels and small
 * print stays readable.
 */
class TextDetector(model: ByteBuffer, threads: Int) : AutoCloseable {
    private val interpreter = Interpreter(model, Interpreter.Options().setNumThreads(threads))
    private val shapes = interpreter.signatureKeys.associateWith { key ->
        key.removePrefix("h").split("w").map { it.toInt() }.let { (h, w) -> h to w }
    }
    private val inputName = interpreter.getSignatureInputs(interpreter.signatureKeys.first()).first()
    private val outputName = interpreter.getSignatureOutputs(interpreter.signatureKeys.first()).first()

    /** The text boxes in [image], in its pixels. */
    fun detect(image: Bitmap): List<Quad> {
        val key = shape(image.width, image.height, shapes)
        val (rows, cols) = shapes.getValue(key)
        val scale = min(rows.toFloat() / image.height, cols.toFloat() / image.width)
        val w = (image.width * scale).roundToInt().coerceIn(1, cols)
        val h = (image.height * scale).roundToInt().coerceIn(1, rows)
        val small = Images.scale(image, w, h)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        small.recycle()

        val input = ByteBuffer.allocateDirect(4 * rows * cols * 3).order(ByteOrder.nativeOrder())
        val floats = input.asFloatBuffer()
        for (y in 0 until rows) for (x in 0 until cols) {
            if (x >= w || y >= h) { floats.put(0f); floats.put(0f); floats.put(0f); continue } // padding: the mean color
            val c = pixels[y * w + x]
            // the model was trained on OpenCV's blue-green-red order, scaled to -1..1
            floats.put((c and 0xff) / 127.5f - 1f)
            floats.put((c shr 8 and 0xff) / 127.5f - 1f)
            floats.put((c shr 16 and 0xff) / 127.5f - 1f)
        }
        val output = ByteBuffer.allocateDirect(4 * rows * cols).order(ByteOrder.nativeOrder())
        interpreter.runSignature(mapOf(inputName to input), mapOf(outputName to output), key)
        output.rewind()
        val map = FloatArray(rows * cols)
        output.asFloatBuffer().get(map)
        return boxes(map, cols, w, h).map { it.scaled(image.width.toFloat() / w, image.height.toFloat() / h) }
    }

    override fun close() = interpreter.close()

    companion object {
        /** A pixel above this is text. */
        const val THRESHOLD = 0.3f
        /** A box whose pixels average below this is dropped. */
        const val BOX_THRESHOLD = 0.6f
        /** How much a box grows past the marked pixels, which the model draws inside the letters. */
        const val UNCLIP = 1.6f
        private const val MIN_SIDE = 3f

        /** The key of the shape (rows to columns) whose proportions are closest to a [width] by [height] photo. */
        fun shape(width: Int, height: Int, shapes: Map<String, Pair<Int, Int>>): String {
            val aspect = ln(width.toFloat() / height)
            return shapes.minBy { (_, s) -> abs(ln(s.second.toFloat() / s.first) - aspect) }.key
        }

        /**
         * Text boxes from the [stride]-wide probability [map], looking only at its top left [w] by [h]:
         * pixels over [THRESHOLD], widened by one pixel, joined into 8-connected areas, each fitted with
         * its smallest rotated rectangle and grown by [UNCLIP]. Plain Kotlin, for unit tests.
         */
        fun boxes(map: FloatArray, stride: Int, w: Int, h: Int): List<Quad> {
            val mask = BooleanArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                // a 2x2 dilation: on when this pixel or the one above, left, or above-left is text
                mask[y * w + x] = map[y * stride + x] > THRESHOLD ||
                    (x > 0 && map[y * stride + x - 1] > THRESHOLD) ||
                    (y > 0 && map[(y - 1) * stride + x] > THRESHOLD) ||
                    (x > 0 && y > 0 && map[(y - 1) * stride + x - 1] > THRESHOLD)
            }
            val seen = BooleanArray(w * h)
            val queue = IntArray(w * h)
            val quads = ArrayList<Quad>()
            // per area: the leftmost and rightmost pixel of each row are enough for its hull
            val rowMin = IntArray(h)
            val rowMax = IntArray(h)
            for (start in 0 until w * h) {
                if (!mask[start] || seen[start]) continue
                var head = 0
                var tail = 0
                queue[tail++] = start
                seen[start] = true
                var top = h
                var bottom = -1
                var sum = 0.0
                while (head < tail) {
                    val p = queue[head++]
                    val px = p % w
                    val py = p / w
                    sum += map[py * stride + px]
                    top = minOf(top, py)
                    bottom = maxOf(bottom, py)
                    for (dy in -1..1) for (dx in -1..1) {
                        val nx = px + dx
                        val ny = py + dy
                        if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                        val n = ny * w + nx
                        if (mask[n] && !seen[n]) { seen[n] = true; queue[tail++] = n }
                    }
                }
                if (tail < 4 || sum / tail < BOX_THRESHOLD) continue
                for (r in top..bottom) { rowMin[r] = Int.MAX_VALUE; rowMax[r] = -1 }
                for (i in 0 until tail) {
                    val px = queue[i] % w
                    val py = queue[i] / w
                    if (px < rowMin[py]) rowMin[py] = px
                    if (px > rowMax[py]) rowMax[py] = px
                }
                // pixel squares, so a one-pixel-wide run still has an area
                val xs = FloatArray(4 * (bottom - top + 1))
                val ys = FloatArray(xs.size)
                var n = 0
                for (r in top..bottom) {
                    if (rowMax[r] < 0) continue
                    for ((x, y) in listOf(rowMin[r] to r, rowMin[r] to r + 1, rowMax[r] + 1 to r, rowMax[r] + 1 to r + 1)) {
                        xs[n] = x.toFloat(); ys[n] = y.toFloat(); n++
                    }
                }
                val hull = Geometry.hull(xs, ys, n)
                val tight = Geometry.minAreaRect(hull) ?: continue
                if (minOf(tight.width, tight.height) < MIN_SIDE) continue
                val grow = Geometry.unclipDistance(tight.width, tight.height, UNCLIP)
                val quad = Geometry.minAreaRect(hull, grow) ?: continue
                if (minOf(quad.width, quad.height) < MIN_SIDE + 2) continue
                for (i in 0 until 4) {
                    quad.points[2 * i] = quad.points[2 * i].coerceIn(0f, (w - 1).toFloat())
                    quad.points[2 * i + 1] = quad.points[2 * i + 1].coerceIn(0f, (h - 1).toFloat())
                }
                quads += quad
            }
            return quads
        }
    }
}
