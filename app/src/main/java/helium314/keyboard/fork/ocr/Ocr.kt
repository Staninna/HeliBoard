// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ocr

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import helium314.keyboard.latin.BuildConfig
import java.io.File
import java.io.IOException

/**
 * Fork: reads text from a photo with Tesseract, on the phone. Nothing leaves it, so there is no
 * network gate here. The English and Dutch models ship in assets/fork_tessdata.
 */
object Ocr {
    private const val ASSET_DIR = "fork_tessdata"
    private const val LANGUAGES = "eng+nld"
    /** Below this Tesseract is mostly reading texture, not text. */
    private const val MIN_CONFIDENCE = 40f

    /** One word and where it sits in the image, in pixels. [line] counts up through the page in reading order. */
    class Word(val text: String, val line: Int, val left: Int, val top: Int, val right: Int, val bottom: Int)

    /** Reads the words in [image], in reading order. Slow, call off the main thread. */
    fun read(context: Context, image: Bitmap): List<Word> {
        val api = TessBaseAPI()
        try {
            if (!api.init(dataPath(context), LANGUAGES)) throw IOException("Tesseract didn't start")
            api.setImage(image)
            api.getUTF8Text() // runs the recognition the iterator walks
            val words = mutableListOf<Word>()
            val iterator = api.resultIterator ?: return words
            var line = -1
            iterator.begin()
            do {
                if (iterator.isAtBeginningOf(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)) line++
                val text = iterator.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD)?.trim()
                if (text.isNullOrEmpty() || iterator.confidence(TessBaseAPI.PageIteratorLevel.RIL_WORD) < MIN_CONFIDENCE) continue
                val box = iterator.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                words += Word(text, line, box.left, box.top, box.right, box.bottom)
            } while (iterator.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
            iterator.delete()
            return words
        } finally {
            api.recycle()
        }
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

    /**
     * Tesseract reads its models from files, so they are copied out of the APK once per app version.
     * They live in noBackupFilesDir: the APK brings them back after a restore.
     */
    @Synchronized
    private fun dataPath(context: Context): String {
        val root = File(context.noBackupFilesDir, ASSET_DIR)
        val models = File(root, "tessdata")
        val stamp = File(root, "version")
        val version = BuildConfig.VERSION_CODE.toString()
        if (stamp.takeIf { it.exists() }?.readText() == version) return root.path
        models.mkdirs()
        for (name in context.assets.list(ASSET_DIR).orEmpty()) {
            val part = File(models, "$name.part")
            context.assets.open("$ASSET_DIR/$name").use { input -> part.outputStream().use { input.copyTo(it) } }
            if (!part.renameTo(File(models, name))) throw IOException("Couldn't store $name")
        }
        stamp.writeText(version)
        return root.path
    }
}
