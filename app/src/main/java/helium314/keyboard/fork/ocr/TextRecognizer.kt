// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ocr

import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Fork: reads one line of text with PaddleOCR's recognizer. The line is straightened to 48 pixels
 * high; the model comes in a few fixed widths (signatures "w160" to "w2560" in one file, the weights
 * stored once), and a line goes to the narrowest that holds it, padded on the right.
 */
class TextRecognizer(model: ByteBuffer, private val keys: List<String>, threads: Int) : AutoCloseable {
    private val interpreter = Interpreter(model, Interpreter.Options().setNumThreads(threads))
    private val widths = interpreter.signatureKeys.mapNotNull { it.removePrefix("w").toIntOrNull() }.sorted().toIntArray()
    private val inputName = interpreter.getSignatureInputs(interpreter.signatureKeys.first()).first()
    private val outputName = interpreter.getSignatureOutputs(interpreter.signatureKeys.first()).first()

    class Result(val quad: Quad, val line: Ctc.Line, val stepWidth: Float, val textWidth: Float)

    /** Reads the line inside [quad] of [image]. */
    fun read(image: Bitmap, quad: Quad): Result? {
        val line = Images.straighten(image, quad, HEIGHT) ?: return null
        val width = Geometry.bucket(line.width, widths)
        val fitted = if (line.width > width) Images.scale(line, width, HEIGHT).also { line.recycle() } else line
        val used = fitted.width
        val pixels = IntArray(used * HEIGHT)
        fitted.getPixels(pixels, 0, used, 0, 0, used, HEIGHT)
        fitted.recycle()

        val input = ByteBuffer.allocateDirect(4 * HEIGHT * width * 3).order(ByteOrder.nativeOrder())
        val floats = input.asFloatBuffer()
        for (y in 0 until HEIGHT) for (x in 0 until width) {
            if (x >= used) { floats.put(0f); floats.put(0f); floats.put(0f); continue } // padding: the mean color
            val c = pixels[y * used + x]
            floats.put((c and 0xff) / 127.5f - 1f) // blue, green, red, scaled to -1..1, as the model was trained
            floats.put((c shr 8 and 0xff) / 127.5f - 1f)
            floats.put((c shr 16 and 0xff) / 127.5f - 1f)
        }
        val key = "w$width"
        val shape = interpreter.getOutputTensorFromSignature(outputName, key).shape()
        val steps = shape[1]
        val classes = shape[2]
        val output = ByteBuffer.allocateDirect(4 * steps * classes).order(ByteOrder.nativeOrder())
        interpreter.runSignature(mapOf(inputName to input), mapOf(outputName to output), key)
        output.rewind()
        val scores = FloatArray(steps * classes)
        output.asFloatBuffer().get(scores)
        val usedSteps = Geometry.ceilDiv(used * steps, width) // the steps past the line only read padding
        val read = Ctc.decode(scores, steps, classes, usedSteps, keys)
        return Result(quad, read, width.toFloat() / steps, used.toFloat())
    }

    override fun close() = interpreter.close()

    companion object {
        const val HEIGHT = 48
    }
}
