// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ocr

import android.content.Context
import android.graphics.Bitmap
import org.json.JSONArray
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Fork: reads text from a photo on the phone with PaddleOCR (PP-OCRv5) on LiteRT. Nothing leaves the
 * phone, so there is no network gate here. The models ship in assets/fork_ocr; tools/fork-ocr-models
 * builds them.
 */
object Ocr {
    private const val ASSET_DIR = "fork_ocr"
    /** A line the recognizer is less sure of than this is mostly texture, not text. */
    private const val MIN_CONFIDENCE = 0.5f

    /** One word and where it sits in the photo. [line] counts up through the page in reading order. */
    class Word(val text: String, val line: Int, val quad: Quad)

    private class Engine(val detector: TextDetector, val recognizer: TextRecognizer)

    private var engine: Engine? = null

    /** Loads the models, if they aren't yet. Slow the first time, call off the main thread. */
    @Synchronized
    fun load(context: Context) {
        if (engine != null) return
        File(context.noBackupFilesDir, "fork_tessdata").deleteRecursively() // the Tesseract models earlier versions copied out
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val keys = context.assets.open("$ASSET_DIR/keys.json").bufferedReader().use { it.readText() }
            .let { JSONArray(it) }.let { array -> List(array.length()) { array.getString(it) } }
        engine = Engine(
            TextDetector(asset(context, "det.tflite"), threads),
            TextRecognizer(asset(context, "rec.tflite"), keys, threads),
        )
    }

    /** Frees the models; the Scan text panel calls this when it closes. */
    @Synchronized
    fun release() {
        engine?.detector?.close()
        engine?.recognizer?.close()
        engine = null
    }

    /** Reads the words in [image], in reading order. Slow, call off the main thread. */
    @Synchronized
    fun read(context: Context, image: Bitmap): List<Word> {
        load(context)
        val engine = engine ?: return emptyList()
        val lines = engine.detector.detect(image).mapNotNull { quad ->
            engine.recognizer.read(image, quad)?.takeIf { it.line.words.isNotEmpty() && it.line.confidence >= MIN_CONFIDENCE }
        }
        return words(Geometry.readingOrder(lines) { it.quad })
    }

    /** Gives each word its own slice of its line's box, and numbers the rows. */
    fun words(rows: List<List<TextRecognizer.Result>>): List<Word> {
        val out = ArrayList<Word>()
        for ((row, lines) in rows.withIndex()) for (line in lines) {
            val step = line.stepWidth
            for (span in line.line.words) {
                // a character's step marks its middle, so the word reaches half a step past either end
                val from = ((span.firstStep - 0.5f) * step / line.textWidth).coerceIn(0f, 1f)
                val to = ((span.lastStep + 1.5f) * step / line.textWidth).coerceIn(from, 1f)
                out += Word(span.text, row, line.quad.slice(from, to))
            }
        }
        return out
    }

    /** The words from [from] to [to], in either order: a space within a line, a line break between lines. */
    fun text(words: List<Word>, from: Int, to: Int): String {
        if (words.isEmpty()) return ""
        val start = minOf(from, to).coerceIn(words.indices)
        val end = maxOf(from, to).coerceIn(words.indices)
        val out = StringBuilder(words[start].text)
        for (i in start + 1..end) {
            out.append(if (words[i].line == words[i - 1].line) ' ' else '\n').append(words[i].text)
        }
        return out.toString()
    }

    /** [text] as it goes in after [before], the text left of the cursor: with a space in front, unless the cursor is at the start or after a space. */
    fun spaced(before: CharSequence?, text: String): String =
        if (before.isNullOrEmpty() || before.last().isWhitespace() || text.firstOrNull()?.isWhitespace() != false) text else " $text"

    /** An asset in a direct buffer, the way LiteRT takes a model. */
    private fun asset(context: Context, name: String): ByteBuffer {
        val bytes = context.assets.open("$ASSET_DIR/$name").use { it.readBytes() }
        return ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).apply { rewind() }
    }
}
