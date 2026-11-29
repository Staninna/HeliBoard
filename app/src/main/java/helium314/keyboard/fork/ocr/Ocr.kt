// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import com.googlecode.tesseract.android.TessBaseAPI
import helium314.keyboard.latin.BuildConfig
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Fork: reads text from a photo with Tesseract, on the phone. Nothing leaves it, so there is no
 * network gate here. The English and Dutch models ship in assets/fork_tessdata.
 */
object Ocr {
    private const val ASSET_DIR = "fork_tessdata"
    private const val LANGUAGES = "eng+nld"
    /** Long side of the image Tesseract gets: enough for small print, quick to read. */
    private const val MAX_SIDE = 2400

    /** Reads the text in [image]. Slow, call off the main thread. */
    fun read(context: Context, image: File): String {
        val bitmap = decode(image)
        val api = TessBaseAPI()
        try {
            if (!api.init(dataPath(context), LANGUAGES)) throw IOException("Tesseract didn't start")
            api.setImage(bitmap)
            return tidy(api.utF8Text.orEmpty())
        } finally {
            api.recycle()
            bitmap.recycle()
        }
    }

    /** Trims each line, drops blank lines at both ends, and keeps at most one blank line between paragraphs. */
    fun tidy(text: String): String =
        text.lines().map { it.trim() }.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()

    /** Upright (ImageDecoder applies the EXIF rotation) and at most [MAX_SIDE] pixels long. */
    private fun decode(image: File): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(image)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // Tesseract reads the pixels directly
            val side = max(info.size.width, info.size.height)
            if (side > MAX_SIDE) {
                val scale = MAX_SIDE.toFloat() / side
                decoder.setTargetSize((info.size.width * scale).roundToInt(), (info.size.height * scale).roundToInt())
            }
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
