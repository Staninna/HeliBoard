// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ocr

import android.graphics.Bitmap
import android.graphics.RectF
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.ReaderException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlin.math.max
import kotlin.math.roundToInt

/** Fork: reads a QR code or barcode in a Scan text photo with ZXing, on the phone. */
object Barcodes {
    /** ZXing finds a code in a phone photo at this size as well as at full size, in a fraction of the time. */
    private const val MAX_SIDE = 1600

    /** A code and the part of the photo it covers, if ZXing says where; the text reader sees "words" in a code's pattern. */
    class Code(val text: String, val area: RectF?)

    /** The code in [image], or null when there is none. Slow, call off the main thread. */
    fun read(image: Bitmap): Code? {
        val factor = MAX_SIDE.toFloat() / max(image.width, image.height)
        val scaled = if (factor < 1) Images.scale(image, (image.width * factor).roundToInt(), (image.height * factor).roundToInt()) else image
        try {
            val pixels = IntArray(scaled.width * scaled.height)
            scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
            val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(scaled.width, scaled.height, pixels)))
            val reader = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.TRY_HARDER to true)) }
            val result = reader.decodeWithState(bitmap)
            val text = result.text?.takeIf { it.isNotBlank() } ?: return null
            val back = if (scaled === image) 1f else factor // ZXing's points are in the scaled photo
            return Code(text, area(result.resultPoints.orEmpty().filterNotNull().map { it.x / back to it.y / back }))
        } catch (e: ReaderException) {
            return null
        } finally {
            if (scaled !== image) scaled.recycle()
        }
    }

    /**
     * The code's area from ZXing's points. For a QR code those are the centers of its corner squares,
     * which sit about a fifth of the size in from the edge, so the box grows by a quarter each way. A
     * barcode's points lie on one line and give no area.
     */
    fun area(points: List<Pair<Float, Float>>): RectF? {
        if (points.size < 3) return null
        val box = RectF(points.minOf { it.first }, points.minOf { it.second }, points.maxOf { it.first }, points.maxOf { it.second })
        if (box.width() < 1 || box.height() < 1) return null
        box.inset(-box.width() / 4, -box.height() / 4)
        return box
    }

    /** How a code shows on its chip: a link by its site, other text cut short. */
    fun label(text: String): String {
        val host = Regex("^https?://([^/?#:]+)", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
        val shown = host?.removePrefix("www.") ?: text.lineSequence().first()
        return if (shown.length > 32) shown.take(31) + "…" else shown
    }
}
